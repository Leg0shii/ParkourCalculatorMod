package de.legoshi.parkourcalc.fabric;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement263;
import de.legoshi.parkourcalc.core.route.model.MovementRules;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.fabric.sim.BlockOverridePlacer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

final class FastWorldSnapshot {

    private FastWorldSnapshot() {
    }

    static FastWorld take(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, List<BlockPatch> patches) {
        Level level = simLevel();
        if (level == null) return null;
        Runnable restore = patches == null ? null : BlockOverridePlacer.place(level, patches);
        try {
            FastWorld out = new FastWorld(minX, minY, minZ, maxX, maxY, maxZ).play(rules());
            Map<BlockState, BlockKind> seen = new IdentityHashMap<>();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int z = minZ; z <= maxZ; z = (z | 15) + 1) {
                for (int x = minX; x <= maxX; x = (x | 15) + 1) {
                    LevelChunk chunk = level.getChunk(x >> 4, z >> 4);
                    for (int y = minY; y <= maxY; y = (y | 15) + 1) {
                        if (level.isOutsideBuildHeight(y) || chunk.getSection(level.getSectionIndex(y)).hasOnlyAir()) continue;
                        read(level, chunk, out, pos, seen, x, y, z);
                    }
                }
            }
            return out;
        } finally {
            if (restore != null) restore.run();
        }
    }

    private static void read(Level level, LevelChunk chunk, FastWorld out, BlockPos.MutableBlockPos pos, Map<BlockState, BlockKind> seen,
            int fromX, int fromY, int fromZ) {
        for (int y = fromY; y <= Math.min(out.maxY(), fromY | 15); y++) {
            for (int z = fromZ; z <= Math.min(out.maxZ(), fromZ | 15); z++) {
                for (int x = fromX; x <= Math.min(out.maxX(), fromX | 15); x++) {
                    BlockState state = chunk.getBlockState(pos.set(x, y, z));
                    if (!state.isAir()) out.set(x, y, z, kind(level, pos, state, seen));
                }
            }
        }
    }

    private static MovementRules rules() {
        //? if >=26.1 {
        return MovementRules.V26_3;
        //?} else if >=1.21.2 {
        /*return MovementRules.V1_21_3;
        *///?} else {
        /*return MovementRules.V1_20_4;
        *///?}
    }

    private static BlockKind kind(Level level, BlockPos pos, BlockState state, Map<BlockState, BlockKind> seen) {
        List<AABB> shape = state.getCollisionShape(level, pos).toAabbs();
        double[] boxes = new double[shape.size() * 6];
        int i = 0;
        for (AABB b : shape) {
            boxes[i++] = b.minX;
            boxes[i++] = b.minY;
            boxes[i++] = b.minZ;
            boxes[i++] = b.maxX;
            boxes[i++] = b.maxY;
            boxes[i++] = b.maxZ;
        }
        BlockKind known = seen.get(state);
        if (known != null && Arrays.equals(known.boxes, boxes)) return known;
        boolean liquid = state.getBlock() instanceof LiquidBlock;
        BlockKind built = Movement263.kind(String.valueOf(BuiltInRegistries.BLOCK.getKey(state.getBlock())), meta(state),
                state.getBlock().getFriction(), boxes, !liquid && !state.getFluidState().isEmpty());
        seen.put(state, built);
        return built;
    }

    private static int meta(BlockState state) {
        if (state.getBlock() instanceof LiquidBlock) return state.getValue(BlockStateProperties.LEVEL);
        if (state.getBlock() instanceof LadderBlock) return side(state) + 2;
        if (state.getBlock() instanceof TrapDoorBlock) return side(state) | (state.getValue(BlockStateProperties.OPEN) ? 4 : 0);
        return 0;
    }

    private static int side(BlockState state) {
        Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        return facing == Direction.NORTH ? 0 : facing == Direction.SOUTH ? 1 : facing == Direction.WEST ? 2 : 3;
    }

    private static Level simLevel() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel client = mc.level;
        IntegratedServer server = mc.getSingleplayerServer();
        if (client == null || server == null) return client;
        ServerLevel level = server.getLevel(client.dimension());
        return level != null ? level : client;
    }
}
