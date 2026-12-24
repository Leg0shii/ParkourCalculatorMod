package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.List;

final class RouteOrderAround {

    static final boolean ON = !"false".equals(System.getProperty("pkc.order.around"));
    private static final int MOST_BLOCKS = Integer.getInteger("pkc.order.aroundBlocks", 3);
    private static final double WIDEST = 5.2;
    private static final double PAST = 0.01;
    private static final double BESIDE = 1.0;

    private final RouteOrderFlight.Scene scene;
    private final List<RouteOrderLabel> chain;

    private RouteOrderAround(RouteOrderFlight.Scene scene, List<RouteOrderLabel> chain) {
        this.scene = scene;
        this.chain = chain;
    }

    static List<RouteOrderLabel> passed(RouteOrderFlight.Scene scene, RouteOrderLabel label) {
        List<RouteOrderLabel> out = new ArrayList<RouteOrderLabel>();
        if (!ON || label.rows == null || label.prices == null || label.sides == null) {
            return out;
        }
        RouteOrderAround around = new RouteOrderAround(scene, label.settled().chain());
        List<double[]> pressed = new ArrayList<double[]>();
        for (int hop = 0; hop < label.rows.size(); hop++) {
            for (RouteOrderLabel.Turn turn : label.rows.get(hop)) {
                pressed.add(new double[]{hop, turn.tick, turn.side, price(label.prices.get(hop), turn)});
            }
        }
        pressed.sort((a, b) -> Double.compare(b[3], a[3]));
        List<double[]> done = new ArrayList<double[]>();
        for (double[] wall : pressed) {
            double[] passes = done.size() < MOST_BLOCKS ? around.passes((int) wall[0], (int) wall[1], (int) wall[2]) : null;
            if (passes != null && done.stream().noneMatch(known -> known[0] == wall[0] && known[1] == passes[0] && known[2] == passes[1])) {
                done.add(new double[]{wall[0], passes[0], passes[1]});
                out.add(around.mirrored((int) wall[0], (int) wall[2], passes));
            }
        }
        return out;
    }

    private static double price(List<double[]> prices, RouteOrderLabel.Turn turn) {
        for (double[] price : prices) {
            if (price[0] == turn.tick && price[1] == turn.side) {
                return price[2];
            }
        }
        return 0.0;
    }

    private double[] path(int hop, int tick) {
        for (RouteOrderLabel.Turn turn : chain.get(hop).turns) {
            if (turn.tick == tick && turn.side == RouteOrderFlight.PATH) {
                return turn.block;
            }
        }
        return null;
    }

    private double[] passes(int hop, int tick, int side) {
        double[] path = path(hop, tick);
        if (path == null) {
            return null;
        }
        boolean alongX = side < 2;
        double low = path[alongX ? 0 : 1];
        double high = low;
        double across = path[alongX ? 1 : 0];
        for (int step = side & 1; step < 2 + (side & 1); step++) {
            boolean up = (step & 1) == 1;
            double at = up ? high : low;
            double[] block = met(at + (up ? PAST : -PAST), across, path, alongX);
            while (block != null && high - low < WIDEST) {
                low = Math.min(low, block[alongX ? 0 : 2]);
                high = Math.max(high, block[alongX ? 1 : 3]);
                block = met(up ? high + PAST : low - PAST, across, path, alongX);
            }
        }
        return high - low <= PAST || high - low >= WIDEST ? null : new double[]{low, high};
    }

    private double[] met(double at, double across, double[] path, boolean alongX) {
        double x = alongX ? at : across;
        double z = alongX ? across : at;
        for (double[] b : scene.at(x, z)) {
            if (x > b[0] && x < b[1] && z > b[2] - PAST && z < b[3] + PAST && scene.beside(b, path)) {
                return b;
            }
        }
        return null;
    }

    private RouteOrderLabel mirrored(int hop, int side, double[] passes) {
        RouteOrderLabel at = chain.get(0).before;
        for (int i = 0; i < chain.size(); i++) {
            RouteOrderLabel to = chain.get(i);
            RouteOrderLabel next = RouteOrderCorners.copy(at, to);
            next.turns = i == hop ? turned(to.turns, side, passes) : to.turns;
            at = next;
        }
        return at;
    }

    static List<RouteOrderLabel.Turn> turned(List<RouteOrderLabel.Turn> turns, int side, double[] passes) {
        List<RouteOrderLabel.Turn> out = new ArrayList<RouteOrderLabel.Turn>();
        for (RouteOrderLabel.Turn turn : turns) {
            double[] path = turn.block;
            if (turn.side != RouteOrderFlight.PATH || path[side < 2 ? 0 : 1] < passes[0] - BESIDE || path[side < 2 ? 0 : 1] > passes[1] + BESIDE) {
                out.add(turn);
                continue;
            }
            double[] now = path.clone();
            if (side < 2) {
                now[0] = passes[0] + passes[1] - path[0];
            } else {
                now[1] = passes[0] + passes[1] - path[1];
                now[2] = passes[0] + passes[1] - path[2];
            }
            out.add(new RouteOrderLabel.Turn(turn.tick, now, turn.side));
        }
        return out;
    }
}
