package dev.watdafawx.foxstweaks.client.compat;

import java.util.List;

import dev.watdafawx.foxstweaks.client.MagnetarScreen;
import dev.watdafawx.foxstweaks.client.MagnetScreen;
import dev.watdafawx.foxstweaks.client.MagnetWindow;
import dev.watdafawx.foxstweaks.client.tagbus.TagBusEditorScreen;
import dev.watdafawx.foxstweaks.client.tagbus.TagBusSimple;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.neoforged.fml.ModList;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.gui.handlers.IGuiContainerHandler;
import mezz.jei.api.gui.handlers.IGuiProperties;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * JEI on the tag bus editor, a plain screen, and the windows of the magnet and the Magnetar, which are containers with panels beside them. On the editor it shows JEI's item list beside it (the editor is a plain screen, which JEI otherwise skips)
 * and lets an item or fluid be dragged from the list onto the editor, which opens the editor's tag picker. JEI finds
 * this class by its annotation, so it never loads without JEI. Touches no ExtendedAE type.
 */
@JeiPlugin
public final class TagBusJeiPlugin implements IModPlugin {
    private static IJeiRuntime runtime;

    /** JEI's runtime once it is up (the dev check drives a real drag from JEI's list with it). */
    public static IJeiRuntime runtime() {
        return runtime;
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        runtime = jeiRuntime;
    }

    @Override
    public void onRuntimeUnavailable() {
        runtime = null;
    }

    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath("foxstweaks", "tag_bus_editor");
    }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addGuiScreenHandler(TagBusEditorScreen.class,
                screen -> properties(screen, TagBusEditorScreen.class, screen.panelBounds()));
        registration.addGhostIngredientHandler(TagBusEditorScreen.class, new Ghost());
        registerFilters(registration, MagnetScreen.class);
        registerFilters(registration, MagnetarScreen.class);

        // The tag bus screens themselves, by name: their simple slots take drops too.
        if (ModList.get().isLoaded("extendedae"))
            for (var name : List.of("GuiTagStorageBus", "GuiTagExportBus"))
                registerSimple(registration, "com.glodblock.github.extendedae.client.gui." + name);
    }

    /** The magnet's and the Magnetar's windows: JEI's list beside their panels, items dropped on the entry slots. */
    private static <S extends MagnetWindow> void registerFilters(IGuiHandlerRegistration registration, Class<S> type) {
        registration.addGuiContainerHandler(type, new IGuiContainerHandler<S>() {
            @Override
            public List<Rect2i> getGuiExtraAreas(S screen) {
                return screen.panels().stream().skip(1).map(p -> new Rect2i(p[0], p[1], p[2], p[3])).toList();
            }
        });
        registration.addGhostIngredientHandler(type, new IGhostIngredientHandler<S>() {
            @Override
            public <I> List<Target<I>> getTargetsTyped(S screen, ITypedIngredient<I> ingredient, boolean doStart) {
                var panel = screen.ghostPanel();

                if (!(ingredient.getIngredient() instanceof ItemStack))
                    return List.of();

                return panel.dropAreas().stream().<Target<I>>map(a -> new Target<I>() {
                    @Override
                    public Rect2i getArea() {
                        return new Rect2i(a[0], a[1], a[2], a[3]);
                    }

                    @Override
                    public void accept(I dropped) {
                        if (dropped instanceof ItemStack s)
                            panel.drop(s);
                    }
                }).toList();
            }

            @Override
            public void onComplete() {
            }
        });
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void registerSimple(IGuiHandlerRegistration registration, String screen) {
        try {
            registration.addGhostIngredientHandler((Class) Class.forName(screen), new SimpleGhost());
        } catch (ClassNotFoundException e) {
            // Another ExtendedAE version: no drops from JEI, the slots still take items from the cursor.
        }
    }

    private static final class SimpleGhost implements IGhostIngredientHandler<AbstractContainerScreen<?>> {
        @Override
        public <I> List<Target<I>> getTargetsTyped(AbstractContainerScreen<?> screen, ITypedIngredient<I> ingredient,
                boolean doStart) {
            Object o = ingredient.getIngredient();

            if (!(o instanceof ItemStack) && !(o instanceof FluidStack))
                return List.of();

            return TagBusSimple.targets(screen).stream().<Target<I>>map(target -> new Target<I>() {
                @Override
                public Rect2i getArea() {
                    return target.area();
                }

                @Override
                public void accept(I dropped) {
                    if (dropped instanceof ItemStack s)
                        TagBusSimple.drop(screen, target.exclude(), s);
                    else if (dropped instanceof FluidStack f)
                        TagBusSimple.drop(screen, target.exclude(), f.getFluid());
                }
            }).toList();
        }

        @Override
        public void onComplete() {
        }
    }

    private static IGuiProperties properties(Screen screen, Class<? extends Screen> type, int[] b) {
        return new IGuiProperties() {
            @Override
            public Class<? extends Screen> screenClass() {
                return type;
            }

            @Override
            public int guiLeft() {
                return b[0];
            }

            @Override
            public int guiTop() {
                return b[1];
            }

            @Override
            public int guiXSize() {
                return b[2];
            }

            @Override
            public int guiYSize() {
                return b[3];
            }

            @Override
            public int screenWidth() {
                return screen.width;
            }

            @Override
            public int screenHeight() {
                return screen.height;
            }
        };
    }

    private static final class Ghost implements IGhostIngredientHandler<TagBusEditorScreen> {
        @Override
        public <I> List<Target<I>> getTargetsTyped(TagBusEditorScreen screen, ITypedIngredient<I> ingredient, boolean doStart) {
            Object o = ingredient.getIngredient();

            if (!(o instanceof ItemStack) && !(o instanceof FluidStack))
                return List.of();

            int[] a = screen.dropArea();
            Rect2i area = new Rect2i(a[0], a[1], a[2], a[3]);
            return List.of(new Target<I>() {
                @Override
                public Rect2i getArea() {
                    return area;
                }

                @Override
                public void accept(I dropped) {
                    if (dropped instanceof ItemStack s)
                        screen.acceptDrop(s.copyWithCount(1), null);
                    else if (dropped instanceof FluidStack f)
                        screen.acceptDrop(ItemStack.EMPTY, f.copyWithAmount(1000));
                }
            });
        }

        @Override
        public void onComplete() {
        }
    }
}
