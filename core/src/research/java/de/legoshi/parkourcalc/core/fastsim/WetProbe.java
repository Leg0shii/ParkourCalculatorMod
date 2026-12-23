package de.legoshi.parkourcalc.core.fastsim;

import java.util.List;
import java.util.Locale;

public final class WetProbe {

    private WetProbe() {
    }

    public static void main(String[] args) throws Exception {
        RouteBenchSuite.Problem p = ProofMain.load();
        List<FastPlayer> path = ProofMain.route(p, args[0]);
        String before = "";
        for (int t = 0; t < path.size(); t++) {
            FastPlayer q = path.get(t);
            String now = (q.onGround ? "ground" : "air") + (q.inWater ? " water" : "") + (q.inWeb ? " web" : "") + " medium " + q.medium;
            if (Boolean.getBoolean("all") || !now.equals(before) || t == path.size() - 1) System.out.println(String.format(Locale.ROOT, "AT %d %.3f %.3f %.3f %s", t, q.posX, q.posY, q.posZ, now));
            before = now;
        }
    }
}
