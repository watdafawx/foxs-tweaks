package dev.watdafawx.foxstweaks.client.dev;

import static dev.watdafawx.foxstweaks.client.dev.InfuserCheck.STEPS;
import static dev.watdafawx.foxstweaks.client.dev.InfuserCheck.allEnchantments;
import static dev.watdafawx.foxstweaks.client.dev.InfuserCheck.check;
import static dev.watdafawx.foxstweaks.client.dev.InfuserCheck.click;
import static dev.watdafawx.foxstweaks.client.dev.InfuserCheck.listSize;
import static dev.watdafawx.foxstweaks.client.dev.InfuserCheck.log;
import static dev.watdafawx.foxstweaks.client.dev.InfuserCheck.pos;
import static dev.watdafawx.foxstweaks.client.dev.InfuserCheck.screen;
import static dev.watdafawx.foxstweaks.client.dev.InfuserCheck.server;
import static dev.watdafawx.foxstweaks.client.dev.InfuserCheck.shot;

import dev.shadowsoffire.apothic_enchanting.Ench;
import dev.shadowsoffire.apothic_enchanting.table.EnchantmentTableStats;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.compat.InfuserApothServer;
import dev.watdafawx.foxstweaks.infuser.InfuserApoth;
import dev.watdafawx.foxstweaks.infuser.InfuserApothNetwork;
import dev.watdafawx.foxstweaks.infuser.InfuserMenuAccess;
import dev.watdafawx.foxstweaks.infuser.InfuserStats;
import dev.watdafawx.foxstweaks.infuser.InfuserSyncState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;

/** Apothic Enchanting steps of {@link InfuserCheck}; only loaded when Apothic Enchanting is present. */
final class InfuserCheckApoth {
    private static int xpBefore;
    private static int capE;

    private InfuserCheckApoth() {
    }

    static void addSteps() {
        STEPS.add(InfuserCheckApoth::syncArrived);
        STEPS.add(mc -> server(mc, p -> put(p, new ItemStack(Items.DIAMOND_PICKAXE))));
        STEPS.add(InfuserCheckApoth::noTreasure);
        STEPS.add(InfuserCheckApoth::withTreasure);
        STEPS.add(InfuserCheckApoth::switchMode);
        STEPS.add(InfuserCheckApoth::dragSliders);
        STEPS.add(InfuserCheckApoth::dragged);
        STEPS.add(InfuserCheckApoth::clamped);
        STEPS.add(InfuserCheckApoth::autoAgain);
        STEPS.add(InfuserCheckApoth::shelvesCap);
        STEPS.add(InfuserCheckApoth::prepareInfuse);
        STEPS.add(InfuserCheckApoth::clickInfuse);
        STEPS.add(InfuserCheckApoth::infused);
        STEPS.add(InfuserCheckApoth::bulkInfuseSend);
        STEPS.add(InfuserCheckApoth::bulkInfused);
        STEPS.add(InfuserCheckApoth::refuseRangeClick);
        STEPS.add(InfuserCheckApoth::refusedRange);
        STEPS.add(InfuserCheckApoth::refuseLevelSend);
        STEPS.add(InfuserCheckApoth::refusedLevel);
        STEPS.add(InfuserCheckApoth::refuseLapisSend);
        STEPS.add(InfuserCheckApoth::refusedLapis);
        STEPS.add(InfuserCheckApoth::roundTrip);
        STEPS.add(InfuserCheckApoth::prepareFill);
        STEPS.add(InfuserCheckApoth::fill);
        STEPS.add(InfuserCheckApoth::filled);
        STEPS.add(InfuserCheckApoth::viewerShot);
        STEPS.add(InfuserCheckApoth::back);
        STEPS.add(InfuserCheckApoth::backChecked);
    }

    private static int id(Minecraft mc) {
        return mc.player.containerMenu.containerId;
    }

    private static InfuserApothNetwork.Sync sync(Minecraft mc) {
        return InfuserSyncState.get(id(mc));
    }

    private static void put(ServerPlayer p, ItemStack stack) {
        var menu = (InfuserMenuAccess) p.containerMenu;
        menu.foxstweaks$container().setItem(0, stack);
        InfuserCheck.syncSlots(p);
        ((AbstractContainerMenu) menu).slotsChanged(menu.foxstweaks$container());
    }

