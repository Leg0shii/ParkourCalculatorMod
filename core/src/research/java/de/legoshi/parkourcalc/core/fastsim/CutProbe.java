package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class CutProbe {

    private CutProbe() {
    }

    private static void then(RouteBenchSuite.Problem p, List<FastPlayer> path, FastPlayer at, int now, int from) throws Exception {
        for (String onto : System.getProperty("pkc.cut.then", "").split(",")) {
            for (String less : System.getProperty("pkc.cut.thenLess", "0,-5,-13").split(",")) {
                if (onto.isEmpty()) return;
                int to = Integer.parseInt(onto);
                double wide = Double.parseDouble(System.getProperty("pkc.cut.thenWide", "2"));
                FastWorld[] times = p.timeline == null ? null : Arrays.copyOfRange(p.timeline, Math.min(now, p.timeline.length - 1), p.timeline.length);
                List<FastPlayer> rest = new ArrayList<FastPlayer>(path.subList(from, to + 1));
                rest.set(0, at);
                ExactCut cut = new ExactCut(times, times == null ? p.world : times[0], rest, Integer.parseInt(less), wide, wide, () -> false);
                if (Boolean.getBoolean("pkc.cut.say")) cut.say = System.out::println;
                cut.ask(ExactCut.landing(path.get(to - 1), path.get(to)), 6_000_000_000L);
                System.out.println("THEN at " + now + " to " + to + " less " + less + " " + cut.said + " " + cut.seconds + (cut.keys == null ? "" : " ticks " + cut.keys.length));
            }
        }
    }

    public static void main(String[] args) throws Exception {
        RouteBenchSuite.Problem p = ProofMain.load();
        List<FastPlayer> path = ProofMain.route(p, args[0]);
        int least = Integer.parseInt(args[1]);
        int most = Integer.parseInt(args[2]);
        int[] lesses = Arrays.stream(args[3].split(",")).mapToInt(Integer::parseInt).toArray();
        double each = Double.parseDouble(args[4]);
        double wide = Double.parseDouble(args[5]);
        double total = Double.parseDouble(args[6]);
        int part = Integer.parseInt(args[7]);
        int parts = Integer.parseInt(args[8]);
        List<Integer> lands = new ArrayList<Integer>();
        lands.add(0);
        for (int t = 1; t < path.size(); t++) if (path.get(t).onGround && !path.get(t - 1).onGround) lands.add(t);
        System.out.println("LANDS " + lands);
        long began = System.nanoTime();
        int number = 0;
        for (int a : lands) {
            for (int b : lands) {
                if (Integer.getInteger("pkc.cut.a", a) != a || b - a < least || b - a > most || number++ % parts != part) continue;
                StringBuilder line = new StringBuilder(String.format(Locale.ROOT, "CUT %d to %d (%d)", a, b, b - a));
                FastWorld[] times = p.timeline == null ? null : Arrays.copyOfRange(p.timeline, Math.min(a, p.timeline.length - 1), p.timeline.length);
                for (int less : lesses) {
                    if ((System.nanoTime() - began) / 1.0e9 > total) break;
                    ExactCut cut = new ExactCut(times, times == null ? p.world : times[0], path.subList(a, b + 1), less, wide, wide, () -> false);
                    if (Boolean.getBoolean("pkc.cut.say")) cut.say = System.out::println;
                    try {
                        cut.ask(ExactCut.landing(path.get(b - 1), path.get(b)), (long) (each * 1.0e9));
                    } catch (Exception e) {
                        cut.said = "failed " + e;
                    }
                    line.append(String.format(Locale.ROOT, " | -%d %s %.1fs", less, cut.said, cut.seconds));
                    if (cut.keys != null) {
                        FastPlayer q = cut.states[cut.states.length - 1];
                        FastPlayer r = path.get(b);
                        line.append(String.format(Locale.ROOT, " off %.3f %.3f speed %.3f of %.3f", q.posX - r.posX, q.posZ - r.posZ, Math.hypot(q.motionX, q.motionZ), Math.hypot(r.motionX, r.motionZ)));
                        System.out.println(line);
                        then(p, path, cut.states[cut.states.length - 1], a + cut.keys.length, b);
                        then(p, path, r, b, b);
                        break;
                    }
                }
                System.out.println(line);
            }
        }
    }
}
