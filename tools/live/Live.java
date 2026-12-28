import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;

import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import com.sun.jdi.Bootstrap;
import com.sun.jdi.ReferenceType;
import com.sun.jdi.VMDisconnectedException;
import com.sun.jdi.VirtualMachine;
import com.sun.nio.file.ExtendedWatchEventModifier;

/**
 * Runs on this PC as long as a live client is open on rig (tools/live.ps1 starts it): watches the sources, compiles what was saved, swaps the
 * classes into the client over its debugger port and has {@code client/dev/LiveReload} there show them and send a picture. Compiler, class
 * path and both connections stay open in between. Nothing is swapped unless all of it compiles, and a save that failed is tried again
 * together with the next one.
 *
 * <p>Arguments: the project, the game's port, its debugger port, the port for live.ps1 (all on this PC), the screen to open first.
 */
public class Live {
    /** Milliseconds without another save before a batch starts: editors write in pieces, agents save several files in a row. */
    private static final int QUIET = 60;
    private static final int PICTURES = 30;

    public static void main(String[] args) throws Exception {
        var log = new PrintStream(new FileOutputStream(Path.of(args[0], "build/live/log.txt").toFile()), true, StandardCharsets.UTF_8);
        System.setOut(log);
        System.setErr(log);
        new Live(args).run();
    }

    /** Something to tell whoever saved: the client still shows what it did before. */
    private static class Failed extends Exception {
        Failed(String message) {
            super(message);
        }
    }

    private record Result(boolean ok, String text) {
    }

    private record Command(String text, CompletableFuture<Result> answer) {
    }

    private final Path project, live, sources, resources, built, overlay;
    private final int debugPort, controlPort;
    private final String first;
    private final Game game;

    private final Object lock = new Object();
    /** Saved and not looked at yet, with when. Guarded by lock, like the commands and lastSave. */
    private final Map<Path, Long> saved = new TreeMap<>();
    private final ArrayDeque<Command> commands = new ArrayDeque<>();
    private long lastSave;

    /** Not in the client yet: everything since the last batch that went well. */
    private final Map<Path, Long> pending = new TreeMap<>();
    /** What the client runs, by class name with slashes; and the sources as of the last look. */
    private final Map<String, byte[]> known = new HashMap<>();
    private final Map<Path, String> texts = new HashMap<>();
    /** Why the client needs a restart; and by reason, what it was like at the start: put back, the reason is gone. */
    private final Set<String> restart = new LinkedHashSet<>();
    private final Map<String, String> atStart = new HashMap<>();
    private final List<Result> untold = new ArrayList<>();
    private String picture = "none yet";
    private int number;

    private final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    private StandardJavaFileManager files;
    private VirtualMachine vm;

    private Live(String[] args) {
        project = Path.of(args[0]);
        live = project.resolve("build/live");
        sources = project.resolve("src/main/java");
        resources = project.resolve("src/main/resources");
        built = project.resolve("build/classes/java/main");
        overlay = live.resolve("classes");
        game = new Game(Integer.parseInt(args[1]));
        debugPort = Integer.parseInt(args[2]);
        controlPort = Integer.parseInt(args[3]);
        first = args[4];
    }

    private void run() throws Exception {
        // Started again for the same client: the pictures go on where they were.
        try (var all = Files.list(live)) {
            number = all.map(f -> f.getFileName().toString()).filter(f -> f.matches(".*-\\d+\\.png")).mapToInt(f -> Integer.parseInt(f.replaceAll(".*-|\\.png", ""))).max().orElse(0);
        }
        control();
        watch();
        load();
        say("sources and classes read, waiting for the client");
        game.await(60_000);
        attach();
        untold.add(show("open", first, "opened " + first, System.currentTimeMillis()));
        // Saved while the client was starting, or while nothing was watching: read just now, but never compiled.
        long since = Files.getLastModifiedTime(live.resolve("stamp")).toMillis();
        texts.keySet().removeIf(f -> f.toFile().lastModified() > since);
        rescan(since);

        int lost = 0;
        while (true) {
            Command command = null;
            synchronized (lock) {
                if (saved.isEmpty() && commands.isEmpty())
                    lock.wait(5000);
                if (saved.isEmpty())
                    command = commands.poll();
            }
            if (command != null) {
                handle(command);
            } else if (take()) {
                batch();
            } else {
                // Idle: is the client still there?
                lost = game.alive() ? 0 : lost + 1;
                if (lost == 3) {
                    say("the client is gone, ending");
                    System.exit(0);
                }
            }
        }
    }

