package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class PressedBlocks {

    public static final int STONE_TICKS = 20;
    public static final int WOODEN_TICKS = 30;
    public static final int FOREVER = 1_000_000;
    private static final int OPEN = 4;
    private static final int TOP = 8;
    private static final int PRESSED = 8;
    private static final int HINGE = 1;
    private static final int DOOR_POWERED = 2;
    private static final int GATE_POWERED = 8;
    private static final double THICK = 0.1875;
    private static final double TALL = 1.5;
    private static final int[][] SIDES = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
    private static final int[][] HUNG_ON = {{0, 0, 1}, {0, 0, -1}, {1, 0, 0}, {-1, 0, 0}};
    private static final String[] FACING = {"north", "south", "west", "east"};
    private static final String[] GATE_FACING = {"south", "west", "north", "east"};
    private static final String[] DOOR_FACING = {"east", "south", "west", "north"};
    private static final String[] LEVER_FACING = {"down_x", "east", "west", "south", "north", "up_z", "up_x", "down_z"};
    private static final Set<String> NO_POWER_THROUGH = new HashSet<String>(Arrays.asList("tnt", "redstone_block", "farmland"));
    private static final Set<String> SOURCES = new HashSet<String>(Arrays.asList("redstone_block", "redstone_torch", "powered_repeater"));

    public final int[] button;
    public final int ticks;
    public final List<int[]> hatches;
    public final int delay;
    public final int after;
    private final boolean opens;
    private final List<int[]> loose;

    private PressedBlocks(int[] button, int ticks, int delay, boolean opens, List<int[]> hatches, List<int[]> loose) {
        this(button, ticks, delay, 0, opens, hatches, loose);
    }

    private PressedBlocks(int[] button, int ticks, int delay, int after, boolean opens, List<int[]> hatches, List<int[]> loose) {
        this.after = after;
        this.button = button;
        this.ticks = ticks;
        this.delay = delay;
        this.opens = opens;
        this.hatches = hatches;
        this.loose = loose;
    }

    public static List<PressedBlocks> find(FastWorld world, int[] low, int[] high) {
        return find(world, low, high, false);
    }

    public static List<PressedBlocks> findSwitches(FastWorld world, int[] low, int[] high) {
        List<PressedBlocks> out = find(world, low, high, true);
        out.removeIf(press -> !isButton(kind(world, press.button)) && !isLever(kind(world, press.button)));
        return out;
    }

    public static List<PressedBlocks> findReleases(FastWorld world, int[] low, int[] high) {
        List<PressedBlocks> out = new ArrayList<PressedBlocks>();
        for (int x = Math.max(low[0], world.minX()); x <= Math.min(high[0], world.maxX()); x++) {
            for (int y = Math.max(low[1], world.minY()); y <= Math.min(high[1], world.maxY()); y++) {
                for (int z = Math.max(low[2], world.minZ()); z <= Math.min(high[2], world.maxZ()); z++) {
                    int[] at = {x, y, z};
                    BlockKind k = kind(world, at);
                    PressedBlocks press = isButton(k) ? button(world, at, k) : null;
                    if (press != null && press.hatches.isEmpty() && press.staysOpen()) {
                        out.add(new PressedBlocks(at, FOREVER, press.ticks, press.ticks, false, press.loose, Collections.<int[]>emptyList()));
                    }
                }
            }
        }
        return out;
    }

    public static List<PressedBlocks> findByHand(FastWorld world, int[] low, int[] high) {
        List<PressedBlocks> out = findAll(world, low, high);
        out.removeIf(press -> !press.byHand());
        return out;
    }

    public static List<PressedBlocks> findAll(FastWorld world, int[] low, int[] high) {
        return find(world, low, high, true);
    }

    static List<PressedBlocks> findHeld(FastWorld world, int[] low, int[] high) {
        List<PressedBlocks> out = new ArrayList<PressedBlocks>();
        for (int x = Math.max(low[0], world.minX()); x <= Math.min(high[0], world.maxX()); x++) {
            for (int y = Math.max(low[1], world.minY()); y <= Math.min(high[1], world.maxY()); y++) {
                for (int z = Math.max(low[2], world.minZ()); z <= Math.min(high[2], world.maxZ()); z++) {
                    int[] at = {x, y, z};
                    BlockKind k = kind(world, at);
                    if (!isButton(k) || (k.meta & PRESSED) == 0) {
                        continue;
                    }
                    List<int[]> held = reached(world, at, buttonWall(k.meta));
                    if (held != null && !held.isEmpty()) {
                        out.add(new PressedBlocks(at, FOREVER, 0, false, held, Collections.<int[]>emptyList()));
                    }
                }
            }
        }
        return out;
    }

    private static List<PressedBlocks> find(FastWorld world, int[] low, int[] high, boolean all) {
        List<PressedBlocks> out = new ArrayList<PressedBlocks>();
        for (int x = Math.max(low[0], world.minX()); x <= Math.min(high[0], world.maxX()); x++) {
            for (int y = Math.max(low[1], world.minY()); y <= Math.min(high[1], world.maxY()); y++) {
                for (int z = Math.max(low[2], world.minZ()); z <= Math.min(high[2], world.maxZ()); z++) {
                    int[] at = {x, y, z};
                    BlockKind k = kind(world, at);
                    PressedBlocks found = isButton(k) ? button(world, at, k) : !all ? null : isLever(k) ? lever(world, at, k) : byHand(world, at, k);
                    if (found != null && !found.hatches.isEmpty()) {
                        out.add(found);
                    }
                }
            }
        }
        return out;
    }

    private static PressedBlocks button(FastWorld world, int[] at, BlockKind k) {
        List<int[]> reached = (k.meta & PRESSED) != 0 ? null : reached(world, at, buttonWall(k.meta));
        if (reached == null) {
            return null;
        }
        return new PressedBlocks(at, k.id.endsWith("stone_button") ? STONE_TICKS : WOODEN_TICKS, 1, true, standing(world, reached, false, at), standing(world, reached, true, at));
    }

    private static PressedBlocks lever(FastWorld world, int[] at, BlockKind k) {
        List<int[]> reached = reached(world, at, leverWall(k.meta));
        if (reached == null) {
            return null;
        }
        boolean opens = (k.meta & PRESSED) == 0;
        List<int[]> moving = standing(world, reached, !opens, at);
        if (!opens) {
            moving.removeIf(m -> !isTrapdoor(kind(world, m)) && !knowsPower(world, m));
        }
        return new PressedBlocks(at, FOREVER, 1, opens, moving, Collections.<int[]>emptyList());
    }

    private static PressedBlocks byHand(FastWorld world, int[] at, BlockKind k) {
        if (!isMoving(k) || name(k).startsWith("iron_")) {
            return null;
        }
        int[] moved = lower(world, at);
        return moved == null ? null : new PressedBlocks(at, FOREVER, 0, !isOpen(kind(world, moved)), Collections.singletonList(moved), Collections.<int[]>emptyList());
    }

    public static boolean isButton(BlockKind k) {
        return k != null && k.id.endsWith("_button");
    }

    public static boolean isLever(BlockKind k) {
        return k != null && name(k).equals("lever");
    }

    public static boolean isLever(String spec) {
        return id(spec).endsWith("lever");
    }

    public static boolean isHatch(String spec) {
        String id = id(spec);
        return id.endsWith("trapdoor") || id.endsWith("_door") || id.endsWith("fence_gate");
    }

    private static String id(String spec) {
        int states = spec.indexOf('[');
        return states < 0 ? spec : spec.substring(0, states);
    }

    private static boolean isTrapdoor(BlockKind k) {
        return k != null && k.id.endsWith("trapdoor");
    }

    private static boolean isDoor(BlockKind k) {
        return k != null && k.id.endsWith("_door");
    }

    private static boolean isGate(BlockKind k) {
        return k != null && k.id.endsWith("fence_gate");
    }

    private static boolean isMoving(BlockKind k) {
        return isTrapdoor(k) || isDoor(k) || isGate(k);
    }

    private static boolean isOpen(BlockKind k) {
        return (k.meta & OPEN) != 0;
    }

    private static String name(BlockKind k) {
        return k.id.startsWith("minecraft:") ? k.id.substring("minecraft:".length()) : k.id;
    }

    private static int[] plus(int[] at, int[] side) {
        return new int[]{at[0] + side[0], at[1] + side[1], at[2] + side[2]};
    }

    private static BlockKind kind(FastWorld world, int[] at) {
        return world.contains(at[0], at[1], at[2]) ? world.at(at[0], at[1], at[2]) : null;
    }

    private static int[] buttonWall(int meta) {
        switch (meta & 7) {
            case 0:
                return SIDES[1];
            case 1:
                return SIDES[4];
            case 2:
                return SIDES[5];
            case 3:
                return SIDES[2];
            case 4:
                return SIDES[3];
            default:
                return SIDES[0];
        }
    }

    private static int[] leverWall(int meta) {
        return (meta & 7) == 7 ? SIDES[1] : buttonWall(meta);
    }

    private static List<int[]> reached(FastWorld world, int[] at, int[] side) {
        int[] wall = plus(at, side);
        boolean carries = carries(kind(world, wall));
        if (!carries && (side != SIDES[0] || !hasTop(kind(world, wall)))) {
            return null;
        }
        Set<List<Integer>> seen = new HashSet<List<Integer>>();
        List<int[]> out = new ArrayList<int[]>();
        for (int[] from : new int[][]{at, wall}) {
            for (int[] step : SIDES) {
                int[] next = plus(from, step);
                if (!isMoving(kind(world, next))) {
                    continue;
                }
                int[] moved = lower(world, next);
                if (moved == null || breaks(world, moved)) {
                    return null;
                }
                if ((from == at || carries) && seen.add(Arrays.asList(moved[0], moved[1], moved[2]))) {
                    out.add(moved);
                }
            }
        }
        return out;
    }

    private static int[] lower(FastWorld world, int[] at) {
        BlockKind k = kind(world, at);
        if (!isDoor(k)) {
            return at;
        }
        int[] low = (k.meta & TOP) != 0 ? plus(at, SIDES[0]) : at;
        BlockKind a = kind(world, low);
        BlockKind b = kind(world, plus(low, SIDES[1]));
        boolean whole = a != null && b != null && a.id.equals(k.id) && b.id.equals(k.id) && (a.meta & TOP) == 0 && (b.meta & TOP) != 0;
        return whole ? low : null;
    }

    private static boolean breaks(FastWorld world, int[] at) {
        BlockKind k = kind(world, at);
        if (isGate(k)) {
            return false;
        }
        BlockKind holds = kind(world, plus(at, isDoor(k) ? SIDES[0] : HUNG_ON[k.meta & 3]));
        if (holds == null) {
            return false;
        }
        return isDoor(k) ? !hasTop(holds) : !isSolid(holds) && !name(holds).equals("glowstone") && !name(holds).endsWith("_slab") && !name(holds).endsWith("_slab2") && !name(holds).endsWith("_stairs");
    }

    private static boolean carries(BlockKind k) {
        return k == null || (k.has(BlockKind.FULL_SIDE) || name(k).equals("end_portal_frame")) && !NO_POWER_THROUGH.contains(name(k));
    }

    private static boolean isSolid(BlockKind k) {
        return carries(k) || name(k).equals("redstone_block");
    }

    private static boolean hasTop(BlockKind k) {
        if (isSolid(k)) {
            return true;
        }
        String name = name(k);
        if (name.endsWith("_stairs")) {
            return (k.meta & 4) != 0;
        }
        if (name.endsWith("_slab") || name.endsWith("_slab2")) {
            return (k.meta & 8) != 0;
        }
        return name.equals("hopper") || name.equals("snow_layer") && (k.meta & 7) == 6;
    }

    private static List<int[]> standing(FastWorld world, List<int[]> reached, boolean open, int[] except) {
        List<int[]> out = new ArrayList<int[]>();
        for (int[] at : reached) {
            if (isOpen(kind(world, at)) == open && !(open ? fed(world, at, except) : knowsPower(world, at))) {
                out.add(at);
            }
        }
        return out;
    }

    private static boolean knowsPower(FastWorld world, int[] at) {
        BlockKind k = kind(world, at);
        return isGate(k) ? (k.meta & GATE_POWERED) != 0 : isDoor(k) && (kind(world, plus(at, SIDES[1])).meta & DOOR_POWERED) != 0;
    }

    private static boolean fed(FastWorld world, int[] at, int[] except) {
        if (isDoor(kind(world, at)) && fed(world, plus(at, SIDES[1]), except)) {
            return true;
        }
        for (int[] side : SIDES) {
            int[] next = plus(at, side);
            BlockKind k = kind(world, next);
            if (k == null || Arrays.equals(next, except)) {
                continue;
            }
            if (SOURCES.contains(name(k)) || (isLever(k) || isButton(k)) && (k.meta & PRESSED) != 0 || name(k).equals("redstone_wire") && k.meta > 0) {
                return true;
            }
        }
        return false;
    }

    public FastWorld opened(FastWorld world) {
        return moved(world, hatches, opens);
    }

    static FastWorld turned(FastWorld world, int[] at) {
        BlockKind k = kind(world, at);
        return k == null ? world : moved(world, Collections.singletonList(at), !isOpen(k));
    }

    private static FastWorld moved(FastWorld world, List<int[]> which, boolean open) {
        FastWorld out = world.copy();
        for (int[] at : which) {
            BlockKind k = kind(world, at);
            if (!isMoving(k) || isOpen(k) == open) {
                continue;
            }
            int[] up = plus(at, SIDES[1]);
            BlockKind top = isDoor(k) ? kind(world, up) : null;
            double[] box = box(k, top != null && (top.meta & HINGE) != 0, open);
            out.set(at[0], at[1], at[2], BlockKind.of(k.id, k.meta ^ OPEN, k.slipperiness, box));
            if (isDoor(top)) {
                out.set(up[0], up[1], up[2], BlockKind.of(top.id, top.meta, top.slipperiness, box));
            }
        }
        return out;
    }

    static double[] box(BlockKind k, boolean hinge, boolean open) {
        if (isGate(k)) {
            return open ? new double[0] : (k.meta & 1) == 0 ? new double[]{0.0, 0.0, 0.375, 1.0, TALL, 0.625} : new double[]{0.375, 0.0, 0.0, 0.625, TALL, 1.0};
        }
        if (isDoor(k)) {
            return side((k.meta + (!open ? 0 : hinge ? 3 : 1)) & 3);
        }
        if (open) {
            return side(new int[]{3, 1, 2, 0}[k.meta & 3]);
        }
        return (k.meta & TOP) != 0 ? new double[]{0.0, 1.0 - THICK, 0.0, 1.0, 1.0, 1.0} : new double[]{0.0, 0.0, 0.0, 1.0, THICK, 1.0};
    }

    private static double[] side(int which) {
        switch (which) {
            case 0:
                return new double[]{0.0, 0.0, 0.0, THICK, 1.0, 1.0};
            case 1:
                return new double[]{0.0, 0.0, 0.0, 1.0, 1.0, THICK};
            case 2:
                return new double[]{1.0 - THICK, 0.0, 0.0, 1.0, 1.0, 1.0};
            default:
                return new double[]{0.0, 0.0, 1.0 - THICK, 1.0, 1.0, 1.0};
        }
    }

    public static String spec(BlockKind k, boolean open) {
        String id = k.id.startsWith("minecraft:") ? k.id : "minecraft:" + k.id;
        if (isGate(k)) {
            return id + "[facing=" + GATE_FACING[k.meta & 3] + ",open=" + open + "]";
        }
        if (isDoor(k)) {
            return id + "[facing=" + DOOR_FACING[k.meta & 3] + ",half=lower,open=" + open + "]";
        }
        return id + "[facing=" + FACING[k.meta & 3] + ",half=" + ((k.meta & TOP) != 0 ? "top" : "bottom") + ",open=" + open + "]";
    }

    public static String leverSpec(BlockKind k, boolean powered) {
        String id = k.id.startsWith("minecraft:") ? k.id : "minecraft:" + k.id;
        return id + "[facing=" + LEVER_FACING[k.meta & 7] + ",powered=" + powered + "]";
    }

    public boolean opens() {
        return opens;
    }

    public boolean stays() {
        return ticks == FOREVER;
    }

    public boolean byHand() {
        return delay == 0 && stays();
    }

    public List<int[]> closedLater() {
        return Collections.unmodifiableList(loose);
    }

    public boolean staysOpen() {
        return !loose.isEmpty();
    }

    public FastWorld[] flicked(FastWorld[] after) {
        FastWorld[] out = after.clone();
        for (int t = 0; t < out.length; t++) {
            BlockKind k = kind(after[t], button);
            if (!isLever(k)) {
                continue;
            }
            if (t > 0 && after[t] == after[t - 1]) {
                out[t] = out[t - 1];
                continue;
            }
            out[t] = after[t].copy();
            out[t].set(button[0], button[1], button[2], BlockKind.of(k.id, k.meta ^ PRESSED, k.slipperiness, k.boxes));
        }
        return out;
    }

    public FastWorld[] openFrom(FastWorld[] before, int tick) {
        return timeline(before, tick + after, before.length);
    }

    public FastWorld[] timeline(FastWorld[] before, int click) {
        return timeline(before, click + after, click + ticks);
    }

    public FastWorld[] openFor(FastWorld[] before, int left) {
        return timeline(before, 0, left);
    }

    public FastWorld[] live(FastWorld[] before, int click) {
        return timeline(before, click + delay, click + ticks);
    }

    private FastWorld[] timeline(FastWorld[] before, int first, int end) {
        FastWorld[] out = before.clone();
        FastWorld from = null;
        FastWorld now = null;
        for (int t = Math.max(0, first); t < out.length && (t < end || !loose.isEmpty()); t++) {
            if (before[t] != from || t == end) {
                from = before[t];
                now = t < end ? opened(from) : moved(from, loose, false);
            }
            out[t] = now;
        }
        return out;
    }
}
