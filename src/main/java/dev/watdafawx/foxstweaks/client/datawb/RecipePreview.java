package dev.watdafawx.foxstweaks.client.datawb;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;

import dev.watdafawx.foxstweaks.client.WorkbenchLook;
import dev.watdafawx.foxstweaks.client.WorkbenchUi;
import dev.watdafawx.foxstweaks.datawb.RecipeSlots;
import dev.watdafawx.foxstweaks.datawb.RecipeSlots.Role;
import dev.watdafawx.foxstweaks.datawb.RecipeSlots.Slot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

/**
 * A recipe's inputs in a 3x3 grid, an arrow and its first output: the small look-only picture on the Recipes page.
 * Shaped recipes keep their pattern; anything else fills the grid in the order the JSON names its inputs (the first
 * nine), so a machine recipe shows what goes in, not where.
 */
public final class RecipePreview {
    /** One grid cell; the picture is {@code 3 * CELL} high. */
    public static final int CELL = 18;
    public static final int WIDTH = 3 * CELL + 30 + CELL + 26;

    private RecipePreview() {
    }

    public static void draw(GuiGraphics g, Font font, JsonObject json, int x, int y) {
        ItemStack[] grid = new ItemStack[9];
        ItemStack out = ItemStack.EMPTY;
        int count = 1;

        try {
            List<Slot> slots = RecipeSlots.find(json);
            String type = json.has("type") && json.get("type").isJsonPrimitive() ? json.get("type").getAsString() : "";
            JsonElement[] shaped = type.equals(RecipeLayout.SHAPED) ? RecipeLayout.ShapedGrid.read(json) : null;

            if (shaped != null) {
                for (int i = 0; i < 9; i++)
                    if (shaped[i] != null)
                        grid[i] = shown(shaped[i]);
            }
            else {
                List<ItemStack> in = new ArrayList<>();

                for (Slot s : slots) {
                    if (s.role() != Role.INPUT)
                        continue;

                    JsonElement el = RecipeSlots.get(json, s.path());
                    ItemStack st = el == null ? ItemStack.EMPTY : shown(el);

                    if (st.isEmpty())
                        st = stack(RecipeSlots.item(json, s));

                    if (!st.isEmpty())
                        in.add(st);
                }

                // One input sits in the middle, like a crafting table shows it.
                for (int i = 0; i < Math.min(9, in.size()); i++)
                    grid[in.size() == 1 ? 4 : i] = in.get(i);
            }

            for (Slot s : slots)
                if (s.role() == Role.OUTPUT) {
                    out = stack(RecipeSlots.item(json, s));
                    count = RecipeSlots.count(json, s);
                    break;
                }
        } catch (RuntimeException ignored) {
            // Half-typed JSON: an empty grid says enough.
        }

        for (int i = 0; i < 9; i++) {
            int cx = x + i % 3 * CELL, cy = y + i / 3 * CELL;
            WorkbenchLook.inset(g, cx + 1, cy + 1, cx + CELL - 1, cy + CELL - 1);

            if (grid[i] != null && !grid[i].isEmpty())
                g.renderItem(grid[i], cx + 1, cy + 1);
        }

        int ax = x + 3 * CELL + 8;
        WorkbenchUi.text(g, font, "-->", ax, y + CELL + 5, WorkbenchUi.panelMuted(), false);
        int ox = x + 3 * CELL + 30;
        WorkbenchLook.inset(g, ox + 1, y + CELL + 1, ox + CELL - 1, y + 2 * CELL - 1);

        if (!out.isEmpty()) {
            g.renderItem(out, ox + 1, y + CELL + 1);

            if (count > 1)
                WorkbenchUi.text(g, font, "x " + count, ox + CELL + 3, y + CELL + 5, WorkbenchUi.panelText(), false);
        }
    }

    /** The ingredient's matching items, one a second. */
    private static ItemStack shown(JsonElement el) {
        var conn = Minecraft.getInstance().getConnection();

        if (conn == null)
            return ItemStack.EMPTY;

        try {
            ItemStack[] all = Ingredient.CODEC.parse(conn.registryAccess().createSerializationContext(JsonOps.INSTANCE), el)
                    .result().map(Ingredient::getItems).orElse(new ItemStack[0]);
            return all.length == 0 ? ItemStack.EMPTY : all[(int) (System.currentTimeMillis() / 1000 % all.length)];
        } catch (RuntimeException e) {
            return ItemStack.EMPTY;
        }
    }

    private static ItemStack stack(String id) {
        ResourceLocation rl = id == null ? null : ResourceLocation.tryParse(id);
        return rl == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(rl));
    }
}
