package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.model.RouteShortener;

import java.util.Arrays;

public final class StepShorten implements RouteShortener {

    @Override
    public boolean shorten(RouteEngine.Task task, int[] keys, float[] yaws, RouteEngine.Found found) {
        StepBoard board = RouteSteps.board(task, found);
        return board != null && seeds(board, keys, yaws) && RouteSteps.run(board) && board.best() < keys.length;
    }

    private static boolean seeds(StepBoard board, int[] keys, float[] yaws) {
        StepArrival at = board.start;
        FastPlayer p = at.player.copy();
        Movement189 movement = new Movement189(board.worlds.at(0));
        for (int tick = 0; tick < keys.length; tick++) {
            boolean stood = p.onGround;
            boolean hung = StepWorlds.climbs(p, board.worlds.at(tick));
            board.worlds.tick(movement, p, tick, keys[tick], yaws[tick]);
            boolean last = tick + 1 == keys.length;
            boolean lands = p.onGround ? !stood : !hung && StepWorlds.climbs(p, board.worlds.at(tick + 1));
            RouteChainMap.Node node = last ? board.map.aims.iterator().next() : lands ? board.ground.under(p, board.worlds.at(tick)) : null;
            if (node != null && node != at.node) {
                at = new StepArrival(at, node, p.copy(), Arrays.copyOfRange(keys, at.tick, tick + 1), Arrays.copyOfRange(yaws, at.tick, tick + 1));
                board.seeds(at, last);
            }
        }
        return at.tick == keys.length;
    }
}
