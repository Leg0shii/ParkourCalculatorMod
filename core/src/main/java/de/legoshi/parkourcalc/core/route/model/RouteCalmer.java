package de.legoshi.parkourcalc.core.route.model;

import de.legoshi.parkourcalc.core.sim.AABB;

public interface RouteCalmer {

    void calm(RouteEngine.Task task, Path path, boolean quick, RouteEngine.Found calmer);

    Path longer(RouteEngine.Task task, Path path);

    final class Path {
        public final int[] keys;
        public final float[] yaws;
        public final float turnBefore;
        public final int middleTick;
        public final AABB middle;

        public Path(int[] keys, float[] yaws, float turnBefore, int middleTick, AABB middle) {
            this.keys = keys;
            this.yaws = yaws;
            this.turnBefore = turnBefore;
            this.middleTick = middleTick;
            this.middle = middle;
        }

        public Path with(int[] newKeys, float[] newYaws) {
            return new Path(newKeys, newYaws, turnBefore, middleTick, middle);
        }
    }
}
