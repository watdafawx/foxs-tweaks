# Live reload: look at a screen while you change it

Scope: `tools/live.ps1`, `tools/live/Reload.java`, `client/dev/LiveReload`, the `magnetLive` run and `liveClasspath` task in `build.gradle`.
Split out of [AGENTS.md](../../AGENTS.md).

One dev client stays open on rig, on a screen. After an edit the changed classes are swapped into it and a picture comes back.
Measured on the magnet's screens: **3 to 4.5 s** from the command to the picture on FOX, against **79 s** to restart the client into the same
screen. It is for finding the right look. It is no check: run checks.py afterwards as always.

## Steps

```bat
pwsh -NoProfile -File tools\live.ps1 -Start -Screen magnetar   :: once, or magnet
pwsh -NoProfile -File tools\live.ps1                           :: after each edit; prints the picture's path (-Shot <name> to keep several)
pwsh -NoProfile -File tools\live.ps1 -Reopen                   :: the same, with the screen opened anew
pwsh -NoProfile -File tools\live.ps1 -Stop                     :: when done: stops it and deletes the rig folder
```

`-Start` returns when the game has loaded; the world and the screen come some 13 s later (`Live reload: ready` in the log). An edit that does
not compile, or a screen that throws while it is laid out, is reported and the client goes on: fix it and run the command again.

**Once per machine:** the JetBrains Runtime, unpacked into `toolchain\` (gitignored). A normal JDK only swaps method bodies. Take the newest
*JBRSDK* 21 for Windows x64 from the [releases](https://github.com/JetBrains/JetBrainsRuntime/releases), compare the checksum. Tried with
`jbrsdk-21.0.13.1-windows-x64-b1163.136`. Only this run uses it.

## What it can and cannot do

Works: changed code and numbers, new methods, fields, lambdas and nested classes, whole new classes, both sides of singleplayer.

- **A new field is 0 or null in the screen that is open**, as its initialiser never ran: use `-Reopen`. The same goes for changed constructors.
- **Static fields keep their value**, `static final` objects included. Restart.
- Only changed files are compiled. Change a `static final` number or a signature and the files using it must be saved too, or restart.
- Not swapped: textures, language files, mixins, access transformers, registrations, event listeners added at start. Restart.
- An exception while *drawing* can end the client, as it would in the game. `-Start` again.
- The mouse rests in the middle of the window, so what is there shows its tooltip.

## Another screen

`-Screen` picks the branch in `MagnetUi#live`: put something in the world, open the screen, `LiveReload.install(<how to open it>)`. Do the same
in that feature's client check behind its own property, and add a run like `magnetLive` with its JVM arguments and JetBrains launcher.
