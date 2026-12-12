package com.gadgetman.jarvis.building;

import com.gadgetman.jarvis.core.platform.World;
import com.gadgetman.jarvis.core.world.BlockPos;
import com.gadgetman.jarvis.core.world.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Preview math for a build or a schematic paste (FB-21), platform-free.
 *
 * <p>Turns a list of target positions into the pieces a preview needs: the
 * outline points (a Litematica-style box, optionally with a sampled shell),
 * the collisions (target positions that already hold a non-air block), and
 * the collision report the player sees. Transforms — slide, rotate, flip,
 * drag-to-me — are pure functions over the position list, so every preview
 * redraw is recomputed from the same base plan.
 */
public final class PreviewService {

    private PreviewService() {
    }

    /** The accumulated transform applied to a preview (FB-21). */
    public record Transform(int dx, int dy, int dz, int rot90, boolean flipX, boolean flipZ, BlockPos anchor) {

        public static Transform identity() {
            return new Transform(0, 0, 0, 0, false, false, null);
        }

        public Transform slid(int mx, int my, int mz) {
            return new Transform(dx + mx, dy + my, dz + mz, rot90, flipX, flipZ, anchor);
        }

        public Transform rotated() {
            return new Transform(dx, dy, dz, rot90 + 1, flipX, flipZ, anchor);
        }

        public Transform flippedX() {
            return new Transform(dx, dy, dz, rot90, !flipX, flipZ, anchor);
        }

        public Transform flippedZ() {
            return new Transform(dx, dy, dz, rot90, flipX, !flipZ, anchor);
        }

        public Transform draggedTo(BlockPos player) {
            return new Transform(0, 0, 0, rot90, flipX, flipZ, player);
        }
    }

    /** The base plan with the transform applied: where the blocks would go now. */
    public static List<BlockPos> apply(Transform t, List<BlockPos> base) {
        List<BlockPos> out = new ArrayList<>(base.size());
        for (BlockPos p : base) out.add(p.offset(t.dx(), t.dy(), t.dz()));

        BlockPos[] box = BuildPolicy.bounds(out);
        int cx = (box[0].x() + box[1].x()) / 2;
        int cz = (box[0].z() + box[1].z()) / 2;
        int r = ((t.rot90() % 4) + 4) % 4;
        for (int i = 0; i < out.size(); i++) {
            BlockPos p = out.get(i);
            int x = p.x(), z = p.z();
            if (t.flipX()) x = 2 * cx - x;
            if (t.flipZ()) z = 2 * cz - z;
            for (int k = 0; k < r; k++) {
                int nx = cx + (z - cz);
                z = cz - (x - cx);
                x = nx;
            }
            out.set(i, new BlockPos(x, p.y(), z));
        }

        if (t.anchor() != null) {
            BlockPos[] b2 = BuildPolicy.bounds(out);
            int dx = t.anchor().x() - b2[0].x();
            int dy = t.anchor().y() - b2[0].y();
            int dz = t.anchor().z() - b2[0].z();
            for (int i = 0; i < out.size(); i++) out.set(i, out.get(i).offset(dx, dy, dz));
        }
        return out;
    }

    /** Target positions whose current block is not air: the paste would overwrite them. */
    public static List<BlockPos> collisions(World world, List<BlockPos> positions) {
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : positions) {
            if (!world.block(p).isAir()) out.add(p);
        }
        return out;
    }

    /** How many of the blocks collide, as a percentage of the whole plan. */
    public static int collisionPercent(List<BlockPos> collisions, List<BlockPos> positions) {
        if (positions.isEmpty()) return 0;
        return (int) Math.round(collisions.size() * 100.0 / positions.size());
    }

    /**
     * Outline points for the preview, in the configured mode.
     *
     * @param mode        box | box+shell | shell
     * @param lineSpacing points every N blocks along an edge
     */
    public static List<Vec3> outline(List<BlockPos> positions, String mode, int lineSpacing) {
        if (positions.isEmpty()) return List.of();
        BlockPos[] box = BuildPolicy.bounds(positions);
        List<Vec3> out = new ArrayList<>();
        edges(box[0], box[1], lineSpacing, out);
        if (mode.equals("shell") || mode.equals("box+shell")) {
            shell(positions, box[0], box[1], lineSpacing, out);
        }
        return out;
    }

    /** The twelve box edges, one point every {@code lineSpacing} blocks. */
    private static void edges(BlockPos min, BlockPos max, int lineSpacing, List<Vec3> out) {
        int x0 = min.x(), y0 = min.y(), z0 = min.z();
        int x1 = max.x() + 1, y1 = max.y() + 1, z1 = max.z() + 1;
        int step = Math.max(1, lineSpacing);
        for (int x = x0; x <= x1; x += step) {
            out.add(new Vec3(x, y0, z0));
            out.add(new Vec3(x, y0, z1));
            out.add(new Vec3(x, y1, z0));
            out.add(new Vec3(x, y1, z1));
        }
        for (int y = y0; y <= y1; y += step) {
            out.add(new Vec3(x0, y, z0));
            out.add(new Vec3(x0, y, z1));
            out.add(new Vec3(x1, y, z0));
            out.add(new Vec3(x1, y, z1));
        }
        for (int z = z0; z <= z1; z += step) {
            out.add(new Vec3(x0, y0, z));
            out.add(new Vec3(x0, y1, z));
            out.add(new Vec3(x1, y0, z));
            out.add(new Vec3(x1, y1, z));
        }
    }

    /**
     * The outer surface of the plan, sampled: a block is kept when at least
     * one of its six neighbours is not in the plan. Never the volume's inside.
     */
    private static void shell(List<BlockPos> positions, BlockPos min, BlockPos max,
                              int lineSpacing, List<Vec3> out) {
        Set<BlockPos> set = new HashSet<>(positions);
        int step = Math.max(1, lineSpacing);
        for (BlockPos p : positions) {
            boolean interior = true;
            for (int[] d : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}}) {
                if (!set.contains(p.offset(d[0], d[1], d[2]))) { interior = false; break; }
            }
            if (!interior && (p.x() % step == 0) && (p.z() % step == 0) && (p.y() % step == 0)) {
                out.add(new Vec3(p.x() + 0.5, p.y() + 0.5, p.z() + 0.5));
            }
        }
    }

    /** The bounding box of the current preview, as "w×h×d" text. */
    public static String sizeText(List<BlockPos> positions) {
        if (positions.isEmpty()) return "0×0×0";
        BlockPos[] box = BuildPolicy.bounds(positions);
        return (box[1].x() - box[0].x() + 1) + "×" + (box[1].y() - box[0].y() + 1)
                + "×" + (box[1].z() - box[0].z() + 1);
    }
}