    // ---- saves ----

    private void watch() throws IOException {
        var watcher = project.getFileSystem().newWatchService();
        var kinds = new WatchEvent.Kind<?>[] {StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_MODIFY, StandardWatchEventKinds.ENTRY_DELETE};
        for (Path root : List.of(sources, resources))
            root.register(watcher, kinds, ExtendedWatchEventModifier.FILE_TREE);

        Thread.ofPlatform().daemon().name("watch").start(() -> {
            try {
                while (true) {
                    var key = watcher.take();
                    for (var event : key.pollEvents()) {
                        if (event.kind() == StandardWatchEventKinds.OVERFLOW)
                            rescan(System.currentTimeMillis() - 60_000);
                        else
                            save(((Path) key.watchable()).resolve((Path) event.context()));
                    }
                    key.reset();
                }
            } catch (Exception e) {
                say("watching failed: " + e);
            }
        });
    }

    private void save(Path file) {
        String name = file.getFileName().toString();
        // Temporary files of editors and of sed have no extension.
        if (name.indexOf('.') < 1 || name.endsWith("~") || name.endsWith(".tmp") || Files.isDirectory(file)
                || file.startsWith(sources) && !name.endsWith(".java"))
            return;

        synchronized (lock) {
            lastSave = System.currentTimeMillis();
            saved.put(file, Files.exists(file) ? file.toFile().lastModified() : lastSave);
            lock.notifyAll();
        }
    }

    private void rescan(long since) throws IOException {
        for (Path root : List.of(sources, resources))
            try (var walk = Files.walk(root)) {
                walk.filter(f -> f.toFile().lastModified() > since).filter(Files::isRegularFile).forEach(this::save);
            }
    }

    /** Moves what was saved over to what is pending, once it is quiet. False if none of it is new. */
    private boolean take() throws Exception {
        synchronized (lock) {
            if (saved.isEmpty())
                return false;

            for (long left; (left = lastSave + QUIET - System.currentTimeMillis()) > 0;)
                lock.wait(left);
            var now = Map.copyOf(saved);
            saved.clear();
            boolean any = false;
            for (var save : now.entrySet()) {
                Path file = save.getKey();
                // Windows reports one save several times, and some editors save what has not changed.
                if (save.getValue().equals(pending.get(file)))
                    continue;
                if (file.startsWith(sources) && !pending.containsKey(file) && Files.exists(file) && read(file).equals(texts.get(file)))
                    continue;
                if (!file.startsWith(sources) && !pending.containsKey(file) && Files.exists(file) && Arrays.equals(Files.readAllBytes(file), known.get(file.toString())))
                    continue;

                pending.put(file, save.getValue());
                any = true;
            }
            return any;
        }
    }

    // ---- a batch ----