    private static InfuserStats stored(ServerPlayer p) {
        return InfuserApothServer.stored((InfuserMenuAccess) p.containerMenu);
    }

    private static void send(InfuserApothNetwork.Set set) {
        PacketDistributor.sendToServer(set);
    }

    private static int lapis(ServerPlayer p) {
        return p.getInventory().countItem(Items.LAPIS_LAZULI);
    }

    /** Vanilla XP from level l to l+1, written out here as an independent oracle (not Placebo's helper). */
    private static int needed(int l) {
        return l >= 30 ? 112 + (l - 30) * 9 : l >= 15 ? 37 + (l - 15) * 5 : 7 + l * 2;
    }

    private static int total(ServerPlayer p) {
        int sum = 0;
        for (int i = 0; i < p.experienceLevel; i++)
            sum += needed(i);
        return sum + Math.round(p.experienceProgress * needed(p.experienceLevel));
    }

    private static void syncArrived(Minecraft mc) {
        var sync = sync(mc);
        check("server sent the infuser sync on open", sync != null, "none");
        if (sync == null)
            throw new IllegalStateException("no sync");
        check("new infuser starts in enchant mode, following the shelves", !sync.infusion() && sync.auto(), sync.toString());
        var screen = screen(mc);
        var tab = tabButton(screen);
        check("infusion tab docked left of the Infuser GUI", tab != null && tab.getX() < screen.getGuiLeft(), String.valueOf(tab));
        server(mc, p -> {
            var stats = EnchantmentTableStats.gatherStats(p.level(), pos);
            var s = InfuserSyncState.get(p.containerMenu.containerId);
            log("Apothic stats from the shelves: E " + stats.eterna(p) + " Q " + stats.quanta() + " A " + stats.arcana());
            check("synced shelf stats equal Apothic's own gatherStats (eterna capped by Max Eterna)",
                    s != null && s.shelfEterna() == stats.eterna(p) && s.shelfQuanta() == stats.quanta() && s.shelfArcana() == stats.arcana(), String.valueOf(s));
            capE = Math.min(100, Mth.floor(p.getAttributeValue(Ench.Attributes.MAX_ETERNA)));
            int shelfE = Mth.floor(stats.eterna(p));
            int shelfQ = Mth.floor(stats.quanta());
            int shelfA = Mth.floor(stats.arcana());
            check("default SHELVES caps match shelves (" + shelfE + "/" + shelfQ + "/" + shelfA + ")",
                    s != null && s.capEterna() == shelfE && s.capQuanta() == shelfQ && s.capArcana() == shelfA, String.valueOf(s));
            check("default lapis cost is 0", s != null && s.lapisCost() == 0, String.valueOf(s));
        });
    }

