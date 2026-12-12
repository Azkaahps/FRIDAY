package com.gadgetman.jarvis.nav;

import com.gadgetman.jarvis.core.world.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.gadgetman.jarvis.nav.GridTerrain.Cell.*;
import static org.junit.jupiter.api.Assertions.*;

class AStarTest {

    private static List<MoveType> moves(Path p) {
        return p.steps().stream().map(Path.Step::via).toList();
    }

    @Test
    void walksAcrossFlatGround() {
        GridTerrain t = GridTerrain.floor(10);
        Path p = new AStar(t).find(new BlockPos(0, 1, 0), new BlockPos(5, 1, 0));
        assertFalse(p.partial());
        assertEquals(5, p.size());
        assertEquals(new BlockPos(5, 1, 0), p.end());
        assertTrue(moves(p).stream().allMatch(m -> m == MoveType.WALK));
    }

    @Test
    void goalOnTheGroundIsLiftedToTheStandableBlockAbove() {
        GridTerrain t = GridTerrain.floor(10);
        // Caller passes the floor block itself, as a clicked block would be.
        Path p = new AStar(t).find(new BlockPos(0, 1, 0), new BlockPos(3, 0, 0));
        assertEquals(new BlockPos(3, 1, 0), p.end());
    }

    @Test
    void climbsStairsWithStepUps() {
        GridTerrain t = GridTerrain.floor(10);
        // A staircase rising east: x=2 is one high, x=3 two high, x=4 three high, then a landing.
        t.fill(2, 1, -1, 6, 1, 1, STONE);
        t.fill(3, 2, -1, 6, 2, 1, STONE);
        t.fill(4, 3, -1, 6, 3, 1, STONE);
        Path p = new AStar(t).find(new BlockPos(0, 1, 0), new BlockPos(6, 4, 0));
        assertFalse(p.partial());
        assertEquals(new BlockPos(6, 4, 0), p.end());
        assertEquals(3, moves(p).stream().filter(m -> m == MoveType.STEP_UP).count());
    }

    @Test
    void dropsOffALedgeButNotACliff() {
        GridTerrain t = new GridTerrain();
        t.fill(0, 3, 0, 3, 3, 0, STONE);     // a ledge at y=3 (stand at 4)
        t.fill(4, 0, 0, 8, 0, 0, STONE);     // ground 3 below its lip
        Path p = new AStar(t).find(new BlockPos(0, 4, 0), new BlockPos(8, 1, 0));
        assertFalse(p.partial());
        assertTrue(moves(p).contains(MoveType.FALL));   // FB-24: planned drops are FALL

        GridTerrain cliff = new GridTerrain();
        cliff.fill(0, 6, 0, 3, 6, 0, STONE); // six blocks up: too far to drop
        cliff.fill(4, 0, 0, 8, 0, 0, STONE);
        Path none = new AStar(cliff).find(new BlockPos(0, 7, 0), new BlockPos(8, 1, 0));
        assertTrue(none.partial());
    }

    @Test
    void jumpsAOneBlockGap() {
        GridTerrain t = new GridTerrain();
        t.fill(0, 0, 0, 3, 0, 0, STONE);
        t.fill(5, 0, 0, 8, 0, 0, STONE);     // x=4 is a hole with nothing under it
        Path p = new AStar(t).find(new BlockPos(0, 1, 0), new BlockPos(8, 1, 0));
        assertFalse(p.partial());
        assertTrue(moves(p).contains(MoveType.JUMP_GAP));
        assertFalse(p.steps().stream().anyMatch(s -> s.pos().x() == 4));

        AStar.Options noJump = new AStar.Options(4000, 3, 12, true, false, true);
        // FB-24: no jump, but the shallow hole can still be bridged.
        Path bridged = new AStar(t, noJump).find(new BlockPos(0, 1, 0), new BlockPos(8, 1, 0));
        assertFalse(bridged.partial());
        assertFalse(moves(bridged).contains(MoveType.JUMP_GAP));
        assertTrue(moves(bridged).contains(MoveType.BRIDGE));
    }

    @Test
    void crossesAPondAlongTheSurface() {
        GridTerrain t = GridTerrain.floor(10);
        t.fill(2, 0, -2, 5, 0, 2, WATER);    // the floor becomes water for a stretch
        t.fill(2, -1, -2, 5, -1, 2, WATER);
        t.fill(2, -2, -2, 5, -2, 2, STONE);
        Path p = new AStar(t).find(new BlockPos(0, 1, 0), new BlockPos(7, 1, 0));
        assertFalse(p.partial());
        assertEquals(new BlockPos(7, 1, 0), p.end());
        // Surface nodes are floated on the water, not dived through it.
        assertTrue(p.steps().stream().anyMatch(s -> t.isLiquid(s.pos().below())));
        assertFalse(p.steps().stream().anyMatch(s -> t.isLiquid(s.pos())));
    }

