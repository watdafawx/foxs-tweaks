package dev.watdafawx.foxstweaks.wires.me;

import java.util.UUID;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import dev.watdafawx.foxstweaks.wires.node.WireToolItem;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

/**
 * The Wire Tool's link to an ME network, made in a Wireless Access Point like that of a wireless terminal. The door to everything that
 * has AE2 types ({@link MeReach}, {@link MeJob}): nothing else of the wires may name those, and without AE2 all of this says "no link".
 */
public final class MeLink {
    public static final boolean AE2 = ModList.get().isLoaded("ae2");

    /** Exactly one of the two is there. */
    public record Found(@Nullable MeStore store, @Nullable Component why) {
    }

    public static MutableComponent text(String key, Object... args) {
        return Component.translatable("foxstweaks.wires.me." + key, args);
    }

    /** After the items are registered. */
    public static void register() {
        if (AE2)
            MeReach.register();
    }

    public static @Nullable GlobalPos of(ItemStack tool) {
        return AE2 && tool.getItem() instanceof WireToolItem ? tool.get(FoxsTweaksComponents.WIRE_TOOL_LINK.get()) : null;
    }

    /** The first tool a player carries that fits, the one in the hand first. */
    private static ItemStack tool(Player player, Predicate<ItemStack> fits) {
        for (var stack : player.getHandSlots())
            if (stack.getItem() instanceof WireToolItem && fits.test(stack))
                return stack;

        var inventory = player.getInventory();

        for (var i = 0; i < inventory.getContainerSize(); i++)
            if (inventory.getItem(i).getItem() instanceof WireToolItem && fits.test(inventory.getItem(i)))
                return inventory.getItem(i);

        return ItemStack.EMPTY;
    }

    public static ItemStack tool(Player player) {
        return tool(player, stack -> true);
    }

    /** Whether a player carries a linked tool, in reach or not. Works on the client too. */
    public static boolean linked(Player player) {
        return link(player) != null;
    }

    /** The ME storage a player can use now, or why the link does not work. Null when they carry no linked tool. */
    public static @Nullable Found find(ServerPlayer player) {
        var link = link(player);
        return link == null ? null : at(player, link);
    }

    static @Nullable GlobalPos link(Player player) {
        return AE2 ? of(tool(player, stack -> of(stack) != null)) : null;
    }

    static Found at(ServerPlayer player, GlobalPos link) {
        return MeReach.find(player, link);
    }

    static MeCraft resume(MinecraftServer server, GlobalPos link, Item item, int amount, UUID job) {
        return MeReach.resume(server, link, item, amount, job);
    }

    public static boolean isAccessPoint(Level level, BlockPos pos) {
        return AE2 && MeReach.isAccessPoint(level, pos);
    }

    /** A right click with the tool on an access point links it, a Shift click takes the link off. Null for any other block. */
    public static @Nullable InteractionResult click(ServerPlayer player, BlockPos pos, Direction face, ItemStack tool) {
        if (!isAccessPoint(player.serverLevel(), pos))
            return null;

        if (!WireNodePlacement.mayUse(player.serverLevel(), player, pos, face, tool)) {
            player.displayClientMessage(Component.translatable("foxstweaks.wires.hand.not_allowed").withStyle(ChatFormatting.RED), true);
            return InteractionResult.FAIL;
        }

        if (player.isShiftKeyDown()) {
            var had = tool.remove(FoxsTweaksComponents.WIRE_TOOL_LINK.get()) != null;
            player.displayClientMessage(text(had ? "unlinked" : "not_linked"), true);
        } else {
            tool.set(FoxsTweaksComponents.WIRE_TOOL_LINK.get(), GlobalPos.of(player.level().dimension(), pos.immutable()));
            player.displayClientMessage(text("linked"), true);
        }

        player.serverLevel().playSound(null, pos, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.5F, player.isShiftKeyDown() ? 1.2F : 1.8F);
        return InteractionResult.CONSUME;
    }

    /** For the round menu: how the link of the player's tool is, and how to make one. Null without AE2. */
    public static @Nullable Component state(ServerPlayer player) {
        if (!AE2)
            return null;

        var link = link(player);

        if (link == null)
            return text("tip.none");

        var why = at(player, link).why();
        return why == null ? text("menu.works", link.pos().toShortString()) : why;
    }

    /** The line of the tooltip about the link, or null without AE2. */
    public static @Nullable Component tip(ItemStack tool) {
        if (!AE2)
            return null;

        var link = of(tool);
        return link == null ? text("tip.none").withStyle(ChatFormatting.GRAY)
                : text("tip.linked", link.pos().toShortString(), link.dimension().location().getPath()).withStyle(ChatFormatting.GREEN);
    }

    // ---- giving something back

    /** Into the inventory, then into the ME storage, and what fits nowhere on the ground before them. */
    public static void give(ServerPlayer player, ItemStack stack) {
        store(player, stack);

        if (!stack.isEmpty())
            player.drop(stack, false);
    }

    /** The same without the ground: what fits nowhere stays in the stack. */
    public static void store(ServerPlayer player, ItemStack stack) {
        var inventory = player.getInventory();

        // Not Inventory#add: in creative that destroys what does not fit.
        while (!stack.isEmpty()) {
            var slot = inventory.getSlotWithRemainingSpace(stack);

            if (slot == -1 && inventory.getFreeSlot() == -1)
                break;

            var room = slot == -1 ? stack.getMaxStackSize() : stack.getMaxStackSize() - inventory.getItem(slot).getCount();
            inventory.placeItemBackInInventory(stack.split(Math.max(1, room)));
        }

        if (stack.isEmpty())
            return;

        var found = find(player);

        if (found != null && found.store != null)
            stack.shrink(found.store.put(stack));
    }

    private MeLink() {
    }
}
