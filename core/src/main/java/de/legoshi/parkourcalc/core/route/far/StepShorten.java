package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.RouteEngine;

public final class StepShorten {

    public boolean shorten(RouteEngine.Task task, int[] keys, float[] yaws, RouteEngine.Found found) {
        StepBoard board = RouteSteps.board(task, found);
        if (board == null) {
            return false;
        }
        StepArrival whole = new StepArrival(board.start, board.map.aims.iterator().next(), board.worlds.plays(board.start, keys, yaws), keys, yaws);
        board.windows.pieces(whole).forEach(at -> board.seeds(at, at.tick == keys.length));
        return RouteSteps.run(board) && board.best() < keys.length;
    }
}
