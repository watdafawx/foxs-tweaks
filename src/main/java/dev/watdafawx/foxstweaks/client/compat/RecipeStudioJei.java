package dev.watdafawx.foxstweaks.client.compat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import dev.watdafawx.foxstweaks.client.datawb.StudioJei;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;

/**
 * JEI half of the recipe studio: draws the edited recipe with JEI's own category layout and tells the studio which slot
 * was clicked. The only studio class that names JEI types; the studio makes it only when JEI is loaded. The runtime
 * comes from {@link TagBusJeiPlugin}, our one JEI plugin.
 *
 * <p>The category is found by the recipe's type id (JEI's uid for vanilla and most mods' categories), else by asking
 * every category whose recipe class fits whether it lists a recipe with this id. The edited recipe is decoded on the
 * client and handed to {@code createRecipeLayoutDrawable}, so the layout shows the edit, not the live recipe.
 */
public final class RecipeStudioJei implements StudioJei {
    private IRecipeLayoutDrawable<?> layout;
    private IRecipeCategory<?> category;
    private ResourceLocation forType;

    private RecipeStudioJei() {
    }

    public static StudioJei create() {
        return TagBusJeiPlugin.runtime() == null ? null : new RecipeStudioJei();
    }

    @Override
    public boolean show(RecipeHolder<?> recipe) {
        IJeiRuntime rt = TagBusJeiPlugin.runtime();

        if (rt == null || recipe == null)
            return false;

        IRecipeManager rm = rt.getRecipeManager();
        ResourceLocation type = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.value().getType());

        if (category == null || !type.equals(forType) || !fits(category, recipe))
            category = find(rm, recipe, type);

        forType = type;

        if (category == null) {
            layout = null;
            return false;
        }

        layout = draw(rm, category, recipe).orElse(null);
        return layout != null;
    }

    private static boolean fits(IRecipeCategory<?> c, RecipeHolder<?> recipe) {
        return c.getRecipeType().getRecipeClass().isInstance(recipe) && handled(c, recipe);
    }

    @SuppressWarnings("unchecked")
    private static <T> boolean handled(IRecipeCategory<T> c, Object recipe) {
        try {
            return c.isHandled((T) recipe);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static IRecipeCategory<?> find(IRecipeManager rm, RecipeHolder<?> recipe, ResourceLocation type) {
        Optional<RecipeType<?>> byUid = rm.getRecipeType(type);

        if (byUid.isPresent()) {
            IRecipeCategory<?> c = rm.getRecipeCategory(byUid.get());

            if (c != null && fits(c, recipe))
                return c;
        }

        // A category under another uid: the one that lists the live recipe of this id.
        for (IRecipeCategory<?> c : rm.createRecipeCategoryLookup().get().toList()) {
            if (!fits(c, recipe))
                continue;

            if (lists(rm, c, recipe.id()))
                return c;
        }

        return null;
    }

    private static <T> boolean lists(IRecipeManager rm, IRecipeCategory<T> c, ResourceLocation id) {
        try {
            return rm.createRecipeLookup(c.getRecipeType()).includeHidden().get().anyMatch(r -> id.equals(c.getRegistryName(r)));
        } catch (RuntimeException e) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> Optional<IRecipeLayoutDrawable<?>> draw(IRecipeManager rm, IRecipeCategory<T> c, Object recipe) {
        try {
            var focus = TagBusJeiPlugin.runtime().getJeiHelpers().getFocusFactory().getEmptyFocusGroup();
            return rm.createRecipeLayoutDrawable(c, (T) recipe, focus).map(l -> l);
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    @Override
    public int width() {
        return layout == null ? 0 : layout.getRect().getWidth();
    }

    @Override
    public int height() {
        return layout == null ? 0 : layout.getRect().getHeight();
    }

    @Override
    public String category() {
        return category == null ? "" : category.getTitle().getString();
    }

    @Override
    public void render(GuiGraphics g, int x, int y, int mouseX, int mouseY) {
        if (layout == null)
            return;

        layout.setPosition(x, y);
        layout.tick();
        layout.drawRecipe(g, mouseX, mouseY);
    }

    @Override
    public void tooltip(GuiGraphics g, int mouseX, int mouseY) {
        if (layout != null && layout.isMouseOver(mouseX, mouseY))
            layout.drawOverlays(g, mouseX, mouseY);
    }

    private List<IRecipeSlotView> role(boolean output) {
        return layout.getRecipeSlotsView().getSlotViews(output ? RecipeIngredientRole.OUTPUT : RecipeIngredientRole.INPUT);
    }

    @Override
    public int[] slotCenter(boolean output, int index) {
        if (layout == null)
            return null;

        List<IRecipeSlotView> views = role(output);

        if (index >= views.size() || !(views.get(index) instanceof IRecipeSlotDrawable d))
            return null;

        Rect2i r = d.getRect();
        Rect2i whole = layout.getRect();
        return new int[]{whole.getX() + r.getX() + r.getWidth() / 2, whole.getY() + r.getY() + r.getHeight() / 2};
    }

    @Override
    public Hit hit(double mouseX, double mouseY) {
        if (layout == null)
            return null;

        Optional<IRecipeSlotDrawable> slot = layout.getRecipeSlotUnderMouse(mouseX, mouseY);

        if (slot.isEmpty())
            return null;

        IRecipeSlotDrawable d = slot.get();
        boolean output = d.getRole() == RecipeIngredientRole.OUTPUT;

        if (!output && d.getRole() != RecipeIngredientRole.INPUT)
            return null;

        List<IRecipeSlotView> views = role(output);
        int index = views.indexOf(d);
        Set<String> items = new HashSet<>();
        d.getItemStacks().forEach((ItemStack s) -> items.add(BuiltInRegistries.ITEM.getKey(s.getItem()).toString()));
        return new Hit(output, index, items, output ? -1 : gridCell(views, d));
    }

    /** 0..8 when the inputs are nine slots on a 3x3 grid (crafting), by rank of their x and y. */
    private static int gridCell(List<IRecipeSlotView> inputs, IRecipeSlotDrawable d) {
        if (inputs.size() != 9)
            return -1;

        TreeSet<Integer> xs = new TreeSet<>();
        TreeSet<Integer> ys = new TreeSet<>();
        List<Rect2i> rects = new ArrayList<>();

        for (IRecipeSlotView v : inputs) {
            if (!(v instanceof IRecipeSlotDrawable s))
                return -1;

            rects.add(s.getRect());
            xs.add(s.getRect().getX());
            ys.add(s.getRect().getY());
        }

        if (xs.size() != 3 || ys.size() != 3)
            return -1;

        Rect2i r = d.getRect();
        return xs.headSet(r.getX()).size() + 3 * ys.headSet(r.getY()).size();
    }
}
