package dev.watdafawx.foxstweaks.client.dev;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.stream.Stream;

import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.magnet.CollectorXp;
import dev.watdafawx.foxstweaks.magnet.FilterList;
import dev.watdafawx.foxstweaks.magnet.FilterList.Full;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity;
import dev.watdafawx.foxstweaks.magnet.LevelPoints;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocks;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Action;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Dest;
import dev.watdafawx.foxstweaks.magnet.MagnetHandler;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.OldFilters;
import dev.watdafawx.foxstweaks.magnet.Outputs;
import dev.watdafawx.foxstweaks.magnet.Rule;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The part of {@link MagnetCheck} about what the filters of 1.177.0 decide: order, pausing, Others and No room, what voiding must
 * never delete, that settings from before do the same as they did (against the old rules, written out again here), and moving
 * levels in and out of a Magnetar.
 */
final class MagnetRulesCheck {
    private static final MagnetFilter LEAVE = MagnetFilter.of(Action.LEAVE), TAKE = MagnetFilter.of(Action.TAKE);
    /** A Magnetar and the chest under it, away from everything else. */
    private static BlockPos chest;

    private MagnetRulesCheck() {
    }

    static FilterList row(MagnetFilter... filters) {
        return FilterList.MAGNET.withFilters(List.of(filters));
    }

    static MagnetFilter of(Action action, int amount, String... typed) {
        return MagnetFilter.of(action, Stream.of(typed).map(Rule::parse).toArray(Rule[]::new)).counted(amount);
    }

    /** The same filter with a number for each entry. */
    static MagnetFilter numbers(MagnetFilter filter, int... each) {
        List<Rule> rules = new ArrayList<>(filter.rules());
        for (int i = 0; i < each.length; i++)
            rules.set(i, rules.get(i).counted(each[i]));
        return filter.withRules(rules);
    }

    private static boolean pulls(MagnetFilter filter, ItemStack stack, int carried) {
        return filter.pulls() && (filter.most(stack) == 0 || carried < filter.most(stack));
    }

    private static ItemStack named(Item item, int count) {
        ItemStack stack = new ItemStack(item, count);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Keepsake"));
        return stack;
    }

    static void steps() {
        MagnetCheck.onServer(5, p -> {
            picks();
            fixtures(p);
            oldMagnets(p);
            oldMagnetars(p);
        });
        MagnetCheck.onServer(1, MagnetRulesCheck::oldXp);
        MagnetCheck.onServer(1, p -> outputs());
        magnetSteps();
        magnetarSteps();
        xpSteps();
    }

    // ---- what decides ----

    private static void picks() {
        ItemStack stone = new ItemStack(Items.COBBLESTONE);
        var first = of(Action.LEAVE, 0, "minecraft:cobblestone");
        var second = of(Action.AE2, 5, "@minecraft");
        FilterList both = row(first, second);
        check("rules: the first filter that matches decides", both.pick(stone, true) == first, both.pick(stone, true).toString());
        check("rules: in the other order, the other one", row(second, first).pick(stone, true) == second, "first");
        check("rules: a paused filter is passed over", row(first.paused(true), second).pick(stone, true) == second, "paused one used");
        check("rules: what nothing matches is Rest's", both.pick(new ItemStack(Items.BARRIER), true) == second
                && row(first).pick(new ItemStack(Items.SAND), true) == FilterList.MAGNET.rest(), "other");

        var trash = of(Action.VOID, 0, "#minecraft:swords", "minecraft:cobblestone");
        check("rules: a void filter is passed over for a named item", row(trash, second).pick(named(Items.COBBLESTONE, 1), true) == second
                && row(trash, second).withProtect(false).pick(named(Items.COBBLESTONE, 1), true) == trash, "wrong");
        check("rules: and for everything where the server forbids voiding", row(trash).pick(stone, false) == FilterList.MAGNET.rest(), "void");

        var sent = FilterList.MAGNET.withRest(MagnetFilter.of(Action.VOID)).withFilters(List.of(MagnetFilter.of(Action.VOID), trash)).sanitised();
        check("rules: Rest can never be Void, and an empty filter is dropped", sent.rest().action() == Action.LEAVE
                && sent.filters().equals(List.of(trash)), sent.toString());
        List<MagnetFilter> many = new ArrayList<>();
        for (int i = 0; i < 3000; i++)
            many.add(of(Action.TAKE, -5 - i, "minecraft:stone"));
        var cut = FilterList.MAGNET.withFilters(many).sanitised();
        check("rules: a client cannot send endless filters or amounts below 0", cut.filters().size() <= 1024
                && cut.filters().stream().allMatch(f -> f.rules().stream().allMatch(r -> r.amount() == 0)), cut.filters().size() + "");

        // The tag first: the item in it still goes by its own number, and what has none is not held back by another's.
        var each = numbers(of(Action.TAKE, 0, "#minecraft:logs", "minecraft:oak_log", "minecraft:bone"), 64, 256, 0);
        check("numbers: every entry has its own", each.amount(new ItemStack(Items.BIRCH_LOG)) == 64 && each.amount(new ItemStack(Items.OAK_LOG)) == 256
                && each.amount(new ItemStack(Items.BONE)) == 0 && each.most(new ItemStack(Items.OAK_LOG)) == 256, each.toString());
        check("numbers: they stay when it does something else", each.act(Action.LEAVE).act(Action.VOID).amount(new ItemStack(Items.OAK_LOG)) == 256
                && !each.act(Action.LEAVE).pulls() && each.act(Action.VOID).most(new ItemStack(Items.OAK_LOG)) == 0, each.act(Action.VOID).toString());
        check("numbers: a void filter stores something as soon as one entry keeps some", each.act(Action.VOID).stores()
                && !each.counted(0).act(Action.VOID).stores(), "not so");
    }

    // ---- settings from before 1.177.0 ----

