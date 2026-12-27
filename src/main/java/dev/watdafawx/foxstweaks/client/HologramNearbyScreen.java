package dev.watdafawx.foxstweaks.client;

import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.client.asset.HologramAssets;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitIconButton;
import dev.watdafawx.foxstweaks.client.search.SearchWords;
import dev.watdafawx.foxstweaks.hologram.HologramAttach;
import dev.watdafawx.foxstweaks.hologram.HologramGroup;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramNetwork;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Quick picker for holograms attached to the player or nearby in the world.
 * Opened by right-clicking the air with the Hologram Wand or pressing the Open Hologram Picker key.
 */
public final class HologramNearbyScreen extends Screen implements KitScaled {
    @Override
    public KitScaleBinding scaleBinding() {
        return HologramEditorScale.editorBinding();
    }

    private static final int DIM = 0x99000000;

    private static final double NEARBY_RANGE = 32.0;
    private static final int ROW_H = 26;
    private static final long DELETE_ARM_MS = 3000L;

    private record Entry(HologramSpec spec, boolean attachedToSelf, double dist) {
    }

    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private KitIconButton themeBtn;
    private KitDisplayMenu display;
    private KitEditBox search;
    private boolean showAll;
    private double scroll;
    private int px0, py0, px1, py1, listTop, listBottom;
    private String armedDeleteId = "";
    private long armedDeleteUntil;

    public HologramNearbyScreen() {
        super(Component.literal("Holograms"));
    }

