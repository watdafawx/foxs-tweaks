package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramFonts;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Dev-only check of the simple hologram editor (simple mode of {@link HologramCreatorScreen}): start cards on a fresh
 * hologram, a sign from the Sign card, the bottom bar's looks/motion/All looks, + Add, the whole-hologram row, the switch
 * to Advanced and back, then save. Screenshots at GUI scale 2 and 3.
 *
 * <p>Run with {@code build.bat runHologramSimpleCheck} on rig. Report:
 * {@code run-hologram-simple/foxstweaks-hologram-simple-check.txt}.
 */
public final class HologramSimpleCheck {
    private static final Logger LOG = LogUtils.getLogger();

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;
    private static boolean worldRequested;
    private static int tick;
    private static int nextAt;
    private static int index;
    private static String hologramId = "";

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramSimpleCheck::onTick);
        scenarios();
    }

    private static String orderBefore = "";
    private static String attachFollow = "";

    private static String kinds() {
        return layers().stream().map(l -> l.kind() + ":" + l.id()).toList().toString();
    }

    private static HologramCreatorScreen creator() {
        return Minecraft.getInstance().screen instanceof HologramCreatorScreen c ? c : null;
    }

    private static List<HologramLayer> layers() {
        var c = creator();
        return c == null ? List.of() : c.editor().current().layers();
    }

    private static void click(String tooltip) {
        var c = creator();
        boolean ok = c != null && c.devClick(tooltip, 0);
        check("click " + tooltip, ok, "screen=" + Minecraft.getInstance().screen);
    }

    private static void shot(String name) {
        Minecraft mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), message -> {
        });
    }

    private static void guiScale(int scale) {
        Minecraft mc = Minecraft.getInstance();
        mc.options.guiScale().set(scale);
        mc.resizeDisplay();
    }

    private static void scenarios() {
        add(2, () -> {
            Minecraft mc = Minecraft.getInstance();
            try {
                mc.getWindow().setWindowed(1920, 1080);
            } catch (Throwable t) {
                LOG.warn("could not resize the window", t);
            }
            mc.resizeDisplay();
        });
        add(40, () -> onServer(player -> {
            player.serverLevel().setDayTime(6000);
            player.teleportTo(player.serverLevel(), 0.5, -60.0, 5.5, 180.0F, 0.0F);
            return null;
        }));
        add(20, () -> {
            onServer(player -> {
                player.server.getCommands().performPrefixedCommand(
                        player.createCommandSourceStack().withPermission(4), "foxstweaks hologram add minecraft:amethyst_block");
                return null;
            });
            hologramId = onServer(player -> {
                List<HologramSpec> all = Holograms.list(player.serverLevel());
                return all.isEmpty() ? "" : all.get(0).id();
            });
            check("hologram created", !hologramId.isEmpty(), "none");
        });
        // ---- editing an existing plain-block hologram must NOT show start cards ----
        add(10, () -> {
            guiScale(2);
            edit();
        });
        add(10, () -> {
            var c = creator();
            check("re-editing an existing plain block skips start cards", c != null && !c.devStartOpen(),
                    String.valueOf(Minecraft.getInstance().screen));
            if (c != null)
                c.onClose();
        });
        add(4, HologramSimpleCheck::editFresh);

        // ---- start cards on a fresh hologram ----
        add(10, () -> {
            var c = creator();
            check("edit opens the simple editor with start cards", c != null && c.devStartOpen(),
                    String.valueOf(Minecraft.getInstance().screen));
        });
        add(4, () -> shot("simple-s2-start.png"));
        add(2, () -> guiScale(3));
        add(8, () -> shot("simple-s3-start.png"));
        add(2, () -> guiScale(2));
        add(6, () -> click("Start: Sign"));
        add(6, () -> {
            var l = layers();
            check("Sign card replaces the block with one text part",
                    l.size() == 1 && l.get(0).kind() == HologramLayer.Kind.TEXT, l.toString());
            var c = creator();
            check("start cards closed", c != null && !c.devStartOpen(), "still open");
        });
        add(10, () -> shot("simple-s2-sign.png"));

        // ---- the bottom bar ----
        add(4, () -> click("Style: neon"));
        add(4, () -> check("look applied", "neon".equals(layers().get(0).props().get("pre")), layers().get(0).props().toString()));
        add(2, () -> click("Motion: Scroll"));
        add(4, () -> check("motion scroll", "left".equals(layers().get(0).props().get("scroll")), layers().get(0).props().toString()));
        add(10, () -> shot("simple-s2-neon-scroll.png"));
        add(2, () -> click("Motion: Still"));
        add(2, () -> click("All styles"));
        add(8, () -> {
            var c = creator();
            check("All looks opens the side panel", c != null && c.devSide().equals("looks"), c == null ? "no screen" : c.devSide());
            int w = Minecraft.getInstance().getWindow().getGuiScaledWidth();
            check("looks panel leaves the middle free", c != null && c.devSideX() > w * 6 / 10, "x=" + (c == null ? -1 : c.devSideX()) + " w=" + w);
            shot("simple-s2-all-looks.png");
        });
        add(2, () -> click("Style tile: station"));
        add(4, () -> check("station look applied", "station".equals(layers().get(0).props().get("pre"))
                && "g:Playfair Display".equals(layers().get(0).props().get("font")), layers().get(0).props().toString()));
        until(400, () -> !HologramFonts.pending("g:Playfair Display"), () -> {
            check("Google font downloads", "ok".equals(HologramFonts.status("g:Playfair Display")),
                    HologramFonts.status("g:Playfair Display"));
        });
        add(10, () -> shot("simple-s2-station.png"));
        add(2, () -> guiScale(3));
        add(8, () -> shot("simple-s3-all-looks.png"));
        add(2, () -> guiScale(2));
        add(2, () -> click("Style: cafe"));
        add(2, () -> click("All styles"));
        add(4, () -> check("All looks closes", creator() != null && creator().devSide().isEmpty(), creator() == null ? "" : creator().devSide()));

        // ---- the fonts panel ----
        add(2, () -> click("More fonts"));
        add(6, () -> check("More opens the fonts panel", creator() != null && creator().devSide().equals("fonts"),
                creator() == null ? "" : creator().devSide()));
        until(400, () -> HologramFonts.catalog() != null || !HologramFonts.catalogError().isEmpty(), () ->
                check("Google Fonts list loads", HologramFonts.catalog() != null && HologramFonts.catalog().size() > 500,
                        HologramFonts.catalogError()));
        add(4, () -> shot("simple-s2-fonts-google.png"));
        add(2, () -> creator().devFontSearch("Oswald"));
        add(4, () -> click("Font: Oswald ("));
        add(4, () -> check("Google font picked", "g:Oswald".equals(layers().get(0).props().get("font"))
                && "sans".equals(layers().get(0).props().get("fontf")), layers().get(0).props().toString()));
        until(400, () -> !HologramFonts.pending("g:Oswald"), () ->
                check("Oswald downloads", "ok".equals(HologramFonts.status("g:Oswald")), HologramFonts.status("g:Oswald")));
        add(10, () -> shot("simple-s2-fonts-oswald.png"));
        add(2, () -> click("Font source: This PC"));
        add(2, () -> creator().devFontSearch("Arial"));
        add(6, () -> shot("simple-s2-fonts-pc.png"));
        add(2, () -> click("Font: Arial ("));
        add(4, () -> check("installed font picked", "sys:Arial".equals(layers().get(0).props().get("font")),
                layers().get(0).props().toString()));
        // favourites and recent ("Mine"), names written in their own font
        add(2, () -> creator().devFontSearch(""));
        add(2, () -> click("Font source: Mine"));
        add(4, () -> {
            check("picked fonts are listed as recent", HologramFonts.recent().contains("sys:Arial")
                    && HologramFonts.recent().contains("g:Oswald"), HologramFonts.recent().toString());
            check("font names drawn in their own font", HologramFonts.nameTexture("g:Oswald") != null
                    && HologramFonts.nameTexture("sys:Arial") != null, "oswald=" + HologramFonts.nameTexture("g:Oswald"));
            boolean was = HologramFonts.isFavourite("g:Oswald");
            boolean ok = creator().devClick("Font: Oswald (", 1);
            check("right-click stars a font", ok && HologramFonts.isFavourite("g:Oswald") != was,
                    "ok=" + ok + " fav=" + HologramFonts.isFavourite("g:Oswald"));
            if (!HologramFonts.isFavourite("g:Oswald"))
                HologramFonts.toggleFavourite("g:Oswald");
        });
        add(6, () -> {
            check("star shows in the row tooltip", creator().devHasTooltip("Font: Oswald (favourite"), "");
            shot("simple-s2-fonts-mine.png");
        });
        add(2, () -> click("Font: Oswald ("));
        add(4, () -> check("a Mine row picks the font", "g:Oswald".equals(layers().get(0).props().get("font")),
                layers().get(0).props().toString()));
        add(2, () -> click("Font source: Files"));
        add(6, () -> shot("simple-s2-fonts-files.png"));
        add(2, () -> guiScale(3));
        add(8, () -> shot("simple-s3-fonts.png"));
        add(2, () -> guiScale(2));
        add(2, () -> click("Font source: Google"));
        add(2, () -> creator().devFontSearch(""));
        add(2, () -> click("Close (Esc)"));
        add(4, () -> check("fonts panel closes", creator() != null && creator().devSide().isEmpty(), creator() == null ? "" : creator().devSide()));

        // ---- colour one word: select it, press a swatch ----
        String[] before = { "" };
        add(2, () -> {
            before[0] = layers().get(0).id();
            creator().devSelectText(0, Math.min(5, before[0].length()));
        });
        add(3, () -> {
            check("the colour row turns into Word", creator().devHasTooltip("Word: #FF3030"), "");
            click("Word: #FF3030");
        });
        add(4, () -> {
            String id = layers().get(0).id(), b = before[0];
            String want = "[c=FF3030]" + b.substring(0, Math.min(5, b.length())) + "[/c]" + b.substring(Math.min(5, b.length()));
            check("selected word gets a colour tag", id.equals(want), id + " (want " + want + ")");
        });
        add(8, () -> {
            check("the field shows the words, not the code", creator().devFieldText().equals(before[0]), creator().devFieldText());
            shot("simple-s2-word-colour.png");
            creator().devTypeText(2, "xy");
        });
        add(2, () -> {
            String id = layers().get(0).id();
            check("typing inside the word keeps its colour", id.startsWith("[c=FF3030]" + before[0].substring(0, 2) + "xy" + before[0].substring(2, 4)), id);
            creator().devTypeText(creator().devFieldText().length(), "\nz");
        });
        add(2, () -> {
            String id = layers().get(0).id();
            check("Enter starts a new line", id.endsWith("\\nz") && creator().devFieldText().endsWith("\u21B5z"), id + " shown " + creator().devFieldText());
            click("Codes:");
        });
        add(4, () -> {
            check("Codes shows the stored text", creator().devFieldText().equals(layers().get(0).id()), creator().devFieldText());
            click("Codes:");
        });
        add(4, () -> {
            check("and back to the words", !creator().devFieldText().contains("["), creator().devFieldText());
            creator().devTheme(io.github.watdafawx.foxui.GuiKitTheme.Mode.LIGHT);
        });
        add(8, () -> {
            shot("simple-s2-light.png");
            creator().devTheme(io.github.watdafawx.foxui.GuiKitTheme.Mode.AUTO);
        });
        add(4, () -> creator().editor().undo());
        add(4, () -> {
            if (!layers().get(0).id().equals(before[0]))
                creator().editor().undo();
        });
        add(4, () -> check("undo removes the word colour", layers().get(0).id().equals(before[0]), layers().get(0).id()));

        // ---- font row and the All settings drawer ----
        add(4, () -> {
            before[0] = layers().get(0).props().getOrDefault("font", "sans");
            click("Font: previous");
        });
        add(4, () -> {
            check("font ◂ changes the font", !before[0].equals(layers().get(0).props().getOrDefault("font", "sans")),
                    layers().get(0).props().toString());
            click("Font: next");
        });
        // A custom font (g:/sys:/file:) is outside the built-in cycle: ◂ goes to the last built-in, ▸ then wraps to the first (mc).
        add(4, () -> {
            String want = before[0].contains(":") ? "mc" : before[0];
            check("font ▸ steps back", want.equals(layers().get(0).props().getOrDefault("font", "sans")),
                    want + " vs " + layers().get(0).props());
        });
        add(8, () -> shot("simple-s2-font.png"));
        add(2, () -> HologramCreatorScreen.devDrawer(true)); // flat drawer in this check: no tab rail to click
        add(6, () -> check("the drawer opens", HologramCreatorScreen.devDrawerOpen(), "closed"));
        add(8, () -> shot("simple-s2-drawer.png"));
        add(2, () -> click("Tab: Board"));
        add(8, () -> shot("simple-s2-drawer-board.png"));
        add(2, () -> click("Tab: Letters"));
        add(8, () -> shot("simple-s2-drawer-letters.png"));
        add(2, () -> click("Tab: Motion"));
        add(4, () -> click("Effect: flicker"));
        add(4, () -> check("drawer control changes the part", "flicker".equals(layers().get(0).props().get("fx")),
                layers().get(0).props().toString()));
        add(8, () -> shot("simple-s2-drawer-motion.png"));
        add(2, () -> guiScale(3));
        add(8, () -> shot("simple-s3-drawer.png"));
        add(2, () -> guiScale(2));
        add(2, () -> click("Close all settings"));
        add(4, () -> check("drawer closes", !HologramCreatorScreen.devDrawerOpen(), "open"));

        // ---- + Add a magic circle ----
        add(4, () -> click("Add a part"));
        add(6, () -> shot("simple-s2-add.png"));
        add(4, () -> click("Start: Magic circle"));
        add(6, () -> {
            var l = layers();
            check("+ Add adds a second part", l.size() == 2 && l.get(1).kind() == HologramLayer.Kind.CIRCLE, l.toString());
        });
        add(8, () -> shot("simple-s2-circle.png"));
        add(2, () -> check("drag Height", creator() != null && creator().devDrag("Height:", 0.85), "no slider"));
        add(4, () -> check("Height stretches only Y", layers().get(1).stretchY() > 2.0F && layers().get(1).stretchX() == 1.0F,
                layers().get(1).stretchX() + "/" + layers().get(1).stretchY()));
        add(2, () -> HologramCreatorScreen.devDrawer(true));
        add(8, () -> shot("simple-s2-circle-drawer.png"));
        add(2, () -> HologramCreatorScreen.devDrawer(false));
        add(2, () -> click("Add a part"));
        add(4, () -> click("Start: Particle swirl"));
        add(6, () -> check("Particle swirl adds an FX part", layers().size() == 3 && layers().get(2).kind() == HologramLayer.Kind.FX,
                layers().toString()));
        add(8, () -> shot("simple-s2-swirl.png"));
        // Game particle: Height must stretch its emission area (a chimney smoke column), not just block layers.
        add(2, () -> creator().editor().devAddLayer(HologramLayer.Kind.PARTICLE, "minecraft:campfire_cosy_smoke"));
        add(4, () -> check("particle part has a Height slider", creator() != null && creator().devDrag("Height:", 0.85), "no slider"));
        add(4, () -> check("particle Height stretches only Y", layers().size() == 4 && layers().get(3).stretchY() > 2.0F
                && layers().get(3).stretchX() == 1.0F, layers().size() + " " + (layers().size() > 3 ? layers().get(3).stretchY() : -1)));
        add(2, () -> HologramCreatorScreen.devDrawer(true));
        add(30, () -> shot("simple-s2-particle-column.png"));
        add(2, () -> HologramCreatorScreen.devDrawer(false));
        add(2, () -> click("Part: Whole hologram"));
        add(8, () -> shot("simple-s2-everything.png"));
        // ---- attach to the player from the Everything bar ----
        add(2, () -> click("Attach to me"));
        add(4, () -> {
            var c = creator();
            var a = c == null ? null : c.editor().current().attach();
            check("Attach to me attaches to the player", a != null
                    && a.playerUuid().equals(Minecraft.getInstance().player.getUUID()), String.valueOf(a));
            attachFollow = a == null ? "" : a.follow().name();
        });
        add(2, () -> click("Follow Position"));
        add(4, () -> {
            var c = creator();
            var a = c == null ? null : c.editor().current().attach();
            check("Bone chip cycles the followed bone", a != null && !a.follow().name().equals(attachFollow),
                    attachFollow + " -> " + (a == null ? "null" : a.follow().name()));
        });
        add(8, () -> shot("simple-s2-attached.png"));
        add(2, () -> guiScale(3));
        add(8, () -> shot("simple-s3-everything.png"));
        add(2, () -> click("Part: Caf"));
        add(8, () -> shot("simple-s3-text.png"));
        add(2, () -> guiScale(2));

        // ---- part actions: duplicate, reorder, hide, solo, remove ----
        add(2, () -> click("Part: Caf"));
        add(4, () -> click("Duplicate part"));
        add(4, () -> check("duplicate adds a second text part", layers().size() == 5
                && layers().stream().filter(l -> l.kind() == HologramLayer.Kind.TEXT).count() == 2, layers().toString()));
        add(2, () -> {
            orderBefore = kinds();
            click("Part down");
        });
        add(4, () -> check("Part down reorders", !kinds().equals(orderBefore), orderBefore + " -> " + kinds()));
        add(2, () -> click("Hide part"));
        add(4, () -> check("Hide part hides one part", layers().stream().filter(l -> !l.visible()).count() == 1, layers().toString()));
        add(8, () -> shot("simple-s2-part-hidden.png"));
        add(2, () -> click("Show part again"));
        add(4, () -> check("Show part again", layers().stream().allMatch(HologramLayer::visible), layers().toString()));
        add(2, () -> click("Solo: show only"));
        add(8, () -> shot("simple-s2-part-solo.png"));
        add(2, () -> click("Solo off"));
        add(2, () -> click("Remove part"));
        add(4, () -> check("Remove part removes the copy", layers().size() == 4, layers().toString()));

        // ---- save ----
        add(4, () -> click("Save and close"));
        add(10, () -> {
            int n = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst().map(s -> s.layers().size()).orElse(-1));
            check("server has the four parts", n == 4, "layers=" + n);
            float sy = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst().map(s -> s.layers().get(1).stretchY()).orElse(-1.0F));
            check("server kept the height stretch", sy > 2.0F, "stretchY=" + sy);
            boolean attached = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst()
                    .map(s -> s.attach() != null && s.attach().playerUuid().equals(player.getUUID())).orElse(false));
            check("server stored the hologram as attached to the player", attached, "not attached");
        });

        // ---- delete the whole hologram from the simple top bar (two clicks) ----
        add(2, HologramSimpleCheck::edit);
        add(10, () -> check("editor reopened in simple", creator() != null && !layers().isEmpty(), "no creator"));
        add(2, () -> click("Delete this hologram"));
        add(4, () -> {
            boolean stillThere = onServer(player -> Holograms.list(player.serverLevel()).stream().anyMatch(s -> s.id().equals(hologramId)));
            check("one click does not delete", stillThere, "gone after one click");
            shot("simple-s2-delete-armed.png");
        });
        add(2, () -> click("Click again to delete"));
        add(10, () -> {
            boolean stillThere = onServer(player -> Holograms.list(player.serverLevel()).stream().anyMatch(s -> s.id().equals(hologramId)));
            check("second click deletes the hologram", !stillThere, "still on the server");
        });

        // ---- edit camera never starts inside blocks ----
        // A 2-high corridor, hologram against its north wall, player further south: the old fixed spot
        // (4.6 blocks back, 1.3 up) sat inside the ceiling. A one-block shaft leaves no spot at all.
        add(4, () -> onServer(player -> {
            var src = player.createCommandSourceStack().withPermission(4);
            var cmds = player.server.getCommands();
            cmds.performPrefixedCommand(src, "fill -3 -61 0 3 -58 12 minecraft:stone hollow");
            cmds.performPrefixedCommand(src, "fill 20 -61 20 22 -57 22 minecraft:stone hollow");
            return null;
        }));
        add(20, () -> {
            Minecraft mc = Minecraft.getInstance();
            var center = new net.minecraft.world.phys.Vec3(0.5, -59.0, 1.6);
            var naive = center.add(0.0, 0.0, 4.6).add(0.0, 4.6 * 0.28, 0.0);
            check("corridor: old fixed spot was inside a block",
                    !mc.level.noCollision(new net.minecraft.world.phys.AABB(naive, naive).inflate(0.2)), naive.toString());
            dev.watdafawx.foxstweaks.client.HologramCamera.frame(center, 1.0F);
            var pos = dev.watdafawx.foxstweaks.client.HologramCamera.pos();
            check("corridor: camera starts in open air",
                    mc.level.noCollision(new net.minecraft.world.phys.AABB(pos, pos).inflate(0.2)), pos.toString());
            var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(center, pos,
                    net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
            check("corridor: camera sees the hologram",
                    hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS, hit.getLocation().toString());
            check("corridor: camera is on the player's side", pos.z > center.z + 1.4, pos.toString());
            check("corridor: camera avoids the player's body",
                    !mc.player.getBoundingBox().inflate(0.2).contains(pos), pos.toString());

            // Center embedded inside the corridor floor/wall (e.g. lowered scaled PixelFX): must step out into open
            // air rather than clipping at distance 0 and falling back to the player's eye.
            var embedded = new net.minecraft.world.phys.Vec3(0.5, -60.6, 0.5);
            dev.watdafawx.foxstweaks.client.HologramCamera.frame(embedded, 4.0F);
            var embPos = dev.watdafawx.foxstweaks.client.HologramCamera.pos();
            check("embedded: camera starts in open air",
                    mc.level.noCollision(new net.minecraft.world.phys.AABB(embPos, embPos).inflate(0.2)), embPos.toString());
            check("embedded: camera avoids the player's body",
                    !mc.player.getBoundingBox().inflate(0.2).contains(embPos), embPos.toString());

            var shaft = new net.minecraft.world.phys.Vec3(21.5, -59.0, 21.5);
            dev.watdafawx.foxstweaks.client.HologramCamera.frame(shaft, 1.0F);
            var fallback = dev.watdafawx.foxstweaks.client.HologramCamera.pos();
            check("shaft: no clear spot falls back to the player's eye",
                    fallback.distanceTo(mc.player.getEyePosition()) < 1.0E-3, fallback.toString());

            // ---- Copy/paste part state & off-grid createAt ----
            var styled = HologramLayer.block("minecraft:glass", java.util.Map.of("_ft_tex", "slice"),
                    new net.minecraft.nbt.CompoundTag())
                    .withScale(1.5F).withStretch(0.3F, 1.0F, 0.25F).withRotation(45.0F, 10.0F, 0.0F)
                    .withFullbright(true).withOffset(2.0F, 3.0F, 4.0F);
            var target = HologramLayer.block("minecraft:oak_planks", java.util.Map.of(),
                    new net.minecraft.nbt.CompoundTag()).withOffset(0.5F, 0.25F, -0.5F);
            var applied = target.withStyleFrom(styled);
            check("paste state keeps target block id and position",
                    "minecraft:oak_planks".equals(applied.id()) && Math.abs(applied.offsetX() - 0.5F) < 1.0E-4F
                            && Math.abs(applied.offsetY() - 0.25F) < 1.0E-4F,
                    applied.id() + " off=" + applied.offsetX() + "," + applied.offsetY());
            check("paste state copies size, stretch, rotation, glow and edges",
                    Math.abs(applied.scale() - 1.5F) < 1.0E-4F && Math.abs(applied.stretchX() - 0.3F) < 1.0E-4F
                            && Math.abs(applied.stretchZ() - 0.25F) < 1.0E-4F && Math.abs(applied.yaw() - 45.0F) < 1.0E-4F
                            && applied.fullbright() && "slice".equals(applied.props().get("_ft_tex")),
                    "scale=" + applied.scale() + " stretch=" + applied.stretchX() + "," + applied.stretchZ()
                            + " tex=" + applied.props().get("_ft_tex"));
            var slabHolo = onServer(player -> Holograms.createAt(player.serverLevel(),
                    new net.minecraft.core.BlockPos(5, -60, 5), 0.125F, 0.5F, -0.125F,
                    net.minecraft.world.level.block.Blocks.LANTERN.defaultBlockState(), null, player));
            check("createAt stores off-grid slab surface offsets",
                    slabHolo != null && Math.abs(slabHolo.offsetY() - 0.5F) < 1.0E-4F
                            && Math.abs(slabHolo.offsetX() - 0.125F) < 1.0E-4F,
                    String.valueOf(slabHolo));
        });
        add(2, HologramSimpleCheck::finish);
    }

    private static void edit() {
        onServer(player -> {
            player.server.getCommands().performPrefixedCommand(
                    player.createCommandSourceStack().withPermission(4), "foxstweaks hologram edit " + hologramId);
            return null;
        });
    }

    private static void editFresh() {
        onServer(player -> {
            HologramSpec spec = Holograms.get(player.serverLevel(), hologramId);
            if (spec != null)
                dev.watdafawx.foxstweaks.hologram.HologramNetwork.openEditor(player, spec, true);
            return null;
        });
    }

    private static void finish() {
        log("RESULT " + (failures == 0 ? "PASS" : "FAIL (" + failures + ")"));
        try {
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-simple-check.txt"), REPORT);
        } catch (IOException e) {
            LOG.error("could not write the report", e);
        }
        Minecraft.getInstance().stop();
    }

    private static void add(int waitTicks, Runnable run) {
        STEPS.add(new Step(waitTicks, run));
    }

    /** Polls {@code cond} every 2 ticks and runs {@code run} as soon as it holds, or after {@code maxTicks} regardless. */
    private static void until(int maxTicks, java.util.function.BooleanSupplier cond, Runnable run) {
        int[] left = { maxTicks };
        STEPS.add(new Step(2, () -> {
            if (!cond.getAsBoolean() && (left[0] -= 2) > 0) {
                index--; // run this step again in 2 ticks
                return;
            }
            run.run();
        }));
    }

    private static <T> T onServer(Function<ServerPlayer, T> fn) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        return server.submit(() -> fn.apply(server.getPlayerList().getPlayer(mc.player.getUUID()))).join();
    }

    private static void log(String line) {
        LOG.info("HologramSimpleCheck {}", line);
        REPORT.add(line);
    }

    private static void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;
        log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : "  -> " + detail));
    }

    private static void onTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);

        if (!worldRequested && mc.getOverlay() == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            worldRequested = true;
            createWorld(mc);
        }
        if (mc.player == null || mc.getSingleplayerServer() == null || index >= STEPS.size())
            return;

        tick++;
        if (nextAt == 0)
            nextAt = tick + STEPS.get(0).waitTicks;
        if (tick < nextAt)
            return;

        var step = STEPS.get(index++);
        try {
            step.run.run();
        } catch (Throwable t) {
            LOG.error("HologramSimpleCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-simplecheck";
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(world);
        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            } catch (IOException ignored) {
            }
        }
        var settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                        .value().createWorldDimensions(),
                new TitleScreen());
    }

    private HologramSimpleCheck() {
    }
}
