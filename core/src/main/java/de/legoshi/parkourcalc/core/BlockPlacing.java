package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.route.model.PressedBlocks;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockHit;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockOverrides;
import de.legoshi.parkourcalc.core.sim.CollisionRayTrace;
import de.legoshi.parkourcalc.core.sim.Face;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.BoxStyle;
import de.legoshi.parkourcalc.core.ui.HudMessages;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.Settings;
import de.legoshi.parkourcalc.core.ui.theme.HudMessageStyle;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

public final class BlockPlacing {

    public enum Mode { OFF, PLACE, CHANGE, BUTTON }

    public static final int LEFT = 0;
    public static final int RIGHT = 1;
    private static final String PLACE_HINT = "Click to place · Esc stop";
    private static final String CHANGE_HINT = "Click to change · Esc stop";
    private static final String BUTTON_HINT = "Click to choose · Esc stop";

    private final MinecraftAccess mc;
    private final InputData inputData;
    private final BlockOverrideWorld world;
    private final Settings settings;
    private final HudMessages hud;
    private final IntConsumer onChanged;
    private Consumer<Boolean> uiOpener = new Consumer<Boolean>() {
        @Override
        public void accept(Boolean open) {
        }
    };
    private Mode mode = Mode.OFF;
    private BlockHit hit;
    private String held;
    private BlockOverride moved;

    public BlockPlacing(MinecraftAccess mc, InputData inputData, BlockOverrideWorld world, Settings settings,
                        HudMessages hud, IntConsumer onChanged) {
        this.mc = mc;
        this.inputData = inputData;
        this.world = world;
        this.settings = settings;
        this.hud = hud;
        this.onChanged = onChanged;
    }

    public void setUiOpener(Consumer<Boolean> opener) {
        this.uiOpener = opener;
    }

    public Mode mode() {
        return mode;
    }

    public boolean isActive() {
        return mode != Mode.OFF;
    }

    public boolean startPlace() {
        if (!world.isAvailable()) return false;
        if (mc.getHeldBlock() == null) {
            hud.push("Hold a block to place", HudMessageStyle.COLOR_WARN, System.nanoTime());
            return false;
        }
        mode = Mode.PLACE;
        uiOpener.accept(false);
        return true;
    }

    public boolean startChange() {
        if (!world.isAvailable()) return false;
        mode = Mode.CHANGE;
        uiOpener.accept(false);
        return true;
    }

    public boolean startButton(BlockOverride row) {
        if (!world.isAvailable()) return false;
        moved = row;
        world.select(row);
        mode = Mode.BUTTON;
        uiOpener.accept(false);
        return true;
    }

    public void toggle() {
        if (isActive()) {
            stop(false);
        } else {
            startPlace();
        }
    }

    public void reset() {
        if (isActive()) stop(false);
    }

    private void stop(boolean reopenUi) {
        mode = Mode.OFF;
        hit = null;
        held = null;
        moved = null;
        world.setPreview(null, 0);
        world.setPreviewButton(null);
        hud.clearStatus();
        if (reopenUi) uiOpener.accept(true);
    }

    public void tick() {
        if (!isActive()) return;
        if (!mc.isReady() || !world.isAvailable()) {
            stop(false);
            return;
        }
        held = mc.getHeldBlock();
        BlockHit looked = mode == Mode.BUTTON ? lookedAtSwitch() : mc.getLookedAtHit();
        hit = looked != null && (mode == Mode.BUTTON || inReach(looked)) ? looked : null;
        int[] target = target();
        world.setPreview(mode == Mode.BUTTON ? null : target, BoxStyle.blockOverridePlacedArgb(settings));
        world.setPreviewButton(target != null && mode == Mode.BUTTON ? moved.withButton(target) : null);
        String banner = banner(target);
        hud.setStatus(banner, HudMessages.COLOR_DEFAULT, boldPrefix(), 1);
    }

    private int[] target() {
        return mode == Mode.PLACE ? placeTarget() : mode == Mode.CHANGE ? changeTarget() : buttonTarget();
    }

    private BlockHit lookedAtSwitch() {
        CollisionRayTrace.World blocks = new CollisionRayTrace.World() {
            @Override
            public List<AABB> collisionBoxes(int x, int y, int z) {
                List<AABB> solid = mc.getBlockCollisionBoxes(x, y, z);
                if (solid != null && !solid.isEmpty()) return solid;
                String spec = mc.describeBlockState(x, y, z);
                return spec != null && PressedBlocks.isSwitch(spec) ? placed(world.shape(spec), x, y, z) : solid;
            }

            @Override
            public boolean pickWithoutCollision(int x, int y, int z) {
                return false;
            }
        };
        return CollisionRayTrace.trace(blocks, mc.getEyePosition(), mc.getLookDirection(), MinecraftAccess.PICK_REACH);
    }

    private static List<AABB> placed(List<AABB> shape, int x, int y, int z) {
        List<AABB> out = new ArrayList<AABB>();
        for (AABB box : shape) {
            out.add(new AABB(new Vec3dCore(box.min.x + x, box.min.y + y, box.min.z + z), new Vec3dCore(box.max.x + x, box.max.y + y, box.max.z + z)));
        }
        return out;
    }

