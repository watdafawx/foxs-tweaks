package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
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
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireGraph;
import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidUtil;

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
        return status == Status.FULL || status == Status.UNLOADED || status == Status.PAUSED;
    }

    /** What a wire is doing, for its panel; for a paused one why. */
    static Component now(WireGraph graph, Wire wire, Status status) {
        if (status == Status.PAUSED)
            for (var end : List.of(wire.from(), wire.to())) {
                var linked = graph.linked().get(end);

                if (linked != null && linked.state() != LinkState.OK)
                    return text("now.paused_why", linked.networkName(), text("link.short." + lower(linked.state())));
            }

        return text("now." + lower(status));
    }

    // ---- networks

    /** The colour of a network, readable on that ground. */
    static int color(DyeColor color, int ground) {
        return GuiKitTheme.ensureContrast(color.getTextureDiffuseColor() | 0xFF000000, ground, 2);
    }

    static ItemStack dye(DyeColor color) {
        return new ItemStack(DyeItem.byColor(color));
    }

    /** What a wire carries, in a few words. */
    static Component what(Wire wire) {
        if (wire.kind() == Kind.ENERGY || wire.filter().isEmpty())
            return text(wire.kind() == Kind.ENERGY ? "kind.energy" : wire.kind() == Kind.FLUID ? "all_fluids" : "all_items");

        Component entries = wire.filter().size() == 1 ? entryName(wire.kind(), wire.filter().getFirst())
                : text(wire.kind() == Kind.FLUID ? "fluids" : "items", wire.filter().size());
        return wire.deny() ? text("all_but", entries) : entries;
    }

    // ---- filter entries

    private static <T> java.util.Optional<T> firstOf(net.minecraft.core.Registry<T> registry,
            net.minecraft.resources.ResourceKey<? extends net.minecraft.core.Registry<T>> key, ResourceLocation tag) {
        return registry.getTag(TagKey.create(key, tag)).filter(set -> set.size() > 0)
                .map(set -> set.get((int) (Util.getMillis() / 1000 % set.size())).value());
    }

    /** The item, a fluid's bucket, or for a tag its members in turn. */
    static ItemStack entryIcon(Kind kind, String entry) {
        var tag = entry.startsWith("#");
        var id = ResourceLocation.tryParse(tag ? entry.substring(1) : entry);

        if (id == null)
            return ItemStack.EMPTY;

        if (kind == Kind.FLUID) {
            var fluid = tag ? firstOf(BuiltInRegistries.FLUID, Registries.FLUID, id) : BuiltInRegistries.FLUID.getOptional(id);
            return fluid.map(f -> new ItemStack(f.getBucket())).orElse(ItemStack.EMPTY);
        }

        var item = tag ? firstOf(BuiltInRegistries.ITEM, Registries.ITEM, id) : BuiltInRegistries.ITEM.getOptional(id);
        return item.map(ItemStack::new).orElse(ItemStack.EMPTY);
    }

    static Component entryName(Kind kind, String entry) {
        var id = entry.startsWith("#") ? null : ResourceLocation.tryParse(entry);

        if (id != null && kind == Kind.FLUID && BuiltInRegistries.FLUID.containsKey(id))
            return BuiltInRegistries.FLUID.get(id).getFluidType().getDescription();

        if (id != null && kind == Kind.ITEM && BuiltInRegistries.ITEM.containsKey(id))
            return new ItemStack(BuiltInRegistries.ITEM.get(id)).getHoverName();

        return Component.literal(entry);
    }

    /** What the player typed as a filter entry, or null when no such item, fluid or tag exists: a typo would block the wire. */
    static @Nullable String parse(Kind kind, String typed) {
        var text = typed.strip().toLowerCase(Locale.ROOT);
        var tag = text.startsWith("#");
        var id = ResourceLocation.tryParse(tag ? text.substring(1) : text);

        if (id == null || id.getPath().isEmpty())
            return null;

        boolean known;

        if (kind == Kind.FLUID)
            known = tag ? BuiltInRegistries.FLUID.getTag(TagKey.create(Registries.FLUID, id)).isPresent()
                    : BuiltInRegistries.FLUID.getOptional(id).filter(f -> f != Fluids.EMPTY).isPresent();
        else
            known = tag ? BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, id)).isPresent()
                    : BuiltInRegistries.ITEM.getOptional(id).filter(i -> i != Items.AIR).isPresent();

        return known ? (tag ? "#" : "") + id : null;
    }

    /** The filter entry an inventory stack stands for: its item, or the fluid inside it. Null when it has none. */
    static @Nullable String entryOf(Kind kind, ItemStack stack) {
        if (stack.isEmpty())
            return null;

        if (kind == Kind.FLUID)
            return FluidUtil.getFluidContained(stack).filter(f -> !f.isEmpty())
                    .map(f -> BuiltInRegistries.FLUID.getKey(f.getFluid()).toString()).orElse(null);

        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    static String joined(Kind kind, List<String> entries, int most) {
        var names = entries.stream().limit(most).map(e -> entryName(kind, e).getString()).collect(Collectors.joining(", "));
        return entries.size() > most ? names + " \u2026" : names;
    }

    private WireLook() {
    }
}
