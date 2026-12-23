package de.legoshi.parkourcalc.core.fastsim;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

final class ExactRivalParts {

    private static final int VERSION = 1;

    static final class Part {
        final List<List<ProofSearch.Entry>> kept;
        final long used;
        final int depth;
        final String name;
        final double share;

        Part(List<List<ProofSearch.Entry>> kept, long used, int depth, String name, double share) {
            this.kept = kept;
            this.used = used;
            this.depth = depth;
            this.name = name;
            this.share = share;
        }
    }

    final List<Part> open = new ArrayList<Part>();
    double closed;
    int refused;
    int runs;

    private ExactRivalParts() {
    }

    static ExactRivalParts of(List<Part> open, double closed, int refused, int runs) {
        ExactRivalParts out = new ExactRivalParts();
        out.open.addAll(open);
        out.closed = closed;
        out.refused = refused;
        out.runs = runs;
        return out;
    }

    static boolean fits(List<Part> parts) {
        for (Part p : parts) for (List<ProofSearch.Entry> layer : p.kept) for (ProofSearch.Entry e : layer) if (e.shape != null) return false;
        return true;
    }

    void save(File to, String question, ExactSetShape shape) throws IOException {
        File next = new File(to.getPath() + ".next");
        write(Files.newOutputStream(next.toPath()), question, shape);
        Files.move(next.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    static Part again(Part part, String question, ExactSetShape shape) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        of(Collections.singletonList(part), 0.0, 0, 0).write(bytes, question, shape);
        return read(new ByteArrayInputStream(bytes.toByteArray()), "memory", question, shape).open.get(0);
    }

    private void write(OutputStream to, String question, ExactSetShape shape) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(to)))) {
            out.writeInt(VERSION);
            out.writeUTF(question);
            out.writeInt(shape.angles);
            out.writeInt(shape.count);
            for (int k = 0; k < shape.count; k++) out.writeDouble(shape.leads[k]);
            out.writeDouble(closed);
            out.writeInt(refused);
            out.writeInt(runs);
            out.writeInt(open.size());
            for (Part p : open) {
                out.writeLong(p.used);
                out.writeInt(p.depth);
                out.writeUTF(p.name);
                out.writeDouble(p.share);
                out.writeInt(p.kept.size());
                for (List<ProofSearch.Entry> layer : p.kept) {
                    out.writeInt(layer.size());
                    for (ProofSearch.Entry e : layer) write(out, e, shape);
                }
            }
        }
    }

    private static void write(DataOutputStream out, ProofSearch.Entry e, ExactSetShape shape) throws IOException {
        ProofNode n = e.node;
        out.writeInt(n.tick);
        out.writeDouble(n.y);
        out.writeDouble(n.vy);
        out.writeDouble(e.low);
        out.writeDouble(e.high);
        out.writeBoolean(n.ground);
        out.writeInt(n.cellX);
        out.writeInt(n.cellZ);
        out.writeInt(n.gait);
        out.writeBoolean(e.hit);
        out.writeBoolean(n.tile != null);
        if (n.tile != null) {
            out.writeInt(n.tile.id);
            out.writeDouble(n.tile.x0);
            out.writeDouble(n.tile.x1);
            out.writeDouble(n.tile.z0);
            out.writeDouble(n.tile.z1);
        }
        for (int p = 0; p < shape.angles; p++) {
            for (int k = 0; k < shape.count; k++) out.writeDouble(n.set.support(shape.px[p], shape.pz[p], shape.leads[k]));
            out.writeDouble(n.set.supportSpeed(shape.px[p], shape.pz[p]));
        }
    }

    static ExactRivalParts load(File from, String question, ExactSetShape shape) throws IOException {
        return read(Files.newInputStream(from.toPath()), from.getPath(), question, shape);
    }

    private static ExactRivalParts read(InputStream bytes, String from, String question, ExactSetShape shape) throws IOException {
        ExactRivalParts out = new ExactRivalParts();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(bytes)))) {
            if (in.readInt() != VERSION) throw new IOException("other version of the parts file " + from);
            String asked = in.readUTF();
            if (!asked.equals(question)) throw new IOException("the parts file " + from + " belongs to another question: " + asked + " here " + question);
            boolean same = in.readInt() == shape.angles && in.readInt() == shape.count;
            for (int k = 0; same && k < shape.count; k++) same = in.readDouble() == shape.leads[k];
            if (!same) throw new IOException("the parts file " + from + " has sets of another shape");
            out.closed = in.readDouble();
            out.refused = in.readInt();
            out.runs = in.readInt();
            int parts = in.readInt();
            for (int i = 0; i < parts; i++) {
                long used = in.readLong();
                int depth = in.readInt();
                String name = in.readUTF();
                double share = in.readDouble();
                int layers = in.readInt();
                List<List<ProofSearch.Entry>> kept = new ArrayList<List<ProofSearch.Entry>>();
                for (int t = 0; t < layers; t++) {
                    int size = in.readInt();
                    List<ProofSearch.Entry> layer = new ArrayList<ProofSearch.Entry>();
                    for (int k = 0; k < size; k++) layer.add(read(in, shape));
                    kept.add(layer);
                }
                out.open.add(new Part(kept, used, depth, name, share));
            }
        }
        return out;
    }

    private static ProofSearch.Entry read(DataInputStream in, ExactSetShape shape) throws IOException {
        int tick = in.readInt();
        double y = in.readDouble();
        double vy = in.readDouble();
        double low = in.readDouble();
        double high = in.readDouble();
        boolean ground = in.readBoolean();
        int cellX = in.readInt();
        int cellZ = in.readInt();
        int gait = in.readInt();
        boolean hit = in.readBoolean();
        ProofTiles.Tile tile = null;
        if (in.readBoolean()) {
            int id = in.readInt();
            double x0 = in.readDouble();
            double x1 = in.readDouble();
            double z0 = in.readDouble();
            double z1 = in.readDouble();
            tile = new ProofTiles.Tile(id, x0, x1, z0, z1);
        }
        double[] h = new double[shape.angles * shape.width];
        for (int p = 0; p < shape.angles; p++) {
            for (int k = 0; k < shape.count; k++) h[p * shape.width + k] = in.readDouble();
            h[p * shape.width + shape.speed] = in.readDouble();
        }
        ProofNode node = new ProofNode(tick, y, vy, ground, cellX, cellZ, gait, new ProofSet(shape, h).paired(), tile);
        ProofSearch.Entry e = new ProofSearch.Entry(node, null, 0, low, high);
        e.hit = hit;
        e.alive = true;
        return e;
    }
}
