package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.model.WayOut;

import java.util.ArrayList;
import java.util.List;

public final class RouteSteps implements RouteEngine {

    private static final long KEPT_MEGABYTES = 150L;
    private static final long WORKER_MEGABYTES = 116L;

    @Override
    public boolean search(Task task, Found found) {
        StepBoard board = board(task, found);
        if (board == null) {
            return false;
        }
        if (task.tries.least() > 0.0) {
            task.tries.blocks(new StepSight(board));
        }
        try {
            return run(board);
        } finally {
            task.tries.blocks(null);
        }
    }

    public static Runnable paused(Task task, Found found) {
        StepBoard board = board(task, found);
        return board == null ? () -> {} : new Crew(board)::work;
    }

    static StepBoard board(Task task, Found found) {
        long room = (Runtime.getRuntime().maxMemory() >> 20) - KEPT_MEGABYTES;
        int workers = (int) Math.max(1L, Math.min(task.threads, room / WORKER_MEGABYTES));
        WayOut out = WayOut.caught(task.origin()) ? WayOut.nearest(task) : null;
        StepLand map = new StepLand(task.world, task.worlds, out == null ? task.origin() : out.player, task.goal.region(), task::over);
        return task.over() ? null : new StepBoard(task, found, map, out, StepSearch.MOST_LEVELS, workers);
    }

    static boolean run(StepBoard board) {
        Crew crew = new Crew(board);
        List<Thread> beside = new ArrayList<Thread>();
        for (int i = 1; i < board.workers; i++) {
            beside.add(board.task.beside(crew::work));
        }
        crew.work();
        for (Thread thread : beside) {
            try {
                thread.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return board.best() < Integer.MAX_VALUE;
    }

    private static final class Crew {
        private final StepBoard board;
        private final StepSearch steps;
        private final StepRuns runs;
        private final StepWebs webs;
        private final StepWalks walks;
        private final StepSwims swims;
        private final StepKicks kicks;

        private Crew(StepBoard board) {
            this.board = board;
            this.steps = new StepSearch(board);
            this.runs = new StepRuns(board);
            this.webs = new StepWebs(board);
            this.walks = new StepWalks(board);
            this.swims = new StepSwims(board);
            this.kicks = new StepKicks(board);
        }

        private void work() {
            for (StepBoard.Job job = board.next(); job != null; job = board.next()) {
                try {
                    kicks.searchSoaked();
                    work(job);
                } finally {
                    board.done(job);
                }
            }
        }

        private void work(StepBoard.Job job) {
            if (job.window != null) {
                board.windows.search(steps, job.window);
                return;
            }
            if (job.wild()) {
                board.wild.search();
                return;
            }
            if (!job.drifts()) {
                kicks.search(job.from);
                runs.search(job.from);
                walks.search(job.from);
                swims.search(job.from);
                steps.search(job.from, job.step);
                return;
            }
            try {
                webs.search(job.from);
            } finally {
                board.drifted(job.from);
            }
        }
    }
}
