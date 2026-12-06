package dev.watdafawx.foxstweaks.client.compat;

import java.util.ArrayList;
import java.util.List;

import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.recipe.BasicEmiRecipe;
import dev.emi.emi.api.recipe.EmiPlayerInventory;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.recipe.handler.EmiCraftContext;
import dev.emi.emi.api.recipe.handler.EmiRecipeHandler;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.widget.Bounds;
import dev.emi.emi.api.widget.WidgetHolder;
import dev.shadowsoffire.apothic_enchanting.Ench;
import dev.shadowsoffire.apothic_enchanting.table.infusion.InfusionRecipe;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.client.infuser.InfuserClient;
import dev.watdafawx.foxstweaks.client.infuser.InfuserFill;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** See {@link InfuserEmiPlugin}. Loaded only with EMI and Apothic Enchanting present (the Infuser is optional here). */
final class InfuserEmiApoth {
    private static final ResourceLocation TEX = ResourceLocation.fromNamespaceAndPath("apothic_enchanting", "textures/gui/enchanting_jei.png");
    static final EmiRecipeCategory CATEGORY = new EmiRecipeCategory(
            ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "apothic_infusion"), EmiStack.of(Items.ENCHANTING_TABLE));

    private InfuserEmiApoth() {
    }

    static void registerExclusion(EmiRegistry registry) {
        registry.addGenericExclusionArea((screen, consumer) -> {
            if (screen instanceof AbstractContainerScreen<?> acs) {
                var area = InfuserClient.extraArea(acs);
                if (area != null)
                    consumer.accept(new Bounds(area.getX(), area.getY(), area.getWidth(), area.getHeight()));
            }
        });
    }

    static void register(EmiRegistry registry) {
        registry.addCategory(CATEGORY);
        for (var id : new String[] {"minecraft:enchanting_table", "apothic_enchanting:apothic_enchanting_table",
                "apothic_enchanting:raven_enchanting_table", "enchantinginfuser:enchanting_infuser",
                "enchantinginfuser:advanced_enchanting_infuser"}) {
            Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
            if (item != Items.AIR)
                registry.addWorkstation(CATEGORY, EmiStack.of(item));
        }
        for (var holder : registry.getRecipeManager().getAllRecipesFor(Ench.RecipeTypes.INFUSION))
            registry.addRecipe(new Recipe(holder.id(), holder.value()));

        if (!net.neoforged.fml.ModList.get().isLoaded("enchantinginfuser"))
            return;

        for (var name : new String[] {"infusing", "advanced_infusing"}) {
            var type = BuiltInRegistries.MENU.get(ResourceLocation.fromNamespaceAndPath("enchantinginfuser", name));
            if (type != null)
                addHandler(registry, type);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void addHandler(EmiRegistry registry, net.minecraft.world.inventory.MenuType<?> type) {
        registry.addRecipeHandler((net.minecraft.world.inventory.MenuType) type, new Handler());
    }

    /** One infusion recipe, drawn like Apothic's JEI category: input, output, then the three stat bars. */
    static final class Recipe extends BasicEmiRecipe {
        final InfusionRecipe recipe;

        Recipe(ResourceLocation id, InfusionRecipe recipe) {
            super(CATEGORY, id, 170, 56);
            this.recipe = recipe;
            inputs = List.of(EmiIngredient.of(recipe.getInput()));
            outputs = List.of(EmiStack.of(recipe.getOutput()));
        }

        @Override
        public void addWidgets(WidgetHolder widgets) {
            widgets.addTexture(TEX, 0, 0, 170, 56, 0, 0);
            widgets.addSlot(inputs.get(0), 5, 5).drawBack(false);
            widgets.addSlot(outputs.get(0), 36, 5).drawBack(false).recipeContext(this);
            var min = recipe.getRequirements();
            var max = recipe.getMaxRequirements();
            float[] lo = {min.eterna(), min.quanta(), min.arcana()};
            float[] hi = {max.eterna(), max.quanta(), max.arcana()};
            String[] keys = {"gui.apothic_enchanting.enchant.eterna", "gui.apothic_enchanting.enchant.quanta", "gui.apothic_enchanting.enchant.arcana"};
            int[] colors = {0x3DB53D, 0xFC5454, 0xA800A8};
            for (int row = 0; row < 3; row++) {
                int r = row;
                widgets.addText(Component.translatable(keys[row]), 16, 26 + row * 10, colors[row], false);
                widgets.addDrawable(56, 27 + row * 10, 110, 5, (g, mx, my, delta) -> {
                    int len = bar(lo[r]);
                    if (lo[r] > 0)
                        g.blit(TEX, 0, 0, 0, 56 + r * 5, len, 5, 256, 256);
                    if (hi[r] > 0)
                        g.blit(TEX, len, 0, len, 90 + r * 5, bar(hi[r] - lo[r]), 5, 256, 256);
                });
            }
            widgets.addTooltipText(List.of(InfuserApothRecipes.needs(min, max)), 56, 26, 110, 26);
            var level = Component.literal(Integer.toString(Math.max((int) Math.ceil(min.eterna()), 3)));
            // x 74: right of the XP orb Apothic's texture draws in that box.
            // The server config reaches clients on join; addWidgets runs each time the recipe is shown.
            int lapis = dev.watdafawx.foxstweaks.ServerConfig.loaded() ? dev.watdafawx.foxstweaks.ServerConfig.INFUSER_LAPIS_COST.get() : 0;
            Component costText = lapis > 0
                    ? Component.translatable("foxstweaks.infuser.cost", level, lapis)
                    : Component.translatable("foxstweaks.infuser.costLevel", level);
            widgets.addText(costText, 74, 10, 0x80FF20, true);
        }

        private static int bar(float stat) {
            return Math.max(0, Math.round(stat * 110 / 100F));
        }
    }

    /** "+" while an Infuser is open: hand the recipe to the server ({@link InfuserFill}). */
    static final class Handler implements EmiRecipeHandler<AbstractContainerMenu> {
        @Override
        public EmiPlayerInventory getInventory(AbstractContainerScreen<AbstractContainerMenu> screen) {
            return new EmiPlayerInventory(List.of());
        }

        @Override
        public boolean supportsRecipe(EmiRecipe recipe) {
            return recipe instanceof Recipe;
        }

        @Override
        public boolean canCraft(EmiRecipe recipe, EmiCraftContext<AbstractContainerMenu> context) {
            return recipe instanceof Recipe r && InfuserFill.check(context.getScreenHandler(), r.recipe) == null;
        }

        @Override
        public List<ClientTooltipComponent> getTooltip(EmiRecipe recipe, EmiCraftContext<AbstractContainerMenu> context) {
            if (recipe instanceof Recipe r) {
                var problem = InfuserFill.check(context.getScreenHandler(), r.recipe);
                if (problem != null) {
                    var list = new ArrayList<ClientTooltipComponent>();
                    list.add(ClientTooltipComponent.create(problem.getVisualOrderText()));
                    return list;
                }
            }
            return EmiRecipeHandler.super.getTooltip(recipe, context);
        }

        @Override
        public boolean craft(EmiRecipe recipe, EmiCraftContext<AbstractContainerMenu> context) {
            if (!(recipe instanceof Recipe r) || !InfuserFill.fill(context.getScreenHandler(), r.recipe))
                return false;

            Minecraft.getInstance().setScreen(context.getScreen());
            return true;
        }
    }
}