    private int[] buttonTarget() {
        String looked = lookedAtBlock();
        return looked != null && PressedBlocks.isSwitch(looked) ? new int[] {hit.x, hit.y, hit.z} : null;
    }

    private int[] placeTarget() {
        return hit != null && held != null ? placementTarget(hit) : null;
    }

    private int[] changeTarget() {
        return hit != null && lookedAtBlock() != null ? new int[] {hit.x, hit.y, hit.z} : null;
    }

    private String lookedAtBlock() {
        return hit == null ? null : mc.describeBlockState(hit.x, hit.y, hit.z);
    }

    private boolean inReach(BlockHit hit) {
        Vec3dCore eye = mc.getEyePosition();
        double dx = hit.hitVec.x - eye.x;
        double dy = hit.hitVec.y - eye.y;
        double dz = hit.hitVec.z - eye.z;
        double reach = mc.getBlockReach();
        return dx * dx + dy * dy + dz * dz <= reach * reach;
    }

    private String boldPrefix() {
        if (mode == Mode.PLACE) return held == null ? "Hold a block" : "Placing " + name(held);
        String looked = lookedAtBlock();
        if (mode == Mode.BUTTON) return "Button for " + name(moved.block);
        return looked == null ? "Aim at a block" : "Changing " + name(looked);
    }

    private String banner(int[] target) {
        StringBuilder sb = new StringBuilder(boldPrefix());
        if (mode == Mode.PLACE) {
            if (held != null) sb.append(" from the main hand");
            sb.append('\n');
            sb.append(target == null ? "Aim at a block" : "at " + where(target) + ", tick " + startTick() + " onward");
            sb.append('\n').append(PLACE_HINT);
        } else if (mode == Mode.BUTTON) {
            sb.append('\n').append(target == null ? "Aim at the button or lever that moves it" : "at " + where(target));
            sb.append('\n').append(BUTTON_HINT);
        } else {
            if (target != null) sb.append(" at the crosshair");
            sb.append('\n');
            sb.append(target == null ? "The looked-at block becomes the row" : "at " + where(target) + ", tick " + startTick() + " onward");
            sb.append('\n').append(CHANGE_HINT);
        }
        return sb.toString();
    }

    private static String where(int[] target) {
        return target[0] + " " + target[1] + " " + target[2];
    }

    private String name(String block) {
        BlockOverride.Spec spec = BlockOverride.Spec.parse(block);
        if (!spec.valid()) return block;
        return spec.displayName(BlockOverride.Spec.parse(mc.defaultBlockState(spec.id)));
    }

    public boolean onMouse(int button, boolean down) {
        if (!isActive()) return false;
        if (!down) return false;
        if (button != LEFT && button != RIGHT) return false;
        if (mode == Mode.PLACE) {
            int[] target = placeTarget();
            if (target == null) return true;
            addRow(target, held, true);
        } else if (mode == Mode.BUTTON) {
            int[] target = buttonTarget();
            if (target == null) return true;
            setButton(target);
        } else {
            int[] target = changeTarget();
            if (target == null) return true;
            addRow(target, lookedAtBlock(), false);
        }
        stop(true);
        return true;
    }

    public boolean onEscape() {
        if (!isActive()) return false;
        stop(true);
        return true;
    }

    private int startTick() {
        return Math.max(1, Math.min(world.viewRow() + 1, Math.max(1, inputData.size())));
    }

    private void setButton(int[] target) {
        BlockOverrides blocks = inputData.getBlockOverrides();
        int index = blocks.indexOf(moved);
        if (index < 0) return;
        int ticks = PressedBlocks.ticks(lookedAtBlock());
        BlockOverride row = moved.endTick != BlockOverride.NO_END || ticks == BlockOverride.NO_END ? moved
                : moved.withTicks(moved.startTick, moved.startTick + ticks - 1);
        row = row.withButton(target).startingAt(BlockOverride.WAITS);
        blocks.set(index, row);
        world.select(row);
        onChanged.accept(0);
    }

    private void addRow(int[] target, String block, boolean placed) {
        int start = startTick();
        String before = mc.describeBlockState(target[0], target[1], target[2]);
        if (before == null) before = BlockOverride.AIR;
        boolean player = placed && start - 1 < inputData.size()
                && inputData.getRows().get(start - 1).isKeyActive(InputRow.Key.RIGHT_CLICK);
        BlockOverrides blocks = inputData.getBlockOverrides();
        BlockOverride row = new BlockOverride(start, BlockOverride.NO_END, target[0], target[1], target[2], block, before, player);
        blocks.add(row);
        world.select(row);
        onChanged.accept(0);
    }

    public static int[] placementTarget(BlockHit hit) {
        int x = hit.x;
        int y = hit.y;
        int z = hit.z;
        if (hit.face == Face.POS_X) x++;
        if (hit.face == Face.NEG_X) x--;
        if (hit.face == Face.POS_Y) y++;
        if (hit.face == Face.NEG_Y) y--;
        if (hit.face == Face.POS_Z) z++;
        if (hit.face == Face.NEG_Z) z--;
        return new int[] {x, y, z};
    }
}
