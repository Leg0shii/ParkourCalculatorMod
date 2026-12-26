package de.legoshi.parkourcalc.forge.sim;

import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import net.minecraft.block.Block;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

@SuppressWarnings({"rawtypes", "unchecked"})
public final class BlockOverridePlacer {

    private static final Map<String, Object> RESOLVED = new HashMap<String, Object>();
    private static final Map<String, String> DEFAULT_STATES = new HashMap<String, String>();
    private static final Map<IBlockState, String> DESCRIBED = Collections.synchronizedMap(new IdentityHashMap<IBlockState, String>());
    private static List<String> sortedIds;
    public static final ReentrantLock PLACING = new ReentrantLock(true);

    private BlockOverridePlacer() {
    }

    private static final class Placed {
        final ExtendedBlockStorage[] storage;
        final int index;
        final ExtendedBlockStorage section;
        final boolean created;
        final int x;
        final int y;
        final int z;
        final IBlockState previous;

        Placed(ExtendedBlockStorage[] storage, int index, ExtendedBlockStorage section, boolean created,
               int x, int y, int z, IBlockState previous) {
            this.storage = storage;
            this.index = index;
            this.section = section;
            this.created = created;
            this.x = x;
            this.y = y;
            this.z = z;
            this.previous = previous;
        }
    }

    public static Runnable place(World world, List<BlockPatch> blocks) {
        if (world == null || blocks.isEmpty()) return null;
        final List<Placed> placed = new ArrayList<Placed>(blocks.size());
        PLACING.lock();
        boolean done = false;
        try {
            put(world, blocks, placed);
            done = !placed.isEmpty();
        } finally {
            if (!done) {
                restore(placed);
                PLACING.unlock();
            }
        }
        if (!done) return null;
        return new Runnable() {
            @Override
            public void run() {
                try {
                    restore(placed);
                } finally {
                    PLACING.unlock();
                }
            }
        };
    }

    private static void restore(List<Placed> placed) {
        for (int i = placed.size() - 1; i >= 0; i--) {
            Placed p = placed.get(i);
            p.section.set(p.x, p.y, p.z, p.previous);
            if (p.created && p.storage[p.index] == p.section) p.storage[p.index] = null;
        }
    }

    private static void put(World world, List<BlockPatch> blocks, List<Placed> placed) {
        for (BlockPatch b : blocks) {
            IBlockState state = state(b.block);
            if (state == null) continue;
            //? if >=1.12 {
            Chunk chunk = world.getChunk(b.x >> 4, b.z >> 4);
            //?} else {
            /*Chunk chunk = world.getChunkFromChunkCoords(b.x >> 4, b.z >> 4);
            *///?}
            if (chunk == null || chunk.isEmpty()) continue;
            ExtendedBlockStorage[] storage = chunk.getBlockStorageArray();
            int index = b.y >> 4;
            if (b.y < 0 || index >= storage.length) continue;
            ExtendedBlockStorage section = storage[index];
            boolean created = section == null;
            if (created) {
                section = new ExtendedBlockStorage(index << 4, true);
                storage[index] = section;
            }
            int lx = b.x & 15;
            int ly = b.y & 15;
            int lz = b.z & 15;
            IBlockState previous = section.get(lx, ly, lz);
            section.set(lx, ly, lz, state);
            placed.add(new Placed(storage, index, section, created, lx, ly, lz, previous));
        }
    }

    public static IBlockState state(String spec) {
        Object r = resolve(spec);
        return r instanceof IBlockState ? (IBlockState) r : null;
    }

    public static String error(String spec) {
        Object r = resolve(spec);
        return r instanceof String ? (String) r : null;
    }

    public static List<String> ids() {
        if (sortedIds == null) {
            List<String> ids = new ArrayList<String>();
            //? if >=1.12 {
            for (Object key : Block.REGISTRY.getKeys()) ids.add(String.valueOf(key));
            //?} else {
            /*for (Object key : Block.blockRegistry.getKeys()) ids.add(String.valueOf(key));
            *///?}
            Collections.sort(ids);
            sortedIds = Collections.unmodifiableList(ids);
        }
        return sortedIds;
    }

    public static synchronized String defaultState(String id) {
        String key = BlockOverride.Spec.parse(id).id;
        if (DEFAULT_STATES.containsKey(key)) return DEFAULT_STATES.get(key);
        Block block = Block.getBlockFromName(key);
        String out = block == null ? null : describe(block.getDefaultState());
        DEFAULT_STATES.put(key, out);
        return out;
    }

    public static Map<String, List<String>> stateOptions(String id) {
        Block block = Block.getBlockFromName(BlockOverride.Spec.parse(id).id);
        if (block == null) return Collections.emptyMap();
        Map<String, List<String>> out = new LinkedHashMap<String, List<String>>();
        for (Object o : block.getBlockState().getProperties()) {
            IProperty p = (IProperty) o;
            List<String> names = new ArrayList<String>();
            for (Object v : p.getAllowedValues()) names.add(p.getName((Comparable) v));
            out.put(p.getName(), names);
        }
        return out;
    }

    public static String heldBlock(ItemStack stack) {
        if (stack == null || !(stack.getItem() instanceof ItemBlock)) return null;
        return describe(((ItemBlock) stack.getItem()).getBlock().getDefaultState());
    }

    public static String describe(IBlockState state) {
        String known = DESCRIBED.get(state);
        if (known != null) return known;
        String built = build(state);
        if (built != null) DESCRIBED.put(state, built);
        return built;
    }

    private static String build(IBlockState state) {
        Map<String, String> props = new LinkedHashMap<String, String>();
        for (Object o : state.getProperties().entrySet()) {
            Map.Entry e = (Map.Entry) o;
            IProperty p = (IProperty) e.getKey();
            props.put(p.getName(), p.getName((Comparable) e.getValue()));
        }
        return BlockOverride.Spec.format(idOf(state.getBlock()), props);
    }

    private static synchronized Object resolve(String spec) {
        Object cached = RESOLVED.get(spec);
        if (cached != null) return cached;
        Object r = parse(spec);
        RESOLVED.put(spec, r);
        return r;
    }

    private static Object parse(String spec) {
        BlockOverride.Spec parsed = BlockOverride.Spec.parse(spec);
        if (!parsed.valid()) return parsed.error;
        Block block = Block.getBlockFromName(parsed.id);
        if (block == null) return "Unknown block " + parsed.id;
        IBlockState state = block.getDefaultState();
        for (Map.Entry<String, String> e : parsed.properties.entrySet()) {
            if (e.getKey().equals("meta") && e.getValue().matches("\\d|1[0-5]")) {
                state = block.getStateFromMeta(Integer.parseInt(e.getValue()));
                continue;
            }
            IProperty property = null;
            for (Object o : block.getBlockState().getProperties()) {
                IProperty p = (IProperty) o;
                if (p.getName().equals(e.getKey())) property = p;
            }
            if (property == null) return parsed.id + " has no state '" + e.getKey() + "'";
            Comparable value = null;
            for (Object v : property.getAllowedValues()) {
                if (property.getName((Comparable) v).equals(e.getValue())) value = (Comparable) v;
            }
            if (value == null) return "'" + e.getKey() + "' cannot be '" + e.getValue() + "'";
            state = state.withProperty(property, value);
        }
        return state;
    }

    private static String idOf(Block block) {
        //? if >=1.12 {
        return String.valueOf(Block.REGISTRY.getNameForObject(block));
        //?} else {
        /*return String.valueOf(Block.blockRegistry.getNameForObject(block));
        *///?}
    }
}
