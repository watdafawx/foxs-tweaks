package dev.watdafawx.foxstweaks.client.dev;

import java.io.IOException;
import java.lang.instrument.ClassDefinition;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.extensibility.IMixinConfig;
import org.spongepowered.asm.mixin.extensibility.IMixinErrorHandler;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.ClassInfo;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.mixin.transformer.throwables.MixinReloadException;

/**
 * Puts a changed mixin into the running game: Mixin reads it anew, applies all mixins of each target to that class' original code once more, and
 * the result is swapped in. Only with Mixin's agent on the command line (the {@code live} run): it is what makes Mixin keep the original code.
 * The agent itself cannot do the rest here. It sits in the JVM's class path, the Mixin the game uses in a module of FML's, each with its own fields.
 */
final class LiveMixins {
    /** Not mixins that add code by hooking into the target's: these are found without a call. */
    private static final Set<String> OTHERS = Set.of("Shadow", "Unique", "Overwrite", "Accessor", "Invoker", "Intrinsic", "MixinMerged");
    private static volatile boolean applying;

    private LiveMixins() {
    }

    static void install() {
        Mixins.registerErrorHandlerClass(Errors.class.getName());
    }

    /**
     * @return what was done, or "restart " and why it cannot be; throws if the mixin is wrong, and then the game has the old one still
     */
    static String apply(String name, byte[] bytes) {
        var transformer = (IMixinTransformer) MixinEnvironment.getCurrentEnvironment().getActiveTransformer();
        var mixin = node(bytes);
        applying = true;
        try {
            var agent = instrumentation();
            // What the old one does not hook into either is for another version of the target's mod.
            var before = node(Files.readAllBytes(file(name)));
            var targets = transformer.reload(name, before).stream().map(t -> t.replace('/', '.')).distinct().toList();
            if (targets.isEmpty())
                return "restart it is not in use: not in foxstweaks.mixins.json, or its target's mod is not here";

            var originals = new LinkedHashMap<Class<?>, byte[]>();
            var known = new ArrayList<String>();
            for (var type : agent.getAllLoadedClasses()) {
                // Mixin's agent has an empty class of the same name for some.
                if (!targets.contains(type.getName()) || type.getClassLoader() != LiveMixins.class.getClassLoader())
                    continue;

                byte[] original = original(type.getName());
                if (original == null || type.isEnum())
                    return "restart " + type.getSimpleName() + (original == null ? " was loaded before Mixin could change it" : " is an enum, which NeoForge changes too");
                originals.put(type, original);
                known.addAll(idle(before, node(transformer.transformClassBytes(null, type.getName(), original))));
            }

            introduce(mixin);
            transformer.reload(name, mixin);
            var swaps = new ArrayList<ClassDefinition>();
            var idle = new ArrayList<String>();
            originals.forEach((type, original) -> {
                byte[] now = transformer.transformClassBytes(null, type.getName(), original);
                idle.addAll(idle(mixin, node(now)));
                swaps.add(new ClassDefinition(type, now));
            });
            idle.removeAll(known);
            if (!idle.isEmpty())
                throw new IllegalStateException("finds nothing to hook into: " + String.join(", ", idle));

            if (!swaps.isEmpty())
                agent.redefineClasses(swaps.toArray(ClassDefinition[]::new));
            return swaps.isEmpty() ? "read, its target is not loaded yet" : "applied to " + swaps.stream().map(s -> s.getDefinitionClass().getSimpleName())
                    .collect(Collectors.joining(", "));
        } catch (MixinReloadException e) {
            return "restart " + e.getMessage();
        } catch (Throwable t) {
            back(transformer, name);
            throw new IllegalStateException(name.substring(name.lastIndexOf('.') + 1) + ": " + said(t), t);
        } finally {
            applying = false;
        }
    }