    private void batch() {
        long at = Collections.max(pending.values()), start = System.currentTimeMillis();
        String what = pending.keySet().stream().map(f -> f.getFileName().toString()).limit(6).collect(Collectors.joining(", "))
                + (pending.size() > 6 ? " and " + (pending.size() - 6) + " more" : "");
        boolean blanked = false;
        try {
            var notes = new ArrayList<String>();
            Map<String, byte[]> assets = new TreeMap<>();
            List<Path> java = new ArrayList<>();
            for (Path file : pending.keySet()) {
                if (file.startsWith(sources)) {
                    if (Files.exists(file))
                        java.add(file);
                } else if (resources.relativize(file).startsWith("assets") && resources.relativize(file).getNameCount() > 2)
                    assets.put("resources/main/" + slashes(resources.relativize(file)), Files.exists(file) ? Files.readAllBytes(file) : null);
                else
                    restart.add(slashes(resources.relativize(file)) + " is only read at the start");
            }

            var classes = java.isEmpty() ? new Changes() : changes(java);
            long compiled = System.currentTimeMillis();
            if (!assets.isEmpty())
                notes.add("reloaded " + game.ask("assets", "", assets).text());
            long loaded = System.currentTimeMillis();

            if (!classes.bytes.isEmpty()) {
                var sent = new TreeMap<String, byte[]>();
                classes.bytes.forEach((name, bytes) -> sent.put("classes/java/main/" + name + ".class", bytes));
                blanked = classes.reopen || classes.fresh;
                game.ask("classes", blanked ? "blank" : "", sent);
                notes.add(swap(classes));
                classes.bytes.forEach((name, bytes) -> {
                    known.put(name, bytes);
                    write(overlay.resolve(name + ".class"), bytes);
                });
            }
            for (Path file : pending.keySet()) {
                if (file.startsWith(sources) && Files.exists(file))
                    texts.put(file, read(file));
                else if (!file.startsWith(sources) && Files.exists(file))
                    known.put(file.toString(), Files.readAllBytes(file));
                else
                    texts.remove(file);
            }
            pending.clear();

            if (classes.bytes.isEmpty() && assets.isEmpty()) {
                tell(true, what + ": nothing the client runs has changed" + restarts() + "\n  " + picture);
                return;
            }
            long swapped = System.currentTimeMillis();
            var result = show(classes.fresh ? "open" : classes.reopen ? "reopen" : "layout", "", what + " (" + String.join(", ", notes)
                    + (classes.fresh ? ", opened anew with new sample data" : classes.reopen ? ", opened anew" : "") + ")", at,
                    "noticed " + (start - at) + ", " + (java.isEmpty() ? "" : "compiled " + (compiled - start) + ", ") + (assets.isEmpty() ? "" : "reloaded " + (loaded - compiled) + ", ")
                            + (classes.bytes.isEmpty() ? "" : "swapped " + (swapped - loaded) + ", "));
            tell(result.ok(), result.text());
        } catch (Failed e) {
            tell(false, what + "\n" + e.getMessage() + "\n  The client still shows: " + picture);
            if (blanked)
                try {
                    game.send("reopen", "", Map.of());
                } catch (IOException ignored) {
                }
        } catch (Exception e) {
            tell(false, what + ": " + e + "\n  Tried again with the next save. If the client is gone: live.ps1 -Start");
            e.printStackTrace();
        }
    }

    private static class Changes {
        final Map<String, byte[]> bytes = new TreeMap<>();
        /** Objects that exist lack something a new one gets; the sample data itself changed. */
        boolean reopen, fresh;
        /** By class: what the client only reads once, if it has that class loaded. */
        final Map<String, List<Once>> once = new HashMap<>();
    }

    private record Once(String reason, String was, String now) {
    }

    private void note(Once once) {
        if (atStart.computeIfAbsent(once.reason(), r -> once.was()).equals(once.now()))
            restart.remove(once.reason());
        else
            restart.add(once.reason());
    }

