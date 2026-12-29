<#
.SYNOPSIS
  A dev client on rig stays open on a screen. Saving a source file swaps it into that client; a picture of the result comes back to FOX.
  Screens have names and sample data (client/dev/LiveScreens.java), mocks included. See docs/agents/live-reload.md.
.EXAMPLE
  pwsh -NoProfile -File tools\live.ps1 -Start -Screen magnetar   # once; -Dir run-lnet for a run folder with other mods
  pwsh -NoProfile -File tools\live.ps1                           # after saving: what came of it, and the picture's path
  pwsh -NoProfile -File tools\live.ps1 -Open example             # another screen
  pwsh -NoProfile -File tools\live.ps1 -Reopen                   # the same one anew, with fresh sample data
  pwsh -NoProfile -File tools\live.ps1 -List                     # the screens
  pwsh -NoProfile -File tools\live.ps1 -Attach                   # the client is up but the watcher here ended: start only that
  pwsh -NoProfile -File tools\live.ps1 -Stop                     # when done
#>
param([switch] $Start, [string] $Screen = 'example', [string] $Dir = 'run-magnet', [int] $Slot, [string] $Open, [switch] $Reopen, [switch] $List,
    [switch] $Attach, [switch] $Stop)
$ErrorActionPreference = 'Stop'
$project = Split-Path $PSScriptRoot
$live = "$project\build\live"
$rig = 'X:\Dev\tools\run-on-rig.ps1'
# A name of its own, so that a check started from the same thread does not take this run for its own and replace it.
$owner = "live-$(Split-Path $project -Leaf)"
$session = if (Test-Path "$live\session.json") { Get-Content "$live\session.json" -Raw | ConvertFrom-Json }

function Stop-Watcher {
    if (-not $session.pid) { return }
    $p = Get-CimInstance Win32_Process -Filter "ProcessId=$($session.pid)"
    if ($p.CommandLine -match 'live\\watcher') { Stop-Process -Id $p.ProcessId -Force }
}

function Start-Watcher {
    $asm = ((Get-Content "$live\classpath.txt" -Raw).Trim() -split ';' | Where-Object { $_ -match '[\\/]asm(-tree|-analysis|-util)?-\d[^\\/]*\.jar$' }) -join ';'
    & "$($jdk.FullName)\bin\javac.exe" -nowarn '-XDignore.symbol.file' -cp $asm -d "$live\watcher" "$PSScriptRoot\live\Live.java" "$PSScriptRoot\live\Parts.java" | Write-Host
    if ($LASTEXITCODE) { exit 1 }
    # It writes its own log: with its output redirected here it would inherit ours, and whoever reads that would wait for as long as it runs.
    $watcher = Start-Process "$($jdk.FullName)\bin\java.exe" -WindowStyle Hidden -PassThru -ArgumentList '-Xmx1g', '-cp', "`"$live\watcher;$asm`"", 'Live',
        "`"$project`"", $session.game, $session.debug, $session.control, $session.screen
    $session.pid = $watcher.Id
    $session | ConvertTo-Json | Set-Content "$live\session.json"
    $until = (Get-Date).AddSeconds(15)
    while (-not (Get-NetTCPConnection -State Listen -LocalPort $session.control -EA SilentlyContinue)) {
        if ($watcher.HasExited -or (Get-Date) -gt $until) { Get-Content "$live\log.txt" -EA SilentlyContinue | Write-Host; throw 'the watcher did not start' }
        Start-Sleep -Milliseconds 100
    }
}

# One line to the watcher; it answers once everything saved so far is in the client.
function Send-Live([string] $line) {
    $client = [Net.Sockets.TcpClient]::new()
    try { $client.Connect('127.0.0.1', $session.control) }
    catch { Write-Host "No live client here (-Start). The last one's log: $live\log.txt"; exit 1 }
    $stream = $client.GetStream()
    $bytes = [Text.Encoding]::UTF8.GetBytes("$line`n")
    $stream.Write($bytes, 0, $bytes.Length)
    try { $answer = [IO.StreamReader]::new($stream, [Text.Encoding]::UTF8).ReadToEnd().TrimEnd() } finally { $client.Dispose() }
    if (-not $answer) { Write-Host "The live client ended:"; Get-Content "$live\log.txt" -Tail 5 | Write-Host; exit 1 }
    Write-Host $answer.Substring(1)
    exit ($answer[0] -eq '1' ? 0 : 1)
}

