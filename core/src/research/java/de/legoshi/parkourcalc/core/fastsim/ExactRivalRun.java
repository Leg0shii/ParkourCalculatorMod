package de.legoshi.parkourcalc.core.fastsim;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class ExactRivalRun {

    private static final class Stored implements java.io.Serializable {
        private static final long serialVersionUID = 2L;
        ArrayList<List<ExactRivalPlace>> places = new ArrayList<List<ExactRivalPlace>>();
        Object[] parts;
        boolean unsure;
    }

    private ExactRivalRun() {
    }

    private static void write(String file, ExactRivalField f, ExactRival rival) throws Exception {
        Stored s = new Stored();
        s.parts = new Object[] {f.box, f.tick, f.end, f.from, f.to, f.rows, f.push, f.clamp, f.soft, f.lift};
        s.places.add(new ArrayList<ExactRivalPlace>(rival.places));
        s.unsure = rival.unsure;
        try (java.io.ObjectOutputStream out = new java.io.ObjectOutputStream(new java.io.FileOutputStream(file))) {
            out.writeObject(s);
        }
    }

    private static double[][] states(ExactCase problem, String route) throws Exception {
        List<FastPlayer> all = ProofMain.route(ProofMain.load(), route);
        double[][] out = new double[all.size()][];
        for (int i = 0; i < out.length; i++) {
            FastPlayer p = all.get(i);
            out[i] = new double[] {p.posX - problem.start.posX, p.posZ - problem.start.posZ, p.motionX, p.motionZ, p.posY, p.motionY, p.onGround ? 1 : 0};
        }
        return out;
    }

    private static void truth(ExactRivalTree tree, ExactCase problem, ExactRivalField f, String route) throws Exception {
        tree.truth = states(problem, route);
        boolean inside = tree.holds(f);
        System.out.println("TRUTH ticks " + (tree.truth.length - 1) + " in the graph " + inside + (inside ? "" : " lost after tick " + tree.deepest));
    }

    public static void main(String[] args) throws Exception {
        final int horizon = Integer.parseInt(args[0]);
        final double seconds = Double.parseDouble(args[1]);
        final String file = args.length > 2 ? args[2] : null;
        final ExactCase problem = ProofMain.problem(ProofMain.load(), horizon);
        final String route = System.getProperty("pkc.rival.route");
        final int threads = Integer.getInteger("pkc.rival.threads", 2);
        if (file == null) {
            ExactRivalDecide decide = new ExactRivalDecide(problem, () -> false, (long) (1.0e9 * seconds));
            decide.say = System.out::println;
            if (route != null) decide.truth = states(problem, route);
            ExactRun run = new ExactRun(problem);
            run.threads = threads;
            run.say = System.out::println;
            run.decide = decide;
            ExactReport report = run.run((long) (1.0e9 * Double.parseDouble(System.getProperty("pkc.rival.all", "150"))));
            System.out.println(String.format(Locale.ROOT, "RIVAL VERDICT %d %s certain %s", horizon, report.refused == horizon ? "REFUSED" + (decide.faults > 0 || route != null ? " WRONG" : "") : decide.found.isEmpty() ? "OPEN" : "FOUND", report.certain()));
            for (ExactLand.Move m : decide.found) System.out.println("ROW " + m.keys + " " + m.yaw);
            return;
        }
        final ExactRivalField[] field = new ExactRivalField[1];
        final Stored stored;
        if (file == null || !new File(file).exists()) {
            stored = new Stored();
            ExactRun run = new ExactRun(problem);
            run.threads = threads;
            run.say = System.out::println;
            run.decide = (trail, open, left) -> {
                ExactRival rival = new ExactRival(problem);
                field[0] = rival.graph(open);
                stored.places.add(rival.places);
                stored.unsure = rival.unsure;
                if (file != null) write(file, field[0], rival);
                return ExactRun.Decide.UNKNOWN;
            };
            ExactReport report = run.run(150000000000L);
            if (field[0] == null) {
                System.out.println("NO GRAPH refused " + (report.refused == horizon));
                return;
            }
        } else {
            try (java.io.ObjectInputStream in = new java.io.ObjectInputStream(new java.io.FileInputStream(file))) {
                stored = (Stored) in.readObject();
            }
            Object[] p = stored.parts;
            field[0] = ExactRival.made((double[]) p[0], (int[]) p[1], (boolean[]) p[2], (int[]) p[3], (int[]) p[4], (double[]) p[5], (double[]) p[6], (double[]) p[7], (boolean[]) p[8], (double[]) p[9]);
        }
        ExactRivalField f = field[0];
        System.out.println(String.format(Locale.ROOT, "GRAPH nodes %d edges %d open nodes %d edges %d unsure %s", f.nodes, f.edges, f.openNodes(), f.openEdges(), stored.unsure));
        if (seconds <= 0) return;
        ExactRivalTree tree = new ExactRivalTree(stored.places.get(0), seconds);
        tree.say = System.out::println;
        ExactRivalDecide lander = new ExactRivalDecide(problem, () -> false, 0);
        lander.say = tree.say;
        if (route != null) truth(tree, problem, f, route);
        tree.lander = lander::land;
        tree.run(f, threads);
        System.out.println(tree.state());
        if (tree.chain != null) System.out.println(tree.chain);
        for (ExactLand.Move m : lander.found) System.out.println("ROW " + m.keys + " " + m.yaw);
    }
}
