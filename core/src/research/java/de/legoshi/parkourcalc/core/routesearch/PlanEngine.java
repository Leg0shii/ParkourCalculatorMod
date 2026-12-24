package de.legoshi.parkourcalc.core.routesearch;

final class PlanEngine implements RouteEngine {

    private static final double QUIET_SECONDS = Double.parseDouble(System.getProperty("pkc.engine.quiet", "0.5"));

    @Override
    public boolean search(Task task, Found found) {
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = task.threads;
        long[] gained = {0L};
        c.cancelled = () -> task.over() || gained[0] != 0L && System.nanoTime() - gained[0] > QUIET_SECONDS * 1.0e9;
        c.onRoute = (keys, yaws) -> {
            if (found.take(keys, yaws)) gained[0] = System.nanoTime();
        };
        new PlanSearch(task.world, task.worlds, task.origin(), task.goal, c).run();
        return gained[0] != 0L;
    }
}
