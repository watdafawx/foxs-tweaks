package dev.watdafawx.foxstweaks.client.dev;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.infuser.InfuserMenuAccess;
import dev.watdafawx.foxstweaks.infuser.InfuserScreenAccess;
import dev.watdafawx.foxstweaks.infuser.InfuserSyncState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev-only check of the Enchanting Infuser x Apothic Enchanting integration and the Mekanism tool fix. Run on rig by
 * {@code build.bat runInfuserCheck} (EMI), {@code runInfuserJeiCheck} (JEI), {@code runInfuserBareCheck} (Infuser
 * without Apothic) and {@code runInfuserNoEiCheck} (Apothic + Mekanism without the Infuser); each has its own game dir
 * and mods (see build.gradle). Flat survival world, an Infuser on 15 vanilla bookshelves opened with a real right-click.
 * Everything Apothic lives in {@link InfuserCheckApoth}, the viewers in {@link InfuserCheckEmi} / {@link InfuserCheckJei},
 * so the bare and no-Infuser runs never load those classes. Writes {@code foxstweaks-infuser-check.txt} + screenshots,
 * then quits.
 */
public final class InfuserCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final List<String> REPORT = new ArrayList<>();
    static final List<Consumer<Minecraft>> STEPS = new ArrayList<>();
    static String mode = "emi";
    static BlockPos pos;
    private static int failures;
    private static boolean worldRequested;
    private static int index;
    private static int wait = 80;

    public static void install(String which) {
        mode = which;
        NeoForge.EVENT_BUS.addListener(InfuserCheck::onTick);
        boolean infuser = ModList.get().isLoaded("enchantinginfuser");
        boolean apoth = ModList.get().isLoaded("apothic_enchanting");
        log("mode " + mode + ": infuser=" + infuser + " apothic=" + apoth + " mekanism=" + ModList.get().isLoaded("mekanism")
                + " emi=" + ModList.get().isLoaded("emi") + " jei=" + ModList.get().isLoaded("jei"));

        STEPS.add(InfuserCheck::setup);
        if (infuser) {
            STEPS.add(InfuserCheck::open);
            STEPS.add(InfuserCheck::opened);
            STEPS.add(InfuserCheck::plainPut);
            STEPS.add(InfuserCheck::plainList);
            STEPS.add(InfuserCheck::plainResized);
            STEPS.add(InfuserCheck::plainEnchant);
            if (apoth)
                InfuserCheckApoth.addSteps();
        } else {
            STEPS.add(mc -> check("world loads without the Infuser (its mixins are skipped)", mc.player != null, "no player"));
        }
        if (ModList.get().isLoaded("mekanism"))
            STEPS.add(InfuserCheck::mekanism);
        STEPS.add(InfuserCheck::finish);
    }

    // ---- generic steps ----

    private static void setup(Minecraft mc) {
        server(mc, p -> {
            var level = p.serverLevel();
            p.setGameMode(GameType.SURVIVAL);
            p.getInventory().clearContent();
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, 0, 0);
            pos = new BlockPos(0, y, 0);
            for (var o : EnchantingTableBlock.BOOKSHELF_OFFSETS)
                level.setBlockAndUpdate(pos.offset(o), Blocks.AIR.defaultBlockState());
            int n = 0;
            for (var o : EnchantingTableBlock.BOOKSHELF_OFFSETS) {
                if (n >= 15)
                    break;
                level.setBlockAndUpdate(pos.offset(o), Blocks.BOOKSHELF.defaultBlockState());
                n++;
            }
            var infuser = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("enchantinginfuser", "advanced_enchanting_infuser"));
            if (infuser == Blocks.AIR)
                infuser = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("enchantinginfuser", "enchanting_infuser"));
            if (infuser != Blocks.AIR)
                level.setBlockAndUpdate(pos, infuser.defaultBlockState());
            p.teleportTo(level, pos.getX() + 0.5, y, pos.getZ() - 2.5, 0, 30);
            p.setExperienceLevels(30);
            log("infuser at " + pos + " with " + n + " bookshelves");
        });
    }

    private static void open(Minecraft mc) {
        mc.player.setYRot(0);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
    }

    private static void opened(Minecraft mc) {
        var screen = screen(mc);
        check("right-click opens the Infuser screen", screen != null, "screen " + mc.screen);
        if (screen == null)
            throw new IllegalStateException("no infuser screen");
        check("Infuser screen has our duck interface", screen instanceof InfuserScreenAccess, screen.getClass().getName());
        check("Infuser menu has our duck interface", screen.getMenu() instanceof InfuserMenuAccess, screen.getMenu().getClass().getName());
        var sync = InfuserSyncState.get(screen.getMenu().containerId);
        if (!ModList.get().isLoaded("apothic_enchanting")) {
            check("no Apothic -> no sync, no infusion UI", sync == null, "got " + sync);
            check("no Apothic -> no infusion tab", screen.children().stream().noneMatch(c -> c.getClass().getName().contains("TabButton")), "tab button present");
        }
        shot("infuser-1-open-enchant-mode");
    }

    private static void plainPut(Minecraft mc) {
        server(mc, p -> {
            var menu = (InfuserMenuAccess) p.containerMenu;
            menu.foxstweaks$container().setItem(0, new ItemStack(Items.DIAMOND_PICKAXE));
            syncSlots(p);
            ((AbstractContainerMenu) menu).slotsChanged(menu.foxstweaks$container());
        });
    }

    private static void plainList(Minecraft mc) {
        var screen = screen(mc);
        var client = allEnchantments(screen.getMenu());
        check("client enchantment list for a diamond pickaxe is non-empty", !client.isEmpty(), "empty");
        check("list widget shows entries", listSize(screen) > 0, "list size " + listSize(screen));
        // A recipe viewer closes and re-inits the screen; the Infuser itself only fills the list on its network message.
        screen.resize(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
    }

    private static void plainResized(Minecraft mc) {
        var screen = screen(mc);
        check("list survives a screen re-init (returning from a recipe viewer)", listSize(screen) > 0, "list size " + listSize(screen));
        shot("infuser-2-plain-list");
    }

    private static void plainEnchant(Minecraft mc) {
        server(mc, p -> {
            var menu = p.containerMenu;
            var eff = p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.EFFICIENCY);
            var server = allEnchantments(menu);
            check("server list offers Efficiency on a diamond pickaxe", server.contains(eff), server.toString());
            int lvl = (int) invoke(menu, "clickEnchantmentLevelButton", new Class<?>[] {Holder.class, IntUnaryOperator.class}, eff, (IntUnaryOperator) x -> x + 1);
            check("Efficiency raised to 1", lvl == 1, "level " + lvl);
            int before = p.experienceLevel;
            boolean done = menu.clickMenuButton(p, 0);
            var item = ((InfuserMenuAccess) menu).foxstweaks$container().getItem(0);
            check("plain Infuser enchant still works (enchant button)", done && item.getEnchantments().getLevel(eff) == 1, "done " + done + " item " + item);
            check("plain enchant charged levels", p.experienceLevel < before, before + " -> " + p.experienceLevel);
            ((InfuserMenuAccess) menu).foxstweaks$container().setItem(0, ItemStack.EMPTY);
            menu.slotsChanged(((InfuserMenuAccess) menu).foxstweaks$container());
        });
    }

    private static void mekanism(Minecraft mc) {
        var mekaTool = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("mekanism", "meka_tool"));
        var disassembler = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("mekanism", "atomic_disassembler"));
        check("Mekanism items exist", mekaTool != Items.AIR && disassembler != Items.AIR, "missing");
        var meka = new ItemStack(mekaTool);
        var dis = new ItemStack(disassembler);
        var eff = mc.level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.EFFICIENCY);
        var fortune = mc.level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.FORTUNE);
        boolean was = Config.MEKANISM_TOOLS_ENCHANTABLE.get();
        Config.MEKANISM_TOOLS_ENCHANTABLE.set(true);
        check("mekanismToolsEnchantable on: Meka-Tool isEnchantable", mekaTool.isEnchantable(meka), "false");
        check("mekanismToolsEnchantable on: Atomic Disassembler isEnchantable", disassembler.isEnchantable(dis), "false");
        check("Meka-Tool takes Efficiency as primary (tags + flag)", meka.isPrimaryItemFor(eff), "no");
        check("Atomic Disassembler supports Fortune", dis.supportsEnchantment(fortune), "no");
        Config.MEKANISM_TOOLS_ENCHANTABLE.set(false);
        check("mekanismToolsEnchantable off: Meka-Tool back to not enchantable", !mekaTool.isEnchantable(meka), "still true");
        Config.MEKANISM_TOOLS_ENCHANTABLE.set(was);
        if (ModList.get().isLoaded("enchantinginfuser"))
            server(mc, p -> {
                var menu = (InfuserMenuAccess) p.containerMenu;
                menu.foxstweaks$container().setItem(0, new ItemStack(mekaTool));
                syncSlots(p);
                ((AbstractContainerMenu) menu).slotsChanged(menu.foxstweaks$container());
                var list = allEnchantments(p.containerMenu);
                var effHolder = p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.EFFICIENCY);
                check("Infuser lists Efficiency for the Meka-Tool", list.contains(effHolder), list.toString());
                menu.foxstweaks$container().setItem(0, ItemStack.EMPTY);
                ((AbstractContainerMenu) menu).slotsChanged(menu.foxstweaks$container());
            });
    }

    // ---- helpers ----

    static AbstractContainerScreen<?> screen(Minecraft mc) {
        return mc.screen instanceof InfuserScreenAccess && mc.screen instanceof AbstractContainerScreen<?> acs ? acs : null;
    }

    static int listSize(AbstractContainerScreen<?> screen) {
        for (var child : screen.children())
            if (child instanceof AbstractSelectionList<?> list && list.visible)
                return list.children().size();
        return -1;
    }

    @SuppressWarnings("unchecked")
    static Collection<Holder<Enchantment>> allEnchantments(AbstractContainerMenu menu) {
        return (Collection<Holder<Enchantment>>) invoke(menu, "getAllEnchantments", new Class<?>[0]);
    }

    static Object invoke(Object target, String name, Class<?>[] types, Object... args) {
        try {
            Method m = target.getClass().getMethod(name, types);
            return m.invoke(target, args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(name, e);
        }
    }

    static void click(AbstractContainerScreen<?> screen, double x, double y) {
        screen.mouseClicked(x, y, 0);
        screen.mouseReleased(x, y, 0);
    }

    /**
     * Sends the slot contents before {@code slotsChanged}: the check sets the slot on the server, so unlike a real click
     * the client does not have the item yet, and the Infuser's list message (which the client rebuilds from its own
     * copy of the slot) would otherwise arrive first and build an empty list.
     */
    static void syncSlots(ServerPlayer p) {
        p.containerMenu.broadcastChanges();
    }

    static ServerPlayer sp(Minecraft mc) {
        return mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
    }

    /** Runs on the server thread; the next step (15 ticks later) sees the result. Exceptions become FAIL lines. */
    static void server(Minecraft mc, Consumer<ServerPlayer> action) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            try {
                action.accept(server.getPlayerList().getPlayer(mc.player.getUUID()));
            } catch (Throwable t) {
                check("server action no exception", false, t.toString());
                LOG.error("Infuser check server action", t);
            }
        });
    }

    static void shot(String name) {
        var mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), msg -> {
        });
        log("screenshot " + name + ".png");
    }

    static void check(String name, boolean ok, String why) {
        synchronized (REPORT) {
            if (!ok)
                failures++;
        }
        log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : ": " + why));
    }

    static void log(String s) {
        synchronized (REPORT) {
            REPORT.add(s);
        }
        LOG.info("Infuser check: {}", s);
    }

    private static void finish(Minecraft mc) {
        log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
        try {
            synchronized (REPORT) {
                Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-infuser-check.txt"), REPORT);
            }
        } catch (IOException ex) {
            LOG.error("Infuser check report", ex);
        }
        mc.stop();
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);
        if (!worldRequested && mc.getOverlay() == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            worldRequested = true;
            createWorld(mc);
        }
        if (mc.player == null || mc.getSingleplayerServer() == null || index >= STEPS.size() || --wait > 0)
            return;
        wait = 15;
        try {
            STEPS.get(index++).accept(mc);
        } catch (Throwable t) {
            check("step " + index + " no exception", false, t.toString());
            LOG.error("Infuser check crashed", t);
            index = STEPS.size();
            finish(mc);
        }
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-infuser-check";
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(world);
        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException ignored) {
            }
        }
        var settings = new LevelSettings(world, GameType.SURVIVAL, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
    }

    private InfuserCheck() {
    }
}
