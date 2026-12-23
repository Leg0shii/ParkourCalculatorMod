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
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigInteger;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

final class ExactRivalParts {

    private static final int VERSION = 7;
    private static final int BESIDE = 3;

    static final class Part {
        final List<List<ProofSearch.Entry>> kept;
        final long used;
        final int depth;
        final String name;
        final double share;
        int asked = Integer.MAX_VALUE;
        int silent;
        int same;
        double coarse = Double.POSITIVE_INFINITY;
        int level;
        int at = -1;
        ExactLearn learned;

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
    boolean rounded;
    ExactWorldsModes modes;

    final List<String> history = new ArrayList<String>();

    private ExactRivalParts() {
    }

    static ExactRivalParts of(List<Part> open, double closed, int refused, int runs, boolean rounded, List<String> history) {
        ExactRivalParts out = new ExactRivalParts();
        out.open.addAll(open);
        out.closed = closed;
        out.refused = refused;
        out.runs = runs;
        out.rounded = rounded;
        out.history.addAll(history);
        return out;
    }

    static String question(ExactCase problem) {
        try {
            StringBuilder start = new StringBuilder();
            for (Field f : FastPlayer.class.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !f.getType().isPrimitive()) continue;
                f.setAccessible(true);
                start.append(f.getName()).append('=').append(f.get(problem.start)).append(' ');
            }
            ProofSearch.Goal g = problem.goal;
            if (ExactStart.top != null) start.append(ExactStart.top.mark()).append(' ');
            return start + "to " + g.minX + " " + g.maxX + " " + g.minZ + " " + g.maxZ + " " + g.y + " " + g.tolerance + " in " + problem.horizon + " region " + Arrays.toString(problem.region) + " worlds " + problem.worlds.size() + " " + blocks(problem, problem.region, problem.horizon) + (problem.modes == null ? "" : " presses " + problem.modes.describe());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String blocks(ExactCase problem, double[] region, int ticks) {
        try {
            MessageDigest sum = MessageDigest.getInstance("SHA-1");
            for (FastWorld w : problem.worlds) for (String line : around(w, region)) put(sum, line);
            if (problem.timeline != null) for (int t = 0; t < Math.min(problem.timeline.length, ticks + 1); t++) put(sum, "" + problem.worlds.indexOf(problem.timeline[t]));
            return text(sum);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String program() {
        try {
            MessageDigest sum = MessageDigest.getInstance("SHA-1");
            String folder = ExactRivalParts.class.getPackage().getName().replace('.', '/') + "/";
            File from = new File(ExactRivalParts.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (from.isDirectory()) {
                File[] all = new File(from, folder).listFiles((dir, name) -> name.endsWith(".class"));
                Arrays.sort(all);
                for (File f : all) {
                    put(sum, f.getName());
                    sum.update(Files.readAllBytes(f.toPath()));
                }
            } else {
                try (JarFile jar = new JarFile(from)) {
                    TreeSet<String> names = new TreeSet<String>();
                    for (JarEntry e : Collections.list(jar.entries())) if (e.getName().startsWith(folder) && e.getName().endsWith(".class")) names.add(e.getName());
                    for (String name : names) {
                        put(sum, name + " " + jar.getJarEntry(name).getCrc() + " " + jar.getJarEntry(name).getSize());
                    }
                }
            }
            StringBuilder out = new StringBuilder(text(sum));
            for (String key : new TreeSet<String>(System.getProperties().stringPropertyNames())) {
                if (!key.startsWith("pkc.") || key.startsWith("pkc.probe.") || key.startsWith("pkc.suite.")) continue;
                if (key.startsWith("pkc.proof.waist") || key.endsWith(".threads") || key.endsWith(".seconds") || key.equals("pkc.rival.all")) continue;
                out.append(' ').append(key).append('=').append(System.getProperty(key));
            }
            return out.toString();
        } catch (GeneralSecurityException | IOException | URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String> around(FastWorld w, double[] region) {
        int[] low = {w.minX(), w.minY(), w.minZ()};
        int[] high = {w.maxX(), w.maxY(), w.maxZ()};
        for (int i = 0; i < 3 && region != null; i++) {
            low[i] = Math.max(low[i], (int) Math.floor(region[i]) - BESIDE);
            high[i] = Math.min(high[i], (int) Math.floor(region[i + 3]) + BESIDE);
        }
        return w.dump(low[0], low[1], low[2], high[0], high[1], high[2]);
    }

    private static void put(MessageDigest sum, String text) {
        sum.update(text.getBytes(StandardCharsets.UTF_8));
        sum.update((byte) 0);
    }

    private static String text(MessageDigest sum) {
        return String.format("%040x", new BigInteger(1, sum.digest()));
    }

    void save(File to, String question, ExactSetShape shape) throws IOException {
        File next = new File(to.getPath() + ".next");
        write(Files.newOutputStream(next.toPath()), question, shape);
        Files.move(next.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    static Part again(Part part, String question, ExactSetShape shape) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        of(Collections.singletonList(part), 0.0, 0, 0, false, Collections.<String>emptyList()).write(bytes, question, shape);
        Part out = read(new ByteArrayInputStream(bytes.toByteArray()), "memory", question, shape, null).open.get(0);
        out.learned = part.learned;
        return out;
    }

    static void saveLead(File to, List<List<ProofSearch.Entry>> layers, boolean rounded, String question, ExactSetShape shape) throws IOException {
        List<List<ProofSearch.Entry>> kept = new ArrayList<List<ProofSearch.Entry>>();
        for (List<ProofSearch.Entry> layer : layers) {
            List<ProofSearch.Entry> alive = new ArrayList<ProofSearch.Entry>();
            for (ProofSearch.Entry e : layer) if (e.alive) alive.add(e);
            kept.add(alive);
        }
        List<Part> one = Collections.singletonList(new Part(kept, 0L, 0, "lead", 1.0));
        of(one, 0.0, 0, 0, rounded, Collections.<String>emptyList()).save(to, question, shape);
    }

    static ProofTrail lead(File from, ExactCase problem, ExactSetShape shape) throws IOException {
        String question = question(problem);
        String start = question.substring(0, question.indexOf(" to ") + 1);
        String stored;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(from.toPath()))))) {
            in.readInt();
            stored = in.readUTF();
        }
        String[] sides = stored.substring(stored.indexOf(" region [") + 9, stored.indexOf("] worlds ")).split(", ");
        double[] region = new double[sides.length];
        for (int i = 0; i < region.length; i++) region[i] = Double.parseDouble(sides[i]);
        int ticks = Integer.parseInt(stored.substring(stored.lastIndexOf(" in ", stored.indexOf(" region [")) + 4, stored.indexOf(" region [")));
        if (ticks > problem.horizon || !stored.startsWith(start) || !stored.endsWith(" " + blocks(problem, region, ticks))) throw new IOException("the lead " + from + " belongs to another start or other blocks: " + stored + " here " + question);
        if (problem.modes != null) throw new IOException("a lead knows no buttons");
        ExactRivalParts all = load(from, stored, shape, null);
        ProofTrail out = new ProofTrail(all.open.get(0).kept, true);
        out.rounded = all.rounded;
        out.last = all.open.get(0).kept.size() - 1;
        return out;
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
            out.writeBoolean(rounded);
            out.writeInt(history.size());
            for (String line : history) out.writeUTF(line);
            List<List<Integer>> turned = modes == null ? Collections.<List<Integer>>emptyList() : modes.turned();
            out.writeInt(modes == null ? 0 : modes.width);
            out.writeInt(turned.size());
            for (List<Integer> set : turned) {
                out.writeInt(set.size());
                for (int hand : set) out.writeInt(hand);
            }
            IdentityHashMap<ProofSearch.Entry, Integer> ids = new IdentityHashMap<ProofSearch.Entry, Integer>();
            List<ProofSearch.Entry> places = new ArrayList<ProofSearch.Entry>();
            for (Part p : open) for (List<ProofSearch.Entry> layer : p.kept) for (ProofSearch.Entry e : layer) {
                if (ids.putIfAbsent(e, places.size()) == null) places.add(e);
            }
            out.writeInt(places.size());
            for (ProofSearch.Entry e : places) write(out, e, shape);
            out.writeInt(open.size());
            for (Part p : open) {
                out.writeLong(p.used);
                out.writeInt(p.depth);
                out.writeUTF(p.name);
                out.writeDouble(p.share);
                out.writeInt(p.asked);
                out.writeInt(p.silent);
                out.writeInt(p.same);
                out.writeDouble(p.coarse);
                out.writeInt(p.level);
                out.writeInt(p.at);
                out.writeInt(p.kept.size());
                for (List<ProofSearch.Entry> layer : p.kept) {
                    out.writeInt(layer.size());
                    for (ProofSearch.Entry e : layer) out.writeInt(ids.get(e));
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
        out.writeBoolean(e.shape != null);
        if (e.shape != null) e.shape.write(out);
        for (int p = 0; p < shape.angles; p++) {
            for (int k = 0; k < shape.count; k++) out.writeDouble(n.set.support(shape.px[p], shape.pz[p], shape.leads[k]));
            out.writeDouble(n.set.supportSpeed(shape.px[p], shape.pz[p]));
        }
    }

    static ExactRivalParts load(File from, String question, ExactSetShape shape, ExactWorldsModes modes) throws IOException {
        return read(Files.newInputStream(from.toPath()), from.getPath(), question, shape, modes);
    }

    private static ExactRivalParts read(InputStream bytes, String from, String question, ExactSetShape shape, ExactWorldsModes modes) throws IOException {
        ExactRivalParts out = new ExactRivalParts();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(bytes)))) {
            if (in.readInt() != VERSION) throw new IOException("other version of the parts file " + from);
            String stored = in.readUTF();
            if (!stored.equals(question)) throw new IOException("the parts file " + from + " belongs to another question: " + stored + " here " + question);
            boolean same = in.readInt() == shape.angles && in.readInt() == shape.count;
            for (int k = 0; same && k < shape.count; k++) same = in.readDouble() == shape.leads[k];
            if (!same) throw new IOException("the parts file " + from + " has sets of another shape");
            out.closed = in.readDouble();
            out.refused = in.readInt();
            out.runs = in.readInt();
            out.rounded = in.readBoolean();
            int lines = in.readInt();
            for (int i = 0; i < lines; i++) out.history.add(in.readUTF());
            List<List<Integer>> turned = new ArrayList<List<Integer>>();
            int width = in.readInt();
            if (modes != null) modes.width = width;
            int sets = in.readInt();
            for (int i = 0; i < sets; i++) {
                List<Integer> set = new ArrayList<Integer>();
                int hands = in.readInt();
                for (int k = 0; k < hands; k++) set.add(in.readInt());
                turned.add(set);
            }
            ProofSearch.Entry[] places = new ProofSearch.Entry[in.readInt()];
            for (int i = 0; i < places.length; i++) places[i] = read(in, shape, turned, modes);
            int parts = in.readInt();
            for (int i = 0; i < parts; i++) {
                long used = in.readLong();
                int depth = in.readInt();
                String name = in.readUTF();
                double share = in.readDouble();
                int asked = in.readInt();
                int silent = in.readInt();
                int alike = in.readInt();
                double coarse = in.readDouble();
                int level = in.readInt();
                int at = in.readInt();
                int layers = in.readInt();
                List<List<ProofSearch.Entry>> kept = new ArrayList<List<ProofSearch.Entry>>();
                for (int t = 0; t < layers; t++) {
                    int size = in.readInt();
                    List<ProofSearch.Entry> layer = new ArrayList<ProofSearch.Entry>();
                    for (int k = 0; k < size; k++) layer.add(places[in.readInt()]);
                    kept.add(layer);
                }
                Part part = new Part(kept, used, depth, name, share);
                part.asked = asked;
                part.silent = silent;
                part.same = alike;
                part.coarse = coarse;
                part.level = level;
                part.at = at;
                out.open.add(part);
            }
        }
        return out;
    }

    private static ProofSearch.Entry read(DataInputStream in, ExactSetShape shape, List<List<Integer>> turned, ExactWorldsModes modes) throws IOException {
        int tick = in.readInt();
        double y = in.readDouble();
        double vy = in.readDouble();
        double low = in.readDouble();
        double high = in.readDouble();
        boolean ground = in.readBoolean();
        int cellX = in.readInt();
        int cellZ = in.readInt();
        int gait = modes == null ? in.readInt() : modes.renamed(in.readInt(), turned);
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
        ExactHeights heights = in.readBoolean() ? ExactHeights.read(in) : null;
        double[] h = new double[shape.angles * shape.width];
        for (int p = 0; p < shape.angles; p++) {
            for (int k = 0; k < shape.count; k++) h[p * shape.width + k] = in.readDouble();
            h[p * shape.width + shape.speed] = in.readDouble();
        }
        ProofNode node = new ProofNode(tick, y, vy, ground, cellX, cellZ, gait, new ProofSet(shape, h).paired(), tile);
        ProofSearch.Entry e = new ProofSearch.Entry(node, null, 0, low, high);
        e.hit = hit;
        e.shape = heights;
        e.alive = true;
        return e;
    }
}
