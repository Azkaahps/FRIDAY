package com.gadgetman.jarvis.nav;

import com.gadgetman.jarvis.core.world.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * Chains a long trip from the budget-sized searches A* can actually finish
 * (FB-24). Each partial path ends at the node nearest the goal; the next
 * search starts there, so a destination beyond one search's radius is reached
 * segment by segment instead of failing once.
 */
public final class PathChainer {

    private final AStar astar;
    private final int maxSegments;

    public PathChainer(AStar astar) {
        this(astar, 64);
    }

    public PathChainer(AStar astar, int maxSegments) {
        this.astar = astar;
        this.maxSegments = Math.max(1, maxSegments);
    }

    /**
     * Find a path from {@code from} to {@code to}, chaining partial searches.
     * The result is partial only when a whole search made no progress or the
     * segment cap was hit.
     */
    public Path chain(BlockPos from, BlockPos to) {
        List<Path.Step> steps = new ArrayList<>();
        BlockPos cursor = from;
        for (int segment = 0; segment < maxSegments; segment++) {
            Path leg = astar.find(cursor, to);
            if (leg.isEmpty()) {
                return new Path(steps, true, leg.nodesExpanded());
            }
            if (!leg.partial()) {
                steps.addAll(leg.steps());
                return new Path(steps, false, leg.nodesExpanded());
            }
            // Append this leg's steps, minus the one that joins to the previous leg.
            int skip = steps.isEmpty() ? 0 : 1;
            for (int i = skip; i < leg.size(); i++) steps.add(leg.step(i));
            BlockPos end = leg.end();
            if (end.equals(cursor)) {
                return new Path(steps, true, leg.nodesExpanded());   // stuck: no progress
            }
            cursor = end;
        }
        return new Path(steps, true, -1);
    }
}
