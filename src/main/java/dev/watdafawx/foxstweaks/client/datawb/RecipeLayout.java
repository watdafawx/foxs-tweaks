package dev.watdafawx.foxstweaks.client.datawb;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import dev.watdafawx.foxstweaks.datawb.RecipeSlots;
import dev.watdafawx.foxstweaks.datawb.RecipeSlots.Role;
import dev.watdafawx.foxstweaks.datawb.RecipeSlots.Slot;
import net.minecraft.client.gui.Font;

/**
 * Where each slot of a recipe goes on the studio canvas, in unzoomed pixels. Crafting recipes get the 3x3 grid (shaped
 * cells map to {@code pattern} + {@code key}, shapeless cells to the {@code ingredients} list); every other recipe gets
 * a row: single named inputs in a labelled column, list inputs in a grid, an arrow, then the outputs. A list gets a
 * "+" cell that appends a copy of its last element.
 */
final class RecipeLayout {
    static final int S = 18;
    static final String SHAPED = "minecraft:crafting_shaped";
    static final String SHAPELESS = "minecraft:crafting_shapeless";

    enum Kind { SHAPED, SHAPELESS, ROW }

    /**
     * @param grid  crafting grid index 0..8, or -1
     * @param slot  the JSON slot shown here (null for an empty grid cell or a "+" cell)
     * @param grow  for a "+" cell: the list's last slot, whose copy the cell appends
     * @param label text drawn left of the slot (single named inputs), or null
     */
    record Cell(int x, int y, int grid, Slot slot, Slot grow, String label) {
    }

    final Kind kind;
    final List<Cell> cells = new ArrayList<>();
    final List<Slot> slots;
    int w, h, arrowX, arrowY;
    /** Shaped only: the 3x3 cells' ingredient JSON (null = empty). */
    JsonElement[] grid;

    private RecipeLayout(Kind kind, List<Slot> slots) {
        this.kind = kind;
        this.slots = slots;
    }

    static RecipeLayout of(JsonObject r, Font font) {
        String type = r.has("type") && r.get("type").isJsonPrimitive() ? r.get("type").getAsString() : "";
        List<Slot> slots = RecipeSlots.find(r);
        List<Slot> outs = slots.stream().filter(s -> s.role() == Role.OUTPUT).toList();

        if (type.equals(SHAPED)) {
            JsonElement[] g = ShapedGrid.read(r);

            if (g != null) {
                RecipeLayout l = new RecipeLayout(Kind.SHAPED, slots);
                l.grid = g;

                for (int i = 0; i < 9; i++)
                    l.cells.add(new Cell(i % 3 * S, i / 3 * S, i, null, null, null));

                l.outputs(outs, 3 * S, 3 * S);
                return l;
            }
        }

        if (type.equals(SHAPELESS) && r.has("ingredients") && r.get("ingredients").isJsonArray() && r.getAsJsonArray("ingredients").size() <= 9) {
            RecipeLayout l = new RecipeLayout(Kind.SHAPELESS, slots);
            List<Slot> ings = slots.stream().filter(s -> s.role() == Role.INPUT && s.inList() && "ingredients".equals(s.path().get(0))).toList();

            for (int i = 0; i < 9; i++)
                l.cells.add(new Cell(i % 3 * S, i / 3 * S, i, i < ings.size() ? ings.get(i) : null, null, null));

            l.outputs(outs, 3 * S, 3 * S);
            return l;
        }

        RecipeLayout l = new RecipeLayout(Kind.ROW, slots);
        int[] in = l.block(slots.stream().filter(s -> s.role() == Role.INPUT).toList(), 0, true, font);
        l.arrowX = in[0] + 6;
        l.outputs(outs, in[0], in[1]);
        return l;
    }

    /** Lays out the outputs right of an input block of {@code inW} x {@code inH} and sets the size and the arrow. */
    private void outputs(List<Slot> outs, int inW, int inH) {
        int start = cells.size();
        int ox = inW + 30;
        int[] out = block(outs, ox, false, null);
        h = Math.max(Math.max(inH, out[1]), S);
        w = Math.max(inW + 30 + S, out[0]);
        arrowX = inW + 6;
        arrowY = h / 2 - 8;

        // Centre each block vertically.
        shift(0, start, (h - inH) / 2);
        shift(start, cells.size(), (h - out[1]) / 2);
    }

    private void shift(int from, int to, int dy) {
        if (dy == 0)
            return;

        for (int i = from; i < to; i++) {
            Cell c = cells.get(i);
            cells.set(i, new Cell(c.x, c.y + dy, c.grid, c.slot, c.grow, c.label));
        }
    }

