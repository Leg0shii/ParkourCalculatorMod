package de.legoshi.parkourcalc.core.fastsim;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class ExactVariety {

    private static final int MOST = Integer.getInteger("pkc.variety.most", 12);
    private static final int LATE = Integer.getInteger("pkc.variety.late", 0);

    private ExactVariety() {
    }

    private static String shape(List<FastPlayer> path, int from) {
        StringBuilder out = new StringBuilder();
        for (int t = Math.max(1, from); t < path.size(); t++) {
            FastPlayer before = path.get(t - 1);
            FastPlayer q = path.get(t);
            if (q.onGround == before.onGround && (q.posY > before.posY) == (t > 1 && before.posY > path.get(t - 2).posY)) continue;
            out.append(t).append(q.onGround ? 'g' : 'a').append(String.format(Locale.ROOT, "%.2f ", q.posY));
        }
        return out.toString();
    }

    public static void main(String[] args) throws Exception {
        Path file = Paths.get(args[0]);
        double each = Double.parseDouble(args[1]);
        int lowest = Integer.parseInt(args[2]);
        int highest = Integer.parseInt(args[3]);
        ExactPieces pieces = new ExactPieces(ProofMain.load());
        List<String> rows = ExactPieces.read(file);
        List<FastPlayer> path = new ArrayList<FastPlayer>();
        pieces.play(rows, path);
        pieces.searchSeconds = each;
        pieces.learnSeconds = each;
        for (ExactPieces.Stop stop : pieces.stops(path)) {
            if (stop.tick < lowest || stop.tick > highest) continue;
            for (String window : System.getProperty("pkc.sweep.windows", "30").split(",")) {
                int at = Math.max(0, stop.tick - Integer.parseInt(window));
                Set<String> shapes = new HashSet<String>();
                shapes.add(shape(path.subList(0, stop.tick + 1), at));
                int[] ways = {0};
                pieces.each = moves -> {
                    ways[0]++;
                    List<String> now = new ArrayList<String>(rows.subList(0, at));
                    for (ExactLand.Move m : moves) now.add(m.keys + " " + m.yaw);
                    List<FastPlayer> played = new ArrayList<FastPlayer>();
                    pieces.play(now, played);
                    if (shapes.size() > MOST || !shapes.add(shape(played, at))) return;
                    try {
                        ExactPieces.write(Paths.get(file + ".kind-" + at + "-" + stop.tick + "-" + shapes.size() + "-" + now.size() + "-part"), now);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                };
                FastPlayer from = pieces.play(rows.subList(0, at), new ArrayList<FastPlayer>());
                ExactPieces.Answer a = pieces.ask(from, at, stop.goal, stop.tick - at + LATE, null);
                System.out.println(String.format(Locale.ROOT, "KINDS from %d to %d y %.2f: %d ways, %d other kinds%s", at, stop.tick, stop.goal.y, ways[0], shapes.size() - 1, a.note));
            }
        }
    }
}
