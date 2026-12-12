package com.gadgetman.jarvis.ai;

import com.gadgetman.jarvis.building.BuildPolicy;
import com.gadgetman.jarvis.core.platform.Config;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * When the movement planner may break blocks to open a path (FB-23/FB-24).
 *
 * <p>An explicit {@code break_block} order is always allowed — the player
 * asked for it. This gate is for Jarvis deciding on his own to break through
 * (the pathfinder's BREAK move, FB-24): only when {@code ai.break-through}
 * is on AND the block is on the whitelist.
 */
public final class BreakThroughPolicy {

    /** What he may break to open a path by default (config overrides). */
    public static final Set<String> DEFAULT_WHITELIST = Set.of(
            "stone", "deepslate", "dirt", "grass_block", "netherrack", "oak_leaves",
            "cobblestone", "gravel", "sand", "andesite", "granite", "diorite");

    private final boolean enabled;
    private final Set<String> whitelist;

    private BreakThroughPolicy(boolean enabled, Set<String> whitelist) {
        this.enabled = enabled;
        this.whitelist = whitelist;
    }

    public static BreakThroughPolicy from(Config cfg) {
        List<String> list = cfg.getStringList("ai.break-through-whitelist");
        Set<String> whitelist = new LinkedHashSet<>();
        // An empty list means the defaults; [none] breaks nothing.
        for (String id : list == null || list.isEmpty() ? DEFAULT_WHITELIST : list) {
            String bare = BuildPolicy.bareId(id);
            if (!bare.isEmpty() && !bare.equals("none")) whitelist.add(bare);
        }
        return new BreakThroughPolicy(cfg.getBoolean("ai.break-through", false), whitelist);
    }

    public boolean enabled() {
        return enabled;
    }

    /** True when the planner may break this block to open a path. */
    public boolean canBreak(String blockId) {
        return enabled && whitelist.contains(BuildPolicy.bareId(blockId));
    }
}
