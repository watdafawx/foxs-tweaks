package dev.watdafawx.foxstweaks.compat;

import dev.shadowsoffire.apothic_enchanting.Ench;
import dev.shadowsoffire.apothic_enchanting.table.EnchantmentTableStats;
import dev.shadowsoffire.apothic_enchanting.table.infusion.InfusionRecipe;
import dev.shadowsoffire.apothic_enchanting.util.MiscUtil;
import dev.shadowsoffire.placebo.util.EnchantmentUtils;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.infuser.InfuserApoth;
import dev.watdafawx.foxstweaks.infuser.InfuserApothNetwork;
import dev.watdafawx.foxstweaks.infuser.InfuserMenuAccess;
import dev.watdafawx.foxstweaks.infuser.InfuserStats;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.common.Tags;
import org.jetbrains.annotations.Nullable;

/**
 * Server half of the Enchanting Infuser x Apothic Enchanting integration: the only class touching Apothic types on the
 * logical server. Reached only behind {@link InfuserApothNetwork#active()}.
 *
 * <p>Infusion follows Apothic's own table (its {@code ApothEnchantmentMenu} slot 2 path) so the two cost the same:
 * level {@code L = max(ceil(recipe eterna), 3)}, the player needs {@code L} levels and pays the XP points of Apothic's
 * slot-2 cost for {@code L} ({@code MiscUtil.getExpCostForSlot(L, 2)}, charged with Placebo's
 * {@code chargeExperience}), plus {@code infuserLapisCost} lapis (Apothic: 3) from the inventory, since the Infuser has
 * no lapis slot. Creative pays nothing. The result is Apothic's {@code InfusionRecipe#assemble}.
 */
public final class InfuserApothServer {
    private InfuserApothServer() {
    }

    /** Effective stats plus everything the screen shows. */
    public record State(InfuserStats stored, EnchantmentTableStats shelves, float shelfEterna, int capEterna,
                        int capQuanta, int capArcana, float eterna, float quanta, float arcana) {
    }

    @Nullable
    private static BlockEntity blockEntity(InfuserMenuAccess menu) {
        return menu.foxstweaks$container() instanceof BlockEntity be ? be : null;
    }

    @Nullable
    public static State state(InfuserMenuAccess menu) {
        var be = blockEntity(menu);
        if (be == null || be.getLevel() == null)
            return null;

        var player = menu.foxstweaks$player();
        var stored = be.getData(InfuserApoth.STATS);
        var shelves = EnchantmentTableStats.gatherStats(be.getLevel(), be.getBlockPos());
        float shelfEterna = shelves.eterna(player);
        int capE;
        int capQ;
        int capA;
        if (ServerConfig.INFUSER_STAT_CAP.get() == ServerConfig.InfuserStatCap.SHELVES) {
            capE = Mth.floor(shelfEterna);
            capQ = Mth.floor(shelves.quanta());
            capA = Mth.floor(shelves.arcana());
        } else {
            // Like the Raven table: anything from 0 to 100, eterna still bounded by the player's Max Eterna attribute.
            capE = Math.min(100, Mth.floor(player.getAttributeValue(Ench.Attributes.MAX_ETERNA)));
            capQ = 100;
            capA = 100;
        }
        if (stored.auto())
            return new State(stored, shelves, shelfEterna, capE, capQ, capA, shelfEterna, shelves.quanta(), shelves.arcana());

        return new State(stored, shelves, shelfEterna, capE, capQ, capA,
                Mth.clamp(stored.eterna(), 0, capE), Mth.clamp(stored.quanta(), 0, capQ), Mth.clamp(stored.arcana(), 0, capA));
    }

    public static boolean treasure(InfuserMenuAccess menu) {
        var be = blockEntity(menu);
        return be != null && be.getLevel() != null && EnchantmentTableStats.gatherStats(be.getLevel(), be.getBlockPos()).treasure();
    }

    public static void sync(ServerPlayer player, InfuserMenuAccess menu, String status) {
        var state = state(menu);
        if (state == null)
            return;

        var s = state.stored();
        InfuserApothNetwork.send(player, new InfuserApothNetwork.Sync(((AbstractContainerMenu) menu).containerId,
                s.infusion(), s.eterna(), s.quanta(), s.arcana(),
                state.shelfEterna(), state.shelves().quanta(), state.shelves().arcana(),
                state.capEterna(), state.capQuanta(), state.capArcana(),
                ServerConfig.INFUSER_LAPIS_COST.get(), state.shelves().treasure(),
                ServerConfig.INFUSER_MORE_ENCHANTMENTS.get(), ServerConfig.INFUSER_CURSES.get(), status));
    }

