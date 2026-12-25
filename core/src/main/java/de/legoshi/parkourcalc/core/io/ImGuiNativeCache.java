package de.legoshi.parkourcalc.core.io;

import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ImGuiNativeCache {

    private static final String RESOURCE_PREFIX = "io/imgui/java/native-bin/";
    private static final String PROP_PATH = "imgui.library.path";
    private static final String PROP_NAME = "imgui.library.name";
    private static final AtomicBoolean STARTED = new AtomicBoolean(false);
    private static final AtomicBoolean CANCEL_WARMUP = new AtomicBoolean(false);
    private static final CountDownLatch READY = new CountDownLatch(1);
    private static final CountDownLatch WARMUP_DONE = new CountDownLatch(1);

    private ImGuiNativeCache() {
    }

    public static void prepareAsync(final Path cacheDir, final ClassLoader loader) {
        if (cacheDir == null || loader == null) return;
        if (!STARTED.compareAndSet(false, true)) return;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Path lib = extractIfNeeded(cacheDir, loader);
                    if (lib != null) {
                        System.setProperty(PROP_PATH, cacheDir.toAbsolutePath().toString());
                    }
                    READY.countDown();
                    if (lib != null) {
                        try {
                            System.load(lib.toAbsolutePath().toString());
                        } catch (Throwable ignored) {
                        }
                    }
                    ImGuiWarmup.run(CANCEL_WARMUP);
                } catch (Throwable ignored) {
                    READY.countDown();
                } finally {
                    WARMUP_DONE.countDown();
                }
            }
        }, "pkc-imgui-native");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    public static void awaitPrepared() {
        if (!STARTED.get()) return;
        CANCEL_WARMUP.set(true);
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    READY.await();
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            while (true) {
                try {
                    WARMUP_DONE.await();
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static Path extractIfNeeded(Path cacheDir, ClassLoader loader) {
        if (System.getProperty(PROP_PATH) != null) return null;
        String libName = resolveFullLibName();
        URL url = loader.getResource(RESOURCE_PREFIX + libName);
        if (url == null) return null;
        try {
            URLConnection conn = url.openConnection();
            long expectedSize = conn.getContentLengthLong();
            Path target = cacheDir.resolve(libName);
            if (Files.isRegularFile(target) && expectedSize > 0L && Files.size(target) == expectedSize) {
                return target;
            }
            Files.createDirectories(cacheDir);
            Path tmp = cacheDir.resolve(libName + ".tmp." + System.nanoTime());
            try (InputStream in = conn.getInputStream()) {
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            }
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception atomicFailed) {
                try {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                } catch (Exception moveFailed) {
                    Files.deleteIfExists(tmp);
                    if (!Files.isRegularFile(target)) return null;
                }
            }
            return target;
        } catch (Exception e) {
            return null;
        }
    }

    private static String resolveFullLibName() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String prefix;
        String suffix;
        if (os.contains("win")) {
            prefix = "";
            suffix = ".dll";
        } else if (os.contains("mac")) {
            prefix = "lib";
            suffix = ".dylib";
        } else {
            prefix = "lib";
            suffix = ".so";
        }
        return System.getProperty(PROP_NAME, prefix + "imgui-java64" + suffix);
    }
}
