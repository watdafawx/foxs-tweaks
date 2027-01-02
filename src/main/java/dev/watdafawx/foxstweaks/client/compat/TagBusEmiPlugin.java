package dev.watdafawx.foxstweaks.client.compat;

import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.EmiPort;
import dev.emi.emi.api.widget.Bounds;
import dev.emi.emi.config.EmiConfig;
import dev.emi.emi.runtime.EmiDrawContext;
import dev.emi.emi.screen.EmiScreenBase;
import dev.emi.emi.screen.EmiScreenManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import dev.watdafawx.foxstweaks.client.MagnetarScreen;
import dev.watdafawx.foxstweaks.client.GhostFilters;
import dev.watdafawx.foxstweaks.client.MagnetScreen;
import dev.watdafawx.foxstweaks.client.tagbus.TagBusEditorScreen;
import dev.watdafawx.foxstweaks.client.tagbus.TagBusSimple;
import net.neoforged.fml.ModList;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * EMI on the tag bus editor, a plain screen, and the windows of the magnet and the Magnetar, which are containers with panels beside them. On the editor: its sidebars beside the editor (a plain screen needs a bounds provider for EMI to draw at
 * all) and drag-and-drop of an item or fluid onto the editor, which opens the editor's tag picker. EMI finds this class
 * by its annotation, so it never loads without EMI. Touches no ExtendedAE type.
 */
@EmiEntrypoint
public final class TagBusEmiPlugin implements EmiPlugin {
    private static boolean hooked;
    private static int laidOutW, laidOutH;
    private static Screen laidOutScreen;

    /**
     * EMI (NeoForge) only draws its sidebars on an AbstractContainerScreen: its ScreenEvent.Render.Post handler returns
     * for any other screen, and the editor is a plain Screen. A bounds provider alone therefore gives the editor a
     * reserved strip with nothing in it. Do what EMI's HandledScreenMixin does for container screens: background,
     * sidebars, foreground (dragged stack, tooltips), after the editor has drawn. Clicks, drags and drops need no help:
     * EMI's MouseMixin reaches every screen.
     */
    private static void onRender(ScreenEvent.Render.Post event) {
        Screen screen = event.getScreen();

        if (!ours(screen))
            return;

        // EMI lays its search box and buttons out from the screen size when its init hook runs, which a plain screen
        // that changes the GUI scale under its own feet can miss (the box stayed where the old size put it).
        if (screen != laidOutScreen || screen.width != laidOutW || screen.height != laidOutH) {
            laidOutScreen = screen;
            laidOutW = screen.width;
            laidOutH = screen.height;
            EmiScreenManager.addWidgets(screen);
        }

        EmiDrawContext ctx = EmiDrawContext.wrap(event.getGuiGraphics());
        float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        ctx.push();
        EmiPort.setPositionTexShader();
        EmiScreenManager.drawBackground(ctx, event.getMouseX(), event.getMouseY(), partial);
        EmiScreenManager.render(ctx, event.getMouseX(), event.getMouseY(), partial);
        EmiScreenManager.drawForeground(ctx, event.getMouseX(), event.getMouseY(), partial);
        ctx.pop();
    }

    private static boolean ours(Screen screen) {
        return screen instanceof TagBusEditorScreen && EmiScreenBase.of(screen) != null;
    }

    private static void onPress(ScreenEvent.MouseButtonPressed.Pre event) {
        if (ours(event.getScreen()) && EmiScreenManager.mouseClicked(event.getMouseX(), event.getMouseY(), event.getButton()))
            event.setCanceled(true);
    }

    private static void onRelease(ScreenEvent.MouseButtonReleased.Pre event) {
        if (ours(event.getScreen()) && EmiScreenManager.mouseReleased(event.getMouseX(), event.getMouseY(), event.getButton()))
            event.setCanceled(true);
    }

    /** Drag events seen on the editor (dev check: proves whether the game dispatched drags at all). */
    public static int devDragEvents;

    private static void onDrag(ScreenEvent.MouseDragged.Pre event) {
        devDragEvents++;

        if (ours(event.getScreen())
                && EmiScreenManager.mouseDragged(event.getMouseX(), event.getMouseY(), event.getMouseButton(), event.getDragX(), event.getDragY()))
            event.setCanceled(true);
    }

    /** Typing into EMI's search box: its keyboard hook is container-screens-only too, and the editor swallows chars. */
    private static void onChar(ScreenEvent.CharacterTyped.Pre event) {
        var search = EmiScreenManager.search;

        if (ours(event.getScreen()) && search != null && search.isFocused() && search.charTyped(event.getCodePoint(), event.getModifiers()))
            event.setCanceled(true);
    }

    private static void onKey(ScreenEvent.KeyPressed.Pre event) {
        var search = EmiScreenManager.search;

        if (!ours(event.getScreen()))
            return;

        if (search == null || !search.isFocused()) {
            // EMI's favourite key: its hook is container-screens-only as well. Not its recipe keys: from a plain screen
            // EMI would leave it for the inventory.
            if (!(event.getScreen().getFocused() instanceof EditBox)
                    && EmiConfig.favorite.matchesKey(event.getKeyCode(), event.getScanCode())
                    && EmiScreenManager.keyPressed(event.getKeyCode(), event.getScanCode(), event.getModifiers()))
                event.setCanceled(true);

            return;
        }

        // Letters are not "used" here (they arrive as characters), but the screen must not see them: E would close it.
        if (search.keyPressed(event.getKeyCode(), event.getScanCode(), event.getModifiers()) || event.getKeyCode() != 256)
            event.setCanceled(true);
    }