    public static void set(ServerPlayer player, InfuserMenuAccess menu, InfuserApothNetwork.Set payload) {
        var be = blockEntity(menu);
        var state = state(menu);
        if (be == null || state == null)
            return;

        InfuserStats next;
        if (payload.eterna() < 0 || payload.quanta() < 0 || payload.arcana() < 0)
            next = new InfuserStats(payload.infusion(), InfuserStats.AUTO, InfuserStats.AUTO, InfuserStats.AUTO);
        else
            next = new InfuserStats(payload.infusion(),
                    Math.min(payload.eterna(), state.capEterna()),
                    Math.min(payload.quanta(), state.capQuanta()),
                    Math.min(payload.arcana(), state.capArcana()));
        be.setData(InfuserApoth.STATS, next);
        be.setChanged();
        // slotsChanged sends our sync at HEAD and recalculates the Infuser's enchanting power & enchantment list.
        ((AbstractContainerMenu) menu).slotsChanged(menu.foxstweaks$container());
    }

    /** Effective Eterna as the Infuser's enchanting power, or -1 if unavailable. */
    public static int availablePower(InfuserMenuAccess menu) {
        var state = state(menu);
        return state == null ? -1 : Mth.floor(state.eterna());
    }

    /** What an infusion would cost and make right now; null recipe = no match. */
    public record Plan(@Nullable InfusionRecipe recipe, int level, int lapis, String refusal) {
    }

    public static Plan plan(Player player, InfuserMenuAccess menu) {
        var state = state(menu);
        var input = menu.foxstweaks$container().getItem(0);
        if (state == null || input.isEmpty())
            return new Plan(null, 0, 0, "foxstweaks.infuser.noItem");

        var level = player.level();
        var recipe = InfusionRecipe.findMatch(level, input, state.eterna(), state.quanta(), state.arcana());
        if (recipe == null) {
            var any = InfusionRecipe.findItemMatch(level, input);
            return new Plan(null, 0, 0, any == null ? "foxstweaks.infuser.noRecipe" : "foxstweaks.infuser.outOfRange");
        }

        int cost = Math.max(Mth.ceil(recipe.getRequirements().eterna()), 3);
        int lapis = ServerConfig.INFUSER_LAPIS_COST.get();
        if (!player.getAbilities().instabuild) {
            if (player.experienceLevel < cost)
                return new Plan(recipe, cost, lapis, "foxstweaks.infuser.needLevel");
            if (lapis > 0 && countLapis(player) < lapis)
                return new Plan(recipe, cost, lapis, "foxstweaks.infuser.needLapis");
        }

        return new Plan(recipe, cost, lapis, "");
    }

    /** Runs infusion if ready; returns true iff the item was infused. Used by the Infuser's own Enchant button. */
    public static boolean tryInfuse(ServerPlayer player, InfuserMenuAccess menu) {
        var plan = plan(player, menu);
        if (plan.recipe() == null || !plan.refusal().isEmpty())
            return false;

        infuse(player, menu, false);
        return true;
    }

    public static void infuse(ServerPlayer player, InfuserMenuAccess menu) {
        infuse(player, menu, false);
    }

    /**
     * Infuses slot 0, and when {@code bulk} is true (Shift-click) keeps pulling matching inputs for the same recipe
     * from the player's inventory (up to 64 items total) while XP and lapis last.
     */
    public static void infuse(ServerPlayer player, InfuserMenuAccess menu, boolean bulk) {
        var plan = plan(player, menu);
        if (plan.recipe() == null || !plan.refusal().isEmpty()) {
            sync(player, menu, plan.refusal());
            return;
        }

        var state = state(menu);
        var container = menu.foxstweaks$container();
        var recipe = plan.recipe();
        var firstInput = container.getItem(0);
        var firstResult = runOne(player, state, recipe, firstInput, plan.level(), plan.lapis());

        int count = 1;
        if (bulk) {
            container.setItem(0, ItemStack.EMPTY);
            boolean creative = player.getAbilities().instabuild;
            var inv = player.getInventory();
            while (count < 64) {
                if (!creative) {
                    if (player.experienceLevel < plan.level())
                        break;
                    if (plan.lapis() > 0 && countLapis(player) < plan.lapis())
                        break;
                }
                int slot = -1;
                for (int i = 0; i < 36; i++) {
                    if (recipe.getInput().test(inv.getItem(i))) {
                        slot = i;
                        break;
                    }
                }
                if (slot < 0)
                    break;

                var nextIn = inv.getItem(slot).split(1);
                var nextRes = runOne(player, state, recipe, nextIn, plan.level(), plan.lapis());
                inv.placeItemBackInInventory(nextRes);
                count++;
            }
        }

        if (count > 1) {
            player.getInventory().placeItemBackInInventory(firstResult);
        } else {
            int slotLimit = container.getMaxStackSize(firstResult);
            if (firstResult.getCount() <= slotLimit) {
                container.setItem(0, firstResult);
            } else {
                var inSlot = firstResult.split(Math.max(1, slotLimit));
                container.setItem(0, inSlot);
                if (!firstResult.isEmpty())
                    player.getInventory().placeItemBackInInventory(firstResult);
            }
        }

        container.setChanged();
        ((AbstractContainerMenu) menu).slotsChanged(container);
        menu.foxstweaks$access().execute((Level level, BlockPos pos) -> level.playSound(null, pos,
                SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.BLOCKS, 1.0F, level.random.nextFloat() * 0.1F + 0.9F));
    }

