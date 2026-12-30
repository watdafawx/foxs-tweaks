package dev.watdafawx.foxstweaks.crafttime;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;

/**
 * Reads what a crafting CPU is busy with, whoever made it. AE2's own CPU, AdvancedAE's and NeoECO's all have a logic object with the same
 * public methods but no common type, so they are found by name, once per class. A class without them, or one that threw, is left alone.
 */
final class CpuReader {
    private static final Logger LOG = LogUtils.getLogger();
    private static final CpuReader NONE = new CpuReader(null, null, null, null, null, null, null);
    private static final Map<Class<?>, CpuReader> KNOWN = new HashMap<>();

    interface Getter {
        Object of(ICraftingCPU cpu) throws ReflectiveOperationException;
    }

    private final Getter logic;
    private final Method all, stored, waiting, modified, link, suspended;

    private CpuReader(Getter logic, Method all, Method stored, Method waiting, Method modified, Method link, Method suspended) {
        this.logic = logic;
        this.all = all;
        this.stored = stored;
        this.waiting = waiting;
        this.modified = modified;
        this.link = link;
        this.suspended = suspended;
    }

    /** Null when nothing more than {@link ICraftingCPU} is known about this one. */
    static CpuReader of(ICraftingCPU cpu) {
        var reader = KNOWN.get(cpu.getClass());

        if (reader == null)
            KNOWN.put(cpu.getClass(), reader = find(cpu));

        return reader == NONE ? null : reader;
    }

    private static CpuReader find(ICraftingCPU cpu) {
        try {
            var logic = logic(cpu);

            if (logic != null) {
                var type = logic.of(cpu).getClass();
                return new CpuReader(logic, type.getMethod("getAllItems", KeyCounter.class), type.getMethod("getStored", AEKey.class),
                        type.getMethod("getWaitingFor", AEKey.class), maybe(type, "getLastModifiedOnTick"), type.getMethod("getLastLink"),
                        maybe(type, "isJobSuspended"));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LOG.info("Crafting times: {} tells no items ({})", cpu.getClass().getName(), e.toString());
            return NONE;
        }

        LOG.info("Crafting times: {} tells no items", cpu.getClass().getName());
        return NONE;
    }

    private static Getter logic(ICraftingCPU cpu) throws ReflectiveOperationException {
        for (var name : new String[] {"getLogic", "getCraftingLogic"}) {
            var method = maybe(cpu.getClass(), name);

            if (method != null && method.invoke(cpu) != null)
                return method::invoke;
        }

        for (var field : cpu.getClass().getFields())
            if (field.getName().equals("craftingLogic") && field.get(cpu) != null)
                return field::get;

        return null;
    }

    private static Method maybe(Class<?> type, String name) {
        try {
            return type.getMethod(name);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    /** One look at one CPU. Every answer is for this moment; do not keep it. */
    final class Look {
        private final Object logic;

        private Look(Object logic) {
            this.logic = logic;
        }

        /** What is in the CPU, on its way and still to be sent, together. Adds each up once, which costs far less than asking per item. */
        KeyCounter all() throws ReflectiveOperationException {
            var out = new KeyCounter();
            all.invoke(logic, out);
            return out;
        }

        long stored(AEKey key) throws ReflectiveOperationException {
            return (long) stored.invoke(logic, key);
        }

        long waiting(AEKey key) throws ReflectiveOperationException {
            return (long) waiting.invoke(logic, key);
        }

        /** The tick of the last change, or -1 if it does not say. */
        long modified() throws ReflectiveOperationException {
            return modified == null ? -1 : ((Number) modified.invoke(logic)).longValue();
        }

        ICraftingLink link() throws ReflectiveOperationException {
            return (ICraftingLink) link.invoke(logic);
        }

        boolean suspended() throws ReflectiveOperationException {
            return suspended != null && (boolean) suspended.invoke(logic);
        }
    }

    Look look(ICraftingCPU cpu) throws ReflectiveOperationException {
        return new Look(logic.of(cpu));
    }

    /** This kind of CPU is not read again. */
    static void giveUp(ICraftingCPU cpu, Throwable why) {
        KNOWN.put(cpu.getClass(), NONE);
        LOG.error("Crafting times: {} is no longer looked at", cpu.getClass().getName(), why);
    }
}
