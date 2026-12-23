package dev.watdafawx.foxstweaks.client.datawb;

import dev.watdafawx.foxstweaks.client.HologramEditorScale;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonObject;

import dev.watdafawx.foxstweaks.client.DataWorkbenchScreen;
import dev.watdafawx.foxstweaks.client.WorkbenchLook;
import dev.watdafawx.foxstweaks.client.WorkbenchUi;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Shared base of the recipe studio's screens: the way back, requests to the server feature, the status line. */
public abstract class StudioScreen extends Screen implements KitScaled, WorkbenchSubScreen {
    @Override
    public KitScaleBinding scaleBinding() {
        return HologramEditorScale.workbenchBinding();
    }

    public static final String FEATURE = "recipestudio";
    protected final DataWorkbenchScreen wb;
    protected final Screen back;
    protected final PanelHost host;
    protected String status = "";
    protected boolean statusOk = true;

    protected StudioScreen(String title, DataWorkbenchScreen wb, Screen back) {
        super(Component.literal(title));
        this.wb = wb;
        this.back = back;
        this.host = wb.studioHost();
    }

    private io.github.watdafawx.foxui.KitDisplayMenu display;

    /** The display cog (theme and the workbench's GUI scale) in the top-right corner; each screen calls this first in {@code init()}. */
    protected void addDisplay() {
        display = new io.github.watdafawx.foxui.KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, WorkbenchLook::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            WorkbenchLook.refreshTheme();
        }, dev.watdafawx.foxstweaks.client.HologramEditorScale.workbenchBinding());
        addRenderableWidget(display.trigger(width - 8 - 16, 1, 16));
    }

    protected void send(String op, JsonObject body) {
        body.addProperty("op", op);
        host.send(FEATURE, body);
    }

    protected void setStatus(String text, boolean ok) {
        status = text;
        statusOk = ok;
    }

    @Override
    public void receive(JsonObject json) {
    }

    /** Same frame and buttons as the workbench, in the picked look. Subclasses draw after {@code super.render}. */
    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        WorkbenchLook.skinning(true);

        try {
            super.render(g, mouseX, mouseY, partialTick);
        }
        finally {
            WorkbenchLook.skinning(false);
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        WorkbenchLook.frame(g, width, height);
    }

    protected void drawStatus(GuiGraphics g, int x, int y, int w) {
        if (!status.isEmpty())
            g.drawString(font, WorkbenchUi.fit(font, status, w), x, y, statusOk ? WorkbenchUi.panelGood() : WorkbenchUi.panelError(), false);
    }

    protected Button button(String label, int x, int y, int w, int h, String tip, Button.OnPress press) {
        Button b = Button.builder(Component.literal(WorkbenchUi.fit(font, label, w - 6)), press).bounds(x, y, w, h).build();

        if (tip != null)
            b.setTooltip(Tooltip.create(Component.literal(tip)));

        return addRenderableWidget(b);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(back);
    }

    @Override
    public DataWorkbenchScreen workbench() {
        return wb;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    static ItemStack stackOf(String id) {
        ResourceLocation rl = id == null ? null : ResourceLocation.tryParse(id);
        return rl == null || !BuiltInRegistries.ITEM.containsKey(rl) ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(rl));
    }

    /** Widgets off screen, overlapping each other, or with a label wider than the button, plus the screen's own checks. */
    public List<String> devLayoutProblems() {
        List<String> out = new ArrayList<>();
        var widgets = children().stream().filter(c -> c instanceof AbstractWidget).map(c -> (AbstractWidget) c).toList();

        for (int i = 0; i < widgets.size(); i++) {
            var a = widgets.get(i);

            if (a.getX() < 0 || a.getY() < 0 || a.getX() + a.getWidth() > width || a.getY() + a.getHeight() > height)
                out.add("off screen: " + a.getMessage().getString() + " " + a.getRectangle());

            if (a instanceof Button && !(a instanceof io.github.watdafawx.foxui.KitIconButton) && font.width(a.getMessage()) > a.getWidth() - 4)
                out.add("label cut: " + a.getMessage().getString());

            for (int j = i + 1; j < widgets.size(); j++)
                if (a.getRectangle().overlaps(widgets.get(j).getRectangle()))
                    out.add("overlap: " + a.getMessage().getString() + " / " + widgets.get(j).getMessage().getString());
        }

        extraLayoutProblems(out);
        return out;
    }

    protected void extraLayoutProblems(List<String> out) {
    }

    public String devStatus() {
        return status;
    }
}