    private static ItemStack runOne(ServerPlayer player, State state, InfusionRecipe recipe, ItemStack input, int level, int lapis) {
        if (!player.getAbilities().instabuild) {
            EnchantmentUtils.chargeExperience(player, MiscUtil.getExpCostForSlot(level, 2));
            if (lapis > 0)
                takeLapis(player, lapis);
        }
        var result = recipe.assemble(input, state.eterna(), state.quanta(), state.arcana());
        player.awardStat(Stats.ENCHANT_ITEM);
        Ench.Triggers.ENCHANTED.trigger(player, result, level, state.eterna(), state.quanta(), state.arcana(),
                state.shelves().stable());
        CriteriaTriggers.ENCHANTED_ITEM.trigger(player, result, level);
        return result;
    }

    /**
     * Recipe viewer "+": set the sliders to the recipe's minimums (clamped to the caps; a recipe needing more than the
     * caps allow then shows as out of range) and move one matching input from the player's inventory into the slot,
     * handing back whatever was there.
     */
    public static void fill(ServerPlayer player, InfuserMenuAccess menu, ResourceLocation id) {
        var be = blockEntity(menu);
        var state = state(menu);
        var holder = player.server.getRecipeManager().byKey(id).orElse(null);
        if (be == null || state == null || holder == null || !(holder.value() instanceof InfusionRecipe recipe))
            return;

        var req = recipe.getRequirements();
        be.setData(InfuserApoth.STATS, new InfuserStats(true,
                Math.min(Math.max(Mth.ceil(req.eterna()), 0), state.capEterna()),
                Math.min(Math.max(Mth.ceil(req.quanta()), 0), state.capQuanta()),
                Math.min(Math.max(Mth.ceil(req.arcana()), 0), state.capArcana())));
        be.setChanged();

        var container = menu.foxstweaks$container();
        var current = container.getItem(0);
        String status = "";
        if (!recipe.getInput().test(current)) {
            var inv = player.getInventory();
            int found = -1;
            for (int i = 0; i < 36; i++) {
                if (recipe.getInput().test(inv.getItem(i))) {
                    found = i;
                    break;
                }
            }
            if (found < 0) {
                status = "foxstweaks.infuser.noInput";
            } else {
                var moved = inv.getItem(found).split(1);
                if (!current.isEmpty() && !inv.add(current))
                    player.drop(current, false);
                container.setItem(0, moved);
                container.setChanged();
            }
        }
        // slotsChanged sends the sync (our mixin) and rebuilds the Infuser's own list for the new item.
        ((AbstractContainerMenu) menu).slotsChanged(container);
        if (!status.isEmpty())
            sync(player, menu, status);
    }

    private static int countLapis(Player player) {
        int n = 0;
        for (var stack : player.getInventory().items)
            if (stack.is(Tags.Items.ENCHANTING_FUELS))
                n += stack.getCount();
        return n;
    }

    private static void takeLapis(Player player, int amount) {
        for (var stack : player.getInventory().items) {
            if (amount <= 0)
                return;
            if (stack.is(Tags.Items.ENCHANTING_FUELS)) {
                int take = Math.min(amount, stack.getCount());
                stack.shrink(take);
                amount -= take;
            }
        }
    }

    /** Logged once when the old InfuserApothCompat mod is also installed: both would act on the same infuser. */
    public static void warnOldMod() {
        LogUtils.getLogger().warn("Fox's Tweaks: 'infuserapothcompat' is installed alongside Fox's Tweaks' own Enchanting "
                + "Infuser x Apothic Enchanting integration. Remove infuserapothcompat: it transmutes items for free.");
    }

    /** For checks and the screen: the stored stats of the infuser behind a menu. */
    public static InfuserStats stored(InfuserMenuAccess menu) {
        var be = blockEntity(menu);
        return be == null ? InfuserStats.DEFAULT : be.getData(InfuserApoth.STATS);
    }

    public static ItemStack input(InfuserMenuAccess menu) {
        return menu.foxstweaks$container().getItem(0);
    }
}
