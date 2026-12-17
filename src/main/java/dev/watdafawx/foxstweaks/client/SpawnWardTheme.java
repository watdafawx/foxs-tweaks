package dev.watdafawx.foxstweaks.client;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.ClientConfig.SpawnWardThemeMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Visual theme and WCAG-checked colour palette for the Spawn Ward screen.
 *
 * <p>When AE2 is installed and the effective theme matches the active resource pack, the screen draws AE2's own
 * {@code background.png}, {@code button*.png} sprites and {@code text_field.png} directly so default AE2 gives the
 * light AE2 look and AE2 Darkmode (or any other AE2 pack) skins it automatically. When the player forces the opposite
 * polarity — or when AE2 is not installed — an original procedural beveled skin ({@link Skin#PROCEDURAL_DARK} /
 * {@link Skin#PROCEDURAL_LIGHT}) is drawn instead (zero bundled third-party textures and zero mismatched vanilla grey).
 *
 * <p>Every text colour is verified against the actual background it sits on (sampling the active textures directly)
 * and nudged to meet WCAG AA (&ge; 4.5:1) when a pack's raw palette falls short (for example AE2's raw muted grey on
 * its light silver panel, or raw dark red on Darkmode's dark panel).
 */
final class SpawnWardTheme {
    enum Skin {
        AE2_TEXTURES,
        PROCEDURAL_LIGHT,
        PROCEDURAL_DARK
    }

    static final ResourceLocation AE2_PANEL = ResourceLocation.fromNamespaceAndPath("ae2", "textures/guis/background.png");
    static final ResourceLocation AE2_TEXT_FIELD = ResourceLocation.fromNamespaceAndPath("ae2", "textures/guis/text_field.png");
    static final ResourceLocation AE2_PALETTE = ResourceLocation.fromNamespaceAndPath("ae2", "screens/common/palette.json");
    static final ResourceLocation AE2_BTN_TEX = ResourceLocation.fromNamespaceAndPath("ae2", "textures/gui/sprites/button.png");
    static final ResourceLocation AE2_BTN_HOVER_TEX = ResourceLocation.fromNamespaceAndPath("ae2", "textures/gui/sprites/button_highlighted.png");
    static final ResourceLocation AE2_BTN_DISABLED_TEX = ResourceLocation.fromNamespaceAndPath("ae2", "textures/gui/sprites/button_disabled.png");
    static final WidgetSprites AE2_BUTTON_SPRITES = new WidgetSprites(
            ResourceLocation.fromNamespaceAndPath("ae2", "button"),
            ResourceLocation.fromNamespaceAndPath("ae2", "button_disabled"),
            ResourceLocation.fromNamespaceAndPath("ae2", "button_highlighted"));

    // Procedural light palette (original, AE2-inspired beveled geometry)
    private static final int PL_OUTER = 0xFF3C3E50;
    private static final int PL_HI = 0xFFF4F5F8;
    private static final int PL_SHADE = 0xFF858B9E;
    private static final int PL_PANEL = 0xFFC8CAD4;
    private static final int PL_BTN_HI = 0xFFB6BACD;
    private static final int PL_BTN_SHADE = 0xFF6B7088;
    private static final int PL_BTN = 0xFF9DA2B8;
    private static final int PL_HOV_HI = 0xFFE0FFFF;
    private static final int PL_HOV_SHADE = 0xFF688AB8;
    private static final int PL_HOV = 0xFF98D2FF;
    private static final int PL_DIS_HI = 0xFF8389A0;
    private static final int PL_DIS_SHADE = 0xFF5A5E76;
    private static final int PL_DIS = 0xFF6C718A;
    private static final int PL_FLD_OUTER = 0xFFF4F5F8;
    private static final int PL_FLD_IN = 0xFF686D86;
    private static final int PL_FLD = 0xFFA3A8BC;
    private static final int PL_FLD_DIS_IN = 0xFF3E4054;
    private static final int PL_FLD_DIS = 0xFF50536C;

    // Procedural dark palette (original cool charcoal slate, zero third-party assets)
    private static final int PD_OUTER = 0xFF0E1016;
    private static final int PD_HI = 0xFF5B6175;
    private static final int PD_SHADE = 0xFF1A1D27;
    private static final int PD_PANEL = 0xFF2B2F3B;
    private static final int PD_BTN_HI = 0xFF474D61;
    private static final int PD_BTN_SHADE = 0xFF181B24;
    private static final int PD_BTN = 0xFF323746;
    private static final int PD_HOV_HI = 0xFFC8ECFF;
    private static final int PD_HOV_SHADE = 0xFF5282B0;
    private static final int PD_HOV = 0xFF7CC0F5;
    private static final int PD_DIS_HI = 0xFF272B38;
    private static final int PD_DIS_SHADE = 0xFF151720;
    private static final int PD_DIS = 0xFF1E212B;
    private static final int PD_FLD_OUTER = 0xFF60677C;
    private static final int PD_FLD_IN = 0xFF12141C;
    private static final int PD_FLD = 0xFF1B1E28;
    private static final int PD_FLD_DIS_IN = 0xFF0B0D13;
    private static final int PD_FLD_DIS = 0xFF13161E;

    final Skin skin;
    final SpawnWardThemeMode mode;
    final boolean hasAe2;
    final boolean packIsDark;
    final boolean dark;

    final int panelBg;
    final int text;
    final int muted;
    final int error;
    final int dividerDark;
    final int dividerLight;

    final int btnBg;
    final int btnHoverBg;
    final int btnDisabledBg;
    final int btnText;
    final int btnHoverText;
    final int btnDisabledText;
    final boolean btnShadow;

    final int fieldBg;
    final int fieldDisabledBg;
    final int fieldText;
    final int fieldDisabledText;
    final int focusRing;

    // Backlit status pill colours (used inside ON/OFF toggle buttons; own solid bg guarantees >= 7:1 in every theme)
    final int pillOnBg;
    final int pillOnText;
    final int pillOnBorder;
    final int pillOffBg;
    final int pillOffText;
    final int pillOffBorder;
    final int pillDisBg;
    final int pillDisOnText;
    final int pillDisOffText;
    final int pillDisBorder;

    private SpawnWardTheme(Skin skin, SpawnWardThemeMode mode, boolean hasAe2, boolean packIsDark, boolean dark,
                           int panelBg, int rawText, int rawMuted, int rawError,
                           int btnBg, int btnHoverBg, int btnDisabledBg, boolean btnShadow,
                           int fieldBg, int fieldDisabledBg, int rawFieldText, int focusRing) {
        this.skin = skin;
        this.mode = mode;
        this.hasAe2 = hasAe2;
        this.packIsDark = packIsDark;
        this.dark = dark;
        this.panelBg = panelBg;
        this.btnBg = btnBg;
        this.btnHoverBg = btnHoverBg;
        this.btnDisabledBg = btnDisabledBg;
        this.btnShadow = btnShadow;
        this.fieldBg = fieldBg;
        this.fieldDisabledBg = fieldDisabledBg;
        this.focusRing = focusRing;

        this.text = ensureContrast(rawText, panelBg, 5.5);
        this.muted = ensureContrast(rawMuted, panelBg, 4.7);
        this.error = ensureContrast(rawError, panelBg, 4.8);
        this.dividerDark = dark ? 0xFF191B24 : 0xFF8A90A6;
        this.dividerLight = dark ? 0xFF4F5466 : 0xFFE9EBF2;

        boolean btnIsDark = relativeLuminance(btnBg) < 0.25;
        boolean hoverIsDark = relativeLuminance(btnHoverBg) < 0.25;
        boolean disIsDark = relativeLuminance(btnDisabledBg) < 0.25;
        this.btnText = ensureContrast(btnIsDark ? 0xFFF2F2F2 : 0xFF1D1E2A, btnBg, 5.0);
        this.btnHoverText = ensureContrast(hoverIsDark ? 0xFFF5F8FF : 0xFF14263C, btnHoverBg, 5.0);
        this.btnDisabledText = ensureContrast(disIsDark ? 0xFFAAB0C4 : 0xFF232534, btnDisabledBg, 4.6);

        boolean fldIsDark = relativeLuminance(fieldBg) < 0.25;
        boolean fldDisIsDark = relativeLuminance(fieldDisabledBg) < 0.25;
        this.fieldText = ensureContrast(fldIsDark ? rawFieldText : 0xFF1A1C28, fieldBg, 5.5);
        this.fieldDisabledText = ensureContrast(fldDisIsDark ? 0xFFC2C7D6 : 0xFF232534, fieldDisabledBg, 4.8);

        // Status pills have their own recessed frame so ON / OFF stay unmistakably green / red with >= 7:1 contrast
        // across normal, hovered, disabled, light, dark, and vanilla backgrounds.
        this.pillOnBg = 0xFF14341D;
        this.pillOnBorder = 0xFF0A1D10;
        this.pillOnText = ensureContrast(0xFF6EFF92, pillOnBg, 7.0);
        this.pillOffBg = 0xFF3D1619;
        this.pillOffBorder = 0xFF220A0C;
        this.pillOffText = ensureContrast(0xFFFF9696, pillOffBg, 6.5);
        this.pillDisBg = 0xFF242731;
        this.pillDisBorder = 0xFF14161D;
        this.pillDisOnText = ensureContrast(0xFF8FD9A0, pillDisBg, 6.0);
        this.pillDisOffText = ensureContrast(0xFFE6A2A2, pillDisBg, 5.5);
    }

    static SpawnWardThemeMode savedMode() {
        return ClientConfig.SPEC.isLoaded() ? ClientConfig.SPAWN_WARD_THEME.get() : SpawnWardThemeMode.AUTO;
    }

    static void saveMode(SpawnWardThemeMode mode) {
        if (ClientConfig.SPEC.isLoaded()) {
            ClientConfig.SPAWN_WARD_THEME.set(mode);
            ClientConfig.SPAWN_WARD_THEME.save();
        }
    }

    /** Cycles AUTO -> opposite of active pack -> same as active pack -> AUTO, so the first click always flips visually. */
    SpawnWardThemeMode nextMode() {
        SpawnWardThemeMode opposite = packIsDark ? SpawnWardThemeMode.LIGHT : SpawnWardThemeMode.DARK;
        SpawnWardThemeMode same = packIsDark ? SpawnWardThemeMode.DARK : SpawnWardThemeMode.LIGHT;
        if (mode == SpawnWardThemeMode.AUTO)
            return opposite;
        if (mode == opposite)
            return same;
        return SpawnWardThemeMode.AUTO;
    }

    static SpawnWardTheme load() {
        return load(savedMode());
    }

    static SpawnWardTheme load(SpawnWardThemeMode mode) {
        ResourceManager rm = Minecraft.getInstance().getResourceManager();
        boolean hasAe2 = rm.getResource(AE2_PANEL).isPresent() && rm.getResource(AE2_PALETTE).isPresent();

        int ae2PanelBg = 0xFFCBCCD4;
        int ae2BtnBg = 0xFF9A9FB4;
        int ae2BtnHovBg = 0xFF9CD3FF;
        int ae2BtnDisBg = 0xFF696D88;
        int ae2FldBg = 0xFF9A9FB4;
        int ae2FldDisBg = 0xFF4D4D67;
        int ae2Text = 0xFF413F54;
        int ae2Muted = 0xFF878FA5;
        int ae2Error = 0xFFCE2401;
        int ae2FldText = 0xFFF2F2F2;
        int ae2Focus = 0xFF49A8FF;

        boolean packIsDark = true;
        if (hasAe2) {
            ae2PanelBg = sampleCenter(rm, AE2_PANEL, 128, 128, ae2PanelBg);
            ae2BtnBg = sampleCenter(rm, AE2_BTN_TEX, 100, 10, ae2BtnBg);
            ae2BtnHovBg = sampleCenter(rm, AE2_BTN_HOVER_TEX, 100, 10, ae2BtnHovBg);
            ae2BtnDisBg = sampleCenter(rm, AE2_BTN_DISABLED_TEX, 100, 10, ae2BtnDisBg);
            ae2FldBg = sampleCenter(rm, AE2_TEXT_FIELD, 64, 6, ae2FldBg);
            ae2FldDisBg = sampleCenter(rm, AE2_TEXT_FIELD, 64, 18, ae2FldDisBg);

            JsonObject palette = readPalette(rm);
            if (palette != null) {
                ae2Text = parseColor(palette, "DEFAULT_TEXT_COLOR", ae2Text);
                ae2Muted = parseColor(palette, "MUTED_TEXT_COLOR", ae2Muted);
                ae2Error = parseColor(palette, "ERROR", ae2Error);
                ae2FldText = parseColor(palette, "TEXTFIELD_TEXT", ae2FldText);
                ae2Focus = parseColor(palette, "SELECTION_COLOR", ae2Focus);
            }
            packIsDark = relativeLuminance(ae2PanelBg) < 0.25;
        }

        Skin skin;
        if (mode == SpawnWardThemeMode.AUTO) {
            skin = hasAe2 ? Skin.AE2_TEXTURES : Skin.PROCEDURAL_DARK;
        } else if (mode == SpawnWardThemeMode.LIGHT) {
            skin = (hasAe2 && !packIsDark) ? Skin.AE2_TEXTURES : Skin.PROCEDURAL_LIGHT;
        } else {
            skin = (hasAe2 && packIsDark) ? Skin.AE2_TEXTURES : Skin.PROCEDURAL_DARK;
        }

        return switch (skin) {
            case AE2_TEXTURES -> new SpawnWardTheme(
                    Skin.AE2_TEXTURES, mode, true, packIsDark, packIsDark,
                    ae2PanelBg, ae2Text, ae2Muted, ae2Error,
                    ae2BtnBg, ae2BtnHovBg, ae2BtnDisBg, false,
                    ae2FldBg, ae2FldDisBg, ae2FldText,
                    packIsDark ? 0xFF7EC8FF : 0xFF2878C8);
            case PROCEDURAL_LIGHT -> new SpawnWardTheme(
                    Skin.PROCEDURAL_LIGHT, mode, hasAe2, packIsDark, false,
                    PL_PANEL, 0xFF383A4E, 0xFF4F5368, 0xFFA21C00,
                    PL_BTN, PL_HOV, PL_DIS, false,
                    PL_FLD, PL_FLD_DIS, 0xFF1A1C28, 0xFF2878C8);
            case PROCEDURAL_DARK -> new SpawnWardTheme(
                    Skin.PROCEDURAL_DARK, mode, hasAe2, packIsDark, true,
                    PD_PANEL, 0xFFECEFF6, 0xFFB8BECD, 0xFFFF9090,
                    PD_BTN, PD_HOV, PD_DIS, false,
                    PD_FLD, PD_FLD_DIS, 0xFFF2F4FA, 0xFF7CC0F5);
        };
    }

    // ---- Drawing helpers -------------------------------------------------------------------------------------------

    void drawPanel(GuiGraphics gg, int x, int y, int w, int h) {
        switch (skin) {
            case AE2_TEXTURES -> nineSlice(gg, AE2_PANEL, x, y, w, h, 256, 4);
            case PROCEDURAL_LIGHT -> drawBevelPanel(gg, x, y, w, h, PL_OUTER, PL_HI, PL_SHADE, PL_PANEL);
            case PROCEDURAL_DARK -> drawBevelPanel(gg, x, y, w, h, PD_OUTER, PD_HI, PD_SHADE, PD_PANEL);
        }
    }

    void drawButtonBg(GuiGraphics gg, int x, int y, int w, int h, boolean active, boolean hovered) {
        switch (skin) {
            case AE2_TEXTURES -> gg.blitSprite(AE2_BUTTON_SPRITES.get(active, hovered), x, y, w, h);
            case PROCEDURAL_LIGHT -> drawBevelButton(gg, x, y, w, h, active, hovered,
                    PL_OUTER, PL_BTN_HI, PL_BTN_SHADE, PL_BTN,
                    PL_HOV_HI, PL_HOV_SHADE, PL_HOV,
                    PL_DIS_HI, PL_DIS_SHADE, PL_DIS);
            case PROCEDURAL_DARK -> drawBevelButton(gg, x, y, w, h, active, hovered,
                    PD_OUTER, PD_BTN_HI, PD_BTN_SHADE, PD_BTN,
                    PD_HOV_HI, PD_HOV_SHADE, PD_HOV,
                    PD_DIS_HI, PD_DIS_SHADE, PD_DIS);
        }
    }

    /** Vertical text offset matching AE2's 0 / 1 / 2 px lowered button bevel geometry (normal sits dead-centre). */
    int buttonTextYOffset(boolean active, boolean hovered) {
        return (!active || hovered) ? 1 : 0;
    }

    void drawFieldBg(GuiGraphics gg, int x, int y, int w, int h, boolean editable, boolean focused) {
        switch (skin) {
            case AE2_TEXTURES -> {
                int stripY = !editable ? 12 : (focused ? 24 : 0);
                nineSliceStrip(gg, AE2_TEXT_FIELD, x, y, w, h, 0, stripY, 128, 12, 128, 128);
                if (editable && focused)
                    gg.renderOutline(x, y, w, h, focusRing);
            }
            case PROCEDURAL_LIGHT -> drawBevelField(gg, x, y, w, h, editable, focused,
                    PL_FLD_OUTER, PL_FLD_IN, PL_FLD, PL_FLD_DIS_IN, PL_FLD_DIS, focusRing);
            case PROCEDURAL_DARK -> drawBevelField(gg, x, y, w, h, editable, focused,
                    PD_FLD_OUTER, PD_FLD_IN, PD_FLD, PD_FLD_DIS_IN, PD_FLD_DIS, focusRing);
        }
    }

    void drawDivider(GuiGraphics gg, int x, int y, int w) {
        gg.fill(x, y, x + w, y + 1, dividerDark);
        gg.fill(x, y + 1, x + w, y + 2, dividerLight);
    }

    /** Draws a recessed frame (like an AE2 slot / monitor cutout) for the top-down preview. */
    void drawInsetFrame(GuiGraphics gg, int x, int y, int w, int h, int innerBg) {
        int topLeft = dark ? 0xFF10121A : 0xFF696D88;
        int bottomRight = dark ? 0xFF565C70 : 0xFFF2F2F2;
        gg.fill(x - 1, y - 1, x + w + 1, y, topLeft);
        gg.fill(x - 1, y, x, y + h + 1, topLeft);
        gg.fill(x, y + h, x + w + 1, y + h + 1, bottomRight);
        gg.fill(x + w, y - 1, x + w + 1, y + h, bottomRight);
        gg.fill(x, y, x + w, y + h, innerBg);
    }

    private static void drawBevelPanel(GuiGraphics gg, int x, int y, int w, int h, int outer, int hi, int shade, int fill) {
        gg.fill(x, y, x + w, y + h, outer);
        gg.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
        // 1px bright top/left bevel, 2px bottom/right shadow bevel matching AE2's background.png geometry
        gg.fill(x + 1, y + 1, x + w - 1, y + 2, hi);
        gg.fill(x + 1, y + 1, x + 2, y + h - 1, hi);
        gg.fill(x + 1, y + h - 3, x + w - 1, y + h - 1, shade);
        gg.fill(x + w - 3, y + 1, x + w - 1, y + h - 1, shade);
        gg.fill(x + w - 2, y + 1, x + w - 1, y + 2, fill);
        gg.fill(x + 1, y + h - 2, x + 2, y + h - 1, fill);
    }

    private static void drawBevelButton(GuiGraphics gg, int x, int y, int w, int h, boolean active, boolean hovered,
                                        int outer, int nHi, int nSh, int nFill,
                                        int hHi, int hSh, int hFill,
                                        int dHi, int dSh, int dFill) {
        int topDrop = !active ? 2 : (hovered ? 1 : 0);
        int hi = !active ? dHi : (hovered ? hHi : nHi);
        int sh = !active ? dSh : (hovered ? hSh : nSh);
        int fill = !active ? dFill : (hovered ? hFill : nFill);
        int by = y + topDrop;
        int bh = Math.max(4, h - topDrop);
        gg.fill(x, by, x + w, by + bh, outer);
        gg.fill(x + 1, by + 1, x + w - 1, by + bh - 1, fill);
        gg.fill(x + 1, by + 1, x + w - 1, by + 2, hi);
        gg.fill(x + 1, by + 1, x + 2, by + bh - 1, hi);
        // 2px bottom shadow bevel matching AE2's button.png geometry so text centering is identical across skins.
        gg.fill(x + 1, by + bh - 3, x + w - 1, by + bh - 1, sh);
        gg.fill(x + w - 2, by + 1, x + w - 1, by + bh - 1, sh);
    }

    private static void drawBevelField(GuiGraphics gg, int x, int y, int w, int h, boolean editable, boolean focused,
                                       int outer, int inSh, int fill, int disSh, int disFill, int focus) {
        gg.fill(x, y, x + w, y + h, editable && focused ? focus : outer);
        int inner = editable ? fill : disFill;
        int sh = editable ? inSh : disSh;
        gg.fill(x + 1, y + 1, x + w - 1, y + h - 1, inner);
        gg.fill(x + 1, y + 1, x + w - 1, y + 3, sh);
        gg.fill(x + 1, y + 1, x + 2, y + h - 1, sh);
    }

    /** Nine-slices a full square texture with a {@code b}-pixel border (AE2's {@code background.png}). */
    private static void nineSlice(GuiGraphics gg, ResourceLocation tex, int x, int y, int w, int h, int size, int b) {
        int mid = size - 2 * b;
        int iw = w - 2 * b;
        int ih = h - 2 * b;
        gg.blit(tex, x, y, b, b, 0, 0, b, b, size, size);
        gg.blit(tex, x + w - b, y, b, b, size - b, 0, b, b, size, size);
        gg.blit(tex, x, y + h - b, b, b, 0, size - b, b, b, size, size);
        gg.blit(tex, x + w - b, y + h - b, b, b, size - b, size - b, b, b, size, size);
        gg.blit(tex, x + b, y, iw, b, b, 0, mid, b, size, size);
        gg.blit(tex, x + b, y + h - b, iw, b, b, size - b, mid, b, size, size);
        gg.blit(tex, x, y + b, b, ih, 0, b, b, mid, size, size);
        gg.blit(tex, x + w - b, y + b, b, ih, size - b, b, b, mid, size, size);
        gg.blit(tex, x + b, y + b, iw, ih, b, b, mid, mid, size, size);
    }

    /** Nine-slices a sub-rectangle strip from AE2's {@code text_field.png} (1px left/right/bottom border, 3px top). */
    private static void nineSliceStrip(GuiGraphics gg, ResourceLocation tex, int x, int y, int w, int h,
                                       int u, int v, int sw, int sh, int texW, int texH) {
        int bL = 2, bR = 2, bT = 3, bB = 1;
        int midW = sw - bL - bR;
        int midH = sh - bT - bB;
        int iw = Math.max(0, w - bL - bR);
        int ih = Math.max(0, h - bT - bB);
        gg.blit(tex, x, y, bL, bT, u, v, bL, bT, texW, texH);
        gg.blit(tex, x + w - bR, y, bR, bT, u + sw - bR, v, bR, bT, texW, texH);
        gg.blit(tex, x, y + h - bB, bL, bB, u, v + sh - bB, bL, bB, texW, texH);
        gg.blit(tex, x + w - bR, y + h - bB, bR, bB, u + sw - bR, v + sh - bB, bR, bB, texW, texH);
        gg.blit(tex, x + bL, y, iw, bT, u + bL, v, midW, bT, texW, texH);
        gg.blit(tex, x + bL, y + h - bB, iw, bB, u + bL, v + sh - bB, midW, bB, texW, texH);
        gg.blit(tex, x, y + bT, bL, ih, u, v + bT, bL, midH, texW, texH);
        gg.blit(tex, x + w - bR, y + bT, bR, ih, u + sw - bR, v + bT, bR, midH, texW, texH);
        gg.blit(tex, x + bL, y + bT, iw, ih, u + bL, v + bT, midW, midH, texW, texH);
    }

    // ---- Resource sampling & WCAG contrast math --------------------------------------------------------------------

    private static JsonObject readPalette(ResourceManager rm) {
        var res = rm.getResource(AE2_PALETTE);
        if (res.isEmpty())
            return null;
        try (var in = new InputStreamReader(res.get().open(), StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(in).getAsJsonObject();
            return root.has("palette") ? root.getAsJsonObject("palette") : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Reads one opaque ARGB pixel from a loaded resource texture so contrast calculations use the real surface colour. */
    private static int sampleCenter(ResourceManager rm, ResourceLocation tex, int sx, int sy, int fallback) {
        var res = rm.getResource(tex);
        if (res.isEmpty())
            return fallback;
        try (var stream = res.get().open(); NativeImage img = NativeImage.read(stream)) {
            int px = Math.max(0, Math.min(img.getWidth() - 1, sx));
            int py = Math.max(0, Math.min(img.getHeight() - 1, sy));
            // NativeImage#getPixelRGBA returns ABGR in memory on little-endian systems.
            int abgr = img.getPixelRGBA(px, py);
            int a = (abgr >>> 24) & 0xFF;
            if (a < 128)
                return fallback;
            int r = abgr & 0xFF;
            int g = (abgr >>> 8) & 0xFF;
            int b = (abgr >>> 16) & 0xFF;
            return 0xFF000000 | (r << 16) | (g << 8) | b;
        } catch (IOException | RuntimeException e) {
            return fallback;
        }
    }

    private static int parseColor(JsonObject palette, String key, int fallback) {
        if (!palette.has(key))
            return fallback;
        String s = palette.get(key).getAsString().trim();
        if (s.startsWith("#"))
            s = s.substring(1);
        try {
            long v = Long.parseLong(s, 16);
            return (int) (s.length() <= 6 ? 0xFF000000L | v : v);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    static double relativeLuminance(int argb) {
        double r = linearize(((argb >> 16) & 0xFF) / 255.0);
        double g = linearize(((argb >> 8) & 0xFF) / 255.0);
        double b = linearize((argb & 0xFF) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double linearize(double c) {
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    static double contrastRatio(int fg, int bg) {
        double l1 = relativeLuminance(fg);
        double l2 = relativeLuminance(bg);
        double hi = Math.max(l1, l2);
        double lo = Math.min(l1, l2);
        return (hi + 0.05) / (lo + 0.05);
    }

    /** Nudges {@code fg} toward white or black (whichever has higher contrast against {@code bg}) until >= {@code minRatio}. */
    static int ensureContrast(int fg, int bg, double minRatio) {
        int base = 0xFF000000 | (fg & 0xFFFFFF);
        if (contrastRatio(base, bg) >= minRatio)
            return base;
        int pole = contrastRatio(0xFFFFFFFF, bg) >= contrastRatio(0xFF000000, bg) ? 0xFFFFFFFF : 0xFF000000;
        if (contrastRatio(pole, bg) < minRatio)
            return pole;
        double lo = 0.0;
        double hi = 1.0;
        for (int i = 0; i < 16; i++) {
            double mid = (lo + hi) * 0.5;
            if (contrastRatio(blend(base, pole, mid), bg) >= minRatio)
                hi = mid;
            else
                lo = mid;
        }
        return blend(base, pole, hi);
    }

    private static int blend(int a, int b, double t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = (int) Math.round(ar + (br - ar) * t);
        int g = (int) Math.round(ag + (bg - ag) * t);
        int bl = (int) Math.round(ab + (bb - ab) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    /** Diagnostic summary of every foreground/background contrast pair for the dev check report. */
    String contrastSummary() {
        return String.format(java.util.Locale.ROOT,
                "skin=%s mode=%s dark=%s | text=%.2f muted=%.2f error=%.2f | btn=%.2f hover=%.2f dis=%.2f | field=%.2f fieldDis=%.2f | pillOn=%.2f pillOff=%.2f",
                skin, mode, dark,
                contrastRatio(text, panelBg), contrastRatio(muted, panelBg), contrastRatio(error, panelBg),
                contrastRatio(btnText, btnBg), contrastRatio(btnHoverText, btnHoverBg), contrastRatio(btnDisabledText, btnDisabledBg),
                contrastRatio(fieldText, fieldBg), contrastRatio(fieldDisabledText, fieldDisabledBg),
                contrastRatio(pillOnText, pillOnBg), contrastRatio(pillOffText, pillOffBg));
    }
}
