import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.tools.ToolProvider;

import com.sun.jdi.Bootstrap;
import com.sun.jdi.ReferenceType;

/**
 * Compiles the sources changed since the last time and swaps their classes into the running client (tools/live.ps1 calls it).
 * Arguments: the project, the run's folder on rig (as a share), its game folder, the JDWP port on this machine, a name for the picture
 * and, if the screen is to be opened anew, "reopen".
 */
public class Reload {
    public static void main(String[] args) throws Exception {
        long start = System.nanoTime();
        Path project = Path.of(args[0]), rig = Path.of(args[1]), game = rig.resolve(args[2]);
        Path live = project.resolve("build/live"), out = live.resolve("classes"), stamp = live.resolve("stamp");
        Path built = project.resolve("build/classes/java/main"), fresh = live.resolve("fresh");
        Path sources = project.resolve("src/main/java");
        long since = Files.getLastModifiedTime(stamp).toMillis(), now = System.currentTimeMillis();

        List<String> changed;
        try (var files = Files.walk(sources)) {
            changed = files.filter(f -> f.toString().endsWith(".java") && f.toFile().lastModified() > since).map(Path::toString).toList();
        }

        int swapped = 0, added = 0;
        if (!changed.isEmpty()) {
            System.out.println("changed: " + changed.stream().map(f -> Path.of(f).getFileName().toString()).toList());
            clear(fresh);
            Files.createDirectories(fresh);
            Files.createDirectories(out);
            var options = new ArrayList<>(List.of("-proc:none", "-nowarn", "-g", "-encoding", "UTF-8", "--release", "21", "-d", fresh.toString(), "-cp",
                    String.join(File.pathSeparator, out.toString(), built.toString(), Files.readString(live.resolve("classpath.txt")))));
            options.addAll(changed);
            if (ToolProvider.getSystemJavaCompiler().run(null, null, null, options.toArray(String[]::new)) != 0)
                System.exit(1);

            // Only what came out different. The game loads classes it has not met yet from its own folder.
            Map<String, byte[]> classes = new HashMap<>();
            try (var files = Files.walk(fresh)) {
                for (Path f : files.filter(f -> f.toString().endsWith(".class")).toList()) {
                    Path path = fresh.relativize(f), before = Files.exists(out.resolve(path)) ? out.resolve(path) : built.resolve(path);
                    byte[] bytes = Files.readAllBytes(f);
                    if (Files.exists(before) && Arrays.equals(Files.readAllBytes(before), bytes))
                        continue;

                    classes.put(path.toString().replace(File.separatorChar, '.').replaceAll("\\.class$", ""), bytes);
                    copy(f, rig.resolve("build/classes/java/main").resolve(path));
                }
            }
            long compiled = System.nanoTime();

            var connector = Bootstrap.virtualMachineManager().attachingConnectors().stream().filter(c -> c.name().equals("com.sun.jdi.SocketAttach"))
                    .findFirst().orElseThrow();
            var to = connector.defaultArguments();
            to.get("hostname").setValue("127.0.0.1");
            to.get("port").setValue(args[3]);
            var vm = connector.attach(to);
            try {
                Map<ReferenceType, byte[]> loaded = new HashMap<>();
                classes.forEach((name, bytes) -> vm.classesByName(name).forEach(type -> loaded.put(type, bytes)));
                if (!loaded.isEmpty())
                    vm.redefineClasses(loaded);
                swapped = loaded.size();
                added = classes.size() - swapped;
            } finally {
                vm.dispose();
            }

            // Remembered only now: after a refused swap the same files are tried again.
            for (String name : classes.keySet()) {
                Path path = Path.of(name.replace('.', '/') + ".class");
                copy(fresh.resolve(path), out.resolve(path));
            }
            Files.setLastModifiedTime(stamp, FileTime.fromMillis(now));
            System.out.printf("compiled in %d ms, swapped in %d ms: %d classes, %d not loaded yet%n", (compiled - start) / 1_000_000,
                    (System.nanoTime() - compiled) / 1_000_000, swapped, added);
        } else
            System.out.println("no source changed since the last swap");

        Path talk = game.resolve("live"), done = talk.resolve("done");
        Files.createDirectories(talk);
        // Always there, and read for its text: Windows remembers for 5 s that a file on a share was missing.
        Files.writeString(done, "");
        Files.writeString(talk.resolve("request.part"), (args.length > 5 ? "!" : "") + args[4]);
        Files.move(talk.resolve("request.part"), talk.resolve("request"), StandardCopyOption.REPLACE_EXISTING);
        String said;
        for (long end = System.nanoTime() + 20_000_000_000L; (said = Files.readString(done)).isEmpty(); Thread.sleep(50))
            if (System.nanoTime() > end) {
                System.out.println("no picture after 20 s: is the client up? See its log.");
                System.exit(1);
            }

        if (!said.equals("ok")) {
            System.out.println("the screen failed: " + said);
            System.exit(1);
        }

        Path picture = live.resolve(args[4] + ".png");
        copy(game.resolve("screenshots").resolve(args[4] + ".png"), picture);
        System.out.printf("%s (%d ms in all)%n", picture, (System.nanoTime() - start) / 1_000_000);
    }

    private static void copy(Path from, Path to) throws Exception {
        Files.createDirectories(to.getParent());
        Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void clear(Path dir) throws Exception {
        if (!Files.exists(dir))
            return;

        try (var files = Files.walk(dir)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
        }
    }
}
