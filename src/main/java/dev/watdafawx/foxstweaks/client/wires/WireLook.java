package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.Box;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.LinkState;
import dev.watdafawx.foxstweaks.wires.Linked;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireGraph;
import dev.watdafawx.foxstweaks.wires.WireSnapshot;
import dev.watdafawx.foxstweaks.wires.WireView;
import dev.watdafawx.foxstweaks.wires.carry.Carrier;
import dev.watdafawx.foxstweaks.wires.me.MeLink;
import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.DefaultedRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;

/** How boxes, wires and filter entries read on the chart: names, icons, short descriptions. */
final class WireLook {
    private static final String KEY = "foxstweaks.wires.gui.";
    /** Mods whose "..._interface" blocks sit on an AE2 network. */
    private static final Set<String> AE2_FAMILY = Set.of("ae2", "extendedae", "megacells");

    static MutableComponent text(String key, Object... args) {
        return Component.translatable(KEY + key, args);
    }

    static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    // ---- boxes

    /** What stands behind a box of another network, or null for one of this network. */
    static @Nullable Linked linked(WireGraph graph, Box box) {
        return box.remote().isEmpty() ? null : graph.linked().get(box.id());
    }

    /** How many nodes a box has, also where the player may not know which. */
    static int size(WireGraph graph, Box box) {
        var linked = linked(graph, box);
        return linked != null ? linked.count() : box.nodes().size();
    }

    static List<NodeRef> members(WireGraph graph, Box box) {
        var linked = linked(graph, box);

        if (linked != null)
            return linked.nodes();

        return box.nodes().stream().map(graph.nodes()::get).filter(Objects::nonNull).toList();
    }

    /** The different blocks of a box, the most common first. */
    static List<ResourceLocation> blocks(WireGraph graph, Box box) {
        Map<ResourceLocation, Integer> count = new LinkedHashMap<>();
        members(graph, box).forEach(n -> count.merge(n.block(), 1, Integer::sum));
        List<ResourceLocation> blocks = new ArrayList<>(count.keySet());
        blocks.sort((a, b) -> count.get(b) - count.get(a));
        return blocks;
    }

    /** A block of a mod that has since been removed still reads as its id. */
    static Component blockName(ResourceLocation block) {
        return BuiltInRegistries.BLOCK.getOptional(block).map(b -> (Component) b.getName()).orElseGet(() -> Component.literal(block.toString()));
    }

    /** Empty when the block has no item. */
    static ItemStack blockIcon(ResourceLocation block) {
        return BuiltInRegistries.BLOCK.getOptional(block).map(b -> new ItemStack(b.asItem())).orElse(ItemStack.EMPTY);
    }

    static ItemStack icon(WireGraph graph, Box box) {
        var linked = linked(graph, box);
        var icon = linked != null ? linked.icon() : box.icon();
        var chosen = icon.isEmpty() ? null : ResourceLocation.tryParse(icon);

        if (chosen != null && BuiltInRegistries.ITEM.containsKey(chosen))
            return new ItemStack(BuiltInRegistries.ITEM.get(chosen));

        return blocks(graph, box).stream().map(WireLook::blockIcon).filter(s -> !s.isEmpty()).findFirst().orElse(ItemStack.EMPTY);
    }

    static Component title(WireGraph graph, Box box) {
        var linked = linked(graph, box);
        var name = linked != null ? linked.name() : box.name();

        if (!name.isEmpty())
            return Component.literal(name);

        // Of another network: its block may be all that is known.
        if (box.remote().isPresent())
            return java.util.Optional.ofNullable(ResourceLocation.tryParse(linked != null ? linked.icon() : box.icon())).map(WireLook::blockName).orElse(Component.literal("?"));

        var blocks = blocks(graph, box);
        return blocks.isEmpty() ? Component.literal("?") : blockName(blocks.getFirst());
    }

