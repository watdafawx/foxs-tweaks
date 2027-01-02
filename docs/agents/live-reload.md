# Live reload: work on a screen in the running game

Scope: `tools/live.ps1`, `tools/live/{Live,Parts}.java`, `client/dev/{LiveReload,LiveAgain,LiveMixins,LiveScreens,ExampleMock,MagnetLive,WiresLive,DevWorld}` (a screen that asks the server for more once it is open holds the picture until the answer is in: `WiresLive#waiting`), the `live` run and
`liveClasspath` task in `build.gradle`. Split out of [AGENTS.md](../../AGENTS.md).

One dev client stays open on rig, on a screen. **Saving a file is all it takes**: a watcher on FOX compiles it, swaps it into the client and saves
a picture on FOX. It works for any screen, finished or a mock: **a mock is the real Java screen with sample data, not HTML**.
It is for finding the right look. It is no check: run checks.py afterwards as always.

## Steps

```bat
pwsh -NoProfile -File tools\live.ps1 -Start -Screen magnetar   :: once, about 2 minutes; worktrees need no set-up
pwsh -NoProfile -File tools\live.ps1                           :: after saving: waits for the result, prints errors or the picture's path
pwsh -NoProfile -File tools\live.ps1 -Open example             :: another screen in the same client
pwsh -NoProfile -File tools\live.ps1 -Reopen                   :: the same one anew, with fresh sample data
pwsh -NoProfile -File tools\live.ps1 -List                     :: what there is to open
pwsh -NoProfile -File tools\live.ps1 -Stop                     :: when done: ends both sides and deletes the rig folder
```

- Pictures are `build\live\<screen>-<number>.png`, the newest 30. Everything reported is also in `build\live\log.txt`.
- Exit code 1 and `FAILED`: it did not compile, or the screen threw. The client keeps the last good state, and the next save tries all of it again.
- `RESTART NEEDED`: part of the change cannot be swapped, with the reason. `-Start` again. It is repeated until the restart or until the change is undone.
- `-Attach` starts only the watcher again if it ended while the client is still up. The watcher ends by itself when the client is gone.
- `-Dir run-lnet` takes another run folder, for screens that need its mods (default `run-magnet`: AE2, Curios, Iris, Sodium). Missing here, it is
  copied from the main checkout.
- The run has its own owner name on rig and takes any free slot. A check that wants the same slot is refused, not run over it: `-Stop` first.
- The client is muted, does not pause without focus and runs with the run folder's shaders. The user sees its window on FOX through Obi's watch
  rule. Never start a client on FOX, never switch on Obi's control.

## A new design

1. Write it as the screen that will ship: `client/<Feature>Screen.java`, with Fox UI widgets ([gui-kit.md](gui-kit.md)). All it shows comes in
   through the constructor as a record, all changes go out through a `Consumer`. Copy `client/dev/ExampleMock` for the shape. No world, packet or
   block entity in it yet.
2. Give it sample data in a static **method** (a static field is not always set anew), as awkward as real data gets: long names, full stacks, more rows
   than fit, and one `empty`. After changing the sample itself: `-Reopen` (the open screen has the old one).
3. Add a line per state to `LiveScreens.all()` and save. No restart:
   ```java
   mock("collector", "the new collector", () -> new CollectorScreen(CollectorScreen.sample(), m -> {})),
   mock("collector-empty", "with nothing in it", () -> new CollectorScreen(CollectorScreen.empty(), m -> {})),
   ```
4. `live.ps1 -Open collector`, edit, save, look. Show the user the picture, or let them watch the window.
5. Approved: have the packet or menu call the same constructor with real data and send changes from the `Consumer`. Move literals to `en_us.json`.
   Move the sample next to the entry or delete it.

**A finished screen** that the server opens (packet or menu) uses `served(name, about, needs, fixture, open)`: `fixture` puts sample data into the world,
`open` does what a click in the game does, both on the server's thread. `MagnetLive` is the example. A fixture runs again at every
`-Open`/`-Reopen`, so it must set things, not add to them. Keep fixtures in a class named `<Feature>Live`: a change to it or to `LiveScreens`
opens the screen anew with new data by itself. `needs` are the mods without which the entry cannot open.

## What is swapped

