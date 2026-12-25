package de.legoshi.parkourcalc.forge;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
//? if >=1.12
import de.legoshi.parkourcalc.core.route.model.MovementRules;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.forge.sim.BlockOverridePlacer;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.init.Blocks;
import net.minecraft.server.integrated.IntegratedServer;
//? if >=1.12 {
import net.minecraft.block.BlockStairs;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
//?} else {
/*import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
*///?}
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

final class FastWorldSnapshot {

    private FastWorldSnapshot() {}

    static FastWorld take(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, List<BlockPatch> patches) {
        World world = simWorld();
        if (world == null) return null;
        FastWorld out = new FastWorld(minX, minY, minZ, maxX, maxY, maxZ);
        //? if >=1.12
        out.play(MovementRules.V1_12_2);
        List<AxisAlignedBB> boxes = new ArrayList<AxisAlignedBB>();
        Map<IBlockState, BlockKind> seen = new IdentityHashMap<IBlockState, BlockKind>();
        int west = minX >> 4;
        int north = minZ >> 4;
        Chunk[][] chunks = new Chunk[(maxZ >> 4) - north + 1][(maxX >> 4) - west + 1];
        for (int y = Math.max(0, minY); y <= Math.min(255, maxY); y++) {
            BlockOverridePlacer.PLACING.lock();
            try {
                for (int z = minZ; z <= maxZ; z++) {
                    Chunk[] row = chunks[(z >> 4) - north];
                    for (int from = minX; from <= maxX; from = (from | 15) + 1) {
                        int at = (from >> 4) - west;
                        if (row[at] == null) row[at] = chunk(world, from >> 4, z >> 4);
                        ExtendedBlockStorage part = row[at].getBlockStorageArray()[y >> 4];
                        if (part == null || part.isEmpty()) continue;
                        for (int x = from; x <= Math.min(maxX, from | 15); x++) {
                            BlockKind kind = kind(world, x, y, z, part.get(x & 15, y & 15, z & 15), boxes, seen);
                            if (kind != null) out.set(x, y, z, kind);
                        }
                    }
                }
            } finally {
                BlockOverridePlacer.PLACING.unlock();
            }
        }
        Runnable restore = patches == null || patches.isEmpty() ? null : BlockOverridePlacer.place(world, patches);
        if (restore == null) return out;
        try {
            for (BlockPatch p : patches) rescan(world, out, p, boxes, seen);
            return out;
        } finally {
            restore.run();
        }
    }

    private static Chunk chunk(World world, int x, int z) {
        //? if >=1.12 {
        return world.getChunk(x, z);
        //?} else {
        /*return world.getChunkFromChunkCoords(x, z);
        *///?}
    }

    private static boolean isAir(Block block) {
        //? if >=1.12 {
        return block == Blocks.AIR;
        //?} else {
        /*return block == Blocks.air;
        *///?}
    }

    private static void rescan(World world, FastWorld out, BlockPatch p, List<AxisAlignedBB> boxes,
            Map<IBlockState, BlockKind> seen) {
        for (int y = p.y - 1; y <= p.y + 1; y++) {
            for (int z = p.z - 1; z <= p.z + 1; z++) {
                for (int x = p.x - 1; x <= p.x + 1; x++) {
                    if (!out.contains(x, y, z)) continue;
                    BlockKind kind = kind(world, x, y, z, world.getBlockState(new BlockPos(x, y, z)), boxes, seen);
                    out.set(x, y, z, kind != null ? kind : BlockKind.EMPTY);
                }
            }
        }
    }

    private static BlockKind kind(World world, int x, int y, int z, IBlockState state, List<AxisAlignedBB> boxes,
            Map<IBlockState, BlockKind> seen) {
        Block block = state.getBlock();
        if (isAir(block)) return null;
        String id = BlockOverridePlacer.describe(state);
        if (id == null) return null;
        String name = id.indexOf('[') < 0 ? id : id.substring(0, id.indexOf('['));
        BlockPos pos = new BlockPos(x, y, z);
        boxes.clear();
        AxisAlignedBB mask = new AxisAlignedBB(x - 1.0, y - 1.0, z - 1.0, x + 2.0, y + 2.0, z + 2.0);
        //? if >=1.12 {
        state.addCollisionBoxToList(world, pos, mask, boxes, null, false);
        //?} else {
        /*block.addCollisionBoxesToList(world, pos, state, mask, boxes, null);
        *///?}
        double[] rel = new double[boxes.size() * 6];
        for (int i = 0; i < boxes.size(); i++) {
            AxisAlignedBB bb = boxes.get(i);
            rel[i * 6] = bb.minX - x;
            rel[i * 6 + 1] = bb.minY - y;
            rel[i * 6 + 2] = bb.minZ - z;
            rel[i * 6 + 3] = bb.maxX - x;
            rel[i * 6 + 4] = bb.maxY - y;
            rel[i * 6 + 5] = bb.maxZ - z;
        }
        BlockKind known = seen.get(state);
        //? if >=1.12 {
        boolean ladder = block.isLadder(state, world, pos, null);
        if (known != null && known.has(BlockKind.LADDER) != ladder) known = null;
        //?}
        if (known != null && Arrays.equals(known.boxes, rel)) return known;
        int meta = block instanceof BlockLiquid ? (Integer) state.getValue(BlockLiquid.LEVEL) : block.getMetaFromState(state);
        BlockKind built = BlockKind.of(name, meta, block.slipperiness, rel);
        //? if >=1.12 {
        built = new BlockKind(built.id, built.meta, flags(built.flags, world, pos, state, ladder), built.slipperiness, built.boxes);
        //?}
        seen.put(state, built);
        return built;
    }

    //? if >=1.12 {
    private static final EnumFacing[] SIDES = {EnumFacing.NORTH, EnumFacing.EAST, EnumFacing.SOUTH, EnumFacing.WEST};

    private static int flags(int named, World world, BlockPos pos, IBlockState state, boolean ladder) {
        Material material = state.getMaterial();
        int flags = named & ~(BlockKind.LADDER | BlockKind.ICE | BlockKind.SOLID | BlockKind.BLOCKS_MOVEMENT);
        if (ladder) flags |= BlockKind.LADDER;
        if (material == Material.ICE) flags |= BlockKind.ICE;
        if (material.blocksMovement()) flags |= BlockKind.BLOCKS_MOVEMENT;
        if (pullsWaterDown(world, pos, state)) flags |= BlockKind.SOLID;
        return flags;
    }

    private static boolean pullsWaterDown(World world, BlockPos pos, IBlockState state) {
        Block block = state.getBlock();
        if (block instanceof BlockStairs || AttachRule.refuses(block)) return false;
        for (EnumFacing side : SIDES) {
            if (state.getBlockFaceShape(world, pos, side) != BlockFaceShape.SOLID) return false;
        }
        return true;
    }

    private static final class AttachRule extends Block {
        private AttachRule() {
            super(Material.AIR);
        }

        static boolean refuses(Block block) {
            return Block.isExceptBlockForAttachWithPiston(block);
        }
    }

    //?}
    private static World simWorld() {
        WorldClient clientWorld = McClient.world();
        if (clientWorld == null) return null;
        IntegratedServer server = Minecraft.getMinecraft().getIntegratedServer();
        if (server == null) return clientWorld;
        //? if >=1.12 {
        WorldServer serverWorld = server.getWorld(clientWorld.provider.getDimension());
        //?} else {
        /*WorldServer serverWorld = server.worldServerForDimension(clientWorld.provider.getDimensionId());
        *///?}
        return serverWorld != null ? serverWorld : clientWorld;
    }
}
