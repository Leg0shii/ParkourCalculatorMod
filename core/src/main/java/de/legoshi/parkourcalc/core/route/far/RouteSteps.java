package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.near.PlanMedium;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class RouteSteps implements RouteEngine {

    private static final long KEPT_MEGABYTES = 150L;
    private static final long WORKER_MEGABYTES = 116L;

    @Override
    public boolean search(Task task, Found found) {
        StepBoard board = board(task, found);
        return board != null && run(board);
    }

    static StepBoard board(Task task, Found found) {
        long room = (Runtime.getRuntime().maxMemory() >> 20) - KEPT_MEGABYTES;
        int workers = (int) Math.max(1L, Math.min(task.threads, room / WORKER_MEGABYTES));
        PlanMedium.Way out = PlanMedium.holds(task.origin()) ? PlanMedium.nearest(task.world, task.worlds, task.origin(), task.goal) : null;
        RouteChainMap map = RouteChainMap.withPerches(task.world, task.worlds, out == null ? task.origin() : out.player, Collections.singletonList(task.goal.region()), task.threads, task::over);
        map.aim(task.goal.region());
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

        private Crew(StepBoard board) {
            this.board = board;
            this.steps = new StepSearch(board);
            this.runs = new StepRuns(board);
            this.webs = new StepWebs(board);
            this.walks = new StepWalks(board);
            this.swims = new StepSwims(board);
        }

        private void work() {
            for (StepBoard.Job job = board.next(); job != null; job = board.next()) {
                try {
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
            if (!job.drifts()) {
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