| Change | Result |
|---|---|
| Code, numbers, new methods, lambdas, classes, entries in `LiveScreens` | shown; the open screen keeps its state |
| New fields, changed constructors | shown; the screen is opened anew, so its state is lost |
| A constant or signature that other files use | those files are found by name and compiled along |
| Texts (`lang/`) and `textures/gui/` outside `sprites/` | shown, half a second |
| Any other file in `assets/` | shown, 3 to 4 s: everything is reloaded, as with F3+T |
| Body of a mixin's injector, new injectors, `@Unique` methods and fields without a value, other `@At` | shown: applied anew to all loaded targets |
| Static fields, `static final` objects included, made of harmless parts (below) | set anew, with those of the same class made from them; the screen is opened anew |
| `NeoForge.EVENT_BUS.addListener(...)` added, changed or removed next to others in the same method | the class' listeners are taken off the bus and added anew, none twice |
| `@SubscribeEvent` methods for the game's bus added, changed or removed | the class is registered anew |
| Bodies of listeners and packet handlers | shown |
| Other static fields: `new KeyMapping`, registry entries, collections that had content, enum constants, `static { }` | `RESTART NEEDED`, with the field |
| Methods that take the mod's bus or one of its events: registering keys, packets, layers, renderers | `RESTART NEEDED`, with the method |
| New mixin class, accessor or invoker, other target class or priority, new `@Unique` field with a value, static fields in a mixin | `RESTART NEEDED` |
| New `@EventBusSubscriber` class, one deleted, a mixin deleted | `RESTART NEEDED` |
| `data/`, `META-INF/`, `foxstweaks.mixins.json` | `RESTART NEEDED` |

Not noticed, restart by yourself:
- what an `install()` or `init()` without a listener or the mod's bus in it does, and what JEI or EMI plugins register
- a static field whose own line is the same but that calls a method which changed
- objects made from an old static value, other than the open screen
- access transformers, `build.gradle`, a new version of Fox UI

A screen that throws while it is laid out or drawn is replaced by the error and comes back with the next save; one that throws in `tick()` or on
a click still ends the client, and so does a listener or mixin that throws.

### How the parts that run once are done

- **Mixins** (`client/dev/LiveMixins`). The run has Mixin's own jar as `-javaagent`, which sets `mixin.hotSwap`: Mixin then keeps the original code of
  every target. The agent cannot do more here: it sits in the JVM's class path, while the game uses the copy in FML's module, with fields of its own.
  So LiveMixins takes the agent's `Instrumentation`, has the game's Mixin read the changed mixin, applies all mixins of the target to the original
  again and swaps the result. `FAILED`, and the old one stays, if Mixin refuses it or an injector that found its place before (or a new one) finds
  none: `require = 0` would hide that otherwise.
- **Static fields** (`tools/live/Parts`). The initialiser is cut into statements. A changed one is added to the class as a method and run after the swap,
  if it has no condition in it and only calls what makes a value: `List.of`, `ResourceLocation`, `Component`, joml, records, our own static methods that
  do the same (`HARMLESS`). Where another class read the old value when it was loaded, it says `RESTART NEEDED` for that one.
- **Listeners** (`client/dev/LiveAgain`). Only if exactly as many of the class' listeners are on the bus as its old code adds. A listener behind an `if`
  or one that takes a variable along is left alone, with `RESTART NEEDED`.
- Lambdas keep their compiled names over a swap, and removed static or private methods stay in the client: what still points to them would run the wrong
  one or end the game.

The pointer is parked in the corner whenever a screen is opened, so nothing shows a tooltip. Daylight and weather stand still.

## Measured

2026-12-28, from the save to the finished picture on FOX, 14 edits of one number each, rig otherwise mostly idle:

| | median | slowest |
|---|---|---|
| `example` | 0.88 s | 1.1 s |
| `magnetar` | 0.99 s | 1.03 s |

2026-12-29, `example`, the same way, before and after mixins, static fields and listeners were added:

| | median | slowest | edits |
|---|---|---|---|
| a number, before | 0.88 s | 1.25 s | 12 |
| a number, after | 0.87 s | 0.97 s | 12 |
| body of a mixin | 0.89 s | 0.96 s | 8 |
| a static value | 0.93 s | 1.0 s | 8 |
| a listener | 0.95 s | 1.05 s | 8 |

Ordinary code and a mixin in one save are two swaps, about 0.3 s more. The tool before this took 3 to 4.5 s per command. Of the 0.9 s about 0.08 are waiting for more saves, 0.2 compiling, 0.3 swapping and 0.3 to 0.45 the
picture. A swap walks the whole heap, hence the short view distance; a constant that many files use takes about 2 s. The run stops at the first
compiler tier (`TieredStopAtLevel=1`), as a swap throws compiled code away: do not measure frame rates in it.

## Once per machine

The JetBrains Runtime, unpacked into `toolchain\` of the main checkout (gitignored). A normal JDK only swaps method bodies. Take the newest *JBRSDK* 21
for Windows x64 from the [releases](https://github.com/JetBrains/JetBrainsRuntime/releases), compare the checksum. Tried with
`jbrsdk-21.0.13.1-windows-x64-b1163.136`. Only this run uses it.
