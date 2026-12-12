package com.gadgetman.jarvis.ai;

import com.gadgetman.jarvis.core.platform.Config;
import com.gadgetman.jarvis.core.config.YamlConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FB-23 — BreakThroughPolicy: the movement planner's own breaking is gated by
 * {@code ai.break-through} + the whitelist; explicit break orders bypass it.
 */
class BreakThroughTest {

    private static BreakThroughPolicy policy(String yaml) {
        Config cfg = YamlConfig.parse(yaml == null ? "" : yaml);
        return BreakThroughPolicy.from(cfg);
    }

    @Test
    @DisplayName("break-through off: the planner can never break, even for whitelisted blocks")
    void offNeverBreaks() {
        BreakThroughPolicy p = policy("ai:\n  break-through: false\n");
        assertFalse(p.enabled());
        assertFalse(p.canBreak("minecraft:stone"));
        assertFalse(p.canBreak("minecraft:dirt"));
        assertFalse(p.canBreak("minecraft:bedrock"));
    }

    @Test
    @DisplayName("break-through on but a block outside the whitelist stays unbreakable")
    void whitelistOutsideStaysSafe() {
        BreakThroughPolicy p = policy("ai:\n  break-through: true\n");
        assertTrue(p.canBreak("minecraft:stone"));
        assertTrue(p.canBreak("dirt"));
        assertFalse(p.canBreak("minecraft:chest"));
        assertFalse(p.canBreak("minecraft:obsidian"));
        assertFalse(p.canBreak("minecraft:tnt"));
    }

    @Test
    @DisplayName("a custom whitelist replaces the defaults; [none] breaks nothing")
    void customWhitelist() {
        BreakThroughPolicy p = policy("ai:\n  break-through: true\n  break-through-whitelist:\n    - deepslate\n");
        assertTrue(p.canBreak("minecraft:deepslate"));
        assertFalse(p.canBreak("minecraft:stone"), "the custom list replaced the defaults");

        BreakThroughPolicy none = policy("ai:\n  break-through: true\n  break-through-whitelist:\n    - none\n");
        assertFalse(none.canBreak("minecraft:deepslate"));
        assertFalse(none.canBreak("minecraft:dirt"));
    }
}