    @Override
    protected void init() {
        this.font = HologramUiFont.font(this.minecraft.font);
        this.theme = FoxKit.PREFS.loadTheme();
        HologramAssets.learnNames();
        int w = Math.min(this.width - 20, 380);
        int h = Math.min(this.height - 24, 280);
        this.px0 = (this.width - w) / 2;
        this.py0 = (this.height - h) / 2;
        this.px1 = this.px0 + w;
        this.py1 = this.py0 + h;
        this.listTop = this.py0 + 46;
        this.listBottom = this.py1 - 22;

        this.display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, () -> this.theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode); this.theme = FoxKit.PREFS.loadTheme();
        }, HologramEditorScale.editorBinding());
        this.themeBtn = addRenderableWidget(this.display.trigger(this.px1 - 8 - 14, this.py0 + 5, 14));

        String keep = this.search == null ? "" : this.search.getValue();
        this.search = new KitEditBox(() -> this.theme, this.font, this.px0 + 8, this.py0 + 25, w - 16 - 78, 16, Component.literal("Search"));
        this.search.setMaxLength(64);
        this.search.setHint(Component.literal("Search holograms..."));
        SearchWords.of(this.search, () -> HologramClient.specs().stream().map(HologramNearbyScreen::displayTitle).toList());
        this.search.setValue(keep);
        this.search.setResponder(v -> this.scroll = 0);
        this.addRenderableWidget(this.search);
    }

    private List<Entry> entries() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null)
            return List.of();
        UUID self = mc.player.getUUID();
        Vec3 eye = mc.player.getEyePosition();
        String q = this.search == null ? "" : this.search.getValue().trim().toLowerCase(Locale.ROOT);

        List<Entry> out = new ArrayList<>();
        for (HologramSpec spec : HologramClient.specs()) {
            boolean attachedSelf = spec.attach() != null && self.equals(spec.attach().playerUuid());
            AABB box = spec.box(mc.level, 1.0F);
            double dist = box == null ? Double.POSITIVE_INFINITY : Math.sqrt(eye.distanceToSqr(box.getCenter()));
            if (!attachedSelf && !this.showAll && dist > NEARBY_RANGE)
                continue;
            if (!q.isEmpty()) {
                String hay = (displayTitle(spec) + " " + spec.id() + " " + spec.primaryId() + " " + spec.ownerName()
                        + (spec.attach() != null ? " " + spec.attach().playerName() : "")).toLowerCase(Locale.ROOT);
                if (!hay.contains(q))
                    continue;
            }
            out.add(new Entry(spec, attachedSelf, dist));
        }

        out.sort(Comparator.comparing((Entry e) -> !e.attachedToSelf())
                .thenComparingDouble(Entry::dist)
                .thenComparing(e -> e.spec().id()));
        return out;
    }

    /** Human-readable title derived from what the hologram actually contains rather than its initial clicked-block ID. */
    private static String displayTitle(HologramSpec spec) {
        List<HologramLayer> layers = spec.layers();
        if (layers.isEmpty())
            return spec.id();
        if (spec.groups().size() == 1) {
            HologramGroup g = spec.groups().get(0);
            if (!g.name().isEmpty() && !g.name().equals("Group 1"))
                return g.name();
        }
        HologramLayer first = layers.get(0);
        String base = layerDisplayName(first);
        if (layers.size() == 1)
            return base;
        boolean allSame = true;
        for (int i = 1; i < layers.size(); i++) {
            HologramLayer other = layers.get(i);
            if (other.kind() != first.kind() || !other.id().equals(first.id())) {
                allSame = false;
                break;
            }
        }
        return allSame ? (base + " \u00D7" + layers.size()) : (base + " +" + (layers.size() - 1));
    }

    private static String layerDisplayName(HologramLayer layer) {
        if (!layer.name().isEmpty())
            return layer.name();
        if (layer.kind() == HologramLayer.Kind.BLOCK) {
            ResourceLocation rl = ResourceLocation.tryParse(layer.id());
            if (rl != null && BuiltInRegistries.BLOCK.containsKey(rl))
                return BuiltInRegistries.BLOCK.get(rl).getName().getString();
        } else if (layer.kind() == HologramLayer.Kind.ENTITY) {
            ResourceLocation rl = ResourceLocation.tryParse(layer.id());
            if (rl != null && BuiltInRegistries.ENTITY_TYPE.containsKey(rl))
                return BuiltInRegistries.ENTITY_TYPE.get(rl).getDescription().getString();
        } else if (layer.kind() == HologramLayer.Kind.ITEM) {
            ResourceLocation rl = ResourceLocation.tryParse(layer.id());
            if (rl != null && BuiltInRegistries.ITEM.containsKey(rl))
                return BuiltInRegistries.ITEM.get(rl).getDescription().getString();
        }
        return layer.shortName();
    }

    private int filterX() {
        return this.px1 - 8 - 74;
    }

    private static String parts(int n) {
        return n == 1 ? "1 part" : n + " parts";
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        g.fill(0, 0, this.width, this.height, DIM);
        // Here and not in render: super.render draws the background again, which would dim the finished panel.
        GuiKitTheme t = this.theme;
        int pw = this.px1 - this.px0;
        int ph = this.py1 - this.py0;
        t.drawPanel(g, this.px0, this.py0, pw, ph);

        List<Entry> list = entries();
        g.drawString(this.font, "HOLOGRAMS", this.px0 + 8, this.py0 + 8, t.accentBlue, false);
        String count = list.size() + (this.showAll ? " in dimension" : " nearby / attached");
        g.drawString(this.font, count, this.px1 - 8 - 18 - this.font.width(count), this.py0 + 8, t.muted, false);
        t.drawDivider(g, this.px0 + 8, this.py0 + 21, pw - 16);

        // Filter toggle button next to search box
        int fx = filterX();
        int fy = this.py0 + 25;
        boolean overFilter = mx >= fx && mx < fx + 74 && my >= fy && my < fy + 16;
        t.drawButtonBg(g, fx, fy, 74, 16, true, overFilter, this.showAll);
        HologramUi.drawCentered(g, this.font, this.showAll ? "All in dim" : "Nearby 32m", fx + 37, t.buttonTextY(fy, 16, true, overFilter),
                this.showAll ? t.btnSelectedText : overFilter ? t.btnHoverText : t.btnText);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        GuiKitTheme t = this.theme;
        int pw = this.px1 - this.px0;
        List<Entry> list = entries();

        int viewH = this.listBottom - this.listTop;
        int contentH = list.size() * ROW_H;
        double maxScroll = Math.max(0, contentH - viewH);
        this.scroll = Mth.clamp(this.scroll, 0, maxScroll);

        t.drawInsetFrame(g, this.px0 + 8, this.listTop, pw - 16, viewH, t.wellBg);
        g.enableScissor(this.px0 + 8, this.listTop, this.px1 - 8, this.listBottom);
        if (list.isEmpty()) {
            int wellMuted = GuiKitTheme.ensureContrast(t.rowMuted, t.wellBg, 4.7);
            int wellText = GuiKitTheme.ensureContrast(t.rowText, t.wellBg, 5.5);
            HologramUi.drawCentered(g, this.font, "No holograms found.", (this.px0 + this.px1) / 2, this.listTop + 24, wellText);
            HologramUi.drawCentered(g, this.font, "Right-click a block with the wand to create one.",
                    (this.px0 + this.px1) / 2, this.listTop + 36, wellMuted);
        } else {
            long now = System.currentTimeMillis();
            if (now > this.armedDeleteUntil)
                this.armedDeleteId = "";

            int rowX = this.px0 + 9;
            int rowW = pw - 18 - (maxScroll > 0 ? 5 : 0);
            for (int i = 0; i < list.size(); i++) {
                int y = this.listTop + 1 + i * ROW_H - (int) this.scroll;
                if (y + ROW_H < this.listTop || y > this.listBottom)
                    continue;
                Entry e = list.get(i);
                HologramSpec spec = e.spec();
                boolean hover = mx >= rowX && mx < rowX + rowW && my >= y && my < y + ROW_H - 2
                        && my >= this.listTop && my < this.listBottom;
                int rbg = hover ? t.rowHoverBg : t.rowBg;
                g.fill(rowX, y, rowX + rowW, y + ROW_H - 2, rbg);
                if (e.attachedToSelf())
                    g.fill(rowX, y, rowX + 2, y + ROW_H - 2, t.focusRing);

                int delW = 30;
                int attW = 44;
                int copyW = 32;
                int onW = 24;
                int editW = 30;
                int delX = rowX + rowW - 4 - delW;
                int attX = delX - 3 - attW;
                int copyX = attX - 3 - copyW;
                int onX = copyX - 3 - onW;
                int editX = onX - 3 - editW;
                int btnY = y + 4;
                int btnH = 16;

                int textMax = editX - rowX - 10;
                String title = displayTitle(spec) + (spec.enabled() ? "" : " (off)");
                int titleCol = spec.enabled() ? GuiKitTheme.ensureContrast(t.rowText, rbg, 5.5)
                        : GuiKitTheme.ensureContrast(t.rowMuted, rbg, 4.7);
                g.drawString(this.font, this.font.plainSubstrByWidth(title, textMax), rowX + 6, y + 4, titleCol, false);

                String sub;
                boolean accentSub = e.attachedToSelf();
                if (spec.attach() != null) {
                    HologramAttach a = spec.attach();
                    String who = e.attachedToSelf() ? "you" : (a.playerName().isEmpty() ? "player" : a.playerName());
                    sub = "Attached: " + who + " · " + a.follow().label + " · " + parts(spec.layers().size());
                } else if (spec.contraption() != null) {
                    String kind = spec.contraption().isTrain() ? "train" : "contraption";
                    String distStr = Double.isFinite(e.dist()) ? String.format(Locale.ROOT, "%.1fm", e.dist()) : "?";
                    sub = "On " + kind + " · " + distStr + " · " + parts(spec.layers().size());
                    accentSub = true;
                } else {
                    String distStr = Double.isFinite(e.dist()) ? String.format(Locale.ROOT, "%.1fm", e.dist()) : "?";
                    sub = distStr + " · " + parts(spec.layers().size()) + " · " + spec.id();
                }
                int subCol = accentSub ? GuiKitTheme.ensureContrast(t.accentBlue, rbg, 4.7)
                        : GuiKitTheme.ensureContrast(t.rowMuted, rbg, 4.7);
                g.drawString(this.font, this.font.plainSubstrByWidth(sub, textMax), rowX + 6, y + 14, subCol, false);

                // Edit button (primary sapphire backlit pill)
                boolean overEdit = hover && mx >= editX && mx < editX + editW && my >= btnY && my < btnY + btnH;
                int editBg = overEdit ? 0xFF266D94 : 0xFF1B5373;
                g.fill(editX, btnY, editX + editW, btnY + btnH, 0xFF0E293D);
                g.fill(editX + 1, btnY + 1, editX + editW - 1, btnY + btnH - 1, editBg);
                HologramUi.drawCentered(g, this.font, "Edit", editX + editW / 2, btnY + 4,
                        GuiKitTheme.ensureContrast(0xFFFFFFFF, editBg, 6.0));

                // On/Off visibility toggle (backlit semantic pill)
                boolean overOn = hover && mx >= onX && mx < onX + onW && my >= btnY && my < btnY + btnH;
                GuiKitTheme.PillColors onPill = spec.enabled() ? GuiKitTheme.PILL_ON : GuiKitTheme.PILL_OFF;
                g.fill(onX, btnY, onX + onW, btnY + btnH, overOn ? t.focusRing : onPill.border());
                g.fill(onX + 1, btnY + 1, onX + onW - 1, btnY + btnH - 1, onPill.bg());
                HologramUi.drawCentered(g, this.font, spec.enabled() ? "On" : "Off", onX + onW / 2, btnY + 4, onPill.text());

                // Copy button
                boolean overCopy = hover && mx >= copyX && mx < copyX + copyW && my >= btnY && my < btnY + btnH;
                t.drawButtonBg(g, copyX, btnY, copyW, btnH, true, overCopy);
                HologramUi.drawCentered(g, this.font, "Copy", copyX + copyW / 2,
                        t.buttonTextY(btnY, btnH, true, overCopy), overCopy ? t.btnHoverText : t.btnText);

                // Attach / Detach button (Shift+click attaches to nearest Create contraption)
                boolean overAtt = hover && mx >= attX && mx < attX + attW && my >= btnY && my < btnY + btnH;
                boolean isAttached = spec.isAttached() || spec.isContraptionAttached();
                if (isAttached) {
                    int attBg = overAtt ? 0xFF284766 : GuiKitTheme.PILL_SAPPHIRE.bg();
                    g.fill(attX, btnY, attX + attW, btnY + btnH, overAtt ? t.focusRing : GuiKitTheme.PILL_SAPPHIRE.border());
                    g.fill(attX + 1, btnY + 1, attX + attW - 1, btnY + btnH - 1, attBg);
                    HologramUi.drawCentered(g, this.font, "Detach", attX + attW / 2, btnY + 4,
                            GuiKitTheme.ensureContrast(GuiKitTheme.PILL_SAPPHIRE.text(), attBg, 6.0));
                } else {
                    t.drawButtonBg(g, attX, btnY, attW, btnH, true, overAtt);
                    HologramUi.drawCentered(g, this.font, "Attach", attX + attW / 2,
                            t.buttonTextY(btnY, btnH, true, overAtt), overAtt ? t.btnHoverText : t.btnText);
                }

                // Delete button (2-click confirm)
                boolean armed = spec.id().equals(this.armedDeleteId);
                boolean overDel = hover && mx >= delX && mx < delX + delW && my >= btnY && my < btnY + btnH;
                int delBg = armed ? 0xFFA8242E : overDel ? 0xFF6B2028 : GuiKitTheme.PILL_OFF.bg();
                g.fill(delX, btnY, delX + delW, btnY + btnH, armed ? 0xFFFF8890 : GuiKitTheme.PILL_OFF.border());
                g.fill(delX + 1, btnY + 1, delX + delW - 1, btnY + btnH - 1, delBg);
                HologramUi.drawCentered(g, this.font, armed ? "Sure?" : "Del", delX + delW / 2, btnY + 4,
                        GuiKitTheme.ensureContrast(armed ? 0xFFFFFFFF : GuiKitTheme.PILL_OFF.text(), delBg, 5.5));
            }
        }
        g.disableScissor();

        if (maxScroll > 0) {
            t.drawScrollbar(g, this.px1 - 11, this.listTop + 1, 3, viewH - 2,
                    (int) this.scroll, (int) Math.max(1, maxScroll), viewH, contentH);
        }

        String footer = dev.watdafawx.foxstweaks.hologram.HologramContraption.isCreateAvailable()
                ? "Click to edit · Shift+Attach = contraption · Esc closes"
                : "Click any hologram to edit · Esc closes";
        g.drawString(this.font, footer, this.px0 + 8, this.py1 - 14, t.muted, false);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button))
            return true;
        if (button != 0)
            return false;

        int fx = filterX();
        int fy = this.py0 + 25;
        if (mx >= fx && mx < fx + 74 && my >= fy && my < fy + 16) {
            this.showAll = !this.showAll;
            this.scroll = 0;
            return true;
        }

        if (my < this.listTop || my >= this.listBottom)
            return false;

        List<Entry> list = entries();
        int viewH = this.listBottom - this.listTop;
        double maxScroll = Math.max(0, list.size() * ROW_H - viewH);
        int rowX = this.px0 + 9;
        int rowW = (this.px1 - this.px0) - 18 - (maxScroll > 0 ? 5 : 0);

        for (int i = 0; i < list.size(); i++) {
            int y = this.listTop + 1 + i * ROW_H - (int) this.scroll;
            if (mx < rowX || mx >= rowX + rowW || my < y || my >= y + ROW_H - 2)
                continue;
            HologramSpec spec = list.get(i).spec();

            int delW = 30;
            int attW = 44;
            int copyW = 32;
            int onW = 24;
            int delX = rowX + rowW - 4 - delW;
            int attX = delX - 3 - attW;
            int copyX = attX - 3 - copyW;
            int onX = copyX - 3 - onW;
            int btnY = y + 4;
            int btnH = 16;

            if (mx >= delX && mx < delX + delW && my >= btnY && my < btnY + btnH) {
                if (spec.id().equals(this.armedDeleteId) && System.currentTimeMillis() <= this.armedDeleteUntil) {
                    this.armedDeleteId = "";
                    HologramNetwork.sendDelete(spec.id());
                } else {
                    this.armedDeleteId = spec.id();
                    this.armedDeleteUntil = System.currentTimeMillis() + DELETE_ARM_MS;
                }
                return true;
            }
            if (mx >= attX && mx < attX + attW && my >= btnY && my < btnY + btnH) {
                if (spec.isAttached() || spec.isContraptionAttached()) {
                    runCmd("foxstweaks hologram detach " + spec.id());
                } else if (hasShiftDown() && dev.watdafawx.foxstweaks.hologram.HologramContraption.isCreateAvailable()) {
                    runCmd("foxstweaks hologram attach " + spec.id() + " contraption");
                } else {
                    runCmd("foxstweaks hologram attach " + spec.id());
                }
                return true;
            }
            if (mx >= copyX && mx < copyX + copyW && my >= btnY && my < btnY + btnH) {
                HologramClipboard.copy(spec);
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null) {
                    mc.player.displayClientMessage(Component.literal(
                            "Copied '" + spec.id() + "' — Shift+RClick a block with Wand to paste."), true);
                }
                onClose();
                return true;
            }
            if (mx >= onX && mx < onX + onW && my >= btnY && my < btnY + btnH) {
                HologramNetwork.sendSave(spec.withEnabled(!spec.enabled()));
                return true;
            }

            // Clicking Edit or anywhere else on the row opens the editor
            onClose();
            runCmd("foxstweaks hologram edit " + spec.id());
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        List<Entry> list = entries();
        int viewH = this.listBottom - this.listTop;
        double maxScroll = Math.max(0, list.size() * ROW_H - viewH);
        this.scroll = Mth.clamp(this.scroll - dy * 24.0, 0, maxScroll);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key != GLFW.GLFW_KEY_ESCAPE && !(getFocused() instanceof EditBox)
                && FoxsTweaksKeys.OPEN_HOLOGRAMS.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static void runCmd(String command) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.connection != null)
            mc.player.connection.sendCommand(command);
    }
}
