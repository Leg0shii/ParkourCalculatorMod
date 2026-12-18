package de.legoshi.parkourcalc.core.sim;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;

import java.util.List;

public final class UnloadedChunks {

    private UnloadedChunks() {
    }

    public static boolean touched(MinecraftAccess mc, List<TickState> path) {
        return touchedFrom(mc, path, 0);
    }

    public static boolean touchedFrom(MinecraftAccess mc, List<TickState> path, int from) {
        return firstUnloadedFrom(mc, path, from) >= 0;
    }

    public static int firstUnloadedFrom(MinecraftAccess mc, List<TickState> path, int from) {
        if (mc.isSinglePlayer()) return -1;
        int start = Math.max(0, from);
        int prevCx = Integer.MIN_VALUE;
        int prevCz = Integer.MIN_VALUE;
        int n = path.size();
        for (int i = start; i < n; i++) {
            Vec3dCore pos = path.get(i).position;
            int minCx = ((int) Math.floor(pos.x - 1.0)) >> 4;
            int minCz = ((int) Math.floor(pos.z - 1.0)) >> 4;
            int maxCx = ((int) Math.floor(pos.x + 1.0)) >> 4;
            int maxCz = ((int) Math.floor(pos.z + 1.0)) >> 4;
            if (minCx == maxCx && minCz == maxCz && minCx == prevCx && minCz == prevCz) {
                continue;
            }
            for (int cx = minCx; cx <= maxCx; cx++) {
                for (int cz = minCz; cz <= maxCz; cz++) {
                    if (!mc.isChunkLoaded(cx, cz)) return i;
                }
            }
            if (minCx == maxCx && minCz == maxCz) {
                prevCx = minCx;
                prevCz = minCz;
            } else {
                prevCx = Integer.MIN_VALUE;
            }
        }
        return -1;
    }
}
