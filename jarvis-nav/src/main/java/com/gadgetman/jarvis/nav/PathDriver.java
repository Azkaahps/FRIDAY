package com.gadgetman.jarvis.nav;

import com.gadgetman.jarvis.ai.BreakThroughPolicy;
import com.gadgetman.jarvis.core.platform.Config;
import com.gadgetman.jarvis.core.platform.Platform;
import com.gadgetman.jarvis.core.platform.Task;
import com.gadgetman.jarvis.core.platform.World;
import com.gadgetman.jarvis.core.world.BlockPos;
import com.gadgetman.jarvis.core.world.BlockState;
import com.gadgetman.jarvis.core.world.Item;
import com.gadgetman.jarvis.core.world.Look;
import com.gadgetman.jarvis.core.world.Vec3;
import com.gadgetman.jarvis.nav.AStar;
import com.gadgetman.jarvis.nav.ChunkCacheTerrain;
import com.gadgetman.jarvis.nav.MoveType;
import com.gadgetman.jarvis.nav.Path;
import com.gadgetman.jarvis.nav.PathChainer;
import com.gadgetman.jarvis.nav.PathFollower;
import com.gadgetman.jarvis.nav.Terrain;

/**
 * Drives a butler across a long trip with the Baritone-class planner (FB-24):
 * our {@link AStar} path (with BREAK / PARKOUR / FALL / BRIDGE moves), a
 * chunk cache, segment chaining, and the anti-stuck watchdog — while the
 * platform still does the physical walking between waypoints.
 *
 * <p>How the body actually moves is delegated to a {@link Mover} (Citizens on
 * Paper, a fake driver elsewhere). Each tick the driver advances the path as
 * the butler arrives at nodes, performs the special moves (breaks the block
 * a BREAK step needs, places the block a BRIDGE step needs), and watches for
 * stalls: repath, then teleport only as the last resort and only within
 * {@code pathing.teleport-last-resort-range}.
 */
public final class PathDriver {

    /** Config, all under {@code pathing}. */
    public record Settings(int nodeBudget, int maxFall, boolean parkour, boolean breakThrough,
                           boolean bridge, int repathAfterStuckTicks, int teleportLastResortRange,
                           int cacheChunks, String bridgeBlock) {
        public static Settings from(Config cfg, BreakThroughPolicy policy) {
            int radius = cfg.getInt("pathing.segment-chunk-radius", 8);
            return new Settings(
                    Math.max(200, radius * 250),
                    cfg.getInt("pathing.max-fall", 3),
                    cfg.getBoolean("pathing.allow-parkour", true),
                    policy.enabled() || cfg.getBoolean("pathing.allow-break-through", false),
                    cfg.getBoolean("pathing.allow-place-bridge", true),
                    cfg.getInt("pathing.repath-after-stuck-ticks", 60),
                    cfg.getInt("pathing.teleport-last-resort-range", 32),
                    cfg.getInt("pathing.cache-chunks", 4096),
                    cfg.getString("pathing.bridge-block", "minecraft:cobblestone"));
        }
    }

    /** How the body moves: navigate a short waypoint, or abort the run. */
    public interface Mover {
        /** Point the body at {@code standAt} and start walking. */
        void moveTo(Vec3 standAt);

        /** Stop trying; the body teleports to {@code standAt} (last resort). */
        void teleport(Vec3 standAt, Look look);
    }

    private final Platform platform;
    private final World world;
    private final Settings settings;
    private final Terrain terrain;
    private final AStar astar;
    private final PathChainer chainer;

    private Task task;
    private PathFollower follower;
    private Path current;

    public PathDriver(Platform platform, World world, BreakThroughPolicy policy) {
        this.platform = platform;
        this.world = world;
        this.settings = Settings.from(platform.config(), policy);
        WorldTerrain base = new WorldTerrain(world, policy);
        this.terrain = new ChunkCacheTerrain(base, settings.cacheChunks());
        AStar.Options.Abilities abilities = new AStar.Options.Abilities(
                settings.breakThrough(), true, settings.parkour(), settings.bridge(),
                settings.maxFall(), 0.35);
        this.astar = new AStar(terrain, new AStar.Options(settings.nodeBudget(),
                3, 12, true, true, true, abilities));
        this.chainer = new PathChainer(astar);
    }

    public Terrain terrain() {
        return terrain;
    }

    /** Start walking from {@code from} to {@code to}. Safe to call again to re-plan. */
    public void go(Vec3 from, Vec3 to, Mover mover) {
        stop();
        Path path = chainer.chain(from.block(), to.block());
        current = path;
        follower = new PathFollower(path);
        task = platform.scheduler().every(1L, 1L, t -> tick(mover));
    }

    public boolean isRunning() {
        return task != null && !task.isCancelled();
    }

    public void stop() {
        if (task != null) task.cancel();
        task = null;
        follower = null;
    }

    private void tick(Mover mover) {
        if (follower == null || follower.isDone()) {
            stop();
            return;
        }
        if (follower.hasStrayed()) {
            replan(mover);
            return;
        }
        Path.Step step = current.step(follower.index());
        if (step.via() == MoveType.BREAK) {
            breakStep(step.pos());
        } else if (step.via() == MoveType.BRIDGE) {
            placeStep(step.pos());
        }
        mover.moveTo(step.pos().standing());
    }

    private void replan(Mover mover) {
        BlockPos from = follower.target() == null ? null : follower.target().block();
        BlockPos to = current == null || current.end() == null ? from : current.end();
        Path p = chainer.chain(from, to);
        if (p.isEmpty() || p.partial()) {
            stop();      // genuinely blocked; the caller's own watchdog may teleport
            return;
        }
        current = p;
        follower = new PathFollower(p);
    }

    /** The body has stopped making progress: repath once, then a short teleport. */
    public void onStuck(Vec3 pos, Mover mover) {
        if (!isRunning()) return;
        BlockPos to = current == null || current.end() == null ? pos.block() : current.end();
        Path p = chainer.chain(pos.block(), to);
        if (!p.isEmpty() && !p.partial() && p.size() < current.size() * 2) {
            current = p;
            follower = new PathFollower(p);
            return;
        }
        if (pos.distance(to.standing()) <= settings.teleportLastResortRange()) {
            mover.teleport(to.standing(), new Look(0, 0));
            stop();
        }
    }

    /** Open the block a BREAK step priced in (feet and, if priced, the head block). */
    private void breakStep(BlockPos at) {
        world.breakNaturally(at, Item.EMPTY);
        if (world.isSolid(at.above())) world.breakNaturally(at.above(), Item.EMPTY);
    }

    /** Place the bridge block under the BRIDGE step's feet. */
    private void placeStep(BlockPos at) {
        BlockPos below = at.below();
        if (world.block(below).isAir()) {
            world.setBlock(below, BlockState.of(settings.bridgeBlock()), false);
        }
    }
}