    /**
     * Places slots from {@code x0}: single (not in a list) slots in a column (labelled for inputs), then list slots in a
     * grid with a "+" after each list. Returns {right edge, height}.
     */
    private int[] block(List<Slot> list, int x0, boolean labels, Font font) {
        List<Slot> singles = new ArrayList<>();
        Map<List<Object>, List<Slot>> lists = new LinkedHashMap<>();

        for (Slot s : list) {
            if (s.inList())
                lists.computeIfAbsent(s.listPath(), k -> new ArrayList<>()).add(s);
            else
                singles.add(s);
        }

        int x = x0;
        int colH = 0;

        if (!singles.isEmpty()) {
            int labelW = 0;

            if (labels && font != null)
                for (Slot s : singles)
                    labelW = Math.max(labelW, font.width(nice(s.label())) + 4);

            for (int i = 0; i < singles.size(); i++)
                cells.add(new Cell(x + labelW, i * (S + 2), -1, singles.get(i), null, labels ? nice(singles.get(i).label()) : null));

            x += labelW + S + 6;
            colH = singles.size() * (S + 2) - 2;
        }

        List<Cell> grid = new ArrayList<>();

        for (List<Slot> group : lists.values()) {
            for (Slot s : group)
                grid.add(new Cell(0, 0, -1, s, null, null));

            grid.add(new Cell(0, 0, -1, null, group.get(group.size() - 1), null));
        }

        int n = grid.size();
        int cols = n <= 3 ? Math.max(1, n) : n <= 9 ? 3 : n <= 24 ? 4 : 6;
        int gridH = 0;

        for (int i = 0; i < n; i++) {
            Cell c = grid.get(i);
            cells.add(new Cell(x + i % cols * S, i / cols * S, -1, c.slot, c.grow, null));
            gridH = (i / cols + 1) * S;
        }

        if (n > 0)
            x += Math.min(n, cols) * S;
        else if (!singles.isEmpty())
            x -= 6;

        return new int[]{Math.max(x, x0), Math.max(colH, gridH)};
    }

    static String nice(String key) {
        String s = key.replace('_', ' ');
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ---- shaped grid ----

    /** Shaped recipes as a 3x3 grid of ingredient JSON, and back. */
    static final class ShapedGrid {
        private static final String CHARS = "#XABCDEFGHIJKLMNOPQRSTUVWYZ0123456789";

        private ShapedGrid() {
        }

        /** The 9 cells, or null when the pattern is not a plain grid of at most 3x3 with every key defined. */
        static JsonElement[] read(JsonObject r) {
            if (!r.has("pattern") || !r.get("pattern").isJsonArray() || !r.has("key") || !r.get("key").isJsonObject())
                return null;

            JsonArray pattern = r.getAsJsonArray("pattern");
            JsonObject key = r.getAsJsonObject("key");

            if (pattern.isEmpty() || pattern.size() > 3)
                return null;

            JsonElement[] cells = new JsonElement[9];

            for (int row = 0; row < pattern.size(); row++) {
                String line = pattern.get(row).getAsString();

                if (line.length() > 3)
                    return null;

                for (int col = 0; col < line.length(); col++) {
                    char c = line.charAt(col);

                    if (c == ' ')
                        continue;

                    JsonElement ing = key.get(String.valueOf(c));

                    if (ing == null)
                        return null;

                    cells[row * 3 + col] = ing.deepCopy();
                }
            }

            return cells;
        }

        /** Rewrites {@code pattern} and {@code key} from the cells; equal ingredients share a key, old letters are kept. */
        static void write(JsonObject r, JsonElement[] cells) {
            JsonObject old = r.has("key") && r.get("key").isJsonObject() ? r.getAsJsonObject("key") : new JsonObject();
            int minR = 3, maxR = -1, minC = 3, maxC = -1;

            for (int i = 0; i < 9; i++) {
                if (cells[i] == null)
                    continue;

                minR = Math.min(minR, i / 3);
                maxR = Math.max(maxR, i / 3);
                minC = Math.min(minC, i % 3);
                maxC = Math.max(maxC, i % 3);
            }

            JsonObject key = new JsonObject();
            JsonArray pattern = new JsonArray();

            if (maxR < 0) {
                pattern.add(" ");
                r.add("pattern", pattern);
                r.add("key", key);
                return;
            }

            Map<JsonElement, Character> chosen = new LinkedHashMap<>();

            for (int row = minR; row <= maxR; row++) {
                StringBuilder line = new StringBuilder();

                for (int col = minC; col <= maxC; col++) {
                    JsonElement cell = cells[row * 3 + col];

                    if (cell == null) {
                        line.append(' ');
                        continue;
                    }

                    Character c = chosen.get(cell);

                    if (c == null) {
                        c = letterFor(cell, old, chosen);
                        chosen.put(cell, c);
                        key.add(String.valueOf(c), cell);
                    }

                    line.append(c);
                }

                pattern.add(line.toString());
            }

            r.add("pattern", pattern);
            r.add("key", key);
        }

        private static char letterFor(JsonElement cell, JsonObject old, Map<JsonElement, Character> chosen) {
            for (var e : old.entrySet())
                if (e.getKey().length() == 1 && e.getValue().equals(cell) && !chosen.containsValue(e.getKey().charAt(0)))
                    return e.getKey().charAt(0);

            // A fresh letter, keeping the old ones free for the ingredients that still use them.
            for (char c : CHARS.toCharArray())
                if (!chosen.containsValue(c) && !old.has(String.valueOf(c)))
                    return c;

            for (char c : CHARS.toCharArray())
                if (!chosen.containsValue(c))
                    return c;

            return '?';
        }
    }
}
