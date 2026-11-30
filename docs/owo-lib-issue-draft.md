**Title:** Widgets added to a `BaseOwoHandledScreen` by other mods never receive mouse release (adapter claims the whole screen in `getChildAt`)

**Repo:** wisp-forest/owo-lib

**Versions:** owo-lib 0.12.15.6-beta.1+1.21, NeoForge 21.1.x, Minecraft 1.21.1. Seen with Accessories 1.1.0-beta.54 (its default screen is a `BaseOwoHandledScreen`) and FTB Library 2101.1.39.

## What happens

Other mods add their own widgets to screens through the screen-init event (`addRenderableWidget`). On an owo handled screen, those widgets receive mouse *press* but never mouse *release*. Anything that acts on release does nothing. FTB Library's sidebar is one: it fires its button clicks in `onRelease`, so every sidebar button is dead on the Accessories screen.

## Cause

Vanilla routes a release with `ContainerEventHandler#mouseReleased`, which uses `getChildAt(x, y)`: the first child whose `isMouseOver` is true gets the event, and no other child is tried. (Press tries every child in turn until one returns true, which is why presses still work.)

`OwoUIAdapter#isMouseOver` returns `rootComponent.isInBoundingBox(x, y)`, which is the whole screen. The adapter is also earlier in `children()` than widgets other mods add afterwards. So the adapter always wins the release lookup, `rootComponent.onMouseUp` finds nothing under the mouse and returns false, and no other child is ever asked.

## Reproduce

1. NeoForge 1.21.1 with owo-lib and FTB Library (any mod whose widget acts on release also works).
2. Open any `BaseOwoHandledScreen` (Accessories' screen, with its default "experimental" variant).
3. Click an FTB sidebar icon (top-left). Nothing happens. The same icon works on the vanilla inventory.

## Suggested fix

Either of:
- `OwoUIAdapter#isMouseOver` returns true only when a component is actually under the mouse, or
- keep `isMouseOver` as is but have the screen forward `mouseReleased` to the other children when `onMouseUp` returns false.

## Workaround (for reference)

A `ScreenEvent.MouseButtonReleased.Pre` handler that, when `screen.getChildAt(x, y)` is not the target widget but the widget is under the mouse, calls the widget's `mouseReleased` and cancels the event.

## Possibly related (not confirmed as owo's fault)

On the same screen, tooltips drawn by another mod's widget with `GuiGraphics#renderTooltip` showed their box but no text. The text is only queued in the buffer source and drawn by the next `flush()`, which on an owo screen seems to fall under an owo scissor and gets clipped. Flushing right after the widget draws fixed it. Mentioning it in case the scissor handling is worth a look; it is a separate problem from the one above.
