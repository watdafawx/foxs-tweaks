package dev.watdafawx.foxstweaks.client.compat;

import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.widget.Bounds;
import dev.watdafawx.foxstweaks.client.tagbus.TagBusEditorScreen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * EMI on the tag bus editor: its sidebars beside the editor (a plain screen needs a bounds provider for EMI to draw at
 * all) and drag-and-drop of an item or fluid onto the editor, which opens the editor's tag picker. EMI finds this class
 * by its annotation, so it never loads without EMI. Touches no ExtendedAE type.
 */
@EmiEntrypoint
public final class TagBusEmiPlugin implements EmiPlugin {
    @Override
    public void register(EmiRegistry registry) {
        registry.addScreenBoundsProvider(TagBusEditorScreen.class, screen -> {
            int[] b = screen.panelBounds();
            return new Bounds(b[0], b[1], b[2], b[3]);
        });
        registry.addDragDropHandler(TagBusEditorScreen.class, new Drop());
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
