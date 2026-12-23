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

    private static void write(String file, ExactRivalField rest, List<ExactRivalPlace> places) throws Exception {
        ExactRivalField f = rest.compact();
        Stored s = new Stored();
        s.parts = new Object[] {f.box, f.tick, f.end, f.from, f.to, f.rows, f.push, f.clamp, f.soft, f.lift, f.jump};
        ArrayList<ExactRivalPlace> own = new ArrayList<ExactRivalPlace>();
        for (int n = 0; n < f.nodes; n++) own.add(places.get(f.origin[n]));
        s.places.add(own);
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
        if (file == null || !new File(file).exists()) {
            String mode = System.getProperty("pkc.rival.mode", ExactDuel.TREE);
            ExactDuel duel = new ExactDuel(problem, () -> false, (long) (1.0e9 * seconds), mode);
            ExactRivalDecide decide = duel.tree;
            if (duel.walk != null) duel.walk.say = System.out::println;
            if (decide != null) {
                decide.probing = Boolean.getBoolean("pkc.rival.probing");
                decide.say = System.out::println;
                if (route != null) decide.truth = states(problem, route);
            }
            ExactRun run = new ExactRun(problem);
            run.threads = threads;
            run.say = System.out::println;
            run.decide = ExactDuel.TREE.equals(mode) ? decide : duel;
            ExactReport report = run.run((long) (1.0e9 * Double.parseDouble(System.getProperty("pkc.rival.all", "150"))));
            System.out.println(String.format(Locale.ROOT, "RIVAL VERDICT %d %s certain %s", horizon, report.refused == horizon ? "REFUSED" + (decide != null && decide.faults > 0 || route != null ? " WRONG" : "") : duel.found().isEmpty() ? "OPEN" : "FOUND", report.certain()));
            if (file != null && report.refused != horizon && decide != null && decide.rest != null && decide.rest.openEdges() > 0) write(file, decide.rest, decide.places);
            for (ExactLand.Move m : duel.found()) System.out.println("ROW " + m.keys + " " + m.yaw);
            return;
        }
        final Stored stored;
        try (java.io.ObjectInputStream in = new java.io.ObjectInputStream(new java.io.FileInputStream(file))) {
            stored = (Stored) in.readObject();
        }
        Object[] p = stored.parts;
        ExactRivalField f = ExactRival.made((double[]) p[0], (int[]) p[1], (boolean[]) p[2], (int[]) p[3], (int[]) p[4], (double[]) p[5], (double[]) p[6], (double[]) p[7], (boolean[]) p[8], (double[]) p[9], (byte[]) p[10]);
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
