package dev.watdafawx.foxstweaks.client.terraform;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.ServerConfig;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitSlider;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitToggleButton;
import io.github.watdafawx.foxui.KitValueButton;
import io.github.watdafawx.foxui.KitScrollbar;
import dev.watdafawx.foxstweaks.client.search.SearchWords;
import dev.watdafawx.foxstweaks.terraform.BiomeWandConfig;
import dev.watdafawx.foxstweaks.terraform.BiomeWandItem;
import dev.watdafawx.foxstweaks.terraform.TerraformNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.biome.Biome;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import dev.watdafawx.foxstweaks.TextMatch;

/**
 * AE2-kit config + biome picker + confirm screen for the Biome Changer Wand.
 * Shows live grass & sky color swatches next to every registered biome inside a recessed well.
 */
public final class BiomeWandScreen extends Screen implements KitScaled {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "biome_wand", 420, 290);

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    private record BiomeEntry(ResourceLocation id, String display, int grassRgb, int skyRgb) {
    }

    private final InteractionHand hand;
    private BiomeWandConfig cfg;
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private final List<BiomeEntry> allBiomes = new ArrayList<>();
    private final List<BiomeEntry> filtered = new ArrayList<>();

    private KitEditBox searchBox;
    private KitDisplayMenu display;
    private int scrollOffset = 0;
    private KitScrollbar listBar;

    private int panelX, panelY, panelW = 374, panelH = 248;
    private int listX, listY, listW = 166, listH = 176;
    private static final int ROW_H = 16;

    public BiomeWandScreen(InteractionHand hand, ItemStack stack) {
        super(Component.translatable("screen.foxstweaks.biome_wand.title"));
        this.hand = hand;
        this.cfg = BiomeWandItem.getConfig(stack);
    }

    private GuiKitTheme currentTheme() {
        return theme;
    }

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        panelX = 12;
        panelY = Math.max(8, (height - panelH) / 2);
        listX = panelX + 10;
        listY = panelY + 51;

        if (allBiomes.isEmpty()) {
            loadBiomes();
        }

        String prevSearch = searchBox != null ? searchBox.getValue() : "";
        searchBox = new KitEditBox(this::currentTheme, font, listX, panelY + 30, listW, 16, Component.literal("Search biomes"))
                .setPlaceholder(Component.literal("Search biomes..."));
        SearchWords.of(searchBox, () -> allBiomes.stream().flatMap(b -> Stream.of(b.display, b.id.toString(), biomeName(b.id))).toList());
        searchBox.setValue(prevSearch);
        searchBox.setResponder(s -> {
            scrollOffset = 0;
            refilter(s);
        });
        addRenderableWidget(searchBox);
        listBar = addWidget(new KitScrollbar(this::currentTheme, listX + listW - KitScrollbar.SMALL_W, listY + 1, listH - 2,
                true, v -> scrollOffset = v));
        refilter(prevSearch);

        int rx = panelX + 190;
        int rw = panelW - 190 - 10;
        int ry = panelY + 30;

        // Mode cycle
        KitValueButton modeBtn = new KitValueButton(
                this::currentTheme, rx, ry, rw, 18,
                Component.literal("Mode"),
                () -> Component.literal(shortModeLabel(cfg.mode())),
                () -> switch (cfg.mode()) {
                    case BOX -> GuiKitTheme.PILL_SAPPHIRE;
                    case BRUSH -> GuiKitTheme.PILL_TEAL;
                    case FLOOD_FILL -> GuiKitTheme.PILL_AMBER;
                    case WHOLE_BIOME -> GuiKitTheme.PILL_VIOLET;
                },
                b -> {
                    cfg = cfg.withMode(cfg.mode().next());
                    syncConfig(false);
                    rebuildWidgets();
                }).setMinPillWidth(66);
        modeBtn.setMessage(Component.literal("Mode: " + cfg.mode().label));
        addRenderableWidget(modeBtn);
        ry += 21;

        // Radius slider (Brush or Flood-Fill)
        int maxR = Math.max(8, ServerConfig.biomeWandMaxRadius());
        if (cfg.mode() == BiomeWandConfig.Mode.BRUSH || cfg.mode() == BiomeWandConfig.Mode.FLOOD_FILL) {
            boolean isBrush = cfg.mode() == BiomeWandConfig.Mode.BRUSH;
            int curR = Mth.clamp(isBrush ? cfg.brushRadius() : cfg.floodRadius(), 4, maxR);
            KitSlider slider = new KitSlider(this::currentTheme, rx, ry, rw, 15,
                    isBrush ? "Brush Radius" : "Flood Radius", 4, maxR, curR, " blk", 0xFF56B4E9, val -> {
                cfg = isBrush ? cfg.withBrushRadius(val) : cfg.withFloodRadius(val);
                syncConfig(false);
            });
            slider.setTooltip(Tooltip.create(Component.literal("Drag or scroll to adjust radius (Shift = 5)")));
            addRenderableWidget(slider);
            ry += 18;
        }

        // Height mode: surface, whole column, between two heights
        KitValueButton heightBtn = new KitValueButton(
                this::currentTheme, rx, ry, rw, 18,
                Component.literal("Height"),
                () -> Component.literal(shortHeightLabel(cfg.heightMode())),
                () -> switch (cfg.heightMode()) {
                    case SURFACE -> GuiKitTheme.PILL_ON;
                    case FULL -> GuiKitTheme.PILL_SAPPHIRE;
                    case SLICE -> GuiKitTheme.PILL_AMBER;
                },
                b -> {
                    cfg = cfg.withHeightMode(cfg.heightMode().next());
                    syncConfig(false);
                    rebuildWidgets();
                }).setMinPillWidth(66);
        heightBtn.setMessage(Component.literal("Height: " + cfg.heightMode().label));
        heightBtn.setTooltip(Tooltip.create(Component.literal(switch (cfg.heightMode()) {
            case SURFACE -> "The surface only: caves keep their biome";
            case FULL -> "The whole column, bottom to top";
            case SLICE -> "Between two heights (" + cfg.sliceMinY() + ".." + cfg.sliceMaxY() + ")";
        })));
        addRenderableWidget(heightBtn);
        ry += 21;

        if (cfg.heightMode() == BiomeWandConfig.HeightMode.SLICE) {
            int hw = (rw - 4) / 2;
            KitButton minBtn = new KitButton(this::currentTheme, rx, ry, hw, 16,
                    Component.literal("Min Y: " + cfg.sliceMinY()), b -> {
                int next = hasShiftDown() ? cfg.sliceMinY() - 8 : cfg.sliceMinY() + 8;
                cfg = cfg.withSliceY(Mth.clamp(next, -64, 319), cfg.sliceMaxY());
                syncConfig(false);
                rebuildWidgets();
            });
            minBtn.setTooltip(Tooltip.create(Component.literal("Click: +8 · Shift-click: -8")));
            addRenderableWidget(minBtn);

            KitButton maxBtn = new KitButton(this::currentTheme, rx + hw + 4, ry, rw - hw - 4, 16,
                    Component.literal("Max Y: " + cfg.sliceMaxY()), b -> {
                int next = hasShiftDown() ? cfg.sliceMaxY() - 8 : cfg.sliceMaxY() + 8;
                cfg = cfg.withSliceY(cfg.sliceMinY(), Mth.clamp(next, -64, 319));
                syncConfig(false);
                rebuildWidgets();
            });
            maxBtn.setTooltip(Tooltip.create(Component.literal("Click: +8 · Shift-click: -8")));
            addRenderableWidget(maxBtn);
            ry += 19;
        }

        // 1x1 Exact Edges toggle
        KitToggleButton exactBtn = new KitToggleButton(
                this::currentTheme, rx, ry, rw, 18,
                Component.literal("1x1 Exact Edges"),
                () -> cfg.exactEdges(),
                b -> {
                    cfg = cfg.withExactEdges(!cfg.exactEdges());
                    syncConfig(false);
                    rebuildWidgets();
                });
        exactBtn.setMessage(Component.literal("1x1 Exact Edges: " + (cfg.exactEdges() ? "ON" : "OFF")));
        addRenderableWidget(exactBtn);
        ry += 21;

        // Clear Snow/Ice toggle
        KitToggleButton snowBtn = new KitToggleButton(
                this::currentTheme, rx, ry, rw, 18,
                Component.literal("Clear Snow & Ice"),
                () -> cfg.clearSnow(),
                b -> {
                    cfg = cfg.withClearSnow(!cfg.clearSnow());
                    syncConfig(false);
                    rebuildWidgets();
                });
        snowBtn.setMessage(Component.literal("Clear Snow & Ice: " + (cfg.clearSnow() ? "ON" : "OFF")));
        addRenderableWidget(snowBtn);

        // Bottom action bar (fixed near bottom with generous clearance even in BRUSH + SLICE mode)
        int by = panelY + panelH - 26;
        KitButton applyBtn = new KitButton(this::currentTheme, rx, by - 22, rw, 18,
                Component.literal("Confirm & Apply"), b -> {
            syncConfig(true);
            onClose();
        });
        applyBtn.active = cfg.hasSelection();
        addRenderableWidget(applyBtn);

        int bw = (rw - 4) / 2;
        addRenderableWidget(new KitButton(this::currentTheme, rx, by, bw, 18,
                Component.literal("Clear Sel"), b -> {
            cfg = cfg.cleared();
            syncConfig(false);
            TerraformPreviewRenderer.clearCache();
            MapPreviewBridge.clear();
            rebuildWidgets();
        }));

        addRenderableWidget(new KitButton(this::currentTheme, rx + bw + 4, by, rw - bw - 4, 18,
                Component.literal("Undo Last"), b -> {
            PacketDistributor.sendToServer(new TerraformNetwork.TerraformUndoPayload(true));
            onClose();
        }));

        display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, this::currentTheme, this::setThemeMode, SCALE);
        addRenderableWidget(display.trigger(panelX + panelW - 10 - 16, panelY + 5, 16));
    }

    private void setThemeMode(GuiKitTheme.Mode mode) {
        FoxKit.PREFS.saveThemeMode(mode);
        theme = FoxKit.PREFS.loadTheme();
        if (searchBox != null)
            searchBox.applyTheme(theme);
    }

    private static String shortModeLabel(BiomeWandConfig.Mode m) {
        return switch (m) {
            case BOX -> "Box";
            case BRUSH -> "Brush";
            case FLOOD_FILL -> "Flood-Fill";
            case WHOLE_BIOME -> "Whole Biome";
        };
    }

    private static String shortHeightLabel(BiomeWandConfig.HeightMode hm) {
        return switch (hm) {
            case SURFACE -> "Surface";
            case FULL -> "Full";
            case SLICE -> "Range";
        };
    }

    private void loadBiomes() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Registry<Biome> reg = mc.level.registryAccess().registryOrThrow(Registries.BIOME);
        for (Holder.Reference<Biome> ref : reg.holders().toList()) {
            ResourceLocation id = ref.key().location();
            Biome b = ref.value();
            int grass = b.getGrassColor(0.0, 0.0) & 0xFFFFFF;
            int sky = b.getSkyColor() & 0xFFFFFF;
            String display = id.getNamespace().equals("minecraft") ? id.getPath() : id.toString();
            allBiomes.add(new BiomeEntry(id, display, grass, sky));
        }
        allBiomes.sort(Comparator.comparing(BiomeEntry::display));
    }

    private static String biomeName(ResourceLocation id) {
        return Component.translatable(id.toLanguageKey("biome")).getString();
    }

    private void refilter(String query) {
        filtered.clear();
        String[] words = TextMatch.words(query);
        for (BiomeEntry e : allBiomes) {
            if (TextMatch.matches(words, e.id.toString(), biomeName(e.id))) {
                filtered.add(e);
            }
        }
        TextMatch.sort(filtered, words, e -> biomeName(e.id));
    }

    private void syncConfig(boolean applyNow) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            ItemStack held = mc.player.getItemInHand(hand);
            if (held.getItem() instanceof BiomeWandItem) {
                BiomeWandItem.setConfig(held, cfg);
            }
        }
        PacketDistributor.sendToServer(new TerraformNetwork.UpdateBiomeWandPayload(hand == InteractionHand.MAIN_HAND, cfg, applyNow));
    }

    /** The preview is in the world. */
    @Override
    public boolean blursWorld() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // No fullscreen dim so the live 3D biome preview stays fully visible while adjusting settings.
        theme.drawPanel(g, panelX, panelY, panelW, panelH);

        g.drawString(font, title, panelX + 10, panelY + 8, theme.text, false);
        theme.drawDivider(g, panelX + 10, panelY + 24, panelW - 20);
        theme.drawVerticalDivider(g, panelX + 182, panelY + 29, panelH - 38);
        theme.drawDivider(g, panelX + 190, panelY + panelH - 55, panelW - 200);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        // Recessed biome list well
        theme.drawInsetFrame(g, listX, listY, listW, listH, theme.wellBg);

        int visible = listH / ROW_H;
        int maxScroll = Math.max(0, filtered.size() - visible);
        scrollOffset = Mth.clamp(scrollOffset, 0, maxScroll);
        boolean hasScroll = maxScroll > 0;
        int rowW = listW - (hasScroll ? 8 : 2);

        g.enableScissor(listX + 1, listY + 1, listX + listW - 1, listY + listH - 1);
        for (int i = 0; i < visible && (scrollOffset + i) < filtered.size(); i++) {
            BiomeEntry entry = filtered.get(scrollOffset + i);
            int ry = listY + i * ROW_H;
            boolean selected = entry.id.equals(cfg.targetBiome());
            boolean hovered = mouseX >= listX + 1 && mouseX < listX + 1 + rowW && mouseY >= ry && mouseY < ry + ROW_H;

            int rowBg = selected ? theme.rowSelBg : (hovered ? theme.rowHoverBg : theme.rowBg);
            g.fill(listX + 1, ry, listX + 1 + rowW, ry + ROW_H - 1, rowBg);
            if (selected) {
                g.renderOutline(listX + 1, ry, rowW, ROW_H - 1, theme.rowSelBorder);
            }

            // Grass swatch + Sky swatch with crisp 1px dark frame so light biomes stay defined
            g.fill(listX + 4, ry + 3, listX + 12, ry + 12, 0xFF10131C);
            g.fill(listX + 5, ry + 4, listX + 11, ry + 11, 0xFF000000 | entry.grassRgb);
            g.fill(listX + 14, ry + 3, listX + 22, ry + 12, 0xFF10131C);
            g.fill(listX + 15, ry + 4, listX + 21, ry + 11, 0xFF000000 | entry.skyRgb);

            int textCol = GuiKitTheme.ensureContrast(theme.rowText, rowBg, 5.5);
            String label = font.plainSubstrByWidth(entry.display, Math.max(12, rowW - 28));
            g.drawString(font, label, listX + 25, ry + 4, textCol, false);
        }
        g.disableScissor();

        listBar.visible = hasScroll;
        if (hasScroll) {
            listBar.setRange(0, maxScroll, 2);
            listBar.setValue(scrollOffset);
            listBar.render(g, mouseX, mouseY, 0f);
        }

        // Legend under list
        g.drawString(font, "Swatches: Grass | Sky", listX, listY + listH + 6, theme.muted, false);

        // Whole Biome summary & Ocean / Huge biome warning below panel
        if (cfg.mode() == BiomeWandConfig.Mode.WHOLE_BIOME) {
            var wb = TerraformPreviewRenderer.wholeBiomePreview();
            if (wb != null && cfg.pos1().isPresent() && wb.seed().equals(cfg.pos1().get())) {
                String info = "Whole " + wb.sourceBiome() + ": " + wb.totalChunks() + " chunks ("
                        + wb.loadedChunks() + " loaded, " + wb.unloadedChunks() + " queued)";
                theme.drawPill(g, font, panelX, panelY + panelH + 4, panelW, 13, Component.literal(info), GuiKitTheme.PILL_SAPPHIRE);
                if (!wb.warningText().isEmpty()) {
                    theme.drawPill(g, font, panelX, panelY + panelH + 19, panelW, 13,
                            Component.literal(wb.warningText() + " Confirm is up to you."), GuiKitTheme.PILL_OFF);
                }
            } else {
                theme.drawPill(g, font, panelX, panelY + panelH + 4, panelW, 13,
                        Component.literal("Right-click any block to scan the whole biome."), GuiKitTheme.PILL_SLATE);
            }
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int visible = listH / ROW_H;
        boolean hasScroll = filtered.size() > visible;
        int clickRight = listX + listW - (hasScroll ? 7 : 1);
        if (button == 0 && mouseX >= listX + 1 && mouseX < clickRight && mouseY >= listY && mouseY < listY + listH) {
            int row = (int) ((mouseY - listY) / ROW_H);
            int idx = scrollOffset + row;
            if (idx >= 0 && idx < filtered.size()) {
                cfg = cfg.withTargetBiome(filtered.get(idx).id);
                syncConfig(false);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX >= listX && mouseX < listX + listW && mouseY >= listY && mouseY < listY + listH) {
            scrollOffset -= (int) Math.signum(scrollY) * 2;
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