    @Test
    void swimsUpAndOutOfAPool() {
        GridTerrain t = GridTerrain.floor(10);
        t.fill(0, 0, -1, 3, 0, 1, WATER);    // a two-deep pool he has fallen into
        t.fill(0, -1, -1, 3, -1, 1, WATER);
        t.fill(0, -2, -1, 3, -2, 1, STONE);
        Path p = new AStar(t).find(new BlockPos(1, -1, 0), new BlockPos(6, 1, 0));
        assertFalse(p.partial());
        assertEquals(new BlockPos(6, 1, 0), p.end());
        assertTrue(moves(p).contains(MoveType.SWIM));
        assertEquals(MoveType.SWIM, p.step(0).via());
    }

    @Test
    void climbsALadder() {
        GridTerrain t = new GridTerrain();
        t.fill(0, 0, 0, 2, 0, 0, STONE);
        t.fill(3, 0, 0, 3, 4, 0, STONE);     // a wall with a ladder on its west face
        t.fill(2, 1, 0, 2, 4, 0, LADDER);
        t.fill(4, 4, 0, 6, 4, 0, STONE);     // roof, level with the wall top, to walk along
        Path p = new AStar(t).find(new BlockPos(0, 1, 0), new BlockPos(6, 5, 0));
        assertFalse(p.partial());
        assertEquals(new BlockPos(6, 5, 0), p.end());
        assertEquals(3, moves(p).stream().filter(m -> m == MoveType.CLIMB_UP).count());
        assertTrue(moves(p).contains(MoveType.STEP_UP));
    }

    @Test
    void walksThroughADoorAndNotAWall() {
        GridTerrain t = GridTerrain.floor(10);
        // The wall reaches past the floored strip on both sides, so there is no way around.
        t.fill(3, 1, -20, 3, 3, 20, STONE);
        t.set(3, 1, 0, DOOR).set(3, 2, 0, DOOR);
        Path p = new AStar(t).find(new BlockPos(0, 1, 0), new BlockPos(6, 1, 0));
        assertFalse(p.partial());
        assertTrue(moves(p).contains(MoveType.DOOR));
        assertTrue(p.steps().stream().anyMatch(s -> s.pos().equals(new BlockPos(3, 1, 0))));

        AStar.Options noDoors = new AStar.Options(4000, 3, 12, true, true, false,
                AStar.Options.Abilities.defaults().withBridge(false).withParkour(false));
        assertTrue(new AStar(t, noDoors).find(new BlockPos(0, 1, 0), new BlockPos(6, 1, 0)).partial());
    }

    @Test
    void neverStepsInLava() {
        GridTerrain t = GridTerrain.floor(10);
        t.fill(2, 1, -1, 2, 1, 1, LAVA);     // a lava strip; the way round is through z=±2
        Path p = new AStar(t).find(new BlockPos(0, 1, 0), new BlockPos(4, 1, 0));
        assertFalse(p.partial());
        assertFalse(p.steps().stream().anyMatch(s -> t.isHazard(s.pos()) || t.isHazard(s.pos().below())));
        assertTrue(p.steps().stream().anyMatch(s -> Math.abs(s.pos().z()) >= 2));
    }

    @Test
    void keepsAwayFromEdgesWhenItCosts() {
        GridTerrain t = new GridTerrain();
        t.fill(0, 0, 0, 10, 0, 3, STONE);    // a strip with a cliff along z=-1 (nothing below)
        Path p = new AStar(t).find(new BlockPos(0, 1, 0), new BlockPos(10, 1, 0));
        assertFalse(p.partial());
        // Both ends are on the edge, but the middle should step in from it.
        assertTrue(p.steps().stream().anyMatch(s -> s.pos().z() >= 1));
    }

    @Test
    void outOfBudgetGivesAPartialPathTowardTheGoal() {
        GridTerrain t = GridTerrain.floor(60);
        Path p = new AStar(t, AStar.Options.defaults().withBudget(30))
                .find(new BlockPos(0, 1, 0), new BlockPos(50, 1, 0));
        assertTrue(p.partial());
        assertFalse(p.isEmpty());
        assertTrue(p.end().x() > 3, "went " + p.end());
        assertTrue(p.nodesExpanded() <= 31);
    }

