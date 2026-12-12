package com.gadgetman.jarvis.building;

import com.gadgetman.jarvis.core.testing.FakeWorld;
import com.gadgetman.jarvis.core.world.BlockPos;
import com.gadgetman.jarvis.core.world.Ids;
import com.gadgetman.jarvis.core.world.Vec3;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FB-21 — PreviewService math: outlines, collisions, transforms.
 */
class PreviewServiceTest {

    private static BlockPos bp(int x, int y, int z) {
        return new BlockPos(x, y, z);
    }

    private static List<BlockPos> slab() {
        return List.of(bp(0, 64, 0), bp(1, 64, 0), bp(0, 65, 0), bp(1, 65, 0));
    }

    @Test
    @DisplayName("a clean plan over air has zero collisions and a box-mode outline on the perimeter")
    void cleanPlanOutlinesTheBox() {
        FakeWorld world = FakeWorld.overworld();
        List<BlockPos> plan = slab();

        assertEquals(0, PreviewService.collisions(world, plan).size());
        List<Vec3> outline = PreviewService.outline(plan, "box", 2);
        assertFalse(outline.isEmpty());
        for (Vec3 v : outline) {
            boolean onEdge = v.x() == 0 || v.x() == 2 || v.y() == 64 || v.y() == 66 || v.z() == 0 || v.z() == 1;
            assertTrue(onEdge, "outline point off the box: " + v);
        }
        assertEquals(20, outline.size(), "12-edge box at spacing 2 for a 2x2x1 plan");
    }

    @Test
    @DisplayName("a plan that overwrites 3 blocks reports exactly those, with the right percent")
    void collisionsAreReportedExactly() {
        FakeWorld world = FakeWorld.overworld();
        world.set(0, 64, 0, Ids.STONE);
        world.set(1, 64, 0, Ids.STONE);
        world.set(0, 65, 0, Ids.STONE);
        List<BlockPos> plan = slab();

        List<BlockPos> hits = PreviewService.collisions(world, plan);
        assertEquals(3, hits.size());
        assertTrue(hits.contains(bp(0, 64, 0)));
        assertTrue(hits.contains(bp(1, 64, 0)));
        assertTrue(hits.contains(bp(0, 65, 0)));
        assertEquals(75, PreviewService.collisionPercent(hits, plan));
    }

    @Test
    @DisplayName("shell mode keeps the surface, never the volume's inside")
    void shellExcludesInterior() {
        FakeWorld world = FakeWorld.overworld();
        List<BlockPos> cube = new ArrayList<>();
        for (int x = 0; x < 3; x++)
            for (int y = 0; y < 3; y++)
                for (int z = 0; z < 3; z++) cube.add(bp(x, y, z));

        List<Vec3> outline = PreviewService.outline(cube, "shell", 1);
        assertFalse(outline.contains(new Vec3(1.5, 1.5, 1.5)), "the centre block must not be drawn");
        Set<BlockPos> all = new HashSet<>(cube);
        for (Vec3 v : outline) {
            // Shell points sit at block centres (0.5 offsets); box-edge points
            // run on the outer grid lines at integer coords and may be one
            // block outside the plan.
            if (v.x() % 1 == 0 && v.y() % 1 == 0 && v.z() % 1 == 0) continue;
            BlockPos b = new BlockPos((int) v.x(), (int) v.y(), (int) v.z());
            assertTrue(all.contains(b), "shell point not a plan block: " + v);
        }
    }

    @Test
    @DisplayName("slide +X 3 then rotate 90° lands on the rotation matrix coordinates")
    void slideThenRotateFollowsTheMatrix() {
        List<BlockPos> base = List.of(bp(1, 64, 1), bp(2, 64, 1), bp(1, 64, 2));
        PreviewService.Transform t = PreviewService.Transform.identity().slid(3, 0, 0).rotated();

        List<BlockPos> out = PreviewService.apply(t, base);
        Set<BlockPos> got = new HashSet<>(out);
        Set<BlockPos> want = Set.of(bp(4, 64, 1), bp(4, 64, 0), bp(5, 64, 1));
        assertEquals(want, got, "rotate 90° cw around the box centre");

        // Nothing may fall outside the box of the new positions.
        BlockPos[] box = BuildPolicy.bounds(out);
        for (BlockPos p : out) {
            assertTrue(p.x() >= box[0].x() && p.x() <= box[1].x()
                            && p.y() >= box[0].y() && p.y() <= box[1].y()
                            && p.z() >= box[0].z() && p.z() <= box[1].z());
        }
    }

    @Test
    @DisplayName("drag-to-me re-anchors the plan's box minimum at the player's block")
    void dragToMeAnchorsAtPlayer() {
        List<BlockPos> base = List.of(bp(1, 64, 1), bp(2, 64, 1), bp(1, 64, 2));
        PreviewService.Transform t = PreviewService.Transform.identity().draggedTo(bp(10, 64, 10));

        List<BlockPos> out = PreviewService.apply(t, base);
        BlockPos[] box = BuildPolicy.bounds(out);
        assertEquals(bp(10, 64, 10), box[0]);
    }
}