    /** As 1.176 saved them, written by hand. */
    private static void fixtures(ServerPlayer p) {
        var ops = p.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        try {
            // Flags: on, follow, xp, own throws, AE2, overflow, void, protect.
            var old = TagParser.parseTag("{flags:1005,range:12,pickup:{whitelist:0b,rules:[{item:\"minecraft:sand\",by:\"item\"}]},"
                    + "ae:{whitelist:1b,rules:[{item:\"minecraft:diamond\",by:\"item\",amount:8},{item:\"minecraft:emerald\",by:\"item\",amount:8}]},"
                    + "voids:[{item:\"\",by:\"tag\",value:\"c:cobblestones\",amount:64}]}");
            var s = MagnetSettings.CODEC.parse(ops, old).getOrThrow();
            var f = s.filters();
            check("old settings: a magnet's become void, AE2 and leave, in that order", f.filters().equals(List.of(
                    of(Action.VOID, 64, "#c:cobblestones"), of(Action.AE2, 8, "minecraft:diamond", "minecraft:emerald"),
                    of(Action.LEAVE, 0, "minecraft:sand"))) && f.rest().equals(TAKE) && f.full() == Full.AE2 && f.protect(), f.toString());
            check("old settings: range and switches stay", s.range() == 12 && s.flags().enabled() && s.flags().follow() && s.flags().xp()
                    && s.flags().ignoreOwn() && !s.flags().instant() && !s.flags().noDelay(), s.flags().toString());
            var again = MagnetSettings.CODEC.parse(ops, MagnetSettings.CODEC.encodeStart(ops, s).getOrThrow()).getOrThrow();
            check("old settings: saved and read again they are the same", again.equals(s), again.toString());

            var block = new CompoundTag();
            block.put("filter", TagParser.parseTag("{whitelist:0b,rules:[]}"));
            block.put("voids", TagParser.parseTag("{l:[{item:\"minecraft:gravel\",by:\"item\"}]}").get("l"));
            block.putBoolean("protect", false);
            block.put("routing", TagParser.parseTag("{rules:[{item:\"minecraft:stick\",by:\"item\",side:\"east\"},"
                    + "{item:\"minecraft:diamond\",by:\"item\",me:1b,priority:3}],rest:\"down\",me:0b,fallback:0b,automatic:0b}"));
            var made = new ItemCollectorBlockEntity(BlockPos.ZERO, MagnetBlocks.ITEM_COLLECTOR.get().defaultBlockState());
            made.loadCustomOnly(block, p.registryAccess());
            f = made.filters();
            check("old settings: a Magnetar's sides become Store and AE2 filters", f.filters().equals(List.of(
                    of(Action.VOID, 0, "minecraft:gravel"), of(Action.AE2, 0, "minecraft:diamond"),
                    of(Action.TAKE, 0, "minecraft:stick").to(Dest.EAST))) && f.rest().action() == Action.TAKE
                    && f.rest().to() == Dest.MOUNTED && !f.protect() && !f.chest() && f.full() == Full.LEAVE, f.toString());

            // Different numbers are no reason for another filter, unless the first of two entries for an item is the wider one.
            s = MagnetSettings.CODEC.parse(ops, TagParser.parseTag("{flags:557,range:8,pickup:{whitelist:1b,rules:["
                    + "{item:\"minecraft:sand\",by:\"item\",amount:64},{item:\"minecraft:diamond\",by:\"item\"},{item:\"minecraft:bone\",by:\"item\",amount:5},"
                    + "{item:\"\",by:\"tag\",value:\"minecraft:logs\",amount:32},{item:\"minecraft:oak_log\",by:\"item\",amount:7}]},"
                    + "ae:{whitelist:1b,rules:[]},voids:[]}")).getOrThrow();
            check("old settings: each item keeps its own number in one filter", s.filters().filters().equals(List.of(
                    numbers(of(Action.TAKE, 0, "minecraft:sand", "minecraft:diamond", "minecraft:bone", "#minecraft:logs"), 64, 0, 5, 32),
                    of(Action.TAKE, 7, "minecraft:oak_log"))) && s.filters().pick(new ItemStack(Items.OAK_LOG), true).amount(new ItemStack(Items.OAK_LOG)) == 32,
                    s.filters().toString());

            var fresh = MagnetSettings.CODEC.parse(ops, TagParser.parseTag("{flags:557,range:8,pickup:{whitelist:0b,rules:[]},"
                    + "ae:{whitelist:1b,rules:[]},voids:[]}")).getOrThrow();
            check("old settings: an untouched magnet is a new one", fresh.equals(MagnetSettings.DEFAULT), fresh.toString());
            made = new ItemCollectorBlockEntity(BlockPos.ZERO, MagnetBlocks.ITEM_COLLECTOR.get().defaultBlockState());
            block = new CompoundTag();
            block.put("filter", TagParser.parseTag("{whitelist:0b,rules:[]}"));
            block.putBoolean("protect", true);
            block.put("routing", TagParser.parseTag("{automatic:1b}"));
            made.loadCustomOnly(block, p.registryAccess());
            check("old settings: an untouched Magnetar is a new one", made.filters().equals(FilterList.MAGNETAR), made.filters().toString());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            check("old settings: the fixtures parse", false, e.toString());
        }
    }

    /** Where 1.176.0 sent the XP: every side, the block it is mounted on, the network, nowhere. */
    private static void oldXp(ServerPlayer p) {
        var ops = p.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var liquid = Optional.of(ResourceLocation.parse("sophisticatedcore:xp_still"));
        String fluid = "fluid:\"sophisticatedcore:xp_still\"";
        Map<String, CollectorXp.Settings> old = new java.util.LinkedHashMap<>();
        old.put("{}", CollectorXp.Settings.NONE);
        old.put("{collects:1b,voids:0b}", new CollectorXp.Settings(true, false, Optional.empty(), Optional.empty()));
        old.put("{collects:1b,voids:1b," + fluid + "}", new CollectorXp.Settings(true, true, liquid, Optional.of(Dest.MOUNTED)));
        old.put("{collects:1b,voids:1b," + fluid + ",me:1b}", new CollectorXp.Settings(true, true, liquid, Optional.of(Dest.ME)));
        old.put("{collects:1b,voids:1b," + fluid + ",side:\"west\",me:1b}", new CollectorXp.Settings(true, true, liquid, Optional.of(Dest.ME)));
        for (Direction side : Direction.values())
            old.put("{collects:0b,voids:1b," + fluid + ",side:\"" + side.getSerializedName() + "\"}",
                    new CollectorXp.Settings(false, true, liquid, Optional.of(Dest.of(side))));

        old.forEach((saved, expected) -> {
            try {
                var now = CollectorXp.Settings.CODEC.parse(ops, TagParser.parseTag(saved)).getOrThrow();
                var again = CollectorXp.Settings.CODEC.parse(ops, CollectorXp.Settings.CODEC.encodeStart(ops, now).getOrThrow()).getOrThrow();
                check("old settings: XP of " + saved, now.equals(expected) && again.equals(now), now + ", again " + again);
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                check("old settings: the XP fixture parses", false, e.toString());
            }
        });
        var stays = CollectorXp.Settings.NONE.as(liquid);
        var again = CollectorXp.Settings.CODEC.parse(ops, CollectorXp.Settings.CODEC.encodeStart(ops, stays).getOrThrow()).getOrThrow();
        check("settings: XP with a fluid and no face stays without one", again.equals(stays), again.toString());
    }

