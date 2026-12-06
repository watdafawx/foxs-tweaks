package dev.watdafawx.foxstweaks.infuser;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;

import dev.watdafawx.foxstweaks.ServerConfig;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.neoforged.fml.ModList;

/**
 * Glue the Infuser mixins call. Holds no Apothic or Infuser type: the Apothic side is {@code compat/InfuserApothServer},
 * reached only behind {@link InfuserApothNetwork#active()}.
 */
public final class InfuserHooks {
    /** Apothic's fake "Infusion" enchantment: only a label on the Raven table, never a real choice. */
    private static final ResourceLocation INFUSION = ResourceLocation.fromNamespaceAndPath("apothic_enchanting", "infusion");

    /**
     * The infuser menu whose enchantment list is being built right now. {@code InfuserMenu#initializeEnchantmentMaps}
     * sets it around its call to {@code ModEnchantmentHelper#getEnchantmentsForItem}, which is a static helper that does
     * not know which menu (and so which shelves) it serves.
     */
    private static final ThreadLocal<AbstractContainerMenu> BUILDING = new ThreadLocal<>();

    private InfuserHooks() {
    }

    public static void beginList(AbstractContainerMenu menu) {
        BUILDING.set(menu);
    }

    public static void endList() {
        BUILDING.remove();
    }

    /** {@code InfuserMenu#slotsChanged}, server only, before the Infuser sends its own enchantment message. */
    public static void slotsChanged(ServerPlayer player, InfuserMenuAccess menu) {
        if (InfuserApothNetwork.active())
            dev.watdafawx.foxstweaks.compat.InfuserApothServer.sync(player, menu, "");
    }

    /** Set by {@code InfuserClient} when the Infuser's own Enchant button is armed for Apothic infusion. */
    public static volatile boolean clientCanInfuse;
    /** Optional client hook: when Shift is held on the Enchant button, send a bulk infuse packet and return true. */
    public static volatile java.util.function.IntPredicate clientBulkInfuse;

    /** {@code InfuserMenu#clickMenuButton(0)} fallback: when normal enchanting did not run, try Apothic infusion. */
    public static boolean tryInfuse(ServerPlayer player, InfuserMenuAccess menu) {
        return InfuserApothNetwork.active() && dev.watdafawx.foxstweaks.compat.InfuserApothServer.tryInfuse(player, menu);
    }

    /**
     * Effective enchanting power from Apothic's shelf/slider Eterna ({@code InfuserMenu#getAvailablePower}), or
     * {@code -1} to let the Infuser compute power itself (e.g. without Apothic or on a non-BE container).
     */
    public static int availablePower(InfuserMenuAccess menu) {
        return InfuserApothNetwork.active() ? dev.watdafawx.foxstweaks.compat.InfuserApothServer.availablePower(menu) : -1;
    }

    /**
     * Adds every registered enchantment the Infuser's tag leaves out (modded ones that skip
     * {@code #minecraft:in_enchanting_table}, like Apothic's own), with treasure enchantments only when a shelf around
     * the infuser allows treasure (Apothic's {@code allowsTreasure}), and curses only by config. Same item rules as the Infuser's own
     * list: books take anything with a real target, other items need {@code isPrimaryItemFor} (or {@code canEnchant}
     * when the Infuser allows anvil enchantments). Returns null to keep the Infuser's list unchanged.
     */
    public static Collection<Holder<Enchantment>> extend(RegistryAccess registries, ItemStack stack, boolean primaryOnly,
                                                         Collection<Holder<Enchantment>> listed) {
        var menu = BUILDING.get();
        if (menu == null || !(menu instanceof InfuserMenuAccess access) || !ModList.get().isLoaded("apothic_enchanting"))
            return null;

        boolean treasure;
        boolean curses;
        var player = access.foxstweaks$player();
        if (player instanceof ServerPlayer) {
            if (!InfuserApothNetwork.active() || !ServerConfig.INFUSER_MORE_ENCHANTMENTS.get())
                return null;

            treasure = dev.watdafawx.foxstweaks.compat.InfuserApothServer.treasure(access);
            curses = ServerConfig.INFUSER_CURSES.get();
        } else {
            var sync = InfuserSyncState.get(menu.containerId);
            if (sync == null || !sync.extras())
                return null;

            treasure = sync.treasure();
            curses = sync.curses();
        }

        boolean book = stack.is(Items.BOOK) || stack.is(Items.ENCHANTED_BOOK);
        var result = new LinkedHashSet<>(listed);
        var added = new ArrayList<Holder<Enchantment>>();
        registries.registryOrThrow(Registries.ENCHANTMENT).holders().forEach(holder -> {
            if (result.contains(holder) || holder.is(INFUSION))
                return;

            if (holder.is(EnchantmentTags.CURSE)) {
                if (!curses)
                    return;
            } else if (holder.is(EnchantmentTags.TREASURE) && !treasure) {
                return;
            }

            if (holder.value().definition().supportedItems().size() == 0)
                return;

            boolean fits = book || (primaryOnly ? stack.isPrimaryItemFor(holder) : holder.value().canEnchant(stack));
            if (fits)
                added.add(holder);
        });
        if (added.isEmpty())
            return null;

        result.addAll(added);
        return new ArrayList<>(result);
    }
}
