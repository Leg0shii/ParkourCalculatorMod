package de.legoshi.parkourcalc.core;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.zip.CRC32;

final class RouteNative {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.route.helperCompiled"));
    private static final String GIVEN = System.getProperty("pkc.route.helperProgram", "");
    private static final String PLACE = "/route-native/";
    private static final String FOLDER = "pkc-route-search-";
    private static final String[] READ_WHILE_RUNNING = {"pkc.route.helper", "pkc.route.trace", "pkc.ctl.", "pkc.probe.", "pkc.suite."};
    private static final int CHUNK = 1 << 16;

    private static volatile String refused;

    private RouteNative() {
    }

    static void refuse(String why) {
        refused = why;
        System.out.println("[PKC-ROUTE] the compiled search " + why + ", Java takes over");
    }

    static File program() {
        if (!ON || refused != null || switched()) return null;
        if (!GIVEN.isEmpty()) return new File(GIVEN);
        String name = name(System.getProperty("os.name", ""), System.getProperty("os.arch", ""));
        try {
            return name == null ? null : unpacked(name);
        } catch (IOException | RuntimeException e) {
            refuse("is not usable: " + e);
            return null;
        }
    }

    static String name(String system, String machine) {
        String arch = machine.toLowerCase(Locale.ROOT);
        if (!arch.equals("amd64") && !arch.equals("x86_64")) return null;
        String os = system.toLowerCase(Locale.ROOT);
        return os.startsWith("windows") ? "route-search-windows.dll" : os.startsWith("linux") ? "route-search-linux.so" : null;
    }

    private static boolean switched() {
        for (String name : System.getProperties().stringPropertyNames()) {
            if (!name.startsWith("pkc.")) continue;
            boolean known = false;
            for (String start : READ_WHILE_RUNNING) known |= name.startsWith(start);
            if (!known) return true;
        }
        return false;
    }

    private static File unpacked(String name) throws IOException {
        String mark = mark(name);
        if (mark == null) return null;
        File folder = new File(System.getProperty("java.io.tmpdir"), FOLDER + mark);
        File program = new File(folder, name);
        if (program.isFile() && mark.equals(mark(program))) return program;
        Files.createDirectories(folder.toPath());
        File part = File.createTempFile("part", null, folder);
        try (InputStream in = RouteNative.class.getResourceAsStream(PLACE + name)) {
            if (in == null) return null;
            Files.copy(in, part.toPath(), StandardCopyOption.REPLACE_EXISTING);
            if (!mark.equals(mark(part))) throw new IOException("the copy differs");
            Files.move(part.toPath(), program.toPath(), StandardCopyOption.REPLACE_EXISTING);
            dropOlder(folder);
        } finally {
            Files.deleteIfExists(part.toPath());
        }
        return program;
    }

    private static void dropOlder(File kept) {
        File[] folders = kept.getParentFile().listFiles((dir, name) -> name.startsWith(FOLDER) && !name.equals(kept.getName()));
        if (folders == null) return;
        for (File folder : folders) {
            new File(folder, "route-search-windows.dll").delete();
            new File(folder, "route-search-linux.so").delete();
            folder.delete();
        }
    }

    private static String mark(String name) throws IOException {
        try (InputStream in = RouteNative.class.getResourceAsStream(PLACE + name + ".mark")) {
            return in == null ? null : new BufferedReader(new InputStreamReader(in, "UTF-8")).readLine().trim();
        }
    }

    static String mark(File file) throws IOException {
        CRC32 sum = new CRC32();
        byte[] chunk = new byte[CHUNK];
        try (InputStream in = new FileInputStream(file)) {
            for (int n = in.read(chunk); n >= 0; n = in.read(chunk)) sum.update(chunk, 0, n);
        }
        return Long.toHexString(sum.getValue()) + "-" + file.length();
    }
}