    /** What clicks on the faces of the Outputs panel do. */
    private static void outputs() {
        MagnetFilter stone = of(Action.TAKE, 7, "minecraft:stone").to(Dest.MOUNTED), rest = TAKE.to(Dest.MOUNTED);
        var fluid = ResourceLocation.parse("sophisticatedcore:xp_still");
        var start = new Outputs(FilterList.MAGNETAR.withFilters(List.of(stone)).withRest(rest), CollectorXp.Settings.NONE, Direction.DOWN, true);

        for (Dest face : Dest.values()) {
            if (face == Dest.AUTO || face == Dest.MOUNTED)
                continue;

            var now = start;
            List<String> seen = new ArrayList<>();
            int turns = face == Dest.ME ? 4 : 5;
            for (int i = 0; i < turns; i++) {
                now = now.clicked(face, 0, start, fluid);
                seen.add(now.on(face, 0, now.choices(face, 0, true)).toString());
            }
            check("outputs: clicks go through " + face + " and leave all as it was", now.equals(start) && seen.equals(face == Dest.ME
                    ? List.of("[FILTER]", "[OTHERS]", "[FILTER, OTHERS]", "[]")
                    : List.of("[FILTER]", "[OTHERS]", "[XP]", "[FILTER, OTHERS, XP]", "[]")), seen + " " + now);
        }

        var east = start.clicked(Dest.EAST, 0, start, fluid);
        var west = east.clicked(Dest.WEST, 0, east, fluid);
        check("outputs: a filter has one face, and keeps its number", east.filtersOn(Dest.EAST).equals(List.of(0)) && west.filtersOn(Dest.EAST).isEmpty()
                && west.filtersOn(Dest.WEST).equals(List.of(0)) && west.filters().filters().getFirst().equals(stone.to(Dest.WEST)), west.toString());

        var trash = new Outputs(start.filters().withFilters(List.of(of(Action.VOID, 0, "minecraft:stone"))).withRest(LEAVE), start.xp(), Direction.DOWN, true);
        check("outputs: what is not stored anywhere has no face", trash.choices(Dest.EAST, 0, true).equals(List.of(Outputs.Kind.XP))
                && trash.choices(Dest.EAST, 0, false).isEmpty() && trash.clicked(Dest.EAST, 0, trash, null).equals(trash), trash.toString());
        var keeps = new Outputs(start.filters().withFilters(List.of(of(Action.VOID, 64, "minecraft:stone"))), start.xp(), Direction.DOWN, true);
        check("outputs: a void filter that keeps some stays one", keeps.clicked(Dest.EAST, 0, keeps, fluid).filters().filters().getFirst()
                .equals(of(Action.VOID, 64, "minecraft:stone").to(Dest.EAST)), keeps.toString());
        var auto = new Outputs(FilterList.MAGNETAR, start.xp(), Direction.DOWN, true);
        check("outputs: Others that choose by themselves are on AE2 while it is linked", auto.face(auto.filters().rest()) == Dest.ME
                && new Outputs(FilterList.MAGNETAR, start.xp(), Direction.DOWN, false).face(auto.filters().rest()) == null, "elsewhere");
        check("filters: there are nine slots", FilterList.SLOTS == 9, FilterList.SLOTS + "");
    }

    private static final int ROUNDS = 6000;
    private static List<ItemStack> samples;