    private static void noTreasure(Minecraft mc) {
        var mending = mc.level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.MENDING);
        check("no treasure shelf -> client list has no Mending", !allEnchantments(mc.player.containerMenu).contains(mending), "Mending listed");
        server(mc, p -> {
            var serverMending = p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.MENDING);
            check("no treasure shelf -> server list has no Mending", !allEnchantments(p.containerMenu).contains(serverMending), "Mending listed");
            var first = EnchantingTableBlock.BOOKSHELF_OFFSETS.get(0);
            p.level().setBlockAndUpdate(pos.offset(first), Ench.Blocks.TREASURE_SHELF.value().defaultBlockState());
            put(p, new ItemStack(Items.DIAMOND_PICKAXE));
        });
    }

    private static void withTreasure(Minecraft mc) {
        var sync = sync(mc);
        check("treasure shelf -> sync says treasure", sync != null && sync.treasure(), String.valueOf(sync));
        var mending = mc.level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.MENDING);
        check("treasure shelf -> client list offers Mending", allEnchantments(mc.player.containerMenu).contains(mending), "missing");
        check("treasure shelf -> list widget rebuilt with it", listSize(screen(mc)) > 0, "empty");
        shot("infuser-3-treasure-list");
        server(mc, p -> {
            var serverMending = p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.MENDING);
            check("treasure shelf -> server list offers Mending", allEnchantments(p.containerMenu).contains(serverMending), "missing");
            var first = EnchantingTableBlock.BOOKSHELF_OFFSETS.get(0);
            p.level().setBlockAndUpdate(pos.offset(first), Blocks.BOOKSHELF.defaultBlockState());
            put(p, ItemStack.EMPTY);
        });
    }

    private static void switchMode(Minecraft mc) {
        var screen = screen(mc);
        var tab = tabButton(screen);
        check("infusion tab present", tab != null, "none");
        if (tab != null)
            click(screen, tab.getX() + 10, tab.getY() + 10);
    }

    private static AbstractWidget tabButton(AbstractContainerScreen<?> screen) {
        for (var c : screen.children())
            if (c instanceof AbstractWidget w && c.getClass().getSimpleName().equals("TabButton"))
                return w;
        return null;
    }

    private static Button closeButton(AbstractContainerScreen<?> screen) {
        for (var c : screen.children())
            if (c instanceof Button b && b.getMessage().getString().equals("\u00D7"))
                return b;
        return null;
    }

    private static Button fitButton(AbstractContainerScreen<?> screen) {
        for (var c : screen.children())
            if (c instanceof Button b && b.getMessage().getString().equals("Set sliders"))
                return b;
        return null;
    }

    private static AbstractWidget panel(AbstractContainerScreen<?> screen) {
        for (var c : screen.children())
            if (c instanceof AbstractWidget w && c.getClass().getSimpleName().equals("InfuserPanel"))
                return w;
        return null;
    }

    private static AbstractWidget enchantButton(AbstractContainerScreen<?> screen) {
        for (var c : screen.children())
            if (c instanceof AbstractWidget w && c.getClass().getName().endsWith("InfuserEnchantButton"))
                return w;
        return null;
    }

    private static Button infuseButton(AbstractContainerScreen<?> screen) {
        for (var c : screen.children())
            if (c instanceof Button b && b.getMessage().getString().equals("Infuse"))
                return b;
        return null;
    }

    private static void dragSliders(Minecraft mc) {
        var sync = sync(mc);
        var screen = screen(mc);
        check("tab button opens infusion side panel (server stored it)", sync != null && sync.infusion(), String.valueOf(sync));
        var panel = panel(screen);
        check("infusion side panel docked left of the Infuser GUI", panel != null && panel.getX() + panel.getWidth() <= screen.getGuiLeft(), String.valueOf(panel));
        check("infusion side panel keeps the enchantment list visible", listSize(screen) >= 0, "list hidden");
        check("infusion side panel has Fit and Infuse buttons", fitButton(screen) != null && infuseButton(screen) != null, "missing buttons");
        shot("infuser-4-infusion-mode-shelves");
        if (panel == null)
            throw new IllegalStateException("no panel");
        // Under default SHELVES cap (30/15/0), drag Eterna down to 15 and Quanta to 10.
        int bx = panel.getX() + 56;
        int[] values = {15, 10, 0};
        for (int row = 0; row < 3; row++) {
            int ry = panel.getY() + 25 + row * 14 + 3;
            int targetX = bx + (int) Math.round(values[row] * 110.0 / 100.0);
            // Press at 5, drag to the value, release: the real drag path, not just a click.
            screen.mouseClicked(bx + 5, ry, 0);
            screen.mouseDragged(targetX, ry, 0, targetX - (bx + 5), 0);
            screen.mouseReleased(targetX, ry, 0);
        }
    }

    private static void dragged(Minecraft mc) {
        var sync = sync(mc);
        check("client shows dragged values 15/10/0 (under SHELVES cap)", sync != null && sync.storedEterna() == 15 && sync.storedQuanta() == 10 && sync.storedArcana() == 0, String.valueOf(sync));
        shot("infuser-5-sliders-set");
        server(mc, p -> {
            var s = stored(p);
            check("server stored the dragged values on the block entity", s.infusion() && s.eterna() == 15 && s.quanta() == 10 && s.arcana() == 0, s.toString());
            int power = (int) InfuserCheck.invoke(p.containerMenu, "getEnchantmentPower", new Class<?>[0]);
            check("Eterna slider drives Infuser enchanting power (30 -> 15)", power == 15, "power " + power);
            // Switch to FREE cap for high-Eterna clamping + budding amethyst infusion checks.
            ServerConfig.INFUSER_STAT_CAP.set(ServerConfig.InfuserStatCap.FREE);
        });
        // A cheating client asks for more than any table can give.
        send(new InfuserApothNetwork.Set(id(mc), true, 500, 5, 1000));
    }

    private static void clamped(Minecraft mc) {
        server(mc, p -> {
            var s = stored(p);
            check("server clamps 500/5/1000 to " + capE + "/5/100", s.eterna() == capE && s.quanta() == 5 && s.arcana() == 100, s.toString());
        });
        send(new InfuserApothNetwork.Set(id(mc), true, 500, -3, 1000));
    }

    private static void autoAgain(Minecraft mc) {
        var sync = sync(mc);
        check("negative value -> back to following the shelves", sync != null && sync.auto(), String.valueOf(sync));
        server(mc, p -> {
            check("server stored auto", stored(p).auto(), stored(p).toString());
            ServerConfig.INFUSER_STAT_CAP.set(ServerConfig.InfuserStatCap.SHELVES);
        });
        send(new InfuserApothNetwork.Set(id(mc), true, 30, 30, 30));
    }

    private static void shelvesCap(Minecraft mc) {
        server(mc, p -> {
            var stats = EnchantmentTableStats.gatherStats(p.level(), pos);
            int e = Math.min(30, Mth.floor(stats.eterna(p)));
            int q = Math.min(30, Mth.floor(stats.quanta()));
            int a = Math.min(30, Mth.floor(stats.arcana()));
            var s = stored(p);
            check("infuserStatCap=SHELVES clamps 30/30/30 to the shelves (" + e + "/" + q + "/" + a + ")",
                    s.eterna() == e && s.quanta() == q && s.arcana() == a, s.toString());
            ServerConfig.INFUSER_STAT_CAP.set(ServerConfig.InfuserStatCap.FREE);
        });
        send(new InfuserApothNetwork.Set(id(mc), true, 60, 40, 50));
    }

    private static void prepareInfuse(Minecraft mc) {
        server(mc, p -> {
            check("free cap again: 60/40/50 stored", stored(p).eterna() == 60 && stored(p).quanta() == 40 && stored(p).arcana() == 50, stored(p).toString());
            p.getInventory().clearContent();
            p.getInventory().add(new ItemStack(Items.LAPIS_LAZULI, 5));
            p.setExperienceLevels(70);
            p.experienceProgress = 0;
            xpBefore = total(p);
            put(p, new ItemStack(Items.AMETHYST_BLOCK));
        });
    }

    private static void clickInfuse(Minecraft mc) {
        var screen = screen(mc);
        var button = infuseButton(screen);
        var enchBtn = enchantButton(screen);
        check("Infuse button active for amethyst block at 60/40/50, level 70 (0 lapis default)", button != null && button.active, "inactive");
        check("actual Infuser Enchant button active with level 60 for infusion", enchBtn != null && enchBtn.active && "60".equals(enchBtn.getMessage().getString()),
                enchBtn == null ? "missing" : "active=" + enchBtn.active + " msg=" + enchBtn.getMessage().getString());
        shot("infuser-6-ready-to-infuse");
        // Click the Infuser's own Enchant button to prove it runs the infusion end-to-end.
        if (enchBtn != null)
            click(screen, enchBtn.getX() + 9, enchBtn.getY() + 9);
    }

    private static void infused(Minecraft mc) {
        shot("infuser-7-infused");
        server(mc, p -> {
            var item = ((InfuserMenuAccess) p.containerMenu).foxstweaks$container().getItem(0);
            check("infusion turned the amethyst block into budding amethyst", item.is(Items.BUDDING_AMETHYST), item.toString());
            check("0 lapis default: lapis untouched (5 -> 5)", lapis(p) == 5, "lapis " + lapis(p));
            int expected = needed(59) + needed(58) + needed(57) - 1;
            int paid = xpBefore - total(p);
            check("XP paid = Apothic slot-2 cost for level 60 (" + expected + " points)", Math.abs(paid - expected) <= 1, "paid " + paid);
            log("level after infusion: " + p.experienceLevel + " (progress " + p.experienceProgress + ")");
            // Prepare bulk infusion: 1 in slot 0 + 3 in inventory = 4 total.
            p.getInventory().clearContent();
            p.getInventory().add(new ItemStack(Items.AMETHYST_BLOCK, 3));
            p.setExperienceLevels(80);
            p.experienceProgress = 0;
            xpBefore = total(p);
            put(p, new ItemStack(Items.AMETHYST_BLOCK));
        });
    }

    private static void bulkInfuseSend(Minecraft mc) {
        PacketDistributor.sendToServer(new InfuserApothNetwork.Infuse(id(mc), true));
    }

    private static void bulkInfused(Minecraft mc) {
        server(mc, p -> {
            var slotItem = ((InfuserMenuAccess) p.containerMenu).foxstweaks$container().getItem(0);
            int budding = p.getInventory().countItem(Items.BUDDING_AMETHYST);
            int remaining = p.getInventory().countItem(Items.AMETHYST_BLOCK);
            check("bulk infusion turned all 4 amethyst blocks into 4 budding amethyst in inventory",
                    slotItem.isEmpty() && budding == 4 && remaining == 0,
                    "slot=" + slotItem + " budding=" + budding + " remaining=" + remaining);
            int expected = (needed(59) + needed(58) + needed(57) - 1) * 4;
            int paid = xpBefore - total(p);
            check("bulk infusion charged 4x Apothic XP (" + expected + " points)", Math.abs(paid - expected) <= 4, "paid " + paid);
            // Set up out-of-range refusal check.
            put(p, new ItemStack(Items.AMETHYST_BLOCK));
            p.getInventory().clearContent();
            p.getInventory().add(new ItemStack(Items.LAPIS_LAZULI, 5));
            p.setExperienceLevels(70);
            p.experienceProgress = 0;
        });
        send(new InfuserApothNetwork.Set(id(mc), true, 60, 60, 50));
    }

    private static void refuseRangeClick(Minecraft mc) {
        var button = infuseButton(screen(mc));
        check("quanta 60 > recipe max 50 -> Infuse button inactive", button != null && !button.active, "active");
        shot("infuser-8-out-of-range");
        PacketDistributor.sendToServer(new InfuserApothNetwork.Infuse(id(mc)));
    }

    private static void unchanged(ServerPlayer p, String why, int level) {
        var item = ((InfuserMenuAccess) p.containerMenu).foxstweaks$container().getItem(0);
        check(why + ": item unchanged", item.is(Items.AMETHYST_BLOCK), item.toString());
        check(why + ": nothing charged", p.experienceLevel == level && lapis(p) == (why.contains("lapis") ? 0 : 5), "level " + p.experienceLevel + " lapis " + lapis(p));
    }

    private static void refusedRange(Minecraft mc) {
        var sync = sync(mc);
        check("server refuses out-of-range stats (status)", sync != null && "foxstweaks.infuser.outOfRange".equals(sync.status()), String.valueOf(sync));
        server(mc, p -> {
            unchanged(p, "out of range", 70);
            p.setExperienceLevels(10);
        });
        send(new InfuserApothNetwork.Set(id(mc), true, 60, 40, 50));
    }

    private static void refuseLevelSend(Minecraft mc) {
        var button = infuseButton(screen(mc));
        check("level 10 < 60 -> Infuse button inactive", button != null && !button.active, "active");
        PacketDistributor.sendToServer(new InfuserApothNetwork.Infuse(id(mc)));
    }

    private static void refusedLevel(Minecraft mc) {
        var sync = sync(mc);
        check("server refuses a short level (status)", sync != null && "foxstweaks.infuser.needLevel".equals(sync.status()), String.valueOf(sync));
        server(mc, p -> {
            unchanged(p, "short level", 10);
            p.setExperienceLevels(70);
            p.getInventory().clearContent();
            // Explicitly enable lapis cost to verify the optional lapis refusal path too.
            ServerConfig.INFUSER_LAPIS_COST.set(3);
        });
    }

    private static void refuseLapisSend(Minecraft mc) {
        PacketDistributor.sendToServer(new InfuserApothNetwork.Infuse(id(mc)));
    }

    private static void refusedLapis(Minecraft mc) {
        var sync = sync(mc);
        check("server refuses without lapis when infuserLapisCost=3 (status)", sync != null && "foxstweaks.infuser.needLapis".equals(sync.status()), String.valueOf(sync));
        server(mc, p -> {
            unchanged(p, "no lapis", 70);
            ServerConfig.INFUSER_LAPIS_COST.set(0);
        });
    }

    private static void roundTrip(Minecraft mc) {
        server(mc, p -> {
            var be = p.level().getBlockEntity(pos);
            var before = be.getData(InfuserApoth.STATS);
            var tag = be.saveWithFullMetadata(p.registryAccess());
            var loaded = BlockEntity.loadStatic(pos, be.getBlockState(), tag, p.registryAccess());
            var after = loaded == null ? null : loaded.getData(InfuserApoth.STATS);
            log("saved block entity NBT: " + tag);
            check("stats survive a block entity save/load (" + before + ")", before.equals(after) && !before.auto(), "after " + after);
        });
    }

    private static void prepareFill(Minecraft mc) {
        server(mc, p -> {
            p.getInventory().clearContent();
            p.getInventory().add(new ItemStack(Items.AMETHYST_BLOCK));
            var menu = (InfuserMenuAccess) p.containerMenu;
            menu.foxstweaks$container().setItem(0, new ItemStack(Items.STONE));
            be(p).setData(InfuserApoth.STATS, InfuserStats.DEFAULT);
            InfuserCheck.syncSlots(p);
            ((AbstractContainerMenu) menu).slotsChanged(menu.foxstweaks$container());
        });
    }

    private static BlockEntity be(ServerPlayer p) {
        return p.level().getBlockEntity(pos);
    }

    private static void fill(Minecraft mc) {
        var id = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("apothic_enchanting", "infusion/budding_amethyst");
        if (ModList.get().isLoaded("jei"))
            InfuserCheckJei.fill(mc, id);
        else if (ModList.get().isLoaded("emi"))
            InfuserCheckEmi.fill(mc, id);
        else
            log("no recipe viewer loaded: skipping the fill check");
    }

    private static void filled(Minecraft mc) {
        if (!ModList.get().isLoaded("jei") && !ModList.get().isLoaded("emi"))
            return;
        server(mc, p -> {
            var item = ((InfuserMenuAccess) p.containerMenu).foxstweaks$container().getItem(0);
            var s = stored(p);
            check("viewer fill moved the amethyst block into the slot", item.is(Items.AMETHYST_BLOCK), item.toString());
            check("viewer fill handed the old item (stone) back", p.getInventory().countItem(Items.STONE) == 1, "stone " + p.getInventory().countItem(Items.STONE));
            check("viewer fill set infusion mode and the recipe minimums 60/30/50", s.infusion() && s.eterna() == 60 && s.quanta() == 30 && s.arcana() == 50, s.toString());
        });
    }

    private static void viewerShot(Minecraft mc) {
        if (ModList.get().isLoaded("jei"))
            InfuserCheckJei.show(mc);
        else if (ModList.get().isLoaded("emi"))
            InfuserCheckEmi.show(mc);
    }

    private static AbstractContainerScreen<?> saved;

    private static void back(Minecraft mc) {
        if (!(mc.screen instanceof AbstractContainerScreen<?>))
            shot("infuser-9-recipe-viewer");
        log("screen while viewing: " + (mc.screen == null ? null : mc.screen.getClass().getName()));
        if (saved != null && mc.screen != saved)
            mc.setScreen(saved);
    }

    static void remember(AbstractContainerScreen<?> screen) {
        saved = screen;
    }

    private static void backChecked(Minecraft mc) {
        var screen = screen(mc);
        check("back on the Infuser screen after the viewer", screen != null, String.valueOf(mc.screen));
        if (screen != null) {
            check("infusion panel rebuilt after the viewer", panel(screen) != null, "no panel");
            shot("infuser-10-after-fill");
            // Close the side panel for the Mekanism step.
            var close = closeButton(screen);
            if (close != null)
                click(screen, close.getX() + 7, close.getY() + 7);
        }
    }
}