    @Test
    void noStandableStartGivesEmpty() {
        GridTerrain t = new GridTerrain();
        Path p = new AStar(t).find(new BlockPos(0, 50, 0), new BlockPos(5, 50, 0));
        assertTrue(p.isEmpty());
        assertTrue(p.partial());
    }

    @Test
    void alreadyThereIsAnEmptyCompletePath() {
        GridTerrain t = GridTerrain.floor(5);
        Path p = new AStar(t).find(new BlockPos(1, 1, 1), new BlockPos(1, 1, 1));
        assertTrue(p.isEmpty());
        assertFalse(p.partial());
    }

    // ==================== FB-24: Baritone-class moves ====================

    private static AStar.Options withAbilities(AStar.Options.Abilities a) {
        return AStar.Options.defaults().withAbilities(a);
    }

    @Test
    void breaksThroughAThinWallWithAGoodTool() {
        GridTerrain t = GridTerrain.floor(10);
        // A two-block wall across the world at x=3; the column at z=0 is mineable.
        t.fill(3, 1, -10, 3, 2, 10, STONE);
        t.breakable(3, 1, 0, 2.0).breakable(3, 2, 0, 2.0);

        Path p = new AStar(t, withAbilities(AStar.Options.Abilities.defaults().withBreak(true, true)))
                .find(new BlockPos(0, 1, 0), new BlockPos(6, 1, 0));
        assertFalse(p.partial());
        assertTrue(moves(p).contains(MoveType.BREAK), "a pickaxe makes the wall mineable: " + moves(p));
        assertEquals(1, moves(p).stream().filter(m -> m == MoveType.BREAK).count(),
                "one BREAK opens the two-block column: " + moves(p));
    }

    @Test
    void withoutABreakToolHeRoutsAroundTheWall() {
        GridTerrain t = GridTerrain.floor(10);
        // The wall only covers z>=1, so a detour around its end is possible.
        t.fill(3, 1, 1, 3, 2, 10, STONE);
        t.breakable(3, 1, 1, 2.0).breakable(3, 2, 1, 2.0);

        Path noTool = new AStar(t, withAbilities(AStar.Options.Abilities.defaults().withBreak(true, false)))
                .find(new BlockPos(0, 1, 0), new BlockPos(6, 1, 0));
        assertFalse(noTool.partial());
        assertFalse(moves(noTool).contains(MoveType.BREAK), "without the tool he goes around: " + moves(noTool));
        assertTrue(noTool.steps().stream().anyMatch(s -> s.pos().z() < 1));

        // And with break-through off entirely, the wall is a wall.
        Path off = new AStar(t, AStar.Options.defaults())
                .find(new BlockPos(0, 1, 0), new BlockPos(6, 1, 0));
        assertFalse(off.partial());
        assertFalse(moves(off).contains(MoveType.BREAK));
    }

    @Test
    void parkoursASixBlockHoleButNotAFourBlockOne() {
        GridTerrain three = GridTerrain.floor(10);
        three.fill(1, 0, -10, 3, 0, 10, AIR);   // three empty blocks: landing at x=4
        Path p3 = new AStar(three).find(new BlockPos(0, 1, 0), new BlockPos(4, 1, 0));
        assertFalse(p3.partial());
        assertTrue(moves(p3).contains(MoveType.PARKOUR), "three-block gap is a parkour jump: " + moves(p3));

        GridTerrain four = GridTerrain.floor(10);
        four.fill(1, 0, -10, 4, 0, 10, AIR);    // four empty blocks: landing at x=5
        AStar.Options noBridge = withAbilities(AStar.Options.Abilities.defaults().withBridge(false));
        Path p4 = new AStar(four, noBridge).find(new BlockPos(0, 1, 0), new BlockPos(5, 1, 0));
        assertTrue(p4.partial(), "a four-block gap is too far to parkour: " + moves(p4));
    }

    @Test
    void fallsASafeDropAndRoutesAroundADeepCliff() {
        GridTerrain t = new GridTerrain();
        t.fill(0, 1, -10, 2, 1, 10, STONE);    // a ledge; the ground is two below at y=-1
        t.fill(3, -1, -10, 8, -1, 10, STONE);
        Path p = new AStar(t).find(new BlockPos(0, 2, 0), new BlockPos(8, 0, 0));
        assertFalse(p.partial());
        assertTrue(moves(p).contains(MoveType.FALL));

        GridTerrain cliff = new GridTerrain();
        cliff.fill(0, 20, -10, 2, 20, 10, STONE);   // forty blocks above the ground
        cliff.fill(3, -20, -10, 8, -20, 10, STONE);
        Path none = new AStar(cliff).find(new BlockPos(0, 21, 0), new BlockPos(8, -19, 0));
        assertTrue(none.partial(), "forty blocks with no water is not a planned fall");
    }