    /** Mixin remembers the methods and fields of a mixin from its first reading, and trips over new ones. */
    private static void introduce(ClassNode mixin) throws ReflectiveOperationException {
        var info = ClassInfo.forName(mixin.name);
        var add = ClassInfo.class.getDeclaredMethod("addMethod", MethodNode.class);
        add.setAccessible(true);
        for (var method : mixin.methods)
            add.invoke(info, method);
        var fields = ClassInfo.class.getDeclaredField("fields");
        fields.setAccessible(true);
        @SuppressWarnings("unchecked")
        var known = (Set<ClassInfo.Field>) fields.get(info);
        for (var field : mixin.fields)
            known.add(info.new Field(field, true));
    }

    /** For classes that are loaded later: the mixin as it was, which is what the build folder has until this one is in. */
    private static void back(IMixinTransformer transformer, String name) {
        try {
            transformer.reload(name, node(Files.readAllBytes(file(name))));
        } catch (IOException | RuntimeException | LinkageError e) {
            com.mojang.logging.LogUtils.getLogger().error("Live reload: {} stays half changed", name, e);
        }
    }

    private static Path file(String name) {
        return Path.of("").toAbsolutePath().getParent().resolve("build/classes/java/main").resolve(name.replace('.', '/') + ".class");
    }

    private static String said(Throwable t) {
        while (t.getCause() != null)
            t = t.getCause();
        return t instanceof InvocationTargetException || t.getMessage() == null ? t.toString() : t.getMessage();
    }

    /** Injectors that are in the target now, but that nothing there calls. Mixin itself accepts that where {@code require = 0}. */
    private static List<String> idle(ClassNode mixin, ClassNode target) {
        var called = target.methods.stream().flatMap(m -> Stream.of(m.instructions.toArray())).flatMap(i -> i instanceof MethodInsnNode call ? Stream.of(call.name)
                : i instanceof InvokeDynamicInsnNode d ? Stream.of(d.bsmArgs).filter(Handle.class::isInstance).map(a -> ((Handle) a).getName()) : Stream.empty())
                .collect(Collectors.toSet());
        return mixin.methods.stream().filter(LiveMixins::injects)
                .filter(m -> target.methods.stream().noneMatch(t -> (t.name.equals(m.name) || t.name.endsWith("$" + m.name)) && called.contains(t.name)))
                .map(m -> m.name + "() in " + target.name.substring(target.name.lastIndexOf('/') + 1)).toList();
    }

    private static boolean injects(MethodNode method) {
        return Stream.of(method.visibleAnnotations, method.invisibleAnnotations).filter(java.util.Objects::nonNull).flatMap(List::stream).map((AnnotationNode a) -> a.desc)
                .anyMatch(d -> d.contains("mixin") && !OTHERS.contains(d.substring(d.lastIndexOf('/') + 1, d.length() - 1)) && !d.contains("/sugar/"));
    }

    private static ClassNode node(byte[] bytes) {
        var node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.EXPAND_FRAMES);
        return node;
    }

    private static Instrumentation instrumentation() throws ReflectiveOperationException {
        var field = Class.forName("org.spongepowered.tools.agent.MixinAgent", false, ClassLoader.getSystemClassLoader()).getDeclaredField("instrumentation");
        field.setAccessible(true);
        return (Instrumentation) field.get(null);
    }

    /** As Mixin got it: what access transformers and other mods' coremods do is in it already. */
    private static byte[] original(String name) throws ReflectiveOperationException {
        var field = Class.forName("org.spongepowered.tools.agent.MixinAgent", false, Mixins.class.getClassLoader()).getDeclaredField("classLoader");
        field.setAccessible(true);
        var get = field.getType().getDeclaredMethod("getOriginalTargetBytecode", String.class);
        get.setAccessible(true);
        return (byte[]) get.invoke(field.get(null), name);
    }

    /** Our mixins are not required, so one that is wrong would only be left out with a warning. While one is being swapped, that is an error. */
    public static final class Errors implements IMixinErrorHandler {
        @Override
        public ErrorAction onPrepareError(IMixinConfig config, Throwable t, IMixinInfo mixin, ErrorAction action) {
            return action;
        }

        @Override
        public ErrorAction onApplyError(String target, Throwable t, IMixinInfo mixin, ErrorAction action) {
            return applying && mixin.getClassName().startsWith("dev.watdafawx.") ? ErrorAction.ERROR : action;
        }
    }
}