    /** The line under the title: how many of what, or where a lone node is. */
    static Component subtitle(WireGraph graph, Box box) {
        var linked = linked(graph, box);

        if (linked != null)
            return text("from", linked.networkName());

        var nodes = members(graph, box);
        var blocks = blocks(graph, box);

        if (nodes.size() > 1)
            return blocks.size() > 1 ? text("mixed", nodes.size()) : text("several", nodes.size(), blockName(blocks.getFirst()));

        return nodes.isEmpty() ? Component.empty() : place(nodes.getFirst());
    }

    static Component dimension(ResourceLocation id) {
        return Component.translatableWithFallback(id.toLanguageKey(id.getNamespace().equals("minecraft") ? KEY + "dimension" : "dimension"), id.toString());
    }

    /**
     * What a wire that moves nothing says for that status, instead of what one that moves does. Null where they say the same.
     */
    private static @Nullable String still(Kind kind, Status status) {
        return switch (status) {
            case MOVING -> kind == Kind.REDSTONE ? "signal" : kind == Kind.SOUL ? "soul" : null;
            case NOTHING_TO_MOVE -> kind == Kind.REDSTONE ? "no_signal" : kind == Kind.SOUL ? "no_souls" : null;
            case FULL -> kind == Kind.SOUL ? "no_speedup" : null;
            default -> null;
        };
    }

    static Component crossing(WireView.Line line, Component destination, boolean sends) {
        var doing = line.doing();
        var own = still(line.kind(), doing.status());
        var key = own != null ? own : lower(doing.status());
        var state = own != null ? text("now." + own) : switch (doing.status()) {
            case FULL -> text("full_or_refused");
            case MOVING, IDLE -> text("now." + key);
            default -> text("status." + key);
        };
        return text(sends ? "to_dimension" : "from_dimension", destination).append("  ·  ").append(state.withStyle(ChatFormatting.WHITE));
    }

    /** Position, and the dimension when the player is in another one. */
    static Component place(NodeRef node) {
        var pos = node.pos().toShortString();
        var level = Minecraft.getInstance().level;
        var here = level != null && level.dimension().location().equals(node.dimension());
        return Component.literal(here ? pos : pos + " \u00b7 " + node.dimension().getPath());
    }

    static boolean isInterface(NodeRef node) {
        return AE2_FAMILY.contains(node.block().getNamespace()) && node.block().getPath().endsWith("interface");
    }

    // ---- wires

    static Status status(Map<Integer, Status> all, Wire wire) {
        return wire.enabled() ? all.getOrDefault(wire.id(), Status.IDLE) : Status.OFF;
    }

    /** Worth saying on the wire itself: the ones that explain why nothing arrives. */
    static boolean speaks(Status status) {
        return status != Status.IDLE && status != Status.MOVING;
    }

    /** Nothing gets through, and only the player can change that. */
    static boolean problem(Status status) {
        return switch (status) {
            case FULL, UNLOADED, PAUSED, SLOT_GONE, NO_PATTERN, MISSING, NO_CPU, CANCELLED -> true;
            default -> false;
        };
    }

    /** The same in a word or two, for lines and lists. */
    static Component briefly(WireSnapshot data, Wire wire, Status status) {
        var own = still(wire.kind(), status);

        if (own != null && !own.equals("signal"))
            return text("status." + own);

        return status == Status.MISSING && data.missing().containsKey(wire.id()) ? text("status.missing_what", data.missing().get(wire.id())) : text("status." + lower(status));
    }

    /** Whether its source is an ME storage, which can craft what it lacks. */
    static boolean canCraft(WireGraph graph, Wire wire) {
        var from = graph.boxes().get(wire.from());
        return wire.kind().craftable() && MeLink.AE2 && from != null && members(graph, from).stream().anyMatch(NodeRef::storageNetwork);
    }

    /** The same short enough to stand beside a switch; {@link #now(WireSnapshot, Wire, Status)} has all of it. */
    static Component shortly(Kind kind, Status status) {
        var own = still(kind, status);
        return text("short." + (own != null ? own : lower(status)));
    }

