import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicInterpreter;
import org.objectweb.asm.util.Textifier;
import org.objectweb.asm.util.TraceMethodVisitor;

/**
 * The parts of a class that only run once, statement by statement: what fills its static fields, the listeners it puts on the game's bus, and
 * what else runs when the game starts. Swapping the class does not run them again; {@link #rerun} adds methods to it that do, for those
 * statements that can be repeated without harm.
 */
final class Parts {
    /** Added to a class on its way into the client; LiveReload calls them. */
    static final String VALUES = "live$values", LISTENERS = "live$listeners";

    private static final String BUS = "net/neoforged/bus/api/IEventBus";
    private static final Pattern LAMBDA = Pattern.compile("(lambda\\$.*\\$)\\d+");

    /** Calls that make a value and leave no trace anywhere else. Everything else could register something, or count. */
    private static final Pattern HARMLESS = Pattern.compile(String.join("|",
            "java/lang/(String|StringBuilder|Integer|Long|Float|Double|Boolean|Byte|Short|Character|Math|Object)\\..*",
            "java/util/(List|Set|Map|Optional\\w*)\\.(of|copyOf|ofEntries|entry|empty|ofNullable)", "java/util/Arrays\\.asList", "java/util/Comparator\\..*",
            "java/util/Objects\\.requireNonNull", "java/util/regex/Pattern\\.compile", "java/time/Duration\\.of\\w*", "java/lang/Record\\.<init>", "org/joml/\\w+\\.<init>",
            "net/minecraft/resources/ResourceLocation\\..*", "net/minecraft/network/chat/(Component|Style|TextColor)\\..*",
            "net/minecraft/network/chat/MutableComponent\\.withStyle", "net/minecraft/util/(Mth|FastColor\\S*)\\..*",
            "net/minecraft/(core/BlockPos|core/Vec3i|world/phys/\\w+|world/item/ItemStack)\\.<init>"));
    /** Fine for a new field; in an old one it would throw away what was collected since. */
    private static final Pattern EMPTY = Pattern.compile("java/util/(concurrent/)?\\w+\\.<init>");

    /** @param field what it assigns, if it is a static field of the class; @param sure runs whenever its method does */
    record Statement(String text, List<AbstractInsnNode> code, String field, boolean sure) {
        boolean listens() {
            return sure && code.getFirst() instanceof FieldInsnNode bus && bus.name.equals("EVENT_BUS") && bus.owner.equals("net/neoforged/neoforge/common/NeoForge")
                    && code.getLast() instanceof MethodInsnNode call && call.owner.equals(BUS) && call.name.equals("addListener")
                    && code.subList(1, code.size() - 1).stream().allMatch(i -> i instanceof InvokeDynamicInsnNode d && d.desc.startsWith("()")
                            || i instanceof FieldInsnNode f && f.owner.equals("net/neoforged/bus/api/EventPriority") || i instanceof InsnNode || i instanceof LdcInsnNode);
        }
    }

    final ClassNode node = new ClassNode();
    final String name;
    /** How each static field gets its value; other statements in the static initialiser, by their text. */
    final Map<String, List<Statement>> fields = new LinkedHashMap<>();
    final List<Statement> effects = new ArrayList<>();
    /** By method: listeners it puts on the game's bus, in statements of their own that take nothing along. */
    final Map<String, List<Statement>> listeners = new LinkedHashMap<>();
    /** Statements that add listeners in another way: only if something, or with something. */
    final List<String> asks = new ArrayList<>();
    /** By method: the rest of what runs at the start. */
    final Map<String, String> startup = new TreeMap<>();
    /** Methods with {@code @SubscribeEvent}. */
    final Set<String> subscribed = new TreeSet<>();
    final boolean subscriber;
    /** Static fields that the static initialiser and the methods above read, as owner.name. */
    final Set<String> reads = new HashSet<>();