    /** Compiles, together with the files that use a changed constant or signature. */
    private Changes changes(List<Path> java) throws Failed, IOException {
        var round = new TreeSet<>(java);
        Map<String, byte[]> out = compile(round);
        var users = new TreeSet<Path>();
        for (var c : out.entrySet())
            if (known.containsKey(c.getKey()) && Shape.of(known.get(c.getKey())).breaks(Shape.of(c.getValue()))) {
                String name = c.getKey().substring(c.getKey().lastIndexOf('/') + 1);
                // A nested class is used by its own name, or inherited along with the one around it.
                var used = Pattern.compile("\\b(" + Arrays.stream(name.split("\\$")).filter(n -> !n.matches("\\d*")).map(Pattern::quote).collect(Collectors.joining("|")) + ")\\b");
                texts.forEach((file, text) -> {
                    if (used.matcher(text).find() && Files.exists(file))
                        users.add(file);
                });
            }
        if (round.addAll(users))
            out = compile(round);

        var changes = new Changes();
        for (var c : out.entrySet()) {
            byte[] before = known.get(c.getKey());
            if (Arrays.equals(before, c.getValue()))
                continue;

            String name = c.getKey(), simple = name.substring(name.lastIndexOf('/') + 1);
            var now = Shape.of(c.getValue());
            if (now.mixin) {
                note(new Once(simple + " is a mixin", before == null ? "" : text(before), text(c.getValue())));
                known.put(name, c.getValue());
                continue;
            }
            changes.bytes.put(name, c.getValue());
            if (simple.matches("(LiveScreens|\\w*Live)(\\$.*)?"))
                changes.fresh = true;
            if (before == null)
                continue;

            var was = Shape.of(before);
            if (!was.objects().equals(now.objects()))
                changes.reopen = true;
            var once = new ArrayList<Once>();
            if (!was.initialiser.equals(now.initialiser))
                once.add(new Once("static fields of " + simple + " keep the values they had", was.initialiser, now.initialiser));
            if (now.mod && !was.objects().equals(now.objects()))
                once.add(new Once(simple + " registers things only at the start", was.objects(), now.objects()));
            changes.once.put(name, once);
        }
        return changes;
    }

    private static String text(byte[] bytes) {
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }

    private Map<String, byte[]> compile(Collection<Path> java) throws Failed, IOException {
        var said = new DiagnosticCollector<JavaFileObject>();
        var out = new Memory(files);
        boolean ok = compiler.getTask(null, out, said, List.of("-proc:none", "-nowarn", "-Xlint:none", "-g", "-implicit:none"), null,
                files.getJavaFileObjectsFromPaths(java)).call();
        if (!ok)
            throw new Failed("does not compile:\n" + said.getDiagnostics().stream().filter(d -> d.getKind() == Diagnostic.Kind.ERROR).limit(12)
                    .map(this::line).collect(Collectors.joining("\n")));

        var classes = new TreeMap<String, byte[]>();
        out.classes.forEach((name, bytes) -> classes.put(name, bytes.toByteArray()));
        return classes;
    }

    private String line(Diagnostic<? extends JavaFileObject> d) {
        String where = d.getSource() == null ? "" : slashes(project.relativize(Path.of(d.getSource().toUri()))) + ":" + d.getLineNumber() + ": ";
        String code = "";
        try {
            if (d.getSource() != null)
                code = "\n      " + d.getSource().getCharContent(true).toString().lines().skip(d.getLineNumber() - 1).findFirst().orElse("").strip();
        } catch (IOException ignored) {
        }
        return "  " + where + d.getMessage(null).replace("\n", "\n    ") + code;
    }

    private String swap(Changes classes) throws Failed {
        for (int attempt = 0;; attempt++)
            try {
                if (vm == null)
                    attach();
                Map<ReferenceType, byte[]> loaded = new HashMap<>();
                classes.bytes.forEach((name, bytes) -> vm.classesByName(name.replace('/', '.')).forEach(type -> loaded.put(type, bytes)));
                if (!loaded.isEmpty())
                    vm.redefineClasses(loaded);
                loaded.keySet().forEach(type -> classes.once.getOrDefault(type.name().replace('.', '/'), List.of()).forEach(this::note));
                int fresh = classes.bytes.size() - loaded.size();
                return loaded.size() + (loaded.size() == 1 ? " class swapped" : " classes swapped") + (fresh > 0 ? ", " + fresh + " not loaded yet" : "");
            } catch (VMDisconnectedException | IOException e) {
                vm = null;
                if (attempt > 0)
                    throw new Failed("  no connection to the client's debugger port: " + e + ". If it is gone: live.ps1 -Start");
            } catch (UnsupportedOperationException | LinkageError e) {
                throw new Failed("  RESTART NEEDED (live.ps1 -Start): the running game cannot take this change: " + e);
            }
    }

    private void attach() throws IOException {
        var connector = Bootstrap.virtualMachineManager().attachingConnectors().stream().filter(c -> c.name().equals("com.sun.jdi.SocketAttach")).findFirst().orElseThrow();
        var to = connector.defaultArguments();
        to.get("hostname").setValue("127.0.0.1");
        to.get("port").setValue("" + debugPort);
        try {
            vm = connector.attach(to);
        } catch (com.sun.jdi.connect.IllegalConnectorArgumentsException e) {
            throw new IOException(e);
        }
    }

