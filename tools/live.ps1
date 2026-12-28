<#
.SYNOPSIS
  A dev client on rig stays open on a screen; changed screen code is swapped into it and photographed. See docs/agents/live-reload.md.
.EXAMPLE
  pwsh -NoProfile -File tools\live.ps1 -Start -Screen magnetar     # once
  pwsh -NoProfile -File tools\live.ps1                             # after every edit: swaps and prints the picture's path
  pwsh -NoProfile -File tools\live.ps1 -Reopen                     # the same with a new screen object: after adding fields
  pwsh -NoProfile -File tools\live.ps1 -Stop                       # when done
#>
param([switch] $Start, [switch] $Stop, [switch] $Reopen, [ValidateSet('magnet', 'magnetar')] [string] $Screen = 'magnet', [string] $Shot = 'live', [int] $Port = 5005)
$ErrorActionPreference = 'Stop'
$project = Split-Path $PSScriptRoot
$slot = "\\Rig\g\rig-run\$(Split-Path $project -Leaf)"
$rig = 'X:\Dev\tools\run-on-rig.ps1'
$jdk = (Get-Item "$project\toolchain\jdk-*" | Select-Object -First 1).FullName

if ($Stop) {
    pwsh -NoProfile -File $rig -Project $project -Clean
    exit $LASTEXITCODE
}

if ($Start) {
    $jbr = Get-Item "$project\toolchain\jbr*" -EA SilentlyContinue | Select-Object -Last 1
    if (-not $jbr) { throw 'No JetBrains Runtime in toolchain\: docs/agents/live-reload.md says how to get it.' }

    Remove-Item Env:NoDefaultCurrentDirectoryInExePath -EA SilentlyContinue
    cmd /c "`"$project\build.bat`" -p `"$project`" -q liveClasspath"
    if ($LASTEXITCODE) { exit $LASTEXITCODE }
    Remove-Item "$project\build\live\classes" -Recurse -Force -EA SilentlyContinue
    Set-Content "$project\build\live\stamp" ''

    robocopy $jbr.FullName "$slot\jbr" /E /MT:16 /NFL /NDL /NJH /NJS /NP | Out-Null
    if ($LASTEXITCODE -ge 8) { throw "copying the runtime failed ($LASTEXITCODE)" }
    pwsh -NoProfile -File $rig -Project $project -Slot 1 -ExcludeDirs jbr -Tunnel "${Port}:5005" -Label "live $Screen" `
        -Command "build.bat runMagnetLive -Pscreen=$Screen -Porg.gradle.java.installations.paths=jbr"
    exit $LASTEXITCODE
}

& "$jdk\bin\java.exe" "$PSScriptRoot\live\Reload.java" $project $slot run-magnet $Port $Shot @(if ($Reopen) { 'reopen' })
exit $LASTEXITCODE
