package de.legoshi.parkourcalc.core.anglesolver.graph;

import de.legoshi.parkourcalc.core.concurrent.SolverThreads;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.concurrent.ExecutorService;

public final class SolveRunLog {

    private final Path runsDir;
    private final String modVersion;
    private final String mcVersion;
    private volatile ExecutorService asyncWriter;

    public SolveRunLog(Path runsDir, String modVersion, String mcVersion) {
        this.runsDir = runsDir;
        this.modVersion = modVersion;
        this.mcVersion = mcVersion;
    }

    public Path getRunsDir() {
        return runsDir;
    }

    private ExecutorService writer() {
        ExecutorService w = asyncWriter;
        if (w != null) return w;
        synchronized (this) {
            if (asyncWriter == null) asyncWriter = SolverThreads.newSingleThread("pkc-solve-log");
            return asyncWriter;
        }
    }

    public void appendAsync(final SolveRunRecord record) {
        if (record == null) return;
        record.modVersion = modVersion;
        record.mcVersion = mcVersion;
        record.finishedEpochMs = System.currentTimeMillis();
        final String line = SolveRunRecord.toJsonLine(record) + "\n";
        final String day = new SimpleDateFormat("yyyy-MM-dd").format(new Date(record.finishedEpochMs));
        writer().submit(() -> writeLine(day, line));
    }
    public synchronized void append(SolveRunRecord record) {
        record.modVersion = modVersion;
        record.mcVersion = mcVersion;
        record.finishedEpochMs = System.currentTimeMillis();
        String line = SolveRunRecord.toJsonLine(record) + "\n";
        String day = new SimpleDateFormat("yyyy-MM-dd").format(new Date(record.finishedEpochMs));
        writeLine(day, line);
    }

    private synchronized void writeLine(String day, String line) {
        Path file = runsDir.resolve(day + ".jsonl");
        try {
            Files.createDirectories(runsDir);
            Files.write(file, line.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
        }
    }
}
