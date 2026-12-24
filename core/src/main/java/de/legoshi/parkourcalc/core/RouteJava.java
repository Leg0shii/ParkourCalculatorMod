package de.legoshi.parkourcalc.core;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class RouteJava {

    private static final boolean SEARCHED = !"false".equals(System.getProperty("pkc.route.helperJava"));
    private static final int LEAST_VERSION = Integer.getInteger("pkc.route.helperJavaFrom", 25);
    private static final int DEEPEST = 5;
    private static final int MOST_FOLDERS = 3000;
    private static final int LAUNCHER_LEVELS = 5;
    private static final String[] VENDORS = {"Java", "Eclipse Adoptium", "Microsoft", "Zulu", "BellSoft", "Amazon Corretto", "OpenJDK", "AdoptOpenJDK"};
    private static final String[] LAUNCHERS = {".minecraft/runtime", "PrismLauncher/java", "ModrinthApp/meta/java_versions", "com.modrinth.theseus/meta/java_versions", "ATLauncher/runtimes"};

    final File program;
    final int version;
    final String build;

    private RouteJava(File program, int version, String build) {
        this.program = program;
        this.version = version;
        this.build = build;
    }

    static RouteJava own() {
        File home = new File(System.getProperty("java.home"));
        int version = version(System.getProperty("java.version", ""));
        return new RouteJava(program(home), version, System.getProperty("java.vm.version", ""));
    }

    static RouteJava best() {
        RouteJava best = own();
        if (!SEARCHED) return best;
        try {
            for (File home : homes(places())) {
                RouteJava j = at(home);
                if (j != null && j.version >= LEAST_VERSION && j.version > best.version) best = j;
            }
        } catch (RuntimeException e) {
            System.out.println("[PKC-ROUTE] no look for a newer Java: " + e);
        }
        return best;
    }

    static RouteJava at(File home) {
        File program = program(home);
        if (!program.isFile() || !new File(home, "lib/modules").isFile()) return null;
        String version = "";
        String machine = "";
        String build = "";
        for (String line : lines(new File(home, "release"))) {
            if (line.startsWith("GRAALVM_VERSION") || line.toLowerCase(Locale.ROOT).contains("openj9")) return null;
            String value = line.substring(line.indexOf('=') + 1).replace("\"", "").trim();
            if (line.startsWith("JAVA_VERSION=")) version = value;
            else if (line.startsWith("OS_ARCH=")) machine = value;
            else if (line.startsWith("JAVA_RUNTIME_VERSION=") || line.startsWith("IMPLEMENTOR_VERSION=") || line.startsWith("SOURCE=")) build += value + ' ';
        }
        if (version.isEmpty() || !sameMachine(machine)) return null;
        return new RouteJava(program, version(version), version + ' ' + build.trim());
    }

    static int version(String text) {
        String[] parts = text.split("[^0-9]+");
        int first = parts.length == 0 || parts[0].isEmpty() ? 0 : Integer.parseInt(parts[0]);
        return first == 1 && parts.length > 1 ? Integer.parseInt(parts[1]) : first;
    }

    static List<File> homes(List<File> places) {
        Set<File> homes = new LinkedHashSet<File>();
        int[] left = {MOST_FOLDERS};
        for (File place : places) look(place, DEEPEST, homes, left);
        return new ArrayList<File>(homes);
    }

    private static void look(File place, int deeper, Set<File> homes, int[] left) {
        if (left[0]-- <= 0) return;
        if (new File(place, "release").isFile()) {
            homes.add(place);
            return;
        }
        File[] inside = deeper == 0 ? null : place.listFiles();
        if (inside == null) return;
        for (File f : inside) if (f.isDirectory()) look(f, deeper - 1, homes, left);
    }

    private static List<File> places() {
        List<File> all = new ArrayList<File>();
        File user = new File(System.getProperty("user.home", "."));
        add(all, System.getenv("JAVA_HOME"), "");
        launcher(all, new File(System.getProperty("user.dir", ".")).getAbsoluteFile());
        add(all, System.getenv("LOCALAPPDATA"), "Packages/Microsoft.4297127D64EC6_8wekyb3d8bbwe/LocalCache/Local/runtime");
        add(all, System.getenv("ProgramFiles(x86)"), "Minecraft Launcher/runtime");
        for (String vendor : VENDORS) add(all, System.getenv("ProgramFiles"), vendor);
        for (String launcher : LAUNCHERS) {
            add(all, System.getenv("APPDATA"), launcher);
            add(all, user.getPath(), ".local/share/" + launcher);
            add(all, user.getPath(), "Library/Application Support/" + launcher);
        }
        for (String at : new String[] {".minecraft/runtime", "Library/Application Support/minecraft/runtime", "curseforge/minecraft/Install/runtime", ".gradle/jdks", ".jdks",
                "Library/Java/JavaVirtualMachines", ".sdkman/candidates/java"}) add(all, user.getPath(), at);
        all.add(new File("/usr/lib/jvm"));
        all.add(new File("/Library/Java/JavaVirtualMachines"));
        return all;
    }

    private static void add(List<File> all, String base, String at) {
        if (base != null && !base.isEmpty()) all.add(at.isEmpty() ? new File(base) : new File(base, at));
    }

    private static void launcher(List<File> all, File from) {
        File at = from;
        for (int i = 0; i < LAUNCHER_LEVELS && at != null; i++, at = at.getParentFile()) {
            all.add(new File(at, "runtime"));
            if (!at.getName().equals("instances")) continue;
            all.add(new File(at.getParentFile(), "java"));
            File[] instances = at.listFiles();
            if (instances == null) return;
            for (File instance : instances) all.addAll(chosen(new File(instance, "instance.cfg")));
            return;
        }
    }

    static List<File> chosen(File settings) {
        List<File> homes = new ArrayList<File>();
        for (String line : lines(settings)) {
            if (!line.startsWith("JavaPath=")) continue;
            String path = line.substring(9).replace("\"", "").replace("\\\\", "\\").trim();
            File bin = path.isEmpty() ? null : new File(path).getParentFile();
            if (bin != null && bin.getParentFile() != null) homes.add(bin.getParentFile());
        }
        return homes;
    }

    private static List<String> lines(File file) {
        List<String> all = new ArrayList<String>();
        if (!file.isFile()) return all;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"))) {
            String line;
            while ((line = in.readLine()) != null) all.add(line);
        } catch (IOException e) {
            all.clear();
        }
        return all;
    }

    private static File program(File home) {
        File bin = new File(home, "bin");
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        File java = new File(bin, windows ? "java.exe" : "java");
        return java.exists() || !windows ? java : new File(bin, "javaw.exe");
    }

    private static boolean sameMachine(String machine) {
        return machine.isEmpty() || plain(machine).equals(plain(System.getProperty("os.arch", "")));
    }

    private static String plain(String machine) {
        String m = machine.toLowerCase(Locale.ROOT);
        if (m.equals("amd64") || m.equals("x86_64") || m.equals("x64")) return "x64";
        return m.equals("arm64") ? "aarch64" : m;
    }
}
