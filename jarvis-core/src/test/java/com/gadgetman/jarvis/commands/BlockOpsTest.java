package com.gadgetman.jarvis.commands;

import com.gadgetman.jarvis.core.testing.FakeOwner;
import com.gadgetman.jarvis.core.testing.Fixture;
import com.gadgetman.jarvis.core.world.BlockPos;
import com.gadgetman.jarvis.core.world.Ids;
import com.gadgetman.jarvis.core.world.Item;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FB-23 — manual block ops: place/break/fill/clear through the ghost preview
 * and the yes/no gate, with Jarvis's inventory as the block source.
 */
class BlockOpsTest {

    private Fixture f;
    private FakeOwner p;

    @BeforeEach
    void boot() throws IOException {
        f = new Fixture();
        p = f.summoned("alice");
        p.clearMessages();
    }

    @AfterEach
    void stop() {
        f.close();
    }

    private static JSONObject pos(int x, int y, int z) {
        JSONObject o = new JSONObject();
        o.put("x", x);
        o.put("y", y);
        o.put("z", z);
        return o;
    }

    private static JSONObject box(int x1, int y1, int z1, int x2, int y2, int z2) {
        JSONObject o = pos(x1, y1, z1);
        o.put("x2", x2);
        o.put("y2", y2);
        o.put("z2", z2);
        return o;
    }

    @Nested
    class Place {

        @Test
        @DisplayName("place_block without Confirm changes nothing; with yes it places and enters undo")
        void placeNeedsConfirm() {
            JSONObject o = pos(2, 64, 0);
            o.put("block", "minecraft:stone");
            f.butler(p).inventory.set(1, Item.of(Ids.STONE, 5));

            f.core.butlers().blockOps().run(p, "place_block", o);
            assertTrue(f.world.block(new BlockPos(2, 64, 0)).isAir(), "nothing placed before yes (FB-23)");
            assertTrue(f.core.butlers().blockOps().hasPending(p));

            f.core.intents().submit(p, "yes", com.gadgetman.jarvis.intent.IntentPipeline.Source.CHAT);
            assertEquals(Ids.STONE, f.world.block(new BlockPos(2, 64, 0)).id());
            assertEquals(1, f.core.undo().historySize(p));
            assertEquals(4, f.butler(p).inventory.get(1).count(), "one stone came out of the bags");
        }

        @Test
        @DisplayName("a place he cannot afford is cancelled with the shortfall named")
        void shortOnBlocks() {
            JSONObject o = box(2, 64, 0, 3, 64, 0);   // 2 blocks
            o.put("block", "minecraft:stone");
            f.butler(p).inventory.set(1, Item.of(Ids.STONE, 1));   // short 1

            f.core.butlers().blockOps().run(p, "fill_area", o);

            assertTrue(p.wasTold("I'm short 1 stone, sir."), String.join("\n", p.plainMessages()));
            assertFalse(f.core.butlers().blockOps().hasPending(p));
            assertTrue(f.world.block(new BlockPos(2, 64, 0)).isAir());
        }

        @Test
        @DisplayName("a fill over block-ops.max-blocks is refused with the limit named")
        void overMaxBlocks() {
            JSONObject o = box(0, 64, 0, 29, 83, 0);  // 30x20x1 = 600 > 512
            o.put("block", "minecraft:stone");

            f.core.butlers().blockOps().run(p, "fill_area", o);

            assertTrue(p.wasTold("600 blocks; the limit is 512, sir."), String.join("\n", p.plainMessages()));
            assertTrue(f.world.block(new BlockPos(0, 64, 0)).isAir());
        }

        @Test
        @DisplayName("a blocked block (TNT) is refused by BuildPolicy")
        void blockedBlockRefused() {
            JSONObject o = pos(2, 64, 0);
            o.put("block", "minecraft:tnt");
            f.butler(p).inventory.set(1, Item.of("minecraft:tnt", 5));

            f.core.butlers().blockOps().run(p, "place_block", o);

            assertTrue(p.wasTold("tnt is blocked"), String.join("\n", p.plainMessages()));
            assertEquals(0, f.world.count("minecraft:tnt"));
        }
    }

    @Nested
    class Break {

        @Test
        @DisplayName("clear_area breaks the blocks and the drops land in Jarvis's bags")
        void clearDropsIntoInventory() {
            f.world.set(2, 64, 0, Ids.STONE);
            f.world.set(3, 64, 0, Ids.STONE);
            f.butler(p).pos = new com.gadgetman.jarvis.core.world.Vec3(2.5, 64, 0.5);

            f.core.butlers().blockOps().run(p, "clear_area", box(2, 64, 0, 3, 64, 0));
            f.core.intents().submit(p, "yes", com.gadgetman.jarvis.intent.IntentPipeline.Source.CHAT);
            f.tick(15);   // break + the 10-tick pickup delay

            assertTrue(f.world.block(new BlockPos(2, 64, 0)).isAir());
            assertTrue(f.world.block(new BlockPos(3, 64, 0)).isAir());
            assertTrue(p.wasTold("Broke 2 blocks"), String.join("\n", p.plainMessages()));
            int stone = 0;
            for (Item i : f.butler(p).inventory) if (!i.isEmpty() && i.id().equals(Ids.STONE)) stone += i.count();
            assertEquals(2, stone, "the broken stone went into the bags");
            assertEquals(1, f.core.undo().historySize(p));
        }
    }
}