    /** @param once whether something that takes a parameter of this type only runs at the start */
    Parts(byte[] bytes, Predicate<String> once) {
        new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        name = node.name;
        subscriber = annotated(node.visibleAnnotations, "EventBusSubscriber");
        for (var method : node.methods) {
            if (annotated(method.visibleAnnotations, "SubscribeEvent"))
                subscribed.add(method.name + method.desc + method.visibleAnnotations.stream().map(a -> a.desc + (a.values == null ? "" : a.values.stream()
                        .map(v -> v instanceof Object[] all ? Arrays.toString(all) : v.toString()).toList())).toList());

            if (method.name.equals("<clinit>")) {
                for (var statement : statements(method))
                    if (statement.field != null)
                        fields.computeIfAbsent(statement.field, f -> new ArrayList<>()).add(statement);
                    else if (statement.code.getLast().getOpcode() != Opcodes.RETURN || statement.code.size() > 1)
                        effects.add(statement);
                read(method);
                continue;
            }

            boolean listens = calls(method, i -> i.owner.equals(BUS) && i.name.equals("addListener"));
            if (!listens && Arrays.stream(Type.getArgumentTypes(method.desc)).noneMatch(t -> t.getSort() == Type.OBJECT && once.test(t.getInternalName())))
                continue;

            var all = statements(method);
            var own = all.stream().filter(Statement::listens).toList();
            if (!own.isEmpty())
                listeners.put(method.name + method.desc, own);
            all.stream().filter(s -> !s.listens() && s.text.contains(BUS + ".addListener")).forEach(s -> asks.add(s.text));
            startup.put(method.name + method.desc, all.stream().filter(s -> !s.listens()).map(Statement::text).collect(Collectors.joining()));
            read(method);
        }
    }

    private static boolean annotated(List<AnnotationNode> all, String simple) {
        return all != null && all.stream().anyMatch(a -> a.desc.endsWith("/" + simple + ";"));
    }

    private static boolean calls(MethodNode method, Predicate<MethodInsnNode> what) {
        for (var i : method.instructions)
            if (i instanceof MethodInsnNode call && what.test(call))
                return true;
        return false;
    }

    private void read(MethodNode method) {
        for (var i : method.instructions)
            if (i instanceof FieldInsnNode f && f.getOpcode() == Opcodes.GETSTATIC)
                reads.add(f.owner + "." + f.name);
    }

    static String text(List<Statement> all) {
        return all.stream().map(Statement::text).collect(Collectors.joining());
    }

    String listening() {
        return listeners.values().stream().map(Parts::text).collect(Collectors.joining());
    }

    // ---- statements ----

    /** Cut wherever nothing is left on the stack and no jump leads across. */
    private List<Statement> statements(MethodNode method) {
        org.objectweb.asm.tree.analysis.Frame<?>[] frames;
        try {
            frames = new Analyzer<>(new BasicInterpreter()).analyze(name, method);
        } catch (AnalyzerException e) {
            throw new IllegalStateException(name + "." + method.name, e);
        }
        var code = method.instructions;
        boolean[] inside = new boolean[code.size() + 1];
        for (var i : code) {
            int at = code.indexOf(i);
            var targets = new ArrayList<LabelNode>();
            if (i instanceof JumpInsnNode jump)
                targets.add(jump.label);
            else if (i instanceof TableSwitchInsnNode s) {
                targets.addAll(s.labels);
                targets.add(s.dflt);
            } else if (i instanceof LookupSwitchInsnNode s) {
                targets.addAll(s.labels);
                targets.add(s.dflt);
            }
            for (var target : targets) {
                int to = code.indexOf(target);
                Arrays.fill(inside, Math.min(at, to) + 1, Math.max(at + 1, to), true);
            }
        }
        for (var t : method.tryCatchBlocks)
            Arrays.fill(inside, code.indexOf(t.start) + 1, code.indexOf(t.handler) + 1, true);

        var all = new ArrayList<Statement>();
        var now = new ArrayList<AbstractInsnNode>();
        boolean sure = true;
        for (int i = 0; i < code.size(); i++) {
            var insn = code.get(i);
            if (insn.getOpcode() >= 0 || !now.isEmpty())
                now.add(insn);
            boolean end = i + 1 == code.size() || !inside[i + 1] && (frames[i + 1] == null || frames[i + 1].getStackSize() == 0);
            if (!end || now.isEmpty())
                continue;

            String field = now.getLast() instanceof FieldInsnNode f && f.getOpcode() == Opcodes.PUTSTATIC && f.owner.equals(name) ? f.name : null;
            all.add(new Statement(text(now, method), List.copyOf(now), field, sure));
            // Whatever comes after "if (...) return" may never have run.
            sure &= now.stream().noneMatch(n -> n.getOpcode() >= Opcodes.IRETURN && n.getOpcode() <= Opcodes.RETURN);
            now.clear();
        }
        return all;
    }

