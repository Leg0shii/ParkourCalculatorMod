package de.legoshi.parkourcalc.forge.core.lwjgl2;

import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

final class AwtClipboard {

    private static final int MAX_ATTEMPTS = 3;
    private static final long RETRY_DELAY_MS = 5;
    private static final AtomicReference<String> PENDING = new AtomicReference<>();
    private static ExecutorService executor;

    private AwtClipboard() {
    }

    static void setString(String text) {
        if (text == null) return;
        if (PENDING.getAndSet(text) != null) return;
        worker().execute(new Runnable() {
            @Override
            public void run() {
                String value;
                while ((value = PENDING.getAndSet(null)) != null) {
                    writeWithRetries(value);
                }
            }
        });
    }

    private static synchronized ExecutorService worker() {
        if (executor == null) {
            executor = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "pkc-clipboard");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });
        }
        return executor;
    }

    private static void writeWithRetries(String text) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
                return;
            } catch (Exception e) {
                if (attempt == MAX_ATTEMPTS) {
                    System.err.println("[ParkourCalculator] clipboard copy skipped: " + e.getMessage());
                    return;
                }
                try {
                    Thread.sleep(RETRY_DELAY_MS);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }
}
