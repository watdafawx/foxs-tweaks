package dev.watdafawx.foxstweaks.crafttime;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.jetbrains.annotations.Nullable;

/**
 * NeoECO's own crafting status. As soon as one of its computation systems is in the network it opens this in place of AE2's, for AE2's CPUs
 * too, and it is no AE2 menu but an LDLib one. Everything is read by name, on the server and on the client; if a name is gone, only this
 * stops ({@link Guard.Part#ADDONS}).
 */
public final class EcoStatus {
    private static final String MENU = "com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu", GUI = "cn.dancingsnow.neoecoae.gui.computation.";
    private static final Map<AbstractContainerMenu, Object> PANELS = new WeakHashMap<>();
    private static final Map<String, Field> FIELDS = new HashMap<>();
    private static final Map<String, Method> METHODS = new HashMap<>();

    private EcoStatus() {
    }

    /** The part of it with the CPUs and items. Null for every other menu. */
    public static synchronized @Nullable Object panel(@Nullable AbstractContainerMenu menu) {
        if (menu == null || !menu.getClass().getName().equals(MENU) || !Guard.on(Guard.Part.ADDONS))
            return null;

        var known = PANELS.get(menu);
        if (known != null)
            return known == PANELS ? null : known;

        var found = new Object[1];
        Guard.run(Guard.Part.ADDONS, () -> {
            if (get(menu, "uiHolder").getClass().getName().startsWith(GUI + "ECOCraftingStatusUI"))
                for (var element : (List<?>) call(get(menu, "modularUI"), "getAllElements"))
                    if (element.getClass().getName().equals(GUI + "ComputationCpuStatusPanel"))
                        found[0] = element;
        });
        PANELS.put(menu, found[0] == null ? PANELS : found[0]);
        return found[0];
    }

    /** On the server: the CPU the player has picked. */
    static @Nullable ICraftingCPU cpu(Object panel) {
        var cpu = new ICraftingCPU[1];
        Guard.run(Guard.Part.ADDONS, () -> cpu[0] = (ICraftingCPU) call(get(get(panel, "server"), "selection"), "selected"));
        return cpu[0];
    }

    /** On the server. */
    static @Nullable IGrid grid(Object panel) {
        var grid = new IGrid[1];
        Guard.run(Guard.Part.ADDONS, () -> grid[0] = (IGrid) ((Supplier<?>) call(get(panel, "source"), "terminalGrid")).get());
        return grid[0];
    }

    /** What is in a field, its class' own or an inherited one. */
    public static Object get(Object of, String name) {
        try {
            var field = FIELDS.get(of.getClass().getName() + "." + name);

            for (Class<?> c = of.getClass(); field == null && c != null; c = c.getSuperclass())
                for (var f : c.getDeclaredFields())
                    if (f.getName().equals(name)) {
                        f.setAccessible(true);
                        FIELDS.put(of.getClass().getName() + "." + name, field = f);
                        break;
                    }

            if (field == null)
                throw new NoSuchFieldException(of.getClass().getName() + "." + name);
            return field.get(of);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Calls a method by its name and number of parameters. */
    public static Object call(Object of, String name, Object... with) {
        try {
            var id = of.getClass().getName() + "." + name + with.length;
            var method = METHODS.get(id);

            for (Class<?> c = of.getClass(); method == null && c != null; c = c.getSuperclass())
                for (var m : c.getDeclaredMethods())
                    if (m.getName().equals(name) && m.getParameterCount() == with.length && !m.isBridge()) {
                        m.setAccessible(true);
                        METHODS.put(id, method = m);
                        break;
                    }

            if (method == null)
                throw new NoSuchMethodException(id);
            return method.invoke(of, with);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
