package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.RouteEngine;

import java.util.function.Predicate;

public final class StepShorten {

    public boolean shorten(RouteEngine.Task task, Predicate<RouteEngine.Found> given, RouteEngine.Found found) {
        StepBoard board = RouteSteps.board(task, found);
        if (board == null || !given.test((keys, yaws) -> seeds(board, keys, yaws))) return false;
        int old = board.best();
        return RouteSteps.run(board) && board.best() < old;
    }

    private static boolean seeds(StepBoard board, int[] keys, float[] yaws) {
        StepArrival whole = new StepArrival(board.start, board.map.aims.iterator().next(), board.worlds.plays(board.start, keys, yaws), keys, yaws);
        board.windows.pieces(whole).forEach(at -> board.seeds(at, at.tick == keys.length));
        return true;
    }
}