    private static String text(List<AbstractInsnNode> code, MethodNode method) {
        var text = new Textifier();
        var to = new TraceMethodVisitor(text);
        code.forEach(i -> i.accept(to));
        String handlers = method.tryCatchBlocks.stream().filter(t -> code.contains(t.start)).map(t -> "catch " + t.type).collect(Collectors.joining());
        return text.getText().stream().map(Object::toString).collect(Collectors.joining()) + handlers;
    }

    // ---- what can be repeated ----

    /** Why these must not run again, or null. */
    String harm(List<Statement> statements, boolean fresh, Function<String, ClassNode> classes) {
        if ((node.access & (Opcodes.ACC_INTERFACE | Opcodes.ACC_ENUM)) != 0)
            return "in an " + ((node.access & Opcodes.ACC_ENUM) != 0 ? "enum" : "interface");
        for (var statement : statements) {
            var set = new HashSet<Integer>();
            for (var i : statement.code) {
                if (i instanceof JumpInsnNode || i instanceof TableSwitchInsnNode || i instanceof LookupSwitchInsnNode)
                    return "decides something";
                if (i instanceof VarInsnNode v && v.getOpcode() >= Opcodes.ISTORE)
                    set.add(v.var);
                else if (i instanceof VarInsnNode v && !set.contains(v.var))
                    return "uses a local variable";
            }
            String harm = harm(statement.code.subList(0, statement.code.size() - 1), false, fresh, classes, new HashSet<>());
            if (harm != null)
                return harm;
        }
        return null;
    }

    private static String harm(Iterable<AbstractInsnNode> code, boolean constructor, boolean fresh, Function<String, ClassNode> classes, Set<String> seen) {
        for (var i : code) {
            if (i instanceof FieldInsnNode f && (f.getOpcode() == Opcodes.PUTSTATIC || f.getOpcode() == Opcodes.PUTFIELD && !constructor))
                return "sets " + simple(f.owner) + "." + f.name;
            if (!(i instanceof MethodInsnNode call))
                continue;

            String what = call.owner + "." + call.name;
            if (HARMLESS.matcher(what).matches() || fresh && EMPTY.matcher(what).matches())
                continue;

            String calls = "calls " + simple(call.owner) + (call.name.equals("<init>") ? "()" : "." + call.name + "()");
            var owner = classes.apply(call.owner);
            var body = owner == null ? null : owner.methods.stream().filter(m -> m.name.equals(call.name) && m.desc.equals(call.desc)).findFirst().orElse(null);
            // An object with a state of its own may be known elsewhere; a record is only its values. What could be overridden is not looked for.
            boolean plain = owner != null && ("java/lang/Record".equals(owner.superName) || call.getOpcode() == Opcodes.INVOKESTATIC);
            if (body == null || !plain || body.instructions.size() == 0)
                return calls;
            if (seen.add(what + call.desc) && harm(body.instructions, call.name.equals("<init>"), fresh, classes, seen) != null)
                return calls;
        }
        return null;
    }

    private static String simple(String name) {
        return name.substring(name.lastIndexOf('/') + 1).replace('$', '.');
    }

