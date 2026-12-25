package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.RouteEngine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class RouteSteps implements RouteEngine {

    private static final long KEPT_MEGABYTES = 150L;
    private static final long WORKER_MEGABYTES = 116L;

    @Override
    public boolean search(Task task, Found found) {
        long room = (Runtime.getRuntime().maxMemory() >> 20) - KEPT_MEGABYTES;
        int workers = (int) Math.max(1L, Math.min(task.threads, room / WORKER_MEGABYTES));
        RouteChainMap map = RouteChainMap.withPerches(task.world, task.worlds, task.origin(), Collections.singletonList(task.goal.region()), task.threads, task::over);
        map.aim(task.goal.region());
        if (task.over()) {
            return false;
        }
        Crew crew = new Crew(new StepBoard(task, found, map, StepSearch.MOST_LEVELS, workers));
        List<Thread> beside = new ArrayList<Thread>();
        for (int i = 1; i < workers; i++) {
            beside.add(task.beside(crew::work));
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
        return crew.board.best() < Integer.MAX_VALUE;
    }

    private static final class Crew {
        private final StepBoard board;
        private final StepSearch steps;
        private final StepRuns runs;
        private final StepWebs webs;

        private Crew(StepBoard board) {
            this.board = board;
            this.steps = new StepSearch(board);
            this.runs = new StepRuns(board);
            this.webs = new StepWebs(board);
        }

        private void work() {
            for (StepBoard.Job job = board.next(); job != null; job = board.next()) {
                try {
                    work(job);
                } finally {
                    board.done();
                }
            }
        }

        private void work(StepBoard.Job job) {
            if (!job.drifts()) {
                runs.search(job.from);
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
