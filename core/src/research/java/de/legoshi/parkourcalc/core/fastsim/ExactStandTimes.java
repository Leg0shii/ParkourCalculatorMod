package de.legoshi.parkourcalc.core.fastsim;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

public final class ExactStandTimes {

    private static final double BESIDE = 0.3;
    private static final double HEIGHT = 1.0e-6;

    private ExactStandTimes() {
    }

    public static void main(String[] args) throws Exception {
        File lead = new File(args[0]);
        String question;
        try (InputStream raw = Files.newInputStream(lead.toPath()); DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw)))) {
            in.readInt();
            question = in.readUTF();
        }
        List<List<ProofSearch.Entry>> kept = ExactRivalParts.load(lead, question, ExactSetShape.USUAL, null).open.get(0).kept;
        RouteBenchSuite.Problem p = ProofMain.load();
        List<FastPlayer> path = ProofMain.route(p, args[1]);
        int horizon = kept.size() - 1;
        for (int i = 1; i < path.size(); i++) {
            FastPlayer q = path.get(i);
            if (!q.onGround || path.get(i - 1).onGround && i + 1 < path.size() && path.get(i + 1).onGround) continue;
            int first = -1;
            int last = -1;
            int places = 0;
            for (int t = 0; t < kept.size(); t++) {
                for (ProofSearch.Entry e : kept.get(t)) {
                    if (!e.node.ground || e.low > q.posY + HEIGHT || e.high < q.posY - HEIGHT) continue;
                    if (e.node.set.support(1, 0, 0) < q.posX - BESIDE || -e.node.set.support(-1, 0, 0) > q.posX + BESIDE) continue;
                    if (e.node.set.support(0, 1, 0) < q.posZ - BESIDE || -e.node.set.support(0, -1, 0) > q.posZ + BESIDE) continue;
                    if (first < 0) first = t;
                    last = t;
                    places++;
                }
            }
            System.out.println(String.format(Locale.ROOT, "STAND known tick %d at %.3f %.3f %.3f %s: open ticks %d to %d, places %d, early by %d, late by %d",
                    i, q.posX, q.posY, q.posZ, path.get(i - 1).onGround ? "leaves" : "lands", first, last, places, i - first, horizon - (path.size() - 1 - i) - last));
        }
    }
}
