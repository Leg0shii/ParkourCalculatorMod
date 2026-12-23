package de.legoshi.parkourcalc.core;

import java.util.ArrayList;
import java.util.List;

final class GameLoad {

    private static final int MEGABYTES = Integer.getInteger("pkc.ctl.gameMb", 0);
    private static final int GARBAGE_PER_FRAME = Integer.getInteger("pkc.ctl.gameGarbageKb", 1024);
    private static final double BUSY_CORES = Double.parseDouble(System.getProperty("pkc.ctl.gameCores", "0"));
    private static final long FRAME_NANOS = 10_000_000L;
    private static final int NODES_PER_MEGABYTE = 4_096;
    private static final int NODE_BYTES = 216;

    private static volatile List<Object[]> kept;
    private static volatile Object fresh;

    private GameLoad() {
    }

    static void start() {
        if (MEGABYTES > 0) {
            List<Object[]> live = new ArrayList<Object[]>();
            for (int i = 0; i < MEGABYTES; i++) {
                Object[] nodes = new Object[NODES_PER_MEGABYTE];
                for (int k = 0; k < nodes.length; k++) nodes[k] = new byte[NODE_BYTES];
                live.add(nodes);
            }
            kept = live;
            System.gc();
        }
        for (double left = BUSY_CORES; left > 0.01; left -= 1.0) {
            final double share = Math.min(1.0, left);
            Thread t = new Thread(() -> play(share), "ctl-game");
            t.setDaemon(true);
            t.start();
        }
    }

    private static void play(double share) {
        double sum = 1.0;
        while (true) {
            long from = System.nanoTime();
            for (int i = 0; i < GARBAGE_PER_FRAME; i++) fresh = new byte[1024];
            while (System.nanoTime() - from < share * FRAME_NANOS) {
                for (int i = 0; i < 2_000; i++) sum = Math.sqrt(sum + i);
            }
            long rest = FRAME_NANOS - (System.nanoTime() - from);
            if (rest > 100_000L) {
                try {
                    Thread.sleep(rest / 1_000_000L, (int) (rest % 1_000_000L));
                } catch (InterruptedException e) {
                    return;
                }
            }
            if (sum < 0.0) return;
        }
    }
}
