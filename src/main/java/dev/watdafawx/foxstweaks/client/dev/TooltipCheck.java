package dev.watdafawx.foxstweaks.client.dev;

import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import org.lwjgl.glfw.GLFW;
import dev.watdafawx.foxstweaks.client.*;
import dev.watdafawx.foxstweaks.client.datawb.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Scratch-world real UI / packet / file / native tooltip check; no optional mods. */
public final class TooltipCheck {
    private static final List<Consumer<Minecraft>> steps = new ArrayList<>();
    private static final List<String> report = new ArrayList<>();
    private static int index, ticks, failures;
    private static boolean started;
    private static DataWorkbenchScreen screen() { return (DataWorkbenchScreen)Minecraft.getInstance().screen; }
    private static void click(String label) {
        var s = screen();
        var b = s.children().stream().filter(c -> c instanceof Button w && w.getMessage().getString().equals(label)).map(c -> (Button)c).findFirst().orElseThrow();
        if (!b.active) throw new IllegalStateException("Disabled " + label);
        s.mouseClicked(b.getX() + 2, b.getY() + 2, 0); s.mouseReleased(b.getX() + 2, b.getY() + 2, 0);
    }
    private static void lines(String text) {
        screen().children().stream().filter(c -> c instanceof MultiLineEditBox).map(c -> (MultiLineEditBox)c).findFirst().orElseThrow().setValue(text);
    }
    private static List<net.minecraft.network.chat.Component> tooltip() {
        var mc = Minecraft.getInstance();
        return new ItemStack(Items.OAK_LOG).getTooltipLines(Item.TooltipContext.of(mc.level), mc.player, TooltipFlag.NORMAL);
    }
    private static boolean has(String text) { return tooltip().stream().anyMatch(c -> c.getString().equals(text)); }
    private static void check(String name, boolean ok) { report.add((ok ? "PASS " : "FAIL ") + name); if (!ok) failures++; }
    private static void shot(Minecraft mc, String name) { Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), c -> {}); }
    public static void install() {
        // These checks drive the game's GUI scale; the workbench's own default is Auto.
        dev.watdafawx.foxstweaks.client.DataWorkbenchPrefs.setGuiScale(0);
        DataWorkbenchPrefs.setGuiScale(0);
        Minecraft.getInstance().getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
        steps.add(mc -> { mc.getWindow().setWindowed(1920, 1080); mc.setScreen(new DataWorkbenchScreen(new ItemStack(Items.OAK_LOG), null)); screen().devTab(9); });
        steps.add(mc -> {
            check("header prefills item", screen().devBox("Item id or #tag").getValue().equals("minecraft:oak_log"));
            lines("&a&lUnder name\nHide me"); click("At end");
            check("unsaved live preview", TooltipPanel.active().preview().get(1).getString().equals("Under name") && !has("Under name"));
            click("Save");
        });
        steps.add(mc -> {
            check("id saved and synced native tooltip", has("Under name") && has("Hide me") && tooltip().get(1).getString().equals("Under name"));
            var styled = tooltip().get(1).getSiblings().getFirst().getStyle();
            check("colour and bold", styled.isBold() && styled.getColor() != null && styled.getColor().getValue() == 0x55FF55);
            check("server config file", readFile(mc).contains("minecraft:oak_log"));
            screen().devBox("Item id or #tag").setValue("#minecraft:logs"); lines("&oTag line"); click("Under name"); click("Save");
        });
        steps.add(mc -> {
            check("tag saved and renamed old rule", has("Tag line") && !has("Under name") && readFile(mc).contains("#minecraft:logs"));
            click("Use picked item"); lines("Id line"); screen().devBox("Hide lines containing text").setValue("Tag line"); click("Save");
        });
        steps.add(mc -> {
            check("hide matched text", has("Id line") && !has("Tag line"));
            click("Add lines"); lines("Replacement"); click("Save");
        });
        steps.add(mc -> {
            check("replace description preserves name", tooltip().size() == 2 && tooltip().getFirst().getString().equals("Oak Log") && has("Replacement"));
            click("Always"); lines("Shift text"); click("Save");
        });
        steps.add(mc -> {
            check("shift rule hidden without shift", !has("Shift text") && has("Tag line"));
            try {
                GLFW.glfwFocusWindow(mc.getWindow().getWindow());
                shiftKey(false);
            } catch (Exception ex) { throw new RuntimeException(ex); }
        });
        steps.add(mc -> {
            try { check("native tooltip while Shift held", Screen.hasShiftDown() && tooltip().size() == 2 && has("Shift text")); }
            finally {
                try { shiftKey(true); }
                catch (Exception ex) { throw new RuntimeException(ex); }
            }
            click("Delete");
        });
        steps.add(mc -> {
            check("delete item restores tag", has("Tag line") && !has("Shift text"));
            click("Browse rules");
            screen().devBox("Search rules").setValue("logs");
        });
        steps.add(mc -> {
            // Click first visible saved rule in the real browser.
            var search = screen().devBox("Search rules");
            screen().mouseClicked(search.getX() + 10, search.getY() + 28, 0);
            check("browse and search opens tag", screen().devBox("Item id or #tag").getValue().equals("#minecraft:logs"));
        });
        for (int scale : new int[]{2, 3, 4}) {
            steps.add(mc -> { mc.options.guiScale().set(scale); mc.resizeDisplay(); });
            steps.add(mc -> {
                var widgets = screen().children().stream().filter(c -> c instanceof AbstractWidget).map(c -> (AbstractWidget)c).toList();
                check("gui " + scale + " widgets fit screen", widgets.stream().allMatch(w -> w.getY() >= 0 && w.getY() + w.getHeight() <= screen().height));
                shot(mc, "tooltip-gui" + scale);
            });
        }
        steps.add(mc -> click("Delete"));
        steps.add(mc -> { check("delete tag restores native tooltip", tooltip().size() == 1 && !has("Tag line") && readFile(mc).equals("[]")); finish(mc); });
        NeoForge.EVENT_BUS.addListener(TooltipCheck::tick);
    }
    private static void shiftKey(boolean release) {
        // Win32 input on rig; AWT is headless in Minecraft even with a real GLFW window.
        com.sun.jna.NativeLibrary.getInstance("user32").getFunction("keybd_event").invokeVoid(
            new Object[]{(byte)0xA0, (byte)0x2A, release ? 2 : 0, new com.sun.jna.NativeLong(0)});
    }
    private static String readFile(Minecraft mc) {
        try { return Files.readString(mc.gameDirectory.toPath().resolve("config/foxstweaks-tooltips.json")); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private static void tick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);
        if (!started && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            started = true;
            String world = "tooltip-check-" + System.currentTimeMillis();
            var settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(0L, false, false),
                a -> a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), new TitleScreen());
        }
        if (mc.player == null || mc.getSingleplayerServer() == null || index >= steps.size() || ++ticks < 30) return;
        ticks = 0;
        try { steps.get(index++).accept(mc); }
        catch (Throwable ex) { check("step " + index + " " + ex, false); finish(mc); index = steps.size(); }
    }
    private static void finish(Minecraft mc) {
        report.add(failures == 0 ? "done: ALL PASS" : "done: " + failures + " FAILURE(S)");
        try { Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-tooltip-check.txt"), report); }
        catch (Exception e) { throw new RuntimeException(e); }
        mc.stop();
    }
}
