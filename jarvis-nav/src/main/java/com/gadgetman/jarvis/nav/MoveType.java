package com.gadgetman.jarvis.nav;

/** How a path gets from one node to the next. The follower drives each differently. */
public enum MoveType {
    START,
    WALK,
    STEP_UP,
    DROP,
    JUMP_GAP,
    SWIM,
    CLIMB_UP,
    CLIMB_DOWN,
    DOOR,
    /** Break the block in front and walk into the gap (FB-24). */
    BREAK,
    /** Sprint-jump a 2-3 block gap, Baritone-style (FB-24). */
    PARKOUR,
    /** A planned drop, safe by construction (FB-24). */
    FALL,
    /** Place a block (below or ahead) to cross a hole (FB-24). */
    BRIDGE
}
