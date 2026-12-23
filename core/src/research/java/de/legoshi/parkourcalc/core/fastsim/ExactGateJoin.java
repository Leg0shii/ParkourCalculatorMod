package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.TreeMap;

public final class ExactGateJoin {

    private ExactGateJoin() {
    }

    public static void main(String[] args) throws Exception {
        Path to = Paths.get(args[0]);
        int tick = Integer.parseInt(args[1]);
        TreeMap<Double, ProofSet> all;
        if (args.length == 4) {
            String[] f = args[2].split(",");
            double[] v = new double[f.length];
            for (int i = 0; i < v.length; i++) v[i] = Double.parseDouble(f[i]);
            ExactStart.top = new ExactStart(v[0], v[1], v[2], v[3], v[4], Double.parseDouble(args[3]));
            all = new TreeMap<Double, ProofSet>();
            all.put(ExactGate.REST, ExactStart.set(null));
        } else {
            all = ExactGateChain.rises(args[2], Integer.parseInt(args[3]), Integer.parseInt(args[4]));
        }
        StringBuilder out = new StringBuilder("# joined\n");
        ExactGateChain.write(out, tick, all);
        Files.createDirectories(to.getParent());
        Files.write(to, out.toString().getBytes(StandardCharsets.UTF_8));
        for (Map.Entry<Double, ProofSet> e : all.entrySet()) System.out.println("JOINED at " + tick + " rise " + e.getKey() + " " + ExactGateChain.describe(e.getValue()));
    }
}
