package de.legoshi.parkourcalc.core.route;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteLayersTest {

    private static final List<String> LAYERS = Arrays.asList("goal", "model", "hop", "smooth", "wild", "far", "button", "");
    private static final Pattern USE = Pattern.compile("de\\.legoshi\\.parkourcalc\\.core\\.route\\.(?:([a-z]+)\\.)?[A-Z]");

    @Test
    public void everyPackageUsesOnlyTheOnesBelowIt() throws IOException {
        Path sources = Files.isDirectory(Paths.get("core/src/main/java")) ? Paths.get("core/src/main/java") : Paths.get("src/main/java");
        Path root = sources.resolve("de/legoshi/parkourcalc/core/route");
        List<Path> files;
        try (Stream<Path> all = Files.walk(root)) {
            files = all.filter(file -> file.toString().endsWith(".java")).collect(Collectors.toList());
        }
        assertTrue("sources at " + root, files.size() > 50);
        List<String> wrong = new ArrayList<String>();
        for (Path file : files) {
            int own = LAYERS.indexOf(root.relativize(file.getParent()).toString());
            assertTrue("no layer for " + file, own >= 0);
            String source = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            if (own > LAYERS.indexOf("model") && source.contains("new Movement189(")) {
                wrong.add(file.getFileName() + " always moves by the rules of 1.8.9");
            }
            Matcher use = USE.matcher(source);
            while (use.find()) {
                String other = use.group(1) == null ? "" : use.group(1);
                if (LAYERS.indexOf(other) > own) {
                    wrong.add(file.getFileName() + " uses " + (other.isEmpty() ? "route" : other));
                }
            }
        }
        assertEquals(Collections.emptyList(), wrong);
    }
}
