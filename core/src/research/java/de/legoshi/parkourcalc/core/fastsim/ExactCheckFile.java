package de.legoshi.parkourcalc.core.fastsim;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

final class ExactCheckFile {

    static final class Node {
        double low;
        double high;
        double vy;
        boolean ground;
        int gait;
        boolean alive;
        double[] tile;
        double[] rows;
    }

    int horizon;
    double[] directions;
    final List<List<List<Node>>> passes = new ArrayList<List<List<Node>>>();

    int nodes() {
        int n = 0;
        for (List<List<Node>> pass : passes) for (List<Node> layer : pass) n += layer.size();
        return n;
    }

    void write(Path file) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(file)), 1 << 16))) {
            out.writeInt(horizon);
            out.writeInt(directions.length);
            doubles(out, directions);
            out.writeInt(passes.size());
            for (List<List<Node>> pass : passes) {
                out.writeInt(pass.size());
                for (List<Node> layer : pass) {
                    out.writeInt(layer.size());
                    for (Node n : layer) {
                        out.writeDouble(n.low);
                        out.writeDouble(n.high);
                        out.writeDouble(n.vy);
                        out.writeByte((n.ground ? 1 : 0) + (n.alive ? 2 : 0) + 4 * n.gait);
                        doubles(out, n.tile);
                        doubles(out, n.rows);
                    }
                }
            }
        }
    }

    static ExactCheckFile read(Path file) throws IOException {
        ExactCheckFile f = new ExactCheckFile();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file)), 1 << 16))) {
            f.horizon = in.readInt();
            f.directions = doubles(in, in.readInt());
            int passes = in.readInt();
            for (int p = 0; p < passes; p++) {
                List<List<Node>> pass = new ArrayList<List<Node>>();
                int layers = in.readInt();
                for (int t = 0; t < layers; t++) {
                    List<Node> layer = new ArrayList<Node>();
                    int count = in.readInt();
                    for (int i = 0; i < count; i++) {
                        Node n = new Node();
                        n.low = in.readDouble();
                        n.high = in.readDouble();
                        n.vy = in.readDouble();
                        int bits = in.readByte();
                        n.ground = (bits & 1) != 0;
                        n.alive = (bits & 2) != 0;
                        n.gait = bits >> 2;
                        n.tile = doubles(in, 4);
                        n.rows = doubles(in, f.directions.length / 4);
                        layer.add(n);
                    }
                    pass.add(layer);
                }
                f.passes.add(pass);
            }
        }
        return f;
    }

    private static void doubles(DataOutputStream out, double[] values) throws IOException {
        for (double v : values) out.writeDouble(v);
    }

    private static double[] doubles(DataInputStream in, int n) throws IOException {
        double[] out = new double[n];
        for (int i = 0; i < n; i++) out[i] = in.readDouble();
        return out;
    }
}
