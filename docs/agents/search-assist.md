# Search box assist

Scope: client/search/*. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows (optional dependencies, builds, rig). Read that first.

### Search box assist (`client/search/*`, `mixin/EditBoxSearchAssistMixin`)

One mixin on vanilla `EditBox` (every mod's search field is one, or a subclass) instead of a patch per mod.
`SearchAssist.isSearchBox` decides: the box's message, hint or their translation keys, or its class name,
contain "search"/"filter"/"find" (`searchAssistExtraBoxes` adds names, `searchAssistSkipBoxes` removes them;
default skip: `ShaderPackScreen`, which has its own). Found by scanning ATM10 and TNP Limitless 8 jars: ~150
mods use `EditBox` near a "search" string (EMI, JEI, AE2/RS terminals, Create, Patchouli, Modonomicon, creative...).

- **Autocomplete**: after each change `SearchVocab.complete` sets `EditBox#setSuggestion` (grey text; vanilla
  only draws it with the cursor at the end). Tab takes it. A suggestion another mod set is never replaced
  (`foxstweaks$ours` remembers ours).
- **Did you mean**: `SearchVocab.correct` fixes each plain word of 4+ letters that is not a known word (and
  is not a still-growing prefix on the last word): same first letter, optimal-string-alignment distance 1
  (2 from 8 letters), most common candidate wins. Any search syntax (`@ # $ / " - |` ...) skips the whole
  query. Shown in the free right end of the focused box (short text), or under it when it does not fit; Tab takes it. The line is drawn by `WidgetDidYouMeanMixin`, right after
  `AbstractWidget.render` calls `renderWidget`, so boxes that draw themselves (shadowless `PlainEditBox`, `KitEditBox`)
  get it too and none gets it twice. `EditBoxSearchAssistMixin` hands it the text through `DidYouMeanBox`.
- **Autocorrect** (`searchAssistAutocorrect`): `@ModifyArg` on the `responder.accept` call inside
  `onValueChange` hands the listener the corrected text; the box keeps what was typed. Boxes that read
  `getValue()` themselves only get the suggestion. `getValue` is deliberately not hooked: mods write it back.
- **Vocabulary** (`SearchVocab`): item, entity, mob effect and mod display names in the current language,
  rebuilt when `Language.getInstance()` changes. It does not know mod-specific words (setting names, quest
  titles), so those boxes get fewer suggestions; a word absent from it is never "corrected" unless a known
  word is within the distance above.
- **Our own search boxes use their own list** (`SearchWords`): `SearchWords.of(box, names)` for a list the client holds
  whole, `SearchWords.paged(box, key, names)` for one the server filters and sends in pages (names of every reply are
  remembered until the connection changes; a correction is only offered there, never sent silently). Such a box is never
  completed or corrected from `SearchVocab`; `@ # $` words still are. **Register every new search box**, before
  its first `setValue`, or it will suggest words its list does not hold.
- Targets the private `EditBox#onValueChange(String)`, `keyPressed` and `AbstractWidget#render` (Mojang names, checked
  with `javap`); `require = 0`, so an upstream rename drops the feature silently. Client section, toggle
  `searchAssist`.
- **Dev check**: `build.bat runSearchAssistCheck` (game dir `run-search/`, no extra mods, run it on rig). Needs no
  world: `client/dev/SearchAssistCheck` types into real `EditBox`es on the title screen and checks the listener text,
  suggestion, did-you-mean, Tab, search syntax, prefix words, a non-search box, and that the line is drawn once on each kind of box. Report
  `run-search/foxstweaks-search-check.txt` (36 checks, all PASS).
- **Real-mod checks**: `runSearchEmiCheck`, `runSearchJeiCheck`, `runSearchAe2Check` (`client/dev/SearchAssistModsCheck`, reflection
  only; game dirs `run-search-emi|jei|ae2`, drop the mod jars in each `mods/` first: EMI; JEI; AE2 + GuideME). They build a
  flat creative world, open the viewer (AE2: place an `ae2:terminal` part, open it), type `diamnod`, then `iron ing`, check
  the corrected text reaches the mod (EMI/JEI results, AE2 repo search string) and that Tab completes, and write
  screenshots + `foxstweaks-search-<mode>.txt`. All PASS (EMI, JEI, AE2). Screenshots in README come from these (`docs/search-assist/`).
- **Prefixes**: EMI, JEI (default prefix mode) and AE2 agree: `@` mod, `#` tag, `$` tooltip (JEI adds `%` tab, `^` colour, `&` id; AE2 `^` id). `SearchVocab.completePrefixed` completes after the prefix with that kind of thing only: `@` mod ids, `#` item tag paths (rebuilt when the tag count changes; empty on the title screen), `$` the most common name word. `correctMods` fixes `@` ids only. The mod checks type `@minec`, `#ingo`, `$diam` in a world (all complete). Other prefixes are left alone.
- **Gotchas**: EMI sets its own suggestion to `""`, so empty counts as unset. AE2's box has no "search" label: the default
  `searchAssistExtraBoxes` is `["MEStorageScreen"]`, matched against the screen's class chain (parents too). JEI's box shows the corrected
  filter text. An AE2 terminal with no network has zero results, so that check uses the repo search string instead.

### Our own matching (`TextMatch`)

Every search box of ours, client or server side, filters with `TextMatch.words` + `matches` and orders with `sort`/`rank`:
every word in any order, `_` the same as a space, closest name first (sort **before** any cap). Use it for a new box
too. Skipped-letter matching is only a fallback when that finds nothing (Attribute Dial, Iris settings).
A box that takes a **value to save** (an id, a name) but whose text key says search/filter/find must be wrapped in
`SearchAssist.entryBox`, or autocorrect rewrites what is saved.

### Right click clears (`EditBoxSearchAssistMixin#foxstweaks$rightClickClear`, `SearchAssist#clearsOnRightClick`)

Right click on a search box empties it and focuses it (JEI/EMI behaviour). Only a plain vanilla `EditBox` qualifies (`getClass() == EditBox.class`): any subclass is another mod's own box and may use right click itself. The label or hint must say search/filter/find (so name new boxes that way), the skip list still applies, and it never throws (a responder failure leaves the click to the normal path). It does not depend on the autocomplete switch.
