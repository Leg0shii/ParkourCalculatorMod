package de.legoshi.parkourcalc.forge;

import de.legoshi.parkourcalc.forge.sim.BlockOverridePlacer;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.server.integrated.IntegratedServer;
//? if >=1.12 {
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
//?} else {
/*import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.Vec3;
*///?}
import net.minecraft.world.WorldServer;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPOutputStream;

final class RouteBenchWorldExport {

    private RouteBenchWorldExport() {}

    static void schedule(final String output, final int[] box) {
        final IntegratedServer server = Minecraft.getMinecraft().getIntegratedServer();
        if (server == null) return;
        server.addScheduledTask(new Runnable() {
            @Override
            public void run() {
                //? if >=1.12 {
                WorldServer world = server.getWorld(0);
                //?} else {
                /*WorldServer world = server.worldServerForDimension(0);
                *///?}
                long begin = System.nanoTime();
                try {
                    int count = write(world, Paths.get(output), box);
                    System.out.println("[ROUTE-BENCH] world export wrote " + count + " blocks to " + output + " in "
                            + (System.nanoTime() - begin) / 1_000_000L + " ms");
                } catch (IOException e) {
                    System.out.println("[ROUTE-BENCH] world export failed: " + e.getMessage());
                }
            }
        });
    }

    private static int write(WorldServer world, Path path, int[] box) throws IOException {
        if (path.getParent() != null) Files.createDirectories(path.getParent());
        int count = 0;
        try (BufferedWriter out = new BufferedWriter(new OutputStreamWriter(
                new GZIPOutputStream(Files.newOutputStream(path)), StandardCharsets.UTF_8))) {
            out.write("{\"box\":[" + box[0] + "," + box[1] + "," + box[2] + "," + box[3] + "," + box[4] + ","
                    + box[5] + "],\"query\":\"addCollisionBoxesToList with mask [x-1,x+2]^3 and a null entity\"}");
            out.newLine();
            for (int x = box[0]; x <= box[3]; x++) {
                for (int y = box[1]; y <= box[4]; y++) {
                    for (int z = box[2]; z <= box[5]; z++) {
                        String line = record(world, x, y, z);
                        if (line == null) continue;
                        out.write(line);
                        out.newLine();
                        count++;
                    }
                }
            }
        }
        return count;
    }

    private static String record(WorldServer world, int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z);
        IBlockState state = world.getBlockState(pos);
        Block block = state.getBlock();
        String id = BlockOverridePlacer.describe(state);
        if (id == null || id.equals("minecraft:air")) return null;
        String name = id.indexOf('[') < 0 ? id : id.substring(0, id.indexOf('['));
        StringBuilder sb = new StringBuilder(160);
        sb.append("{\"x\":").append(x).append(",\"y\":").append(y).append(",\"z\":").append(z);
        sb.append(",\"id\":\"").append(name).append('"');
        sb.append(",\"state\":\"").append(id).append('"');
        sb.append(",\"meta\":").append(block.getMetaFromState(state));
        sb.append(",\"boxes\":[");
        boolean first = true;
        for (AxisAlignedBB bb : boxes(world, pos, state)) {
            if (!first) sb.append(',');
            first = false;
            sb.append('[').append(bb.minX).append(',').append(bb.minY).append(',').append(bb.minZ).append(',')
                    .append(bb.maxX).append(',').append(bb.maxY).append(',').append(bb.maxZ).append(']');
        }
        sb.append(']');
        sb.append(",\"slipperiness\":").append(block.slipperiness);
        sb.append(",\"isLadder\":").append(ladder(world, pos, state));
        sb.append(",\"isWeb\":").append(name.equals("minecraft:web"));
        sb.append(",\"isSoulSand\":").append(name.equals("minecraft:soul_sand"));
        sb.append(",\"isSlime\":").append(name.equals("minecraft:slime"));
        if (block instanceof BlockLiquid) {
            int level = (Integer) state.getValue(BlockLiquid.LEVEL);
            sb.append(",\"liquid\":{\"kind\":\"").append(name.contains("lava") ? "lava" : "water").append('"');
            sb.append(",\"level\":").append(level);
            sb.append(",\"heightPercent\":").append(BlockLiquid.getLiquidHeightPercent(level));
            double[] flow = flow(world, pos, block);
            sb.append(",\"flow\":[").append(flow[0]).append(',').append(flow[1]).append(',').append(flow[2]).append("]}");
        }
        sb.append('}');
        return sb.toString();
    }

    private static List<AxisAlignedBB> boxes(WorldServer world, BlockPos pos, IBlockState state) {
        AxisAlignedBB mask = new AxisAlignedBB(pos.getX() - 1.0, pos.getY() - 1.0, pos.getZ() - 1.0,
                pos.getX() + 2.0, pos.getY() + 2.0, pos.getZ() + 2.0);
        List<AxisAlignedBB> out = new ArrayList<AxisAlignedBB>();
        //? if >=1.12 {
        state.addCollisionBoxToList(world, pos, mask, out, null, false);
        //?} else {
        /*state.getBlock().addCollisionBoxesToList(world, pos, state, mask, out, null);
        *///?}
        return out;
    }

    private static boolean ladder(WorldServer world, BlockPos pos, IBlockState state) {
        //? if >=1.12 {
        return state.getBlock().isLadder(state, world, pos, null);
        //?} else {
        /*return state.getBlock().isLadder(world, pos, null);
        *///?}
    }

    private static double[] flow(WorldServer world, BlockPos pos, Block block) {
        //? if >=1.12 {
        Vec3d v = block.modifyAcceleration(world, pos, null, new Vec3d(0.0, 0.0, 0.0));
        return new double[]{v.x, v.y, v.z};
        //?} else {
        /*Vec3 v = block.modifyAcceleration(world, pos, null, new Vec3(0.0, 0.0, 0.0));
        return new double[]{v.xCoord, v.yCoord, v.zCoord};
        *///?}
    }
}