    /**
     * Adds to {@code kept} what the new class no longer has. A listener, a lambda or a mixin's code in another class may still call it, if only
     * until the next frame, and would end the game. Not what could be inherited or override something.
     */
    static void keep(byte[] before, byte[] bytes, Map<String, Object> kept) {
        ClassNode was = new ClassNode(), now = new ClassNode();
        new ClassReader(before).accept(was, ClassReader.SKIP_DEBUG);
        new ClassReader(bytes).accept(now, ClassReader.SKIP_CODE);
        for (var method : was.methods)
            if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) != 0 && !method.name.startsWith("<")) {
                method.visibleAnnotations = null;
                kept.put(method.name + method.desc, method);
            }
        if ((now.access & Opcodes.ACC_INTERFACE) == 0)
            for (var field : was.fields)
                if ((field.access & Opcodes.ACC_STATIC) != 0)
                    kept.put(field.name + " " + field.desc, field);
        now.methods.forEach(m -> kept.remove(m.name + m.desc));
        now.fields.forEach(f -> kept.remove(f.name + " " + f.desc));
    }

    /** The class with methods that run these again. The fields can no longer be final: only the initialiser may set such. */
    static byte[] rerun(byte[] bytes, List<Statement> values, List<Statement> listeners, Collection<Object> kept) {
        var node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        for (var member : kept)
            if (member instanceof MethodNode method)
                node.methods.add(method);
            else
                node.fields.add((FieldNode) member);
        for (var part : Map.of(VALUES, values, LISTENERS, listeners).entrySet()) {
            if (part.getValue().isEmpty())
                continue;

            var method = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, part.getKey(), "()V", null, null);
            for (var statement : part.getValue()) {
                for (var i : statement.code)
                    if (i.getOpcode() >= 0)
                        method.instructions.add(i.clone(Map.of()));
                for (FieldNode field : node.fields)
                    if (field.name.equals(statement.field))
                        field.access &= ~Opcodes.ACC_FINAL;
            }
            method.instructions.add(new InsnNode(Opcodes.RETURN));
            method.maxStack = node.methods.stream().mapToInt(m -> m.maxStack).max().orElse(0);
            method.maxLocals = node.methods.stream().mapToInt(m -> m.maxLocals).max().orElse(0);
            node.methods.add(method);
        }
        var out = new ClassWriter(0);
        node.accept(out);
        return out.toByteArray();
    }

    // ---- lambdas ----

    /**
     * The compiler numbers the lambdas of a class through, so one more shifts all that follow, and what holds one of them (a button, a listener)
     * would run its neighbour after the swap. Gives those that were there before the names they had.
     */
    static byte[] keepLambdas(byte[] before, byte[] bytes, Collection<Object> kept) {
        ClassNode was = new ClassNode(), now = new ClassNode();
        new ClassReader(before).accept(was, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        new ClassReader(bytes).accept(now, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        var old = lambdas(was);
        var left = lambdas(now);
        var names = new TreeMap<String, String>();
        // First those that are the same, then those in the same place, by what they are in and what they take.
        for (boolean same : new boolean[] {true, false})
            for (var it = left.entrySet().iterator(); it.hasNext();) {
                var lambda = it.next();
                var match = old.entrySet().stream().filter(o -> same ? o.getValue().equals(lambda.getValue()) : o.getValue().getFirst().equals(lambda.getValue().getFirst()))
                        .findFirst().orElse(null);
                if (match == null)
                    continue;
                names.put(lambda.getKey(), match.getKey());
                old.remove(match.getKey());
                it.remove();
            }
        var taken = new HashSet<>(names.values());
        was.methods.forEach(m -> taken.add(m.name));
        kept.stream().filter(MethodNode.class::isInstance).forEach(m -> taken.add(((MethodNode) m).name));
        int next = 0;
        for (String lambda : left.keySet()) {
            String name = lambda;
            while (!taken.add(name))
                name = lambda.replaceAll("\\d+$", "") + (1000 + next++);
            names.put(lambda, name);
        }
        if (names.entrySet().stream().allMatch(n -> n.getKey().equals(n.getValue())))
            return bytes;

        var node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        for (var method : node.methods) {
            method.name = names.getOrDefault(method.name, method.name);
            for (var i : method.instructions)
                if (i instanceof InvokeDynamicInsnNode d)
                    for (int a = 0; a < d.bsmArgs.length; a++)
                        if (d.bsmArgs[a] instanceof Handle h && h.getOwner().equals(node.name) && names.containsKey(h.getName()))
                            d.bsmArgs[a] = new Handle(h.getTag(), h.getOwner(), names.get(h.getName()), h.getDesc(), h.isInterface());
        }
        var out = new ClassWriter(0);
        node.accept(out);
        return out.toByteArray();
    }

    /** By name: what it is in and what it takes, and its code. In the order of the source. */
    private static Map<String, List<String>> lambdas(ClassNode node) {
        var all = new LinkedHashMap<String, List<String>>();
        node.methods.stream().filter(m -> (m.access & Opcodes.ACC_SYNTHETIC) != 0 && LAMBDA.matcher(m.name).matches()).forEach(m -> {
            var code = new ArrayList<AbstractInsnNode>();
            m.instructions.forEach(code::add);
            all.put(m.name, List.of(m.name.replaceAll("\\d+$", "") + m.desc + (m.access & Opcodes.ACC_STATIC), LAMBDA.matcher(text(code, m)).replaceAll("$1")));
        });
        return all;
    }
}
