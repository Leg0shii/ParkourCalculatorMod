package de.legoshi.parkourcalc.core.route.model;

public interface RouteShortener {

    boolean shorten(RouteEngine.Task task, int[] keys, float[] yaws, RouteEngine.Found found);
}