    // ---- what comes out ----

    private Result show(String how, String screen, String what, long since, String... steps) {
        try {
            long start = System.currentTimeMillis();
            var reply = game.send(how, screen, Map.of());
            if (!reply.ok())
                return new Result(false, what + "\n  the screen failed: " + reply.text().replace("\n", "\n  ") + restarts());

            Path to = live.resolve("%s-%03d.png".formatted(reply.text(), ++number));
            write(to, reply.picture());
            picture = to.toString();
            forget();
            long now = System.currentTimeMillis();
            return new Result(true, "%s%n  %s%n  %d ms (%spicture %d)%s".formatted(what, to, now - since, String.join("", steps), now - start, restarts()));
        } catch (IOException e) {
            return new Result(false, what + ": no answer from the client (" + e + "). If it is gone: live.ps1 -Start");
        }
    }

    private String restarts() {
        return restart.isEmpty() ? "" : "\n  RESTART NEEDED to see all of it (live.ps1 -Start): " + String.join("; ", restart);
    }

    private void tell(boolean ok, String text) {
        text = (ok ? "" : "FAILED ") + text;
        untold.add(new Result(ok, text));
        say(text);
    }

    private static void say(String text) {
        System.out.println(LocalTime.now().truncatedTo(ChronoUnit.MILLIS) + " " + text);
    }

    private void forget() throws IOException {
        try (var all = Files.list(live)) {
            var old = all.filter(f -> f.toString().endsWith(".png")).sorted(Comparator.comparing((Path f) -> f.toFile().lastModified()).reversed()).skip(PICTURES).toList();
            for (Path f : old)
                Files.deleteIfExists(f);
        }
    }

    // ---- live.ps1 ----

