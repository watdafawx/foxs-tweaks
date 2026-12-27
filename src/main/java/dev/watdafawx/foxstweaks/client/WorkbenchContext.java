package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

/** The right column: what the picked item is used in, made by and tagged with. Lines with a link open it. */
final class WorkbenchContext extends AbstractWidget {
    private static final int ROW = 11;
    private static int scroll;

    /** Where a line can take the player. */
    interface Links {
        void recipe(String id);

        void tag(String tag);

        void loot();

        void trades();
    }

    private record Line(String text, boolean heading, Runnable open, String tip) {
    }

    private final java.util.function.Supplier<JsonObject> data;
    private final java.util.function.Supplier<String> item;
    private final Links links;
    private Line hovered;

    WorkbenchContext(int x, int y, int w, int h, java.util.function.Supplier<JsonObject> data,
            java.util.function.Supplier<String> item, Links links) {
        super(x, y, w, h, Component.literal("About this item"));
        this.data = data;
        this.item = item;
        this.links = links;
    }

    private List<Line> lines() {
        List<Line> out = new ArrayList<>();
        JsonObject d = data.get();
        String id = item.get();

        if (id.isEmpty()) {
            out.add(new Line("Pick an item", false, null, null));
            return out;
        }

        if (d == null || !d.has("item") || !d.get("item").getAsString().equals(id)) {
            out.add(new Line("Loading...", false, null, null));
            return out;
        }

        recipes(out, d, "Used in", "recipesUsing");
        recipes(out, d, "Made by", "recipesMaking");
        out.add(new Line("Tags", true, null, null));
        JsonArray tags = d.has("tags") ? d.getAsJsonArray("tags") : new JsonArray();

        for (JsonElement e : tags) {
            String tag = e.getAsString();
            out.add(new Line(tag, false, () -> links.tag(tag), "Open this tag"));
        }

        if (tags.isEmpty())
            out.add(new Line("none", false, null, null));

        out.add(new Line("Elsewhere", true, null, null));
        out.add(new Line("Loot tables", false, links::loot, "Loot tables that drop it"));
        out.add(new Line("Villager trades", false, links::trades, "Edit villager and wandering trader offers"));

        if (d.has("market") && d.getAsJsonObject("market").get("sold").getAsBoolean())
            out.add(new Line("In the market", false, null, null));

        return out;
    }

    private void recipes(List<Line> out, JsonObject d, String title, String key) {
        int count = d.has(key + "Count") ? d.get(key + "Count").getAsInt() : 0;
        out.add(new Line(title + (count > 0 ? " (" + count + ")" : ""), true, null, null));

        if (count == 0) {
            out.add(new Line("nothing", false, null, null));
            return;
        }

        for (JsonElement e : d.getAsJsonArray(key)) {
            String recipe = e.getAsJsonObject().get("id").getAsString();
            String type = e.getAsJsonObject().get("type").getAsString();
            out.add(new Line(DataWorkbenchNames.words(recipe.substring(recipe.lastIndexOf('/') + 1).replaceFirst("^[^:]*:", "")),
                    false, () -> links.recipe(recipe), DataWorkbenchNames.recipeType(type) + "\n" + recipe));
        }
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        var font = Minecraft.getInstance().font;
        WorkbenchLook.inset(g, getX(), getY(), getX() + width, getY() + height);
        List<Line> lines = lines();
        int visible = (height - 4) / ROW;
        scroll = Math.max(0, Math.min(scroll, lines.size() - visible));
        hovered = null;

        for (int i = 0; i < visible && i + scroll < lines.size(); i++) {
            Line l = lines.get(i + scroll);
            int y = getY() + 3 + i * ROW;
            boolean over = mouseX >= getX() && mouseX < getX() + width && mouseY >= y - 1 && mouseY < y + ROW - 1;

            if (over && l.open != null) {
                WorkbenchUi.fill(g, getX() + 1, y - 1, getX() + width - 1, y + ROW - 1, 0x30FFFFFF);
                hovered = l;
            }

            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, l.text, width - 8), getX() + (l.heading ? 4 : 8), y,
                    l.heading ? 0xFFFFD060 : l.open != null ? 0xFFEAEFF7 : 0xFF9EA6BC, false);
        }
    }

    void renderHover(GuiGraphics g, int mouseX, int mouseY) {
        if (!visible || !isMouseOver(mouseX, mouseY) || hovered == null || hovered.tip == null)
            return;

        g.renderComponentTooltip(Minecraft.getInstance().font,
                java.util.Arrays.stream(hovered.tip.split("\n")).<Component>map(Component::literal).toList(), mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!visible || !isMouseOver(mouseX, mouseY))
            return false;

        if (button == 0 && hovered != null)
            hovered.open.run();

        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll = Math.max(0, scroll - (int) Math.signum(scrollY) * 3);
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        defaultButtonNarrationText(out);
    }
}
