# Headless checks

Scope: `dev/{ServerSteps,ScriptedPlayer,CheckReport}`, the `headlessChecks` map in `build.gradle`. Split out of [AGENTS.md](../../AGENTS.md).

A check that looks at what the *server* does (blocks, items, saved data, packets) needs no window. On a dedicated server on FOX the two
magnet checks take about a minute together, where each took minutes on rig, and rig stays free. Moved so far: `magnetCheck` and
`magnetRulesCheck`. Other features stay as they are until someone works on them.

## What goes where

- **Headless:** behaviour, rules, old saves, permissions, what is sent to the client. Most "client" steps are really a packet: send it.
- **Client check on rig:** drawing, layout, mouse and keys, tooltips, what a screen sends when clicked, shader pictures.
- Shared set-up (a world, a network, a row of filters) goes in a class without client types (`dev/MagnetWorld`), used by both.

## Moving a check

1. Class in `dev/` (not `client/dev/`: a dedicated server cannot load client classes), `install()` called from `FoxsTweaks` behind
   `Boolean.getBoolean("foxstweaks.<name>")`. `dev/MagnetRulesCheck` is a short example.
2. Steps through `ServerSteps`:
   - `then(ticks, player -> ...)`: do or look at something that many ticks after the step before. Never wait by time: the server sprints.
   - `until(name, most, () -> so, () -> found)`: goes on as soon as something is so, at the latest after `most` ticks. Without a name it only
     reports a failure. Use a method reference only on what exists when the steps are planned.
   - `send(ticks, () -> payload)`: what the client would send, through its bytes and the server's own handler, so the codec and the
     permission checks run too. Do not call the handler yourself.
   - `told(Payload.class)`: the last one the server sent to the player, read back from its bytes.
   - `start()` last. The player is a `ScriptedPlayer` who ticks like a connected one, wears curios, picks things up and is op;
     deop them in the step that tests a permission, and op them again.
3. `build.gradle`: a run with `server()`, its own `run-<name>-server` game directory (in `.gitignore`) and the property; then a line in
   `headlessChecks` with the client run's mods folder to copy (Iris and Sodium are left out), the directory and the report. That map also
   resets the world, picks a free port, prints the PASS count and **fails a run whose report is missing or has no end line**.
4. `scripts/checks.toml`: the check gets the behaviour and data files plus `dev/ServerSteps.java` and `dev/CheckReport.java`; the client
   check keeps only the screens. checks.py runs a `server()` run here and a `client()` run on rig by itself. Run it without `run`: nothing
   you changed may be listed as covered by nothing.
5. Count the PASS lines before and after and account for every difference. An assertion that needs a client moves to the client check.
6. **Prove it can fail:** break the behaviour on purpose (say, let the void ignore its number), see it red, revert.

Checks with the same game directory cannot run at the same time; checks.py runs headless ones one after another.