    private static void onScroll(ScreenEvent.MouseScrolled.Pre event) {
        if (ours(event.getScreen()) && EmiScreenManager.mouseScrolled(event.getMouseX(), event.getMouseY(), event.getScrollDeltaY()))
            event.setCanceled(true);
    }

    @Override
    public void register(EmiRegistry registry) {
        if (!hooked) {
            hooked = true;
            NeoForge.EVENT_BUS.addListener(TagBusEmiPlugin::onRender);
            // EMI's MouseMixin forwards mouse events to EmiScreenManager only when the open screen is an
            // AbstractContainerScreen, so on the editor its index would draw but never react (no paging, no drag,
            // no drop). Forward them here, before the editor sees them; EMI says whether it used the event.
            NeoForge.EVENT_BUS.addListener(TagBusEmiPlugin::onPress);
            NeoForge.EVENT_BUS.addListener(TagBusEmiPlugin::onRelease);
            NeoForge.EVENT_BUS.addListener(TagBusEmiPlugin::onDrag);
            NeoForge.EVENT_BUS.addListener(TagBusEmiPlugin::onScroll);
            NeoForge.EVENT_BUS.addListener(TagBusEmiPlugin::onChar);
            NeoForge.EVENT_BUS.addListener(TagBusEmiPlugin::onKey);
        }

        registry.addScreenBoundsProvider(TagBusEditorScreen.class, screen -> {
            int[] b = screen.panelBounds();
            return new Bounds(b[0], b[1], b[2], b[3]);
        });
        registry.addDragDropHandler(TagBusEditorScreen.class, new Drop());

        registerFilters(registry, MagnetScreen.class);
        registerFilters(registry, MagnetarScreen.class);

        // The simple slots on the tag bus screens.
        if (ModList.get().isLoaded("extendedae"))
            registry.addGenericDragDropHandler((screen, ingredient, x, y) -> {
                if (!(screen instanceof AbstractContainerScreen<?> bus) || ingredient.getEmiStacks().isEmpty())
                    return false;

                var stack = ingredient.getEmiStacks().get(0);

                for (var target : TagBusSimple.targets(bus))
                    if (target.area().contains(x, y)) {
                        if (stack.getKey() instanceof Fluid fluid)
                            TagBusSimple.drop(bus, target.exclude(), fluid);
                        else if (!stack.getItemStack().isEmpty())
                            TagBusSimple.drop(bus, target.exclude(), stack.getItemStack());

                        return true;
                    }

                return false;
            });
    }

    /** The magnet's and the Magnetar's windows: EMI's sidebars beside their panels, items dropped on the entry slots. */
    private static <S extends Screen & GhostFilters> void registerFilters(EmiRegistry registry, Class<S> type) {
        registry.addExclusionArea(type, (screen, keepClear) -> {
            screen.panels().forEach(p -> keepClear.accept(new Bounds(p[0], p[1], p[2], p[3])));
            int[] trash = ModList.get().isLoaded("trashslot") ? MagnetTrashSlot.spot() : null;

            if (trash != null)
                keepClear.accept(new Bounds(trash[0], trash[1], trash[2], trash[3]));
        });
        registry.addDragDropHandler(type, new dev.emi.emi.api.EmiDragDropHandler<S>() {
            @Override
            public boolean dropStack(S screen, EmiIngredient ingredient, int x, int y) {
                var panel = screen.ghostPanel();

                if (ingredient.getEmiStacks().isEmpty())
                    return false;

                ItemStack stack = ingredient.getEmiStacks().get(0).getItemStack();

                if (stack.isEmpty() || panel.dropAreas().stream().noneMatch(a -> new Bounds(a[0], a[1], a[2], a[3]).contains(x, y)))
                    return false;

                panel.drop(stack);
                return true;
            }

            @Override
            public void render(S screen, EmiIngredient dragged, GuiGraphics g, int mouseX, int mouseY, float delta) {
                var panel = screen.ghostPanel();

                for (int[] a : panel.dropAreas()) {
                    boolean over = new Bounds(a[0], a[1], a[2], a[3]).contains(mouseX, mouseY);
                    g.fill(a[0], a[1], a[0] + a[2], a[1] + a[3], over ? 0x5040A0FF : 0x2840A0FF);
                }
            }
        });
    }

    private static final class Drop implements dev.emi.emi.api.EmiDragDropHandler<TagBusEditorScreen> {
        @Override
        public boolean dropStack(TagBusEditorScreen screen, EmiIngredient ingredient, int x, int y) {
            if (!screen.inDropArea(x, y) || ingredient.getEmiStacks().isEmpty())
                return false;

            EmiStack s = ingredient.getEmiStacks().get(0);

            if (s.getKey() instanceof Item) {
                ItemStack stack = s.getItemStack();

                if (stack.isEmpty())
                    return false;

                screen.acceptDrop(stack.copyWithCount(1), null);
                return true;
            }

            if (s.getKey() instanceof Fluid fluid) {
                screen.acceptDrop(ItemStack.EMPTY, new FluidStack(fluid, 1000));
                return true;
            }

            return false;
        }

        @Override
        public void render(TagBusEditorScreen screen, EmiIngredient dragged, GuiGraphics g, int mouseX, int mouseY, float delta) {
            int[] a = screen.dropArea();
            g.fill(a[0], a[1], a[0] + a[2], a[1] + a[3], screen.inDropArea(mouseX, mouseY) ? 0x5040A0FF : 0x2840A0FF);
        }
    }
}
