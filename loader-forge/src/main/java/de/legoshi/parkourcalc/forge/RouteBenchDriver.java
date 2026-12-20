package de.legoshi.parkourcalc.forge;

import de.legoshi.parkourcalc.core.RouteBench;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;

final class RouteBenchDriver {

    private final RouteBench bench;
    private final Path gameDir;
    private boolean launched;
    private boolean stopping;
    private boolean exported;

    RouteBenchDriver(RouteBench bench, Path gameDir) {
        this.bench = bench;
        this.gameDir = gameDir;
    }

    void tick() {
        Minecraft mc = Minecraft.getMinecraft();
        mc.gameSettings.pauseOnLostFocus = false;
        if (!launched && mc.currentScreen instanceof GuiMainMenu) {
            launched = true;
            try {
                copyWorld();
            } catch (IOException e) {
                System.out.println("[ROUTE-BENCH] world copy failed: " + e.getMessage());
                stopping = true;
                mc.shutdown();
                return;
            }
            mc.launchIntegratedServer(bench.worldName(), bench.worldName(), null);
            return;
        }
        if (!exported && bench.exportWorld() != null && McClient.world() != null) {
            exported = true;
            RouteBenchWorldExport.schedule(bench.exportWorld(), bench.exportBox());
        }
        if (!stopping && bench.isFinished()) {
            stopping = true;
            mc.shutdown();
        }
    }

    private void copyWorld() throws IOException {
        if (bench.worldSource() == null) return;
        final Path source = Paths.get(bench.worldSource());
        final Path target = gameDir.resolve("saves").resolve(bench.worldName());
        if (Files.exists(target.resolve("level.dat"))) return;
        Files.walkFileTree(source, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(target.resolve(source.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (file.getFileName().toString().equals("session.lock")) return FileVisitResult.CONTINUE;
                Files.copy(file, target.resolve(source.relativize(file).toString()), StandardCopyOption.REPLACE_EXISTING);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
