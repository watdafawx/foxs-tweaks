package dev.watdafawx.foxstweaks.dev;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

/** The lines of a check's report. A line that starts with FAIL fails its Gradle task, and a headless one also needs the last line (build.gradle). */
public final class CheckReport {
    private static final Logger LOG = LogUtils.getLogger();
    private final String name;
    private final List<String> lines = new ArrayList<>();
    private int failures;

    public CheckReport(String name) {
        this.name = name;
    }

    public synchronized void check(String what, boolean ok, String why) {
        if (!ok)
            failures++;
        String line = (ok ? "PASS " : "FAIL ") + what + (ok ? "" : ": " + why);
        lines.add(line);
        LOG.info("{}: {}", name, line);
    }

    public synchronized void info(String line) {
        lines.add("INFO " + line);
    }

    public synchronized void write(Path file) {
        lines.add(failures == 0 ? "ALL PASS" : failures + " FAILURE(S)");
        try {
            Files.write(file, lines);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
