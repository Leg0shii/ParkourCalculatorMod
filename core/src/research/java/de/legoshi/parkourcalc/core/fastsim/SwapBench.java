package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.ContactSwap;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;

final class SwapBench {

    private SwapBench() {
    }

    static RouteBenchSuite.Result run(final RouteBenchSuite.Problem p, final long budget) throws Exception {
        final RouteBenchSuite.Result res = new RouteBenchSuite.Result();
        List<String> lines = Files.readAllLines(Paths.get(System.getProperty("pkc.swap.route").replace("{label}", p.label)), StandardCharsets.UTF_8);
        int[] keys = new int[lines.size()];
        float[] yaws = new float[lines.size()];
        for (int i = 0; i < keys.length; i++) {
            int gap = lines.get(i).indexOf(' ');
            keys[i] = keys(lines.get(i).substring(0, gap));
            yaws[i] = Float.parseFloat(lines.get(i).substring(gap + 1));
        }
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        FastWorld w0 = p.timeline != null ? p.timeline[0] : p.world;
        if (Boolean.getBoolean("pkc.swap.show")) {
            show("ours", w0, p.timeline, start, keys, yaws);
            FastSimulator sim = p.newSim();
            sim.restoreCheckpoint(p.start);
            int n = Math.max(0, p.target);
            int[] k = new int[n];
            float[] y = new float[n];
            for (int i = 0; i < n; i++) {
                InputRow row = p.reference.get(i);
                StringBuilder names = new StringBuilder();
                for (InputRow.Key key : InputRow.Key.values()) {
                    if (row.isKeyActive(key)) names.append(key.name()).append('+');
                }
                k[i] = keys(names.toString());
                if (p.patches != null) sim.setBlockPatches(p.patches.at(p.startRow + i));
                sim.applyInput(row);
                y[i] = sim.player().yaw;
                sim.tick();
            }
            show("hand", w0, p.timeline, start, k, y);
            if (System.getProperty("pkc.swap.hand") != null) save(Paths.get(System.getProperty("pkc.swap.hand").replace("{label}", p.label)), k, y);
        }
        final long t0 = System.nanoTime();
        final StringBuilder steps = new StringBuilder();
        ContactSwap.Config c = new ContactSwap.Config();
        c.threads = Integer.getInteger("pkc.probe.threads", 2);
        c.maxWork = Long.getLong("pkc.swap.work", c.maxWork);
        c.firstWork = Long.getLong("pkc.swap.first", c.firstWork);
        c.longest = Integer.getInteger("pkc.swap.longest", c.longest);
        c.cancelled = () -> System.nanoTime() - t0 > budget;
        c.onRoute = (k, y) -> steps.append(String.format(Locale.ROOT, " %d at %.1f s", k.length, (System.nanoTime() - t0) / 1e9));
        String more = System.getProperty("pkc.swap.more");
        if (more != null) {
            final java.util.concurrent.atomic.AtomicBoolean told = new java.util.concurrent.atomic.AtomicBoolean();
            c.routes = swap -> {
                if (!told.compareAndSet(false, true)) return;
                for (String path : more.split(",")) {
                    try {
                        List<String> text = Files.readAllLines(Paths.get(path), StandardCharsets.UTF_8);
                        int[] k = new int[text.size()];
                        float[] y = new float[text.size()];
                        for (int i = 0; i < k.length; i++) {
                            int gap = text.get(i).indexOf(' ');
                            k[i] = keys(text.get(i).substring(0, gap));
                            y[i] = Float.parseFloat(text.get(i).substring(gap + 1));
                        }
                        swap.add(k, y);
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }
            };
        }
        ContactSwap.Result hit = new ContactSwap(w0, p.timeline, start, p.goal, c).improve(keys, yaws);
        res.total = (System.nanoTime() - t0) / 1e9;
        res.rows = new WaveRoute(w0, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline).rows(hit.keys, hit.yaws);
        res.found = res.rows != null;
        res.ticks = hit.keys.length;
        res.valid = res.found && p.replays(res.rows);
        res.note = String.format(Locale.ROOT, "from %d to %d%s work %.1fM sims %.1fM%s", keys.length, hit.keys.length, steps, hit.work / 1e6, hit.sims / 1e6,
                Boolean.getBoolean("pkc.swap.note") ? " " + hit.note : "");
        String out = System.getProperty("pkc.swap.out");
        if (out != null && res.valid && hit.keys.length < keys.length) {
            save(Paths.get(out.replace("{label}", p.label) + "." + hit.keys.length), hit.keys, hit.yaws);
        }
        return res;
    }

    private static void show(String name, FastWorld world, FastWorld[] timeline, FastPlayer start, int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = start.copy();
        StringBuilder out = new StringBuilder("SHOW " + name + " " + keys.length + ":");
        boolean ground = p.onGround;
        boolean held = false;
        boolean wet = false;
        for (int i = 0; i <= keys.length; i++) {
            boolean holds = p.collidedHorizontally && (p.medium & Movement189.MEDIUM_LADDER) != 0;
            if (i == 0 || i == keys.length || p.onGround != ground || holds != held || p.inWater != wet) {
                out.append(String.format(Locale.ROOT, " %d%s(%.2f %.3f %.2f)", i, p.inWater ? "w" : p.onGround ? "G" : holds ? "L" : "a", p.posX, p.posY, p.posZ));
            }
            ground = p.onGround;
            held = holds;
            wet = p.inWater;
            if (Boolean.getBoolean("pkc.swap.trace")) {
                System.out.println(String.format(Locale.ROOT, "TRACE %s %d (%.4f %.4f %.4f) v (%.4f %.4f %.4f) ground %b hit %b medium %d wet %b keys %s", name, i, p.posX, p.posY, p.posZ,
                        p.motionX, p.motionY, p.motionZ, p.onGround, p.collidedHorizontally, p.medium, p.inWater, i < keys.length ? Integer.toBinaryString(keys[i]) + " " + yaws[i] : ""));
            }
            if (i < keys.length) {
                p.yaw = yaws[i];
                movement.world(timeline == null ? world : timeline[Math.min(i, timeline.length - 1)]);
                movement.tick(p, keys[i]);
            }
        }
        System.out.println(out);
    }

    static void save(Path path, int[] keys, float[] yaws) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < keys.length; i++) {
            text.append(name(keys[i], FastMovement.W, "W")).append(name(keys[i], FastMovement.A, "A")).append(name(keys[i], FastMovement.S, "S"))
                    .append(name(keys[i], FastMovement.D, "D")).append(name(keys[i], FastMovement.SPRINT, "SPRINT"))
                    .append(name(keys[i], FastMovement.SNEAK, "SNEAK")).append(name(keys[i], FastMovement.JUMP, "JUMP"))
                    .append(' ').append(yaws[i]).append('\n');
        }
        try {
            Files.write(path, text.toString().getBytes(StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static String name(int keys, int key, String name) {
        return (keys & key) != 0 ? name + "+" : "";
    }

    static int keys(String names) {
        int out = 0;
        for (String name : names.split("\\+")) {
            out |= name.equals("W") ? FastMovement.W : name.equals("A") ? FastMovement.A : name.equals("S") ? FastMovement.S
                    : name.equals("D") ? FastMovement.D : name.equals("SPRINT") ? FastMovement.SPRINT : name.equals("SNEAK") ? FastMovement.SNEAK
                    : name.equals("JUMP") ? FastMovement.JUMP : 0;
        }
        return out;
    }
}