    /** One line in, the answer out: "1" or "0" and what to print. */
    private void control() throws IOException {
        var server = new ServerSocket(controlPort, 5, InetAddress.getByName("127.0.0.1"));
        Thread.ofPlatform().daemon().name("control").start(() -> {
            while (true)
                try (var socket = server.accept()) {
                    String line = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)).readLine();
                    if (line == null)
                        continue;

                    // What was saved a moment ago may not have been reported yet.
                    if (files != null)
                        rescan(System.currentTimeMillis() - 10_000);
                    var command = new Command(line, new CompletableFuture<>());
                    synchronized (lock) {
                        commands.add(command);
                        lock.notifyAll();
                    }
                    var result = command.answer().join();
                    socket.getOutputStream().write(((result.ok() ? "1" : "0") + result.text() + "\n").getBytes(StandardCharsets.UTF_8));
                } catch (Exception e) {
                    say("control: " + e);
                }
        });
    }

    private void handle(Command command) {
        String[] words = command.text().split(" ", 2);
        var result = switch (words[0]) {
            case "open" -> show("open", words.length > 1 ? words[1] : "", "opened " + (words.length > 1 ? words[1] : "anew"), System.currentTimeMillis());
            case "list" -> {
                try {
                    yield new Result(true, game.ask("list", "", Map.of()).text());
                } catch (Failed | IOException e) {
                    yield new Result(false, e.toString());
                }
            }
            default -> untold.isEmpty() ? new Result(true, "nothing saved since the last picture: " + picture) : null;
        };
        if (result == null)
            result = new Result(untold.getLast().ok(), untold.stream().map(Result::text).collect(Collectors.joining("\n")));
        else if (!untold.isEmpty())
            result = new Result(result.ok(), untold.stream().map(Result::text).collect(Collectors.joining("\n")) + "\n" + result.text());
        untold.clear();
        command.answer().complete(result);
    }

    // ---- files ----

    private void load() throws Exception {
        var classes = CompletableFuture.runAsync(() -> {
            // Classes swapped in before, if this program was started again for the same client, over those the client was started with.
            for (Path root : List.of(built, overlay))
                each(root, ".class", f -> known.put(slashes(root.relativize(f)).replaceAll("\\.class$", ""), bytes(f)));
        });
        each(sources, ".java", f -> texts.put(f, read(f)));
        classes.join();

        Files.createDirectories(overlay);
        files = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8);
        var path = new ArrayList<>(List.of(overlay, built));
        for (String jar : Files.readString(live.resolve("classpath.txt")).strip().split(Pattern.quote(File.pathSeparator)))
            path.add(Path.of(jar));
        files.setLocationFromPaths(StandardLocation.CLASS_PATH, path);
        // Opens the jars and gets the compiler going, so that the first save is not the slow one.
        var some = texts.keySet().stream().filter(f -> f.toString().endsWith("Screen.java")).sorted().limit(12).toList();
        for (int i = 0; i < 3; i++)
            compile(some);
    }

    private interface Reads {
        void read(Path file) throws IOException;
    }

    private static void each(Path root, String end, Reads read) {
        if (!Files.exists(root))
            return;

        try (var walk = Files.walk(root)) {
            for (Path f : walk.filter(f -> f.toString().endsWith(end)).toList())
                read.read(f);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static byte[] bytes(Path file) throws IOException {
        return Files.readAllBytes(file);
    }

    /** Not strict about odd bytes: the compiler will say so. */
    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private static void write(Path to, byte[] bytes) {
        try {
            Files.createDirectories(to.getParent());
            // Never half a picture for someone who looks at the folder.
            Path part = to.resolveSibling(to.getFileName() + ".part");
            Files.write(part, bytes);
            Files.move(part, to, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static String slashes(Path path) {
        return path.toString().replace('\\', '/');
    }

    /** Keeps what the compiler writes. */
    private static class Memory extends ForwardingJavaFileManager<StandardJavaFileManager> {
        final Map<String, ByteArrayOutputStream> classes = new HashMap<>();

        Memory(StandardJavaFileManager files) {
            super(files);
        }

        @Override
        public JavaFileObject getJavaFileForOutput(JavaFileManager.Location location, String name, JavaFileObject.Kind kind, FileObject sibling) {
            return new SimpleJavaFileObject(URI.create("mem:///" + name.replace('.', '/').replace("$", "%24") + kind.extension), kind) {
                @Override
                public OutputStream openOutputStream() {
                    var out = new ByteArrayOutputStream();
                    classes.put(name.replace('.', '/'), out);
                    return out;
                }
            };
        }
    }

    // ---- the game ----

    private record Reply(boolean ok, String text, byte[] picture) {
    }

    /** The other end of client/dev/LiveReload, through run-on-rig's tunnel. */
    private static class Game {
        private final int port;
        private Socket socket;
        private DataInputStream in;
        private DataOutputStream out;

        Game(int port) {
            this.port = port;
        }

        /** The tunnel takes connections before the game does and then drops them, so only an answer counts. */
        void await(long most) throws IOException {
            for (long end = System.currentTimeMillis() + most; !alive();) {
                if (System.currentTimeMillis() > end) {
                    say("the client did not come up within " + most / 1000 + " s, ending: see its log on rig");
                    System.exit(1);
                }
                try {
                    Thread.sleep(300);
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
            }
        }

        boolean alive() {
            try {
                return once("hello", "", Map.of()).ok();
            } catch (IOException e) {
                close();
                return false;
            }
        }

        Reply ask(String command, String argument, Map<String, byte[]> files) throws IOException, Failed {
            var reply = send(command, argument, files);
            if (!reply.ok())
                throw new Failed("  " + reply.text());

            return reply;
        }

        Reply send(String command, String argument, Map<String, byte[]> files) throws IOException {
            try {
                return once(command, argument, files);
            } catch (IOException e) {
                close();
                return once(command, argument, files);
            }
        }

        private Reply once(String command, String argument, Map<String, byte[]> files) throws IOException {
            if (socket == null) {
                socket = new Socket(InetAddress.getByName("127.0.0.1"), port);
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(60_000);
                in = new DataInputStream(new java.io.BufferedInputStream(socket.getInputStream(), 1 << 16));
                out = new DataOutputStream(new java.io.BufferedOutputStream(socket.getOutputStream(), 1 << 16));
            }
            out.writeUTF(command);
            out.writeUTF(argument);
            out.writeInt(files.size());
            for (var file : files.entrySet()) {
                out.writeUTF(file.getKey());
                out.writeInt(file.getValue() == null ? -1 : file.getValue().length);
                if (file.getValue() != null)
                    out.write(file.getValue());
            }
            out.flush();
            boolean ok = in.readBoolean();
            String text = new String(in.readNBytes(in.readInt()), StandardCharsets.UTF_8);
            return new Reply(ok, text, in.readNBytes(in.readInt()));
        }

        private void close() {
            try {
                if (socket != null)
                    socket.close();
            } catch (IOException ignored) {
            }
            socket = null;
        }
    }

    // ---- classes ----

    /** What of a class matters to objects that exist, to its static fields and to classes compiled against it. */
    private static class Shape extends ClassVisitor {
        boolean mixin, mod;
        private String parents;
        /** By name and type: access and value, for what other classes can see. */
        private final Map<String, String> seen = new TreeMap<>();
        private final Set<String> instance = new HashSet<>();
        private String constructors = "", initialiser = "";

        private Shape() {
            super(Opcodes.ASM9);
        }

        static Shape of(byte[] bytes) {
            var shape = new Shape();
            new ClassReader(bytes).accept(shape, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return shape;
        }

        String objects() {
            return new TreeSet<>(instance) + constructors;
        }

        /** Whether classes compiled against this one may have to be compiled anew. */
        boolean breaks(Shape now) {
            return !parents.equals(now.parents) || seen.entrySet().stream().anyMatch(e -> !e.getValue().equals(now.seen.get(e.getKey())))
                    || now.seen.entrySet().stream().anyMatch(e -> e.getValue().startsWith("abstract") && !seen.containsKey(e.getKey()));
        }

        @Override
        public void visit(int version, int access, String name, String signature, String parent, String[] interfaces) {
            parents = parent + Arrays.toString(interfaces) + (access & ~Opcodes.ACC_SUPER);
        }

        @Override
        public AnnotationVisitor visitAnnotation(String type, boolean visible) {
            mixin |= type.equals("Lorg/spongepowered/asm/mixin/Mixin;");
            mod |= type.equals("Lnet/neoforged/fml/common/Mod;");
            return null;
        }

        @Override
        public FieldVisitor visitField(int access, String name, String type, String signature, Object value) {
            if ((access & Opcodes.ACC_STATIC) == 0)
                instance.add(name + type);
            if ((access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC)) == 0)
                seen.put(name + " " + type, access + " " + signature + " " + value);
            return null;
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String type, String signature, String[] thrown) {
            if ((access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC)) == 0 && !name.equals("<clinit>"))
                seen.put(name + type, ((access & Opcodes.ACC_ABSTRACT) != 0 ? "abstract " : "") + access + " " + signature + Arrays.toString(thrown));
            if (!name.startsWith("<"))
                return null;

            var alone = new ClassWriter(0);
            alone.visit(Opcodes.V21, 0, "x", null, "java/lang/Object", null);
            return new MethodVisitor(Opcodes.ASM9, alone.visitMethod(access, name, type, signature, thrown)) {
                // The compiler numbers the lambdas of a class through: one more elsewhere is no change here.
                @Override
                public void visitInvokeDynamicInsn(String method, String type, Handle bootstrap, Object... with) {
                    super.visitInvokeDynamicInsn(method, type, bootstrap, Arrays.stream(with).map(o -> o instanceof Handle h && h.getName().startsWith("lambda$")
                            ? new Handle(h.getTag(), h.getOwner(), h.getName().replaceAll("\\d+$", ""), h.getDesc(), h.isInterface()) : o).toArray());
                }

                @Override
                public void visitEnd() {
                    super.visitEnd();
                    alone.visitEnd();
                    String code = Arrays.toString(alone.toByteArray());
                    if (name.equals("<clinit>"))
                        initialiser = code;
                    else
                        constructors += type + code;
                }
            };
        }
    }
}