    private static List<ItemStack> samples(ServerPlayer p) {
        if (samples != null)
            return samples;

        List<ItemStack> all = new ArrayList<>();
        for (Item item : List.of(Items.COBBLESTONE, Items.STONE, Items.DIAMOND, Items.IRON_INGOT, Items.GOLD_INGOT, Items.IRON_SWORD,
                Items.DIAMOND_SWORD, Items.OAK_LOG, Items.OAK_PLANKS, MagnetCheck.ae("certus_quartz_crystal"), MagnetCheck.ae("fluix_crystal")))
            all.add(new ItemStack(item, Math.min(32, item.getDefaultMaxStackSize())));

        var sharp = p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS);
        for (Item item : List.of(Items.IRON_SWORD, Items.DIAMOND_SWORD)) {
            ItemStack worn = new ItemStack(item);
            worn.setDamageValue(worn.getMaxDamage() * 4 / 5);
            all.add(worn);
            ItemStack enchanted = new ItemStack(item);
            enchanted.enchant(sharp, 2);
            all.add(enchanted);
            ItemStack both = named(item, 1);
            both.enchant(sharp, 2);
            both.setDamageValue(both.getMaxDamage() * 19 / 20);
            all.add(both);
        }
        all.add(named(Items.COBBLESTONE, 7));
        return samples = all;
    }

    private static Rule rule(Random r, List<ItemStack> all) {
        ItemStack like = all.get(r.nextInt(all.size()));
        String id = BuiltInRegistries.ITEM.getKey(like.getItem()).toString();
        List<String> tags = like.getTags().map(t -> t.location().toString()).toList();
        Rule rule = switch (r.nextInt(8)) {
            case 0 -> Rule.parse("*");
            case 1 -> Rule.parse(r.nextBoolean() ? "@minecraft" : "@ae2");
            case 2, 3 -> tags.isEmpty() ? Rule.of(id) : Rule.parse("#" + tags.get(r.nextInt(tags.size())));
            default -> Rule.of(id);
        };
        if (r.nextInt(5) == 0)
            rule = rule.named(List.of("Keep", "sword", "ir", "sake").get(r.nextInt(4)));
        if (r.nextInt(5) == 0)
            rule = rule.enchanted(r.nextBoolean() ? Rule.Tri.YES : Rule.Tri.NO);
        if (r.nextInt(6) == 0)
            rule = rule.worn(List.of(Rule.UNUSED, 10, 25, 50).get(r.nextInt(4)));
        if (r.nextInt(12) == 0)
            rule = rule.exact(Optional.of(like.getComponentsPatch()));
        return rule;
    }

    private static List<OldFilters.Entry> entries(Random r, List<ItemStack> all, int most) {
        List<OldFilters.Entry> list = new ArrayList<>();
        for (int i = r.nextInt(most + 1); i > 0; i--)
            list.add(new OldFilters.Entry(rule(r, all), r.nextInt(3) == 0 ? r.nextInt(100) : 0,
                    r.nextInt(3) == 0 ? Optional.empty() : Optional.of(Direction.values()[r.nextInt(6)]), r.nextInt(3), r.nextInt(4) == 0));
        return list;
    }

    private static OldFilters.Entry first(List<OldFilters.Entry> list, ItemStack stack) {
        return list.stream().filter(e -> e.rule().matches(stack)).findFirst().orElse(null);
    }

    private static boolean passes(OldFilters.Filter filter, ItemStack stack) {
        return (first(filter.rules(), stack) != null) == filter.whitelist();
    }

    private static int amount(OldFilters.Filter filter, ItemStack stack) {
        var entry = filter.whitelist() ? first(filter.rules(), stack) : null;
        return entry == null ? 0 : entry.amount();
    }

    private static boolean kept(FilterList now, List<OldFilters.Entry> old) {
        return old.stream().allMatch(e -> now.filters().stream().anyMatch(f -> f.rules().stream().anyMatch(e.rule()::same)));
    }

    /** What 1.176's magnet did with a stack, against what the filters made from its settings do: pulled, voided, sent, taken. */
    private static void oldMagnets(ServerPlayer p) {
        List<ItemStack> all = samples(p);
        Random r = new Random(1177);
        int wrong = 0, lost = 0, most = 0, compared = 0;
        String example = "";

        for (int round = 0; round < ROUNDS; round++) {
            int size = round % 10 == 0 ? 12 : 3;
            var pickup = new OldFilters.Filter(r.nextBoolean(), entries(r, all, size));
            var ae = new OldFilters.Filter(r.nextBoolean(), entries(r, all, size));
            var voids = entries(r, all, size);
            boolean aeOn = r.nextBoolean(), over = r.nextBoolean(), voidOn = r.nextBoolean(), protect = r.nextBoolean();
            var now = OldFilters.magnet(pickup, ae, voids, aeOn, over, voidOn, protect);
            most = Math.max(most, now.filters().size());
            if (!kept(now, pickup.rules()) || !kept(now, ae.rules()) || !kept(now, voids))
                lost++;

            for (ItemStack stack : all)
                for (int carried : new int[] {0, 5, 40, 200}) {
                    boolean mayVoid = r.nextInt(8) != 0;
                    int count = stack.getCount();

                    int limit = amount(pickup, stack);
                    boolean pulled = passes(pickup, stack) && (limit == 0 || carried < limit);
                    var trash = voidOn && mayVoid && !(protect && !stack.getComponentsPatch().isEmpty()) ? first(voids, stack) : null;
                    int gone = 0, sent = 0;
                    if (trash != null)
                        gone = count - Math.min(count, Math.max(0, trash.amount() - carried));
                    else if (aeOn && passes(ae, stack))
                        sent = Math.max(0, count - Math.max(0, amount(ae, stack) - carried));

                    MagnetFilter f = now.pick(stack, mayVoid);
                    int stays = Math.max(0, f.amount(stack) - carried), goneNow = 0, sentNow = 0;
                    if (f.action() == Action.VOID)
                        goneNow = count - Math.min(count, stays);
                    else if (f.action() == Action.AE2)
                        sentNow = Math.max(0, count - stays);

                    compared++;
                    if (pulled != pulls(f, stack, carried) || gone != goneNow || sent != sentNow || over != (now.full() == Full.AE2)) {
                        wrong++;
                        if (example.isEmpty())
                            example = stack + " carried " + carried + ": pulled " + pulled + "/" + pulls(f, stack, carried) + " void " + gone + "/" + goneNow
                                    + " ae " + sent + "/" + sentNow + "\n  pickup " + pickup + "\n  ae " + aeOn + " " + ae + "\n  voids " + voidOn + " " + voids
                                    + "\n  now " + now;
                    }
                }
        }

        check("old settings: " + ROUNDS + " random magnets do what they did, " + compared + " cases, up to " + most + " filters", wrong == 0,
                wrong + " differ, first: " + example);
        check("old settings: no entry of a magnet is dropped", lost == 0, lost + " lost some");
    }

    private static void oldMagnetars(ServerPlayer p) {
        List<ItemStack> all = samples(p);
        Random r = new Random(771);
        int wrong = 0, lost = 0, most = 0, compared = 0;
        String example = "";

        for (int round = 0; round < ROUNDS; round++) {
            int size = round % 10 == 0 ? 7 : 3;
            var collect = new OldFilters.Filter(r.nextBoolean(), entries(r, all, size));
            var voids = entries(r, all, size);
            var sides = entries(r, all, size);
            boolean protect = r.nextBoolean(), me = r.nextInt(3) == 0;
            Optional<Direction> other = r.nextBoolean() ? Optional.empty() : Optional.of(Direction.values()[r.nextInt(6)]);
            // Choosing where the rest goes ended "automatic", so they never came together.
            var routing = new OldFilters.Routing(sides, other, me, r.nextBoolean(), !me && other.isEmpty() && r.nextBoolean());
            Direction mounted = Direction.values()[r.nextInt(6)];
            var now = OldFilters.magnetar(collect, voids, protect, routing, mounted);
            most = Math.max(most, now.filters().size());
            // A side for something a list never collected did nothing, but is still there, paused.
            if (!kept(now, collect.rules()) || !kept(now, voids) || !kept(now, sides) || now.chest() != routing.fallback())
                lost++;

            for (ItemStack stack : all)
                for (boolean linked : new boolean[] {false, true}) {
                    boolean mayVoid = r.nextInt(8) != 0;
                    // An empty side is the network.
                    var ranked = sides.stream().filter(e -> e.rule().matches(stack))
                            .sorted(Comparator.comparingInt(OldFilters.Entry::priority).reversed())
                            .map(e -> e.me() ? Optional.<Direction>empty() : Optional.of(e.side().orElse(mounted))).distinct().toList();
                    var into = ranked.isEmpty() ? List.of(me || routing.automatic() && linked ? Optional.<Direction>empty()
                            : Optional.of(routing.rest().orElse(mounted))) : ranked;
                    var trash = mayVoid && !(protect && !stack.getComponentsPatch().isEmpty()) ? first(voids, stack) : null;
                    String was = trash != null ? "void " + trash.amount() + (trash.amount() > 0 ? into : "")
                            : passes(collect, stack) ? "store " + amount(collect, stack) + into : "leave";

                    MagnetFilter f = now.pick(stack, mayVoid);
                    var to = f.dests().stream().map(d -> d == Dest.ME || d == Dest.AUTO && linked ? Optional.<Direction>empty()
                            : Optional.of(d.side(mounted))).distinct().toList();
                    String is = f.action() == Action.LEAVE ? "leave" : f.action() == Action.VOID
                            ? "void " + f.amount(stack) + (f.amount(stack) > 0 ? to : "") : "store " + f.amount(stack) + to;

                    compared++;
                    if (!was.equals(is)) {
                        wrong++;
                        if (example.isEmpty())
                            example = stack + " linked " + linked + ": was " + was + ", is " + is + "\n  collect " + collect + "\n  voids " + voids
                                    + "\n  routing " + routing + "\n  now " + now;
                    }
                }
        }

        check("old settings: " + ROUNDS + " random Magnetars do what they did, " + compared + " cases, up to " + most + " filters", wrong == 0,
                wrong + " differ, first: " + example);
        check("old settings: no entry of a Magnetar is dropped", lost == 0, lost + " lost some");
    }

    // ---- a real magnet ----

    private static void set(ServerPlayer p, FilterList filters) {
        MagnetCheck.set(p, s -> s.withFilters(filters));
    }

    private static void link(ServerPlayer p, BlockPos at) {
        if (at == null)
            MagnetHandler.findEquipped(p).remove(FoxsTweaksComponents.MAGNET_LINK.get());
        else
            MagnetHandler.findEquipped(p).set(FoxsTweaksComponents.MAGNET_LINK.get(), GlobalPos.of(p.level().dimension(), at));
    }

    private static void magnetSteps() {
        BlockPos[] was = new BlockPos[1];
        MagnetCheck.onServer(5, p -> {
            MagnetCheck.reset(p);
            // Beside the network, away from the Magnetars of the steps before.
            was[0] = MagnetCheck.home;
            p.teleportTo(MagnetCheck.home.getX() + 0.5, MagnetCheck.home.getY(), MagnetCheck.home.getZ() + 0.5);
            var drive = drive(p);
            for (int i = 0; i < drive.getSlots(); i++)
                drive.extractItem(i, 1, false);
            drive.insertItem(0, new ItemStack(MagnetCheck.ae("item_storage_cell_1k")), false);
            MagnetHandler.findEquipped(p).set(FoxsTweaksComponents.MAGNET.get(), MagnetSettings.DEFAULT.withFlags(
                    MagnetSettings.DEFAULT.flags().toggled(MagnetSettings.Flags.IGNORE_OWN)));
            link(p, MagnetCheck.wap);
        });
        // A mod's four filters on real drops, in the order they are in.
        MagnetCheck.onServer(20, p -> {
            set(p, row(of(Action.VOID, 10, "minecraft:cobblestone"), of(Action.AE2, 6, "#c:gems/diamond"),
                    of(Action.LEAVE, 0, "minecraft:sand"), of(Action.TAKE, 20, "@minecraft")).withRest(LEAVE));
            MagnetCheck.drop(p, Items.COBBLESTONE, 30, 5);
            MagnetCheck.drop(p, Items.DIAMOND, 20, 5);
            MagnetCheck.drop(p, Items.SAND, 3, 5);
            MagnetCheck.drop(p, Items.COAL, 20, 5);
            MagnetCheck.drop(p, MagnetCheck.ae("certus_quartz_crystal"), 2, 5);
        });
        MagnetCheck.onServer(50, p -> {
            check("magnet: Void keeps what it should on me", MagnetCheck.count(p, Items.COBBLESTONE) == 10
                    && MagnetCheck.onGround(p, Items.COBBLESTONE) == 0, "has " + MagnetCheck.count(p, Items.COBBLESTONE));
            check("magnet: AE2 keeps 6 on me and sends the rest", MagnetCheck.count(p, Items.DIAMOND) == 6
                    && MagnetCheck.inNetwork(p, Items.DIAMOND) == 14, MagnetCheck.count(p, Items.DIAMOND) + " and "
                    + MagnetCheck.inNetwork(p, Items.DIAMOND));
            check("magnet: Leave leaves it", MagnetCheck.onGround(p, Items.SAND) == 3, "ground " + MagnetCheck.onGround(p, Items.SAND));
            check("magnet: Rest set to Leave leaves what no filter matches", MagnetCheck.onGround(p, MagnetCheck.ae("certus_quartz_crystal")) == 2, "gone");
            MagnetCheck.drop(p, Items.COAL, 5, 5);
        });
        MagnetCheck.onServer(40, p -> {
            check("magnet: Take stops at 20", MagnetCheck.count(p, Items.COAL) == 20 && MagnetCheck.onGround(p, Items.COAL) == 5,
                    "has " + MagnetCheck.count(p, Items.COAL));
            // The same with the void filter paused: the next one that matches takes over.
            MagnetCheck.reset(p);
            set(p, row(of(Action.VOID, 0, "minecraft:cobblestone").paused(true)));
            MagnetCheck.drop(p, Items.COBBLESTONE, 9, 5);
        });
        MagnetCheck.onServer(40, p -> {
            check("magnet: a paused void filter voids nothing", MagnetCheck.count(p, Items.COBBLESTONE) == 9, "has " + MagnetCheck.count(p, Items.COBBLESTONE));
            MagnetCheck.reset(p);
            MagnetCheck.fill(p);
            set(p, FilterList.MAGNET.withFull(Full.VOID));
            MagnetCheck.drop(p, Items.FLINT, 5, 5);
            var keep = new net.minecraft.world.entity.item.ItemEntity(p.level(), MagnetCheck.home.getX() + 4.5, MagnetCheck.home.getY() + 0.3,
                    MagnetCheck.home.getZ() + 0.5, named(Items.CLAY_BALL, 2), 0, 0, 0);
            p.level().addFreshEntity(keep);
            MagnetCheck.thrown(p, Items.APPLE, 2, 3);
        });
        MagnetCheck.onServer(80, p -> {
            check("full magnet, Full is Void: what does not fit is gone", MagnetCheck.onGround(p, Items.FLINT) == 0, "ground "
                    + MagnetCheck.onGround(p, Items.FLINT));
            check("full magnet, Full is Void: a named item is spared", MagnetCheck.onGround(p, Items.CLAY_BALL) == 2, "gone");
            check("full magnet, Full is Void: what a player threw is spared", MagnetCheck.onGround(p, Items.APPLE) == 2, "gone");
            entitiesGone(p);
            // Leave: not even with Full set to Void.
            set(p, row(of(Action.LEAVE, 0, "minecraft:flint")).withFull(Full.VOID));
            MagnetCheck.drop(p, Items.FLINT, 5, 1);
            p.moveTo(p.getX() + 1, p.getY(), p.getZ());
        });
        MagnetCheck.onServer(30, p -> {
            check("full magnet, Full is Void: an item to be left is spared", MagnetCheck.onGround(p, Items.FLINT) == 5, "ground "
                    + MagnetCheck.onGround(p, Items.FLINT));
            entitiesGone(p);
            p.teleportTo(MagnetCheck.home.getX() + 0.5, MagnetCheck.home.getY(), MagnetCheck.home.getZ() + 0.5);
            // Meant for the network, which is not linked at all.
            link(p, null);
            set(p, row(of(Action.AE2, 0, "minecraft:diamond")).withFull(Full.VOID));
            MagnetCheck.drop(p, Items.DIAMOND, 3, 4);
        });
        MagnetCheck.onServer(40, p -> {
            check("full magnet, Full is Void: kept while AE2 is not linked", MagnetCheck.onGround(p, Items.DIAMOND) == 3, "gone");
            // Linked to an access point that is not there, as when it is out of range or without power.
            link(p, MagnetCheck.wap.above(40));
        });
        MagnetCheck.onServer(40, p -> {
            check("full magnet, Full is Void: kept while AE2 is offline", MagnetCheck.onGround(p, Items.DIAMOND) == 3, "gone");
            p.getInventory().clearContent();
        });
        MagnetCheck.onServer(30, p -> {
            check("magnet: with AE2 offline its items come to me", MagnetCheck.count(p, Items.DIAMOND) == 3, "has " + MagnetCheck.count(p, Items.DIAMOND));
            link(p, MagnetCheck.wap);
            MagnetCheck.fill(p);
            // Now the network is there, and full to the last item.
            var storage = grid(p).getStorageService().getInventory();
            for (Item item : List.of(Items.EMERALD, Items.DIAMOND))
                storage.insert(appeng.api.stacks.AEItemKey.of(item), 1_000_000, appeng.api.config.Actionable.MODULATE,
                        appeng.api.networking.security.IActionSource.empty());
            MagnetCheck.drop(p, Items.LAPIS_LAZULI, 6, 4);
            set(p, row(of(Action.AE2, 0, "minecraft:diamond", "minecraft:lapis_lazuli")).withFull(Full.VOID));
        });
        MagnetCheck.onServer(30, p -> MagnetCheck.drop(p, Items.DIAMOND, 6, 4));
        MagnetCheck.onServer(40, p -> {
            check("full magnet, Full is Void: gone once AE2 is really full of it", MagnetCheck.onGround(p, Items.DIAMOND) == 0, "ground "
                    + MagnetCheck.onGround(p, Items.DIAMOND));
            check("full magnet, Full is Void: an item the network never held is spared", MagnetCheck.onGround(p, Items.LAPIS_LAZULI) == 6, "gone");
            entitiesGone(p);
            ServerConfig.MAGNET_ALLOW_VOID.set(false);
            set(p, row(of(Action.VOID, 0, "minecraft:cobblestone")).withFull(Full.VOID));
            MagnetCheck.drop(p, Items.FLINT, 5, 4);
            MagnetCheck.drop(p, Items.COBBLESTONE, 5, 4);
        });
        MagnetCheck.onServer(40, p -> {
            check("magnet: with voiding forbidden nothing is deleted", MagnetCheck.onGround(p, Items.FLINT) == 5
                    && MagnetCheck.onGround(p, Items.COBBLESTONE) == 5, "ground " + MagnetCheck.onGround(p, Items.FLINT) + " "
                    + MagnetCheck.onGround(p, Items.COBBLESTONE));
            ServerConfig.MAGNET_ALLOW_VOID.set(true);
            MagnetCheck.reset(p);
            set(p, FilterList.MAGNET);
            link(p, null);
            // Settings sent by a client are put in order before they are used.
            MagnetHandler.findEquipped(p).set(FoxsTweaksComponents.MAGNET.get(), MagnetSettings.DEFAULT);
        });
        MagnetCheck.step(5, mc -> PacketDistributor.sendToServer(new MagnetNetwork.Save(false, MagnetSettings.DEFAULT.withRange(9999)
                .withFilters(FilterList.MAGNET.withRest(MagnetFilter.of(Action.VOID))))));
        MagnetCheck.onServer(10, p -> {
            var s = MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get());
            check("magnet: a client cannot send a Rest that voids, or any range", s.filters().rest().action() == Action.LEAVE && s.range() == 32, s.toString());
            MagnetHandler.findEquipped(p).set(FoxsTweaksComponents.MAGNET.get(), MagnetSettings.DEFAULT.withFlags(
                    MagnetSettings.DEFAULT.flags().toggled(MagnetSettings.Flags.ENABLED)));
        });
    }

    private static void entitiesGone(ServerPlayer p) {
        p.serverLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new AABB(MagnetCheck.home).inflate(40))
                .forEach(net.minecraft.world.entity.Entity::discard);
    }

    private static net.neoforged.neoforge.items.IItemHandler drive(ServerPlayer p) {
        return p.serverLevel().getCapability(Capabilities.ItemHandler.BLOCK, MagnetCheck.wap.below(2), null);
    }

    private static appeng.api.networking.IGrid grid(ServerPlayer p) {
        return ((appeng.api.implementations.blockentities.IWirelessAccessPoint) p.level().getBlockEntity(MagnetCheck.wap)).getGrid();
    }

    // ---- a real Magnetar ----

    private static ItemCollectorBlockEntity star(ServerPlayer p) {
        return (ItemCollectorBlockEntity) p.level().getBlockEntity(chest.above());
    }

    private static int stored(ServerPlayer p, Item item) {
        return p.level().getBlockEntity(chest) instanceof Container c ? c.countItem(item) : 0;
    }

    private static void brim(ServerPlayer p) {
        var c = (Container) p.level().getBlockEntity(chest);
        for (int i = 0; i < c.getContainerSize(); i++)
            c.setItem(i, new ItemStack(Items.BEDROCK, 64));
    }

    private static void put(ServerPlayer p, ItemStack stack) {
        p.level().addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(p.level(), chest.getX() + 2.5, chest.getY() + 0.3, chest.getZ() + 0.5,
                stack, 0, 0, 0));
    }

    private static int lies(ServerPlayer p, Item item) {
        return p.serverLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new AABB(chest).inflate(12), e -> e.getItem().is(item))
                .stream().mapToInt(e -> e.getItem().getCount()).sum();
    }

    private static void clear(ServerPlayer p) {
        p.serverLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new AABB(chest).inflate(12))
                .forEach(net.minecraft.world.entity.Entity::discard);
    }

    private static void magnetarSteps() {
        MagnetCheck.onServer(5, p -> {
            chest = MagnetCheck.home.offset(0, 0, 60);
            p.teleportTo(p.serverLevel(), chest.getX() + 0.5, chest.getY(), chest.getZ() + 9.5, 180, 10);
            p.level().setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
            p.level().setBlockAndUpdate(chest.above(), MagnetBlocks.ITEM_COLLECTOR.get().defaultBlockState());
        });
        MagnetCheck.onServer(10, p -> {
            brim(p);
            star(p).setFilters(FilterList.MAGNETAR.withFull(Full.VOID));
            put(p, new ItemStack(Items.FLINT, 5));
            put(p, named(Items.CLAY_BALL, 2));
        });
        MagnetCheck.onServer(30, p -> {
            check("Magnetar, Full is Void: gone when the chest is full", lies(p, Items.FLINT) == 0, "ground " + lies(p, Items.FLINT));
            check("Magnetar, Full is Void: a named item is spared", lies(p, Items.CLAY_BALL) == 2, "gone");
            clear(p);
            p.level().setBlockAndUpdate(chest, Blocks.AIR.defaultBlockState());
            put(p, new ItemStack(Items.FLINT, 5));
        });
        MagnetCheck.onServer(30, p -> {
            check("Magnetar, Full is Void: kept while the chest is gone", lies(p, Items.FLINT) == 5, "ground " + lies(p, Items.FLINT));
            // To void it outright it needs no chest.
            star(p).setFilters(FilterList.MAGNETAR.withFilters(List.of(of(Action.VOID, 0, "minecraft:flint"))));
        });
        MagnetCheck.onServer(30, p -> {
            check("Magnetar: a void filter works without a chest", lies(p, Items.FLINT) == 0, "ground " + lies(p, Items.FLINT));
            p.level().setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
            brim(p);
            // Linked, but to nothing that answers: the network is offline.
            var stack = new ItemStack(MagnetBlocks.ITEM_COLLECTOR_ITEM.get());
            appeng.api.features.GridLinkables.get(stack.getItem()).link(stack, GlobalPos.of(p.level().dimension(), MagnetCheck.wap.above(40)));
            star(p).applyComponentsFromItemStack(stack);
        });
        for (boolean fallback : new boolean[] {false, true}) {
            MagnetCheck.onServer(30, p -> {
                star(p).setFilters(FilterList.MAGNETAR.withFilters(List.of(of(Action.AE2, 0, "minecraft:diamond"))).withFull(Full.VOID).withChest(fallback));
                put(p, new ItemStack(Items.DIAMOND, 5));
            });
            MagnetCheck.onServer(30, p -> {
                check("Magnetar, Full is Void: kept while AE2 is offline" + (fallback ? ", with the chest full as well" : ""),
                        star(p).status().equals("offline") && lies(p, Items.DIAMOND) == 5, star(p).status() + " ground " + lies(p, Items.DIAMOND));
                clear(p);
            });
        }
        MagnetCheck.onServer(5, p -> {
            ((Container) p.level().getBlockEntity(chest)).clearContent();
            put(p, new ItemStack(Items.DIAMOND, 5));
        });
        MagnetCheck.onServer(30, p -> {
            check("Magnetar: with AE2 offline the chest takes it", stored(p, Items.DIAMOND) == 5, "chest " + stored(p, Items.DIAMOND));
            // Leave wins over a later Store, a paused filter does nothing, and Rest has a side of its own.
            star(p).setFilters(FilterList.MAGNETAR.withFilters(List.of(of(Action.LEAVE, 0, "minecraft:sand"),
                    of(Action.VOID, 0, "minecraft:gravel").paused(true), of(Action.TAKE, 12, "minecraft:coal").to(Dest.MOUNTED)))
                    .withRest(TAKE.to(Dest.DOWN)));
            put(p, new ItemStack(Items.SAND, 4));
            put(p, new ItemStack(Items.GRAVEL, 4));
            put(p, new ItemStack(Items.COAL, 30));
        });
        MagnetCheck.onServer(30, p -> {
            check("Magnetar: Leave, a paused void and Store with a stop", lies(p, Items.SAND) == 4 && stored(p, Items.GRAVEL) == 4
                    && stored(p, Items.COAL) == 12 && lies(p, Items.COAL) == 18, "sand " + lies(p, Items.SAND) + " gravel " + stored(p, Items.GRAVEL)
                    + " coal " + stored(p, Items.COAL) + " + " + lies(p, Items.COAL));
            clear(p);
            var saved = star(p).saveCustomOnly(p.registryAccess());
            var was = star(p).filters();
            star(p).loadCustomOnly(saved, p.registryAccess());
            check("Magnetar: its filters survive a reload", star(p).filters().equals(was) && was.filters().size() == 3, star(p).filters().toString());
        });
    }

    // ---- experience ----

    private static long points(ServerPlayer p) {
        return LevelPoints.of(p.experienceLevel, p.experienceProgress);
    }

    private static void level(ServerPlayer p, int level, float part) {
        p.setExperienceLevels(level);
        p.setExperiencePoints((int) (part * p.getXpNeededForNextLevel()));
    }

    private static void xpSteps() {
        long[] sum = new long[1];
        MagnetCheck.onServer(5, p -> {
            clear(p);
            star(p).applyComponentsFromItemStack(new ItemStack(MagnetBlocks.ITEM_COLLECTOR_ITEM.get()));
            star(p).setXp(CollectorXp.Settings.NONE);
            level(p, 30, 0.4F);
            sum[0] = points(p);
        });
        move(true, 1);
        MagnetCheck.onServer(10, p -> check("levels: Store takes one level, the bar stays where it was", p.experienceLevel == 29
                && Math.abs(p.experienceProgress - 0.4F) < 0.02F && points(p) + xp(p).points() == sum[0], state(p)));
        move(true, 10);
        MagnetCheck.onServer(10, p -> check("levels: with Shift ten more", p.experienceLevel == 19 && points(p) + xp(p).points() == sum[0], state(p)));
        move(false, 1);
        MagnetCheck.onServer(10, p -> check("levels: Retrieve gives one back", p.experienceLevel == 20 && points(p) + xp(p).points() == sum[0], state(p)));
        move(true, MagnetNetwork.CollectorXpMove.ALL);
        MagnetCheck.onServer(10, p -> {
            check("levels: Ctrl stores all of it", p.experienceLevel == 0 && points(p) == 0 && xp(p).points() == sum[0], state(p));
            check("levels: nothing is pushed or drained by itself", xp(p).settings().equals(CollectorXp.Settings.NONE), xp(p).settings().toString());
        });
        move(true, 1);
        move(false, MagnetNetwork.CollectorXpMove.ALL);
        MagnetCheck.onServer(10, p -> {
            check("levels: and gives all of it back, to the point", p.experienceLevel == 30 && points(p) == sum[0] && xp(p).points() == 0, state(p));
            // As little as there is, and as much.
            Random r = new Random(5);
            int wrong = 0;
            String example = "";
            for (int i = 0; i < 4000; i++) {
                if (i % 50 == 0) {
                    level(p, r.nextInt(i % 100 == 0 ? 60 : 9000), r.nextFloat());
                    xp(p).stored(r.nextInt(3) == 0 ? Integer.MAX_VALUE - r.nextInt(5000) : r.nextInt(100_000));
                }
                long before = points(p) + xp(p).points();
                String was = state(p);
                boolean store = r.nextBoolean();
                int levels = List.of(1, 10, 37, MagnetNetwork.CollectorXpMove.ALL).get(r.nextInt(4));
                xp(p).move(p, store, levels);
                if (points(p) + xp(p).points() != before || xp(p).points() < 0) {
                    wrong++;
                    if (example.isEmpty())
                        example = was + " " + (store ? "store " : "retrieve ") + levels + " -> " + state(p);
                }
            }
            check("levels: 4000 random moves lose and make nothing", wrong == 0, wrong + " wrong: " + example);
            xp(p).stored(500);
            level(p, 0, 0);
            sum[0] = 500;
        });
        // Not from anywhere, and not on someone else's.
        MagnetCheck.onServer(5, p -> p.teleportTo(p.serverLevel(), chest.getX() + 0.5, chest.getY(), chest.getZ() + 260.5, 180, 10));
        move(false, 1);
        MagnetCheck.onServer(10, p -> {
            check("levels: out of reach nothing moves", xp(p).points() == 500 && points(p) == 0, state(p));
            p.teleportTo(p.serverLevel(), chest.getX() + 0.5, chest.getY(), chest.getZ() + 9.5, 180, 10);
            star(p).setArea(star(p).area().owned(new java.util.UUID(7, 7), "Someone"));
            cheats(p, false);
            check("levels: this player is no operator now", !p.hasPermissions(2), "still one");
        });
        move(false, 1);
        MagnetCheck.step(2, mc -> PacketDistributor.sendToServer(new MagnetNetwork.CollectorFilters(chest.above(), FilterList.MAGNETAR.withFull(Full.VOID))));
        MagnetCheck.onServer(10, p -> {
            check("levels: someone else's Magnetar gives nothing", xp(p).points() == 500 && points(p) == 0, state(p));
            check("Magnetar: nor can its filters be changed", star(p).filters().full() == Full.LEAVE, star(p).filters().toString());
            star(p).setArea(star(p).area().owned(p.getUUID(), "Dev"));
        });
        move(false, -5);
        move(false, 0);
        MagnetCheck.onServer(10, p -> check("levels: a made-up number does nothing", xp(p).points() == 500 && points(p) == 0, state(p)));
        move(false, 1);
        MagnetCheck.onServer(10, p -> {
            check("levels: its owner needs no operator rights", p.experienceLevel == 1 && points(p) + xp(p).points() == 500, state(p));
            cheats(p, true);
            tank(p);
        });
        // What the client was told, for the window and for tooltips that ask there.
        MagnetCheck.step(25, mc -> {
            var c = (ItemCollectorBlockEntity) mc.level.getBlockEntity(chest.above());
            var seen = mc.level.getCapability(Capabilities.FluidHandler.BLOCK, chest.above(), Direction.UP);
            check("tank: the client sees the same amount", c.xp().points() == 107_000_000 && seen.getFluidInTank(0).getAmount() == 107_000_000L * CollectorXp.rate(c.xp().fluid()), c.xp().points() + " " + seen.getFluidInTank(0));
        });
        MagnetCheck.onServer(5, p -> {
            var beside = p.serverLevel().getCapability(Capabilities.FluidHandler.BLOCK, chest.above().east(), Direction.WEST);
            check("tank: nothing is sent anywhere until a fluid is picked", beside.getFluidInTank(0).isEmpty() && xp(p).points() == 107_000_000,
                    beside.getFluidInTank(0).toString());
        });
    }

    private static CollectorXp xp(ServerPlayer p) {
        return star(p).xp();
    }

    private static String state(ServerPlayer p) {
        return "level " + p.experienceLevel + " + " + p.experienceProgress + " (" + points(p) + "), stored " + xp(p).points();
    }

    /** As the button does: through the server's own look at who asks. */
    private static void move(boolean store, int levels) {
        MagnetCheck.step(5, mc -> PacketDistributor.sendToServer(new MagnetNetwork.CollectorXpMove(chest.above(), store, levels)));
    }

    /** The owner of a single-player world is an operator only while its cheats are on. */
    private static void cheats(ServerPlayer p, boolean on) {
        try {
            var field = net.minecraft.world.level.storage.PrimaryLevelData.class.getDeclaredField("settings");
            field.setAccessible(true);
            var data = p.server.getWorldData();
            var s = (net.minecraft.world.level.LevelSettings) field.get(data);
            field.set(data, new net.minecraft.world.level.LevelSettings(s.levelName(), s.gameType(), s.hardcore(), s.difficulty(), on, s.gameRules(),
                    s.getDataConfiguration()));
        } catch (ReflectiveOperationException e) {
            check("cheats can be switched", false, e.toString());
        }
    }

    /** The buffer as pipes and Jade see it, with no fluid picked: something is in there, and it can be pulled for what it is worth. */
    private static void tank(ServerPlayer p) {
        var fluids = CollectorXp.fluids();
        MagnetCheck.info("xp fluids: " + fluids.stream().map(f -> BuiltInRegistries.FLUID.getKey(f) + " " + CollectorXp.rate(f)).toList());
        star(p).setXp(CollectorXp.Settings.NONE);
        var tank = p.serverLevel().getCapability(Capabilities.FluidHandler.BLOCK, chest.above(), Direction.UP);
        Fluid first = fluids.getFirst();
        int rate = CollectorXp.rate(first);

        xp(p).stored(100);
        check("tank: with no fluid picked it shows the first one, not nothing", tank.getTanks() == 1 && tank.getFluidInTank(0).is(first)
                && tank.getFluidInTank(0).getAmount() == 100 * rate, tank.getFluidInTank(0).toString());
        check("tank: an empty one shows nothing", emptied(p, tank), tank.getFluidInTank(0).toString());

        xp(p).stored(100);
        var out = tank.drain(rate * 3 + 1, FluidAction.EXECUTE);
        check("tank: a pull costs what it shows", out.is(first) && out.getAmount() == rate * 3 + 1 && xp(p).points() == 97
                && tank.getFluidInTank(0).getAmount() == 97 * rate - 1 && xp(p).stored() == 96, out + ", points " + xp(p).points());

        // Any fluids, in any order, in any bites: never more than was in it, never a whole point less.
        Random r = new Random(9);
        String wrong = "";
        for (int round = 0; round < 400 && wrong.isEmpty(); round++) {
            int start = r.nextInt(400) + 1, switches = 0;
            double given = 0;
            xp(p).stored(start);
            star(p).setXp(CollectorXp.Settings.NONE);
            for (int i = 0; i < 40; i++) {
                if (r.nextInt(4) == 0) {
                    Fluid next = fluids.get(r.nextInt(fluids.size()));
                    star(p).setXp(CollectorXp.Settings.NONE.as(r.nextInt(4) == 0 ? Optional.empty() : Optional.of(BuiltInRegistries.FLUID.getKey(next))));
                    switches++;
                }
                var got = tank.drain(r.nextInt(150), FluidAction.EXECUTE);
                if (!got.isEmpty())
                    given += got.getAmount() / (double) CollectorXp.rate(got.getFluid());
            }
            double left = tank.getFluidInTank(0).isEmpty() ? 0 : tank.getFluidInTank(0).getAmount() / (double) CollectorXp.rate(tank.getFluidInTank(0).getFluid());
            if (given + left > start + 1e-6 || given + left < start - 1.0 - switches)
                wrong = start + " points: " + given + " given, " + left + " left, " + switches + " switches";
        }
        check("tank: changing the fluid while pulling never makes any", wrong.isEmpty(), wrong);

        // With rates that differ, which this pack's may not.
        var rates = List.copyOf(ServerConfig.MAGNETAR_XP_RATES.get());
        Fluid last = fluids.getLast();
        ServerConfig.MAGNETAR_XP_RATES.set(List.of(BuiltInRegistries.FLUID.getKey(last) + "=7"));
        star(p).setXp(CollectorXp.Settings.NONE);
        xp(p).stored(10);
        int a = tank.drain(CollectorXp.rate(first) / 2, FluidAction.EXECUTE).getAmount();
        star(p).setXp(CollectorXp.Settings.NONE.as(Optional.of(BuiltInRegistries.FLUID.getKey(last))));
        int b = tank.drain(Integer.MAX_VALUE, FluidAction.EXECUTE).getAmount();
        check("tank: half a point out as one fluid, the rest as another", last == first || a / (double) CollectorXp.rate(first) + b / 7.0 <= 10
                && b >= 10 * 7 - 4 && xp(p).points() == 0, a + " mB and " + b + " mB, points " + xp(p).points());
        ServerConfig.MAGNETAR_XP_RATES.set(rates);

        // Without any XP fluid in the pack.
        Map<TagKey<Fluid>, List<Holder<Fluid>>> tags = new HashMap<>();
        BuiltInRegistries.FLUID.getTags().forEach(t -> tags.put(t.getFirst(), t.getSecond().stream().toList()));
        var fewer = new HashMap<>(tags);
        fewer.put(CollectorXp.FLUIDS, List.of());
        star(p).setXp(CollectorXp.Settings.NONE);
        xp(p).stored(100);
        BuiltInRegistries.FLUID.bindTags(fewer);
        try {
            check("tank: without an XP fluid in the pack there is none, and nothing is lost", tank.getTanks() == 0 && tank.getFluidInTank(0).isEmpty()
                    && tank.drain(1000, FluidAction.EXECUTE).isEmpty() && xp(p).fluid() == net.minecraft.world.level.material.Fluids.EMPTY
                    && xp(p).points() == 100, tank.getTanks() + " " + tank.getFluidInTank(0));
        } finally {
            BuiltInRegistries.FLUID.bindTags(tags);
        }
        check("tank: the tags are back", CollectorXp.fluids().equals(fluids), "different");

        // More than a fluid amount can say, and the most that one just can.
        xp(p).stored(2_000_000_000);
        check("tank: more than a fluid amount can say shows as the most there is", tank.getFluidInTank(0).getAmount() == Integer.MAX_VALUE
                && tank.drain(rate * 7, FluidAction.EXECUTE).getAmount() == rate * 7 && xp(p).points() == 1_999_999_993,
                tank.getFluidInTank(0) + " " + xp(p).points());
        xp(p).stored(107_000_000);
        check("tank: a large store shows as much as a tank can, and pulls stay exact", tank.getFluidInTank(0).getAmount() == Math.min(107_000_000L * rate,
                Integer.MAX_VALUE) && tank.getTankCapacity(0) >= tank.getFluidInTank(0).getAmount()
                && tank.drain(rate * 7, FluidAction.SIMULATE).getAmount() == rate * 7 && xp(p).points() == 107_000_000, tank.getFluidInTank(0).toString());

        // A tank beside it gets nothing while no fluid is picked.
        p.level().setBlockAndUpdate(chest.above().east(),
                BuiltInRegistries.BLOCK.get(ResourceLocation.parse("pneumaticcraft:small_tank")).defaultBlockState());
        star(p).setXp(CollectorXp.Settings.NONE.to(Optional.of(Dest.EAST)));
    }

    private static boolean emptied(ServerPlayer p, net.neoforged.neoforge.fluids.capability.IFluidHandler tank) {
        xp(p).stored(0);
        return tank.getFluidInTank(0).isEmpty();
    }

    private static void check(String name, boolean ok, String why) {
        MagnetCheck.check(name, ok, why);
    }
}
