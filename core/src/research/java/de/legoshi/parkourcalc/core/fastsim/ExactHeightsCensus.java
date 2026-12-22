package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class ExactHeightsCensus {

    static final boolean ON = Boolean.getBoolean("pkc.heights.census");

    private ExactHeightsCensus() {
    }

    private static String level(ProofSearch.Entry e) {
        return e.low + " " + e.high + " " + e.node.vy + " " + e.node.ground + (e.shape == null ? "" : " " + e.shape);
    }

    private static int count(Collection<ProofSearch.Entry> entries, int kind) {
        Set<String> seen = new HashSet<String>();
        for (ProofSearch.Entry e : entries) {
            String tile = e.node.cellX + " " + e.node.cellZ;
            String speed = e.node.vy + " " + e.node.ground;
            seen.add(kind == 0 ? tile : kind == 1 ? speed : kind == 2 ? level(e) : kind == 3 ? tile + " " + level(e) : tile + " " + speed);
        }
        return seen.size();
    }

    static void layer(int tick, Collection<ProofSearch.Entry> entries) {
        Map<String, Integer> tiles = new HashMap<String, Integer>();
        int ground = 0;
        int up = 0;
        int shapes = 0;
        double width = 0.0;
        for (ProofSearch.Entry e : entries) {
            tiles.merge(e.node.cellX + " " + e.node.cellZ, 1, Integer::sum);
            if (e.node.ground) ground++;
            else if (e.node.vy > 0.0) up++;
            if (e.shape != null) shapes++;
            width += e.high - e.low;
        }
        int[] counts = new int[tiles.size()];
        int n = 0;
        for (int c : tiles.values()) counts[n++] = c;
        Arrays.sort(counts);
        System.out.println(String.format(Locale.ROOT, "CENSUS %d nodes %d tiles %d speeds %d levels %d tilelevels %d tilespeeds %d ground %d up %d shapes %d width %.4f middle tile %d most %d", tick, entries.size(),
                count(entries, 0), count(entries, 1), count(entries, 2), count(entries, 3), count(entries, 4), ground, up, shapes, width / Math.max(1, entries.size()),
                counts.length == 0 ? 0 : counts[counts.length / 2], counts.length == 0 ? 0 : counts[counts.length - 1]));
    }
}