if ($Stop) {
    if (-not $session) { Write-Host 'No live client was started here.'; exit 0 }
    Stop-Watcher
    pwsh -NoProfile -File $rig -Project $project -Slot $session.slot -Session $owner -Clean
    if (-not $LASTEXITCODE) { Remove-Item "$live\session.json" }
    exit $LASTEXITCODE
}

if (-not $Start -and -not $Attach) {
    if (-not $session) { Write-Host 'No live client here: start one with -Start -Screen <name>.'; exit 1 }
    Send-Live $(if ($List) { 'list' } elseif ($Open) { "open $Open" } elseif ($Reopen) { 'open' } else { 'result' })
}

# A worktree has neither the JDKs nor the run folders, the main checkout does.
$main = ((git -C $project worktree list --porcelain)[0] -replace '^worktree ').Replace('/', '\')
$tools = @("$project\toolchain", "$main\toolchain") | Where-Object { Test-Path "$_\jbr*" } | Select-Object -First 1
if (-not $tools) { throw 'No JetBrains Runtime in toolchain\: docs/agents/live-reload.md says how to get it.' }
$jbr = Get-Item "$tools\jbr*" | Select-Object -Last 1
$jdk = Get-Item "$tools\jdk-*" | Select-Object -First 1

Stop-Watcher
if ($Attach) {
    Start-Watcher
    Send-Live 'result'
}

$env:JAVA_HOME = $jdk.FullName
if (-not (Test-Path "$project\$Dir\mods")) {
    if (-not (Test-Path "$main\$Dir\mods")) { throw "$Dir\mods is neither here nor in $main" }
    robocopy "$main\$Dir" "$project\$Dir" /E /XD logs screenshots saves crash-reports /MT:8 /NFL /NDL /NJH /NJS /NP | Out-Null
    if ($LASTEXITCODE -ge 8) { throw "copying $Dir failed ($LASTEXITCODE)" }
}

Remove-Item Env:NoDefaultCurrentDirectoryInExePath -EA SilentlyContinue
if (Test-Path $live) { Remove-Item $live -Recurse -Force }
New-Item -ItemType Directory -Force $live | Out-Null
# Whatever is saved from here on is not in the build.
Set-Content "$live\stamp" ''
cmd /c "`"$project\build.bat`" -p `"$project`" -q liveClasspath"
if ($LASTEXITCODE) { exit $LASTEXITCODE }

# Free ones here, and unlikely to be taken on rig, where another live client may run.
$ports = @(1..3 | ForEach-Object { $l = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0); $l.Start(); $l }) | ForEach-Object { $_.LocalEndpoint.Port; $_.Stop() }
$name = $null
$command = "build.bat runLive -PliveDir=$Dir -PlivePort=$($ports[0]) -PliveDebug=$($ports[1]) -Porg.gradle.java.installations.paths=jbr"
$tunnels = $ports[0..1] | ForEach-Object { "${_}:$_" }
# Not through "pwsh -File", which cannot pass two tunnels. This is a pwsh without a profile already.
& $rig -Project $project -Session $owner -Slot $Slot -ExcludeDirs jbr -Tunnel $tunnels -Label "live $Screen" -Command $command *>&1 | ForEach-Object {
    Write-Host $_
    if ("$_" -match '^tunnel .* failed') { throw 'without its tunnels the client cannot be reached: -Start again' }
    if ("$_" -match '^Slot: (.+?)(-s(\d))?$') {
        $name = $Matches[1] + $Matches[2]
        $session = [pscustomobject]@{ pid = 0; control = $ports[2]; slot = $Matches[3] ? [int] $Matches[3] : 1; dir = $Dir }
        $session | ConvertTo-Json | Set-Content "$live\session.json"
        # The run waits for this: its next step is to copy the sources, which leaves jbr alone.
        robocopy $jbr.FullName "\\Rig\g\rig-run\$name\jbr" /E /XD jmods /XF *.pdb src.zip /MT:16 /NFL /NDL /NJH /NJS /NP | Out-Null
        if ($LASTEXITCODE -ge 8) { throw "copying the runtime failed ($LASTEXITCODE)" }
    }
}
# A run that did not come up has taken its tunnels down again and said why.
if (-not $name -or -not (Test-Path "$env:TEMP\run-on-rig-$name.tunnels")) { exit 1 }

$session | Add-Member -NotePropertyMembers @{ game = $ports[0]; debug = $ports[1]; screen = $Screen }
Start-Watcher
Send-Live 'result'
