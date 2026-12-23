package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class PlanWholePlace {

    static final class Touch {
        final PlanWholePlace place;
        final int tick;

        Touch(PlanWholePlace place, int tick) {
            this.place = place;
            this.tick = tick;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Touch && ((Touch) o).place == place && ((Touch) o).tick == tick;
        }

        @Override
        public int hashCode() {
            return 31 * System.identityHashCode(place) + tick;
        }
    }

    static final class Sifted {
        final PlanAlive alive;
        final Set<Long> listed;
        final Map<Long, Boolean> wanted;

        Sifted(PlanAlive alive, Set<Long> listed, Map<Long, Boolean> wanted) {
            this.alive = alive;
            this.listed = new HashSet<Long>(listed);
            this.wanted = new HashMap<Long, Boolean>(wanted);
        }
    }

    final PlanMap map;
    final PlanWholePlace shared;
    final Map<List<Object>, Sifted> sifted = new HashMap<List<Object>, Sifted>();
    int wet = PlanMap.NONE;
    PlanWholeSpread spread;
    PlanWholeTrunks trunks;
    final Map<Integer, List<PlanWholePiece>> ends = new HashMap<Integer, List<PlanWholePiece>>();
    final Map<Touch, List<PlanWholePiece>> ways = new LinkedHashMap<Touch, List<PlanWholePiece>>();
    final Set<Long> listed = new HashSet<Long>();
    final Set<PlanKey> known = new HashSet<PlanKey>();
    final Set<Integer> searched = new HashSet<Integer>();
    final Map<Integer, Boolean> goesOn = new HashMap<Integer, Boolean>();

    PlanWholePlace(PlanMap map) {
        this.map = map;
        shared = this;
    }

    PlanWholePlace(PlanWholePlace shared, PlanWholeTrunks trunks) {
        map = shared.map;
        this.shared = shared;
        this.trunks = trunks;
        wet = shared.wet;
    }

    void add(PlanWholePiece piece, PlanWholePlace at) {
        ways.computeIfAbsent(new Touch(at, piece.ticks), k -> new ArrayList<PlanWholePiece>()).add(piece);
    }
}