    /** What a wire is doing, for its settings; for a paused one why. */
    static Component now(WireSnapshot data, Wire wire, Status status) {
        var graph = data.graph();

        var own = still(wire.kind(), status);

        if (own != null)
            return text("now." + own);

        if (status == Status.MISSING && data.missing().containsKey(wire.id()))
            return text("now.missing_what", data.missing().get(wire.id()));

        if (status == Status.SLOT_GONE && data.missing().containsKey(wire.id()))
            return text("now.slot_gone_what", data.missing().get(wire.id()));

        if (status == Status.PAUSED)
            for (var end : List.of(wire.from(), wire.to())) {
                var linked = graph.linked().get(end);

                if (linked != null && linked.state() != LinkState.OK)
                    return text("now.paused_why", linked.networkName(), text("link.short." + lower(linked.state())));
            }

        return text("now." + lower(status));
    }

    /** The same for a line in the world, white when the player has to do something about it. Null while all is well. */
    static @Nullable Component now(WireView.Line line) {
        var status = line.doing().status();

        if (!speaks(status))
            return null;

        var own = still(line.kind(), status);
        var says = line.doing().why().map(why -> text(status == Status.SLOT_GONE ? "now.slot_gone_what" : "now.missing_what", why)).orElseGet(() -> text("now." + (own != null ? own : lower(status))));
        return problem(status) ? Component.literal("! ").append(says).withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD) : says.withStyle(ChatFormatting.GRAY);
    }

    // ---- networks

    /** The colour of a network, readable on that ground. */
    static int color(DyeColor color, int ground) {
        return GuiKitTheme.ensureContrast(color.getTextureDiffuseColor() | 0xFF000000, ground, 2);
    }

    static ItemStack dye(DyeColor color) {
        return new ItemStack(DyeItem.byColor(color));
    }

    // ---- levels

    /** The level a wire runs at: its own or that of its network, whichever is higher. */
    static Tier tier(WireSnapshot data, Wire wire) {
        return wire.kind().moves() ? wire.tier().max(data.info().tier()) : Tier.BASIC;
    }

    static int color(Tier tier) {
        return switch (tier) {
            case BASIC -> 0xFF8A93A8;
            case IRON -> 0xFFE3E6EC;
            case GOLD -> 0xFFFFD24A;
            case DIAMOND -> 0xFF5CF0E0;
            case NETHERITE -> 0xFFC79BB0;
        };
    }

    /** What a level moves of a kind, short enough for a panel. Power per tick, since it moves in every one; the rest per second. */
    static Component speed(Tier tier, Kind kind) {
        var each = kind == Kind.ENERGY ? tier.amount(kind) : tier.amount(kind) * 20.0 / tier.ticks(kind);
        return text("speed." + lower(kind), brief(each));
    }

    /** At most four digits or so: 640, 1.2k, 43G. */
    private static String brief(double value) {
        var units = new String[] { "", "k", "M", "G", "T" };
        var unit = 0;

        while (value >= 10000 && unit < units.length - 1 || unit > 0 && value >= 1000) {
            value /= 1000;
            unit++;
        }

        return String.format(Locale.ROOT, value < 10 && value != Math.rint(value) ? "%.1f" : "%.0f", value) + units[unit];
    }

    /** Behind an amount: " mB". */
    static String unit(Kind kind) {
        return text("unit." + lower(kind)).getString();
    }

    // ---- filter entries

    /** What a wire carries, in a few words. */
    static Component what(Wire wire) {
        var kind = lower(wire.kind());

        if (!wire.kind().filterable() || wire.filter().isEmpty())
            return text(wire.kind().filterable() ? "all." + kind : "kind." + kind);

        Component entries = wire.filter().size() == 1 ? entryName(wire.kind(), wire.filter().getFirst()) : text("several." + kind, wire.filter().size());
        return wire.deny() ? text("all_but", entries) : entries;
    }

    /** All of a mod: the registry is long, and does not change while the game runs. */
    private static final Map<String, List<Object>> MODS = new HashMap<>();

    /** The items, fluids or chemicals an entry stands for; none when there is no such thing. */
    static List<Object> members(Kind kind, String entry) {
        var carrier = Carrier.of(kind);

        if (entry.startsWith("@"))
            return MODS.computeIfAbsent(kind + entry, k -> {
                var all = new ArrayList<>();
                carrier.inMod(entry.substring(1)).forEach(all::add);
                return List.copyOf(all);
            });

        if (!entry.startsWith("#"))
            return carrier.byId(ResourceLocation.tryParse(entry)) instanceof Object type ? List.of(type) : List.of();

        var id = ResourceLocation.tryParse(entry.substring(1));
        var all = new ArrayList<>();

        if (id != null)
            carrier.inTag(id).forEach(h -> all.add(h.value()));

        return all;
    }

    /** What an entry names, for a tag or a mod its members in turn. Null when there is no such thing. */
    static @Nullable Object entryType(Kind kind, String entry) {
        var all = members(kind, entry);
        return all.isEmpty() ? null : all.get((int) (Util.getMillis() / 1000 % all.size()));
    }

    /** Draws the item, the bucket of a fluid or the look of a chemical. False when there is nothing to draw. */
    static boolean entryIcon(GuiGraphics g, Kind kind, String entry, int x, int y) {
        var type = entryType(kind, entry);
        return type != null && typeIcon(g, kind, type, x, y);
    }

    static boolean typeIcon(GuiGraphics g, Kind kind, Object type, int x, int y) {
        if (kind == Kind.CHEMICAL) {
            ChemicalIcon.draw(g, type, x, y);
            return true;
        }

        var stack = new ItemStack(type instanceof Fluid fluid ? fluid.getBucket() : (Item) type);

        if (stack.isEmpty())
            return false;

        g.renderItem(stack, x, y);
        return true;
    }

    static Component entryName(Kind kind, String entry) {
        var type = entry.startsWith("#") || entry.startsWith("@") ? null : entryType(kind, entry);
        return type == null ? Component.literal(entry) : Carrier.of(kind).name(type);
    }

    /** What the player typed as a filter entry, or null when there is no such thing or tag: a typo would block the wire. */
    static @Nullable String parse(Kind kind, String typed) {
        var text = typed.strip().toLowerCase(Locale.ROOT);

        if (text.startsWith("@"))
            return ResourceLocation.isValidNamespace(text.substring(1)) && !members(kind, text).isEmpty() ? text : null;

        var tag = text.startsWith("#");
        var id = ResourceLocation.tryParse(tag ? text.substring(1) : text);

        if (id == null || id.getPath().isEmpty())
            return null;

        var carrier = Carrier.of(kind);
        var all = carrier.registry();

        if (all == null)
            return null;

        // Air, the empty fluid and the empty chemical are what their registries fall back on.
        var known = tag ? carrier.inTag(id).iterator().hasNext() : carrier.byId(id) != null && !(all instanceof DefaultedRegistry<?> none && none.getDefaultKey().equals(id));
        return known ? (tag ? "#" : "") + id : null;
    }

    /** The filter entry an inventory stack stands for: its item, or the fluid or chemical inside it. Null when it has none. */
    static @Nullable String entryOf(Kind kind, ItemStack stack) {
        var type = Carrier.of(kind).named(stack);
        return type == null ? null : Carrier.of(kind).id(type);
    }

    static String joined(Kind kind, List<String> entries, int most) {
        var names = entries.stream().limit(most).map(e -> entryName(kind, e).getString()).collect(Collectors.joining(", "));
        return entries.size() > most ? names + " \u2026" : names;
    }

    private WireLook() {
    }
}
