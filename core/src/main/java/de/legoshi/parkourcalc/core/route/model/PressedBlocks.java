package de.legoshi.parkourcalc.core.route.model;

import de.legoshi.parkourcalc.core.sim.BlockOverride;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.stream.Collectors;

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
    private static final double ON_WALL = 0.38;
    private static final List<String> ATTACHED = Arrays.asList("torch", "ladder", "trapdoor", "vine", "_sign", "banner", "rail", "wire", "repeater", "comparator", "hook", "plate", "carpet", "snow_layer", "cocoa", "door", "cactus", "sand", "gravel");
    static final int[][] SIDES = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
    private static final int[][] WALLS = {SIDES[1], SIDES[4], SIDES[5], SIDES[2], SIDES[3], SIDES[0], SIDES[0], SIDES[0]};
    private static final int[][] HUNG_ON = {{0, 0, 1}, {0, 0, -1}, {1, 0, 0}, {-1, 0, 0}};
    private static final String[] FACING = {"north", "south", "west", "east"};
    private static final String[] GATE_FACING = {"south", "west", "north", "east"};
    private static final String[] DOOR_FACING = {"east", "south", "west", "north"};
    private static final String[] LEVER_FACING = {"down_x", "east", "west", "south", "north", "up_z", "up_x", "down_z"};
    private static final Set<String> NO_POWER_THROUGH = new HashSet<String>(Arrays.asList("tnt", "redstone_block", "farmland"));
    private static final Set<String> SOURCES = new HashSet<String>(Arrays.asList("redstone_block", "redstone_torch", "powered_repeater"));

    private static final List<int[]> NOTHING = Collections.emptyList();

    public final int[] button;
    public final int ticks;
    public final List<int[]> hatches;
    public final List<PistonMove> pistons;
    public final List<ButtonHint> hints;
    public final int delay;
    public final int after;
    private final boolean opens;
    private final List<int[]> loose;

    private PressedBlocks(int[] button, int ticks, int delay, int after, boolean opens, List<int[]> hatches, List<int[]> loose, List<PistonMove> pistons) {
        this(button, ticks, delay, after, opens, hatches, loose, pistons, Collections.<ButtonHint>emptyList());
    }

    private PressedBlocks(int[] button, int ticks, int delay, int after, boolean opens, List<int[]> hatches, List<int[]> loose, List<PistonMove> pistons, List<ButtonHint> hints) {
        this.after = after;
        this.button = button;
        this.ticks = ticks;
        this.delay = delay;
        this.opens = opens;
        this.hatches = hatches;
        this.loose = loose;
        this.pistons = pistons;
        this.hints = hints;
    }

    public static List<PressedBlocks> findSwitches(FastWorld world, int[] low, int[] high) {
        return find(world, low, high, press -> isButton(kind(world, press.button)) || isLever(kind(world, press.button)));
    }

    public static List<PressedBlocks> findByHand(FastWorld world, int[] low, int[] high) {
        return find(world, low, high, PressedBlocks::byHand);
    }

    private static List<PressedBlocks> find(FastWorld world, int[] low, int[] high, Predicate<PressedBlocks> wanted) {
        List<PressedBlocks> out = each(world, low, high, (at, k) -> isButton(k) ? button(world, at, k) : isLever(k) ? lever(world, at, k) : byHand(world, at, k));
        out.removeIf(press -> press.moved().isEmpty() || !wanted.test(press));
        return out;
    }

    public static List<PressedBlocks> findReleases(FastWorld world, int[] low, int[] high) {
        List<PressedBlocks> out = each(world, low, high, (at, k) -> isButton(k) ? button(world, at, k) : null);
        out.removeIf(press -> !press.moved().isEmpty() || !press.staysOpen());
        out.replaceAll(press -> new PressedBlocks(press.button, FOREVER, press.ticks, press.ticks, false, press.loose, NOTHING, Collections.emptyList()));
        return out;
    }

    public static List<PressedBlocks> hinted(FastWorld world, List<PressedBlocks> found, List<ButtonHint> hints) {
        Map<List<Integer>, List<ButtonHint>> byButton = new LinkedHashMap<List<Integer>, List<ButtonHint>>();
        for (ButtonHint hint : hints) {
            BlockKind k = kind(world, hint.button);
            if ((isButton(k) || isLever(k)) && (k.meta & PRESSED) == 0 && hint.moves(world)) {
                byButton.computeIfAbsent(Arrays.asList(hint.button[0], hint.button[1], hint.button[2]), at -> new ArrayList<ButtonHint>()).add(hint);
            }
        }
        List<PressedBlocks> out = new ArrayList<PressedBlocks>();
        List<PressedBlocks> others = new ArrayList<PressedBlocks>(found);
        for (List<ButtonHint> own : byButton.values()) {
            int[] at = own.get(0).button;
            PressedBlocks known = others.stream().filter(press -> press.after == 0 && Arrays.equals(press.button, at)).findFirst().orElse(null);
            others.remove(known);
            BlockKind k = kind(world, at);
            int ticks = isLever(k) ? FOREVER : k.id.endsWith("stone_button") ? STONE_TICKS : WOODEN_TICKS;
            List<int[]> hatches = known == null ? NOTHING : known.hatches.stream().filter(hatch -> own.stream().noneMatch(hint -> Arrays.equals(hint.at, hatch))).collect(Collectors.toList());
            out.add(new PressedBlocks(at, ticks, 1, 0, true, hatches, known == null ? NOTHING : known.loose, known == null ? Collections.<PistonMove>emptyList() : known.pistons, own));
        }
        out.addAll(others);
        return out;
    }

    private static List<PressedBlocks> each(FastWorld world, int[] low, int[] high, BiFunction<int[], BlockKind, PressedBlocks> at) {
        List<PressedBlocks> out = new ArrayList<PressedBlocks>();
        for (int x = Math.max(low[0], world.minX()); x <= Math.min(high[0], world.maxX()); x++) {
            for (int y = Math.max(low[1], world.minY()); y <= Math.min(high[1], world.maxY()); y++) {
                for (int z = Math.max(low[2], world.minZ()); z <= Math.min(high[2], world.maxZ()); z++) {
                    PressedBlocks found = at.apply(new int[]{x, y, z}, world.at(x, y, z));
                    if (found != null) {
                        out.add(found);
                    }
                }
            }
        }
        return out;
    }

    private static PressedBlocks button(FastWorld world, int[] at, BlockKind k) {
        List<int[]> reached = (k.meta & PRESSED) != 0 ? null : reached(world, at, buttonWall(k.meta));
        List<PistonMove> pistons = reached == null ? null : pistons(world, at, buttonWall(k.meta));
        if (pistons == null) {
            return null;
        }
        return new PressedBlocks(at, k.id.endsWith("stone_button") ? STONE_TICKS : WOODEN_TICKS, 1, 0, true, standing(world, reached, false, at), standing(world, reached, true, at), pistons);
    }

    private static PressedBlocks lever(FastWorld world, int[] at, BlockKind k) {
        List<int[]> reached = reached(world, at, leverWall(k.meta));
        boolean opens = (k.meta & PRESSED) == 0;
        List<PistonMove> pistons = reached == null || !opens ? Collections.emptyList() : pistons(world, at, leverWall(k.meta));
        if (reached == null || pistons == null) {
            return null;
        }
        List<int[]> moving = standing(world, reached, !opens, at);
        if (!opens) {
            moving.removeIf(m -> !isTrapdoor(kind(world, m)) && !knowsPower(world, m));
        }
        return new PressedBlocks(at, FOREVER, 1, 0, opens, moving, NOTHING, pistons);
    }

    private static PressedBlocks byHand(FastWorld world, int[] at, BlockKind k) {
        if (!isMoving(k) || name(k).startsWith("iron_")) {
            return null;
        }
        int[] moved = lower(world, at);
        return moved == null ? null : new PressedBlocks(at, FOREVER, 0, 0, !isOpen(kind(world, moved)), Collections.singletonList(moved), NOTHING, Collections.emptyList());
    }

    private static List<PistonMove> pistons(FastWorld world, int[] at, int[] side) {
        int[] wall = plus(at, side);
        return PistonMove.beside(world, carries(kind(world, wall)) ? new int[][]{at, wall} : new int[][]{at});
    }

    public static boolean isButton(BlockKind k) {
        return k != null && k.id.endsWith("_button");
    }

    public static boolean isLever(BlockKind k) {
        return k != null && name(k).equals("lever");
    }

    public static boolean isSwitch(String spec) {
        return id(spec).endsWith("_button") || isLever(spec);
    }

    public static int ticks(String spec) {
        return isLever(spec) ? BlockOverride.NO_END : id(spec).endsWith("stone_button") ? STONE_TICKS : WOODEN_TICKS;
    }

    public static boolean isLever(String spec) {
        return id(spec).endsWith("lever");
    }

    public static boolean isPiston(String spec) {
        String id = id(spec);
        return id.endsWith("piston") || id.endsWith("piston_head");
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

    static String name(BlockKind k) {
        return k.id.startsWith("minecraft:") ? k.id.substring("minecraft:".length()) : k.id;
    }

    static boolean hangsOn(FastWorld world, int[] at, int[] on) {
        BlockKind k = kind(world, at);
        if (k == null || !isButton(k) && !isLever(k)) {
            return k != null && ATTACHED.stream().anyMatch(name(k)::endsWith);
        }
        return Arrays.equals(plus(at, isButton(k) ? buttonWall(k.meta) : leverWall(k.meta)), on);
    }

    static int[] plus(int[] at, int[] side) {
        return new int[]{at[0] + side[0], at[1] + side[1], at[2] + side[2]};
    }

    static BlockKind kind(FastWorld world, int[] at) {
        return world.contains(at[0], at[1], at[2]) ? world.at(at[0], at[1], at[2]) : null;
    }

    private static int[] buttonWall(int meta) {
        return WALLS[meta & 7];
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
        FastWorld out = moved(world, hatches, opens);
        for (PistonMove piston : pistons) {
            out = piston.out(out);
        }
        for (ButtonHint hint : hints) {
            out = hint.moved(out);
        }
        return out;
    }

    public double[] face(FastWorld world) {
        BlockKind k = kind(world, button);
        int[] wall = isLever(k) ? leverWall(k.meta) : isButton(k) ? buttonWall(k.meta) : SIDES[0];
        return new double[]{button[0] + 0.5 + wall[0] * ON_WALL, button[1] + 0.5 + wall[1] * ON_WALL, button[2] + 0.5 + wall[2] * ON_WALL, -wall[0], -wall[1], -wall[2]};
    }

    public List<double[]> pads(FastWorld world) {
        List<double[]> out = new ArrayList<double[]>();
        for (int[] at : moved()) {
            BlockKind k = kind(world, at);
            double top = k == null || k.boxCount == 0 ? 1.0 : k.boxes[4];
            out.add(new double[]{at[0], at[0] + 1.0, at[2], at[2] + 1.0, at[1] + top});
        }
        return out;
    }

    public List<int[]> moved() {
        List<int[]> out = new ArrayList<int[]>(hatches);
        for (PistonMove piston : pistons) {
            out.addAll(piston.places);
        }
        for (ButtonHint hint : hints) {
            out.add(hint.at);
        }
        return out;
    }

    private static FastWorld moved(FastWorld world, List<int[]> which, boolean open) {
        if (which.isEmpty()) {
            return world;
        }
        List<Object> change = new ArrayList<Object>(Collections.singletonList(open));
        for (int[] at : which) {
            change.add(Arrays.asList(at[0], at[1], at[2]));
        }
        return world.changed(change, from -> move(from, which, open));
    }

    private static FastWorld move(FastWorld world, List<int[]> which, boolean open) {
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
        String id = "minecraft:" + name(k);
        if (isGate(k)) {
            return id + "[facing=" + GATE_FACING[k.meta & 3] + ",open=" + open + "]";
        }
        if (isDoor(k)) {
            return id + "[facing=" + DOOR_FACING[k.meta & 3] + ",half=lower,open=" + open + "]";
        }
        return id + "[facing=" + FACING[k.meta & 3] + ",half=" + ((k.meta & TOP) != 0 ? "top" : "bottom") + ",open=" + open + "]";
    }

    public static String leverSpec(BlockKind k, boolean powered) {
        String id = "minecraft:" + name(k);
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
        FastWorld[] out = timeline(before, tick + after, before.length);
        for (int t = tick; t < out.length; t++) {
            for (PistonMove piston : pistons) {
                out[t] = piston.out(out[t]);
            }
            for (ButtonHint hint : hints) {
                out[t] = hint.moved(out[t]);
            }
        }
        return out;
    }

    public FastWorld[] timeline(FastWorld[] before, int click) {
        FastWorld[] out = timeline(before, click + after, click + ticks);
        for (PistonMove piston : pistons) {
            for (int t = Math.max(0, click); t < out.length; t++) {
                out[t] = piston.at(out[t], t - click, ticks);
            }
        }
        for (ButtonHint hint : hints) {
            for (int t = Math.max(0, click); t < out.length; t++) {
                out[t] = hint.at(out[t], t - click);
            }
        }
        return out;
    }

    public int busy() {
        return pistons.isEmpty() ? ticks : ticks + PistonMove.MOVING;
    }

    private FastWorld[] timeline(FastWorld[] before, int first, int end) {
        FastWorld[] out = before.clone();
        FastWorld from = null;
        FastWorld now = null;
        for (int t = Math.max(0, first); t < out.length && (t < end || !loose.isEmpty()); t++) {
            if (before[t] != from || t == end) {
                from = before[t];
                now = t < end ? moved(from, hatches, opens) : moved(from, loose, false);
            }
            out[t] = now;
        }
        return out;
    }
}
