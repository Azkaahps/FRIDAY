package com.gadgetman.jarvis.nav;

import com.gadgetman.jarvis.ai.BreakThroughPolicy;
import com.gadgetman.jarvis.core.platform.World;
import com.gadgetman.jarvis.core.world.BlockPos;
import com.gadgetman.jarvis.core.world.Tag;
import com.gadgetman.jarvis.nav.Terrain;

import java.util.Set;

/**
 * The pathfinder's view of a core {@link World} (FB-24).
 *
 * <p>Hazards are a small id set; breakable follows {@link BreakThroughPolicy}'s
 * whitelist (so the planner never decides on its own to break what the server
 * said not to), and break costs are a hardness tier by block id.
 */
public final class WorldTerrain implements Terrain {

    private static final Set<String> HAZARDS = Set.of(
            "minecraft:lava", "minecraft:fire", "minecraft:soul_fire", "minecraft:magma_block",
            "minecraft:cactus", "minecraft:sweet_berry_bush", "minecraft:powder_snow",
            "minecraft:campfire", "minecraft:soul_campfire", "minecraft:lava_cauldron");

    private final World world;
    private final BreakThroughPolicy breakThrough;

    public WorldTerrain(World world, BreakThroughPolicy breakThrough) {
        this.world = world;
        this.breakThrough = breakThrough;
    }

    @Override public boolean isSolid(BlockPos pos) { return world.isSolid(pos); }
    @Override public boolean isPassable(BlockPos pos) { return world.isPassable(pos); }
    @Override public boolean isLiquid(BlockPos pos) { return world.isLiquid(pos); }
    @Override public boolean isClimbable(BlockPos pos) { return world.is(pos, Tag.CLIMBABLE); }
    @Override public boolean isDoor(BlockPos pos) { return world.is(pos, Tag.DOORS); }

    @Override
    public boolean isHazard(BlockPos pos) {
        return HAZARDS.contains(world.block(pos).id());
    }

    @Override
    public boolean isBreakable(BlockPos pos) {
        String id = world.block(pos).id();
        return world.isSolid(pos) && !isHazard(pos) && !id.equals("minecraft:bedrock")
                && breakThrough.canBreak(id);
    }

    @Override
    public double breakCost(BlockPos pos) {
        String id = world.block(pos).id();
        if (id.endsWith("_leaves")) return 0.5;
        if (id.equals("minecraft:gravel") || id.equals("minecraft:sand")) return 0.8;
        if (id.equals("minecraft:dirt") || id.equals("minecraft:grass_block")) return 1.0;
        if (id.equals("minecraft:netherrack")) return 1.5;
        if (id.equals("minecraft:stone") || id.equals("minecraft:cobblestone")
                || id.equals("minecraft:andesite") || id.equals("minecraft:granite")
                || id.equals("minecraft:diorite")) return 2.0;
        if (id.equals("minecraft:deepslate") || id.equals("minecraft:cobbled_deepslate")) return 2.5;
        return 3.0;
    }

    @Override public int minY() { return world.minY(); }
    @Override public int maxY() { return world.maxY(); }
}
