package dev.watdafawx.foxstweaks.client.compat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import dev.shadowsoffire.apothic_enchanting.Ench;
import dev.shadowsoffire.apothic_enchanting.table.EnchantingStatRegistry;
import dev.shadowsoffire.apothic_enchanting.table.infusion.InfusionRecipe;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Client-side look at Apothic's infusion recipes for the Infuser screen's preview (recipes are synced to clients). The
 * server re-checks everything in {@code compat/InfuserApothServer}; this only decides what the screen shows. The one
 * client class importing Apothic types besides the recipe-viewer helpers.
 */
public final class InfuserApothRecipes {
    private InfuserApothRecipes() {
    }

    /**
     * {@code output} empty = no match at current stats; {@code candidate} is the first recipe's output even when out of
     * range, so the preview slot still shows what the item infuses into. {@code hint} explains why (the ranges).
     * {@code min}/{@code max} are the stat ranges of the active/candidate recipe (max -1 = open), for the marks under
     * the sliders; null when no recipe takes the input.
     */
    public record Preview(ItemStack output, ItemStack candidate, int level, boolean anyRecipe, @Nullable Component hint,
                          float @Nullable [] min, float @Nullable [] max) {
    }

    /** Target stats for one-click "Fit": recipe minimums clamped to [0, 100], plus whether they fit the current caps. */
    public record FitTarget(int eterna, int quanta, int arcana, boolean withinCaps, ItemStack output) {
    }

    public static Preview preview(Level level, ItemStack input, float eterna, float quanta, float arcana) {
        if (input.isEmpty())
            return new Preview(ItemStack.EMPTY, ItemStack.EMPTY, 0, false, null, null, null);

        var match = InfusionRecipe.findMatch(level, input, eterna, quanta, arcana);
        if (match != null) {
            var out = match.assemble(input, eterna, quanta, arcana);
            return new Preview(out, out, Math.max(Mth.ceil(match.getRequirements().eterna()), 3), true,
                    null, stats(match.getRequirements()), stats(match.getMaxRequirements()));
        }

        var any = InfusionRecipe.findItemMatch(level, input);
        if (any == null)
            return new Preview(ItemStack.EMPTY, ItemStack.EMPTY, 0, false, null, null, null);

        return new Preview(ItemStack.EMPTY, any.getOutput().copy(), Math.max(Mth.ceil(any.getRequirements().eterna()), 3),
                true, ranges(any.getRequirements(), any.getMaxRequirements()),
                stats(any.getRequirements()), stats(any.getMaxRequirements()));
    }

    public static boolean hasAnyRecipe(@Nullable Level level, ItemStack input) {
        return level != null && !input.isEmpty() && InfusionRecipe.findItemMatch(level, input) != null;
    }

    /**
     * All infusion recipes taking {@code input}, ordered highest required Eterna first (same priority as Apothic's
     * {@code findMatch}). Used by the one-click Fit button.
     */
    public static List<FitTarget> fitTargets(@Nullable Level level, ItemStack input, int capE, int capQ, int capA) {
        if (level == null || input.isEmpty())
            return List.of();

        List<InfusionRecipe> matches = new ArrayList<>();
        for (var holder : level.getRecipeManager().getAllRecipesFor(Ench.RecipeTypes.INFUSION)) {
            if (holder.value().getInput().test(input))
                matches.add(holder.value());
        }
        matches.sort(Comparator.comparingDouble((InfusionRecipe r) -> r.getRequirements().eterna()).reversed());
        List<FitTarget> out = new ArrayList<>(matches.size());
        for (var r : matches) {
            var req = r.getRequirements();
            int e = Mth.clamp(Mth.ceil(req.eterna()), 0, 100);
            int q = Mth.clamp(Mth.ceil(req.quanta()), 0, 100);
            int a = Mth.clamp(Mth.ceil(req.arcana()), 0, 100);
            boolean fits = e <= capE && q <= capQ && a <= capA;
            out.add(new FitTarget(e, q, a, fits, r.getOutput().copy()));
        }
        return out;
    }

    private static float[] stats(EnchantingStatRegistry.Stats stats) {
        return new float[] {stats.eterna(), stats.quanta(), stats.arcana()};
    }

    /** Whether a stat is outside what the previewed recipe takes. */
    public static boolean outside(Preview preview, int row, float value) {
        return preview.min() != null && (value < preview.min()[row] || preview.max()[row] >= 0 && value > preview.max()[row]);
    }

    /** "30-50", or "60+" without an upper limit. */
    public static String range(Preview preview, int row) {
        float max = preview.max()[row];
        return fmt(preview.min()[row]) + (max < 0 ? "+" : "-" + fmt(max));
    }

    /** "Needs E60-100 Q30-50 A50+" from a recipe's requirements, coloured like Apothic's stats. */
    public static Component needs(EnchantingStatRegistry.Stats min, EnchantingStatRegistry.Stats max) {
        return Component.translatable("foxstweaks.infuser.needs", ranges(min, max));
    }

    /** "E60-100 Q30-50 A50+": short enough for the Infuser panel's preview line. */
    public static Component ranges(EnchantingStatRegistry.Stats min, EnchantingStatRegistry.Stats max) {
        MutableComponent text = Component.empty();
        text.append(range("E", min.eterna(), max.eterna(), ChatFormatting.GREEN)).append(" ");
        text.append(range("Q", min.quanta(), max.quanta(), ChatFormatting.RED)).append(" ");
        text.append(range("A", min.arcana(), max.arcana(), ChatFormatting.DARK_PURPLE));
        return text;
    }

    private static Component range(String label, float min, float max, ChatFormatting color) {
        var lo = fmt(min);
        return (max < 0
                ? Component.translatable("foxstweaks.infuser.rangeOpen", label, lo)
                : Component.translatable("foxstweaks.infuser.range", label, lo, fmt(max))).withStyle(color);
    }

    private static String fmt(float value) {
        return value == Math.floor(value) ? Integer.toString((int) value) : String.format("%.1f", value);
    }

    /** Recipe minimums, for recipe viewers. */
    public static int[] minimums(Object recipe) {
        var req = ((InfusionRecipe) recipe).getRequirements();
        return new int[] {Mth.ceil(req.eterna()), Mth.ceil(req.quanta()), Mth.ceil(req.arcana())};
    }

    public static boolean is(Object recipe) {
        return recipe instanceof InfusionRecipe;
    }

    /** Id of an infusion recipe object (JEI hands out the bare recipe, not its holder). */
    @Nullable
    public static net.minecraft.resources.ResourceLocation idOf(Level level, Object recipe) {
        for (var holder : level.getRecipeManager().getAllRecipesFor(dev.shadowsoffire.apothic_enchanting.Ench.RecipeTypes.INFUSION))
            if (holder.value() == recipe)
                return holder.id();
        return null;
    }

    /** The recipe's input is in the infuser slot or the player's main inventory. */
    public static boolean hasInput(net.minecraft.world.entity.player.Player player, ItemStack slot, Object recipe) {
        var input = ((InfusionRecipe) recipe).getInput();
        if (input.test(slot))
            return true;

        for (int i = 0; i < 36; i++)
            if (input.test(player.getInventory().getItem(i)))
                return true;
        return false;
    }
}