    @Test
    void bridgesAShallowHole() {
        GridTerrain t = GridTerrain.floor(10);
        t.fill(1, 0, -10, 1, 0, 10, AIR);      // a one-block gap across the whole strip
        // Without jumping (a jump would clear the same hole) he bridges instead.
        AStar.Options noJump = new AStar.Options(4000, 3, 12, true, false, true);
        Path p = new AStar(t, noJump).find(new BlockPos(0, 1, 0), new BlockPos(2, 1, 0));
        assertFalse(p.partial());
        assertTrue(moves(p).contains(MoveType.BRIDGE), "a shallow hole is bridged: " + moves(p));

        AStar.Options noBridge = new AStar.Options(4000, 3, 12, true, false, true,
                AStar.Options.Abilities.defaults().withBridge(false));
        Path detour = new AStar(t, noBridge).find(new BlockPos(0, 1, 0), new BlockPos(2, 1, 0));
        assertTrue(detour.partial(), "with neither jump nor bridge the hole stops him");
        assertFalse(moves(detour).contains(MoveType.BRIDGE));
    }

    /** A terrain that counts how many times the cache-worthy reads hit it. */
    private static final class CountingTerrain implements Terrain {
        final Terrain delegate;
        long reads;

        CountingTerrain(Terrain delegate) { this.delegate = delegate; }

        @Override public boolean isSolid(BlockPos pos) { reads++; return delegate.isSolid(pos); }
        @Override public boolean isPassable(BlockPos pos) { reads++; return delegate.isPassable(pos); }
        @Override public boolean isLiquid(BlockPos pos) { reads++; return delegate.isLiquid(pos); }
        @Override public boolean isHazard(BlockPos pos) { reads++; return delegate.isHazard(pos); }
        @Override public boolean isClimbable(BlockPos pos) { return delegate.isClimbable(pos); }
        @Override public boolean isDoor(BlockPos pos) { return delegate.isDoor(pos); }
        @Override public boolean isBreakable(BlockPos pos) { return delegate.isBreakable(pos); }
        @Override public double breakCost(BlockPos pos) { return delegate.breakCost(pos); }
        @Override public int minY() { return delegate.minY(); }
        @Override public int maxY() { return delegate.maxY(); }
    }

    @Test
    void chunkCacheCutsRepeatedReadsOfTheSameArea() {
        GridTerrain t = GridTerrain.floor(20);
        t.fill(2, 1, -5, 4, 1, 5, STONE);      // an obstacle so the search touches many cells
        CountingTerrain counted = new CountingTerrain(t);
        ChunkCacheTerrain cached = new ChunkCacheTerrain(counted, 64);

        new AStar(cached).find(new BlockPos(0, 1, 0), new BlockPos(10, 1, 0));   // warm the cache
        long warm = counted.reads;
        assertTrue(warm > 0);
        new AStar(cached).find(new BlockPos(0, 1, 0), new BlockPos(10, 1, 0));
        long afterSecond = counted.reads;

        assertEquals(warm, afterSecond, "the second search should read nothing new from the terrain");
        assertTrue(cached.cacheHits > warm, "hits " + cached.cacheHits + " for " + warm + " warm reads");
    }

    @Test
    void chainsPartialSearchesAcrossABudget() {
        GridTerrain t = GridTerrain.floor(60);
        AStar small = new AStar(t, AStar.Options.defaults().withBudget(40));
        Path single = small.find(new BlockPos(0, 1, 0), new BlockPos(50, 1, 0));
        assertTrue(single.partial(), "a single budgeted search cannot reach 50 blocks");

        Path chained = new PathChainer(small).chain(new BlockPos(0, 1, 0), new BlockPos(50, 1, 0));
        assertFalse(chained.partial(), "chained segments reach the goal");
        assertEquals(new BlockPos(50, 1, 0), chained.end());
        assertTrue(chained.size() >= 50);
    }

    @Test
    void chainingGivesUpWhenASegmentMakesNoProgress() {
        GridTerrain t = GridTerrain.floor(10);
        t.fill(5, 1, -10, 5, 5, 10, STONE);    // an unbreakable wall across the world
        AStar a = new AStar(t, AStar.Options.defaults().withBudget(60));
        Path chained = new PathChainer(a, 8).chain(new BlockPos(0, 1, 0), new BlockPos(10, 1, 0));
        assertTrue(chained.partial());
        assertTrue(chained.end().x() < 5, "stopped at the wall: " + chained.end());
    }
}
