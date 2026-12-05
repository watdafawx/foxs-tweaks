package dev.watdafawx.foxstweaks.client.compat;

import java.util.List;

import dev.watdafawx.foxstweaks.client.tagbus.TagBusEditorScreen;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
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
 * JEI on the tag bus editor: shows JEI's item list beside it (the editor is a plain screen, which JEI otherwise skips)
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
        registration.addGuiScreenHandler(TagBusEditorScreen.class, TagBusJeiPlugin::properties);
        registration.addGhostIngredientHandler(TagBusEditorScreen.class, new Ghost());
    }

    private static IGuiProperties properties(TagBusEditorScreen screen) {
        int[] b = screen.panelBounds();
        return new IGuiProperties() {
            @Override
            public Class<? extends Screen> screenClass() {
                return TagBusEditorScreen.class;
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
