package com.gadgetman.jarvis.nav;

import com.gadgetman.jarvis.core.world.BlockPos;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A 2-bit block-status cache over a {@link Terrain}, chunk by chunk (FB-24).
 *
 * <p>Each chunk remembers, per block, one of four coarse states — passable,
 * solid, liquid, hazard — with a single integer per block. The hot queries
 * ({@link #isSolid}, {@link #isLiquid}, {@link #isPassable}, {@link #isHazard})
 * are served from the cache; the rarer, finer queries (doors, climbables,
 * break cost) read through to the delegate so semantics stay exact. Chunks are
 * evicted LRU, {@code maxChunks} at a time, so a long trip across many chunks
 * stays bounded.
 */
public final class ChunkCacheTerrain implements Terrain {

    private static final int PASSABLE = 0;
    private static final int SOLID = 1;
    private static final int LIQUID = 2;
    private static final int HAZARD = 3;

    private final Terrain delegate;
    private final int maxChunks;
    private final Map<Long, Map<BlockPos, Integer>> chunks;

    /** Reads served from the cache (tests). */
    public long cacheHits;
    /** Block reads that fell through to the delegate (tests). */
    public long cacheMisses;

    public ChunkCacheTerrain(Terrain delegate) {
        this(delegate, 4096);
    }

    public ChunkCacheTerrain(Terrain delegate, int maxChunks) {
        this.delegate = delegate;
        this.maxChunks = Math.max(1, maxChunks);
        this.chunks = new LinkedHashMap<>(16, 0.75f, true);   // access order: LRU eviction
    }

    private long chunkKey(BlockPos pos) {
        return ((long) (pos.x() >> 4) << 32) | (pos.z() >> 4 & 0xffffffffL);
    }

    private int status(BlockPos pos) {
        long key = chunkKey(pos);
        synchronized (chunks) {
            Map<BlockPos, Integer> chunk = chunks.get(key);
            if (chunk != null) {
                cacheHits++;
                Integer known = chunk.get(pos);
                if (known != null) return known;
                int state = compute(pos);
                chunk.put(pos, state);
                return state;
            }
            chunk = new LinkedHashMap<>();
            chunks.put(key, chunk);
            if (chunks.size() > maxChunks) {
                var it = chunks.entrySet().iterator();
                it.next();                       // eldest, least recently used
                it.remove();
            }
            cacheMisses++;
            int state = compute(pos);
            chunk.put(pos, state);
            return state;
        }
    }

    private int compute(BlockPos pos) {
        if (delegate.isHazard(pos)) return HAZARD;
        if (delegate.isLiquid(pos)) return LIQUID;
        if (delegate.isSolid(pos)) return SOLID;
        return PASSABLE;
    }

    @Override public boolean isSolid(BlockPos pos) { return status(pos) == SOLID; }
    @Override public boolean isPassable(BlockPos pos) { return status(pos) == PASSABLE; }
    @Override public boolean isLiquid(BlockPos pos) { return status(pos) == LIQUID; }
    @Override public boolean isHazard(BlockPos pos) { return status(pos) == HAZARD; }

    @Override public boolean isClimbable(BlockPos pos) { return delegate.isClimbable(pos); }
    @Override public boolean isDoor(BlockPos pos) { return delegate.isDoor(pos); }
    @Override public boolean isBreakable(BlockPos pos) { return delegate.isBreakable(pos); }
    @Override public double breakCost(BlockPos pos) { return delegate.breakCost(pos); }
    @Override public int minY() { return delegate.minY(); }
    @Override public int maxY() { return delegate.maxY(); }
}
