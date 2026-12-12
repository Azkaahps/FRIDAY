package com.gadgetman.jarvis.npc;

import com.gadgetman.jarvis.core.testing.FakeButlers;
import com.gadgetman.jarvis.core.testing.FakeOwner;
import com.gadgetman.jarvis.core.testing.FakeWorld;
import com.gadgetman.jarvis.core.testing.Fixture;
import com.gadgetman.jarvis.core.world.BlockPos;
import com.gadgetman.jarvis.core.world.Ids;
import com.gadgetman.jarvis.core.world.Item;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FB-20 — the deposit chest may be any distance away; only an unloaded chunk
 * stops the run, and the stuck-nudge teleport stays close-range.
 */
class DepositManagerTest {

    private Fixture f;
    private FakeOwner p;

    @BeforeEach
    void boot() throws IOException {
        f = new Fixture();
        p = f.summoned("alice");
        f.butler(p).inventory.set(1, Item.of(Ids.COBBLESTONE, 40));
        p.clearMessages();
    }

    @AfterEach
    void stop() {
        f.close();
    }

    /** Register the chest the player is looking at and start a deposit run. */
    private void chestAt(int x, int z) {
        f.world.container(new BlockPos(x, 64, z), new FakeWorld.FakeContainer(27));
        p.targetBlock = new BlockPos(x, 64, z);
        f.core.butlers().deposits().setChest(p);
        p.clearMessages();
    }

    @Nested
    class DistanceCap {

        @Test
        @DisplayName("a chest 100 blocks away is refused when the default 64-block cap stands")
        void cappedRefusesFarChest() {
            f.platform.butlers().instantTravel = false;
            chestAt(100, 0);

            f.core.butlers().deposits().deposit(p);
            f.tick(40);

            assertTrue(p.wasTold("The chest is rather far from here, sir."),
                    String.join("\n", p.plainMessages()));
            assertEquals(0, f.butler(p).teleports.size(), "a refused run never teleports");
        }

        @Test
        @DisplayName("with cap 0 the same 100-block chest does not refuse: he navigates and deposits")
        void unlimitedAcceptsFarChest() throws IOException {
            f.close();
            f = new Fixture(Fixture.DEFAULT_CONFIG + "chest:\n  max-deposit-distance: 0\n");
            p = f.summoned("alice");
            f.butler(p).inventory.set(1, Item.of(Ids.COBBLESTONE, 40));
            f.platform.butlers().instantTravel = false;
            chestAt(100, 0);

            f.core.butlers().deposits().deposit(p);
            assertTrue(f.butler(p).navigating, "he set off for the far chest");
            f.tick(40);

            assertFalse(p.wasTold("rather far"), String.join("\n", p.plainMessages()));
            assertTrue(f.butler(p).navigating, "still walking, not refused");
        }

        @Test
        @DisplayName("cap 0 and instant travel: the 100-block chest run completes and deposits")
        void unlimitedCompletesDeposit() throws IOException {
            f.close();
            f = new Fixture(Fixture.DEFAULT_CONFIG + "chest:\n  max-deposit-distance: 0\n");
            p = f.summoned("alice");
            f.butler(p).inventory.set(1, Item.of(Ids.COBBLESTONE, 40));
            chestAt(100, 0);

            FakeWorld.FakeContainer chest = (FakeWorld.FakeContainer)
                    f.world.container(new BlockPos(100, 64, 0)).orElseThrow();
            f.core.butlers().deposits().deposit(p);
            f.tick(60);

            assertEquals(40, chest.count(Ids.COBBLESTONE));
            assertFalse(p.wasTold("rather far"), String.join("\n", p.plainMessages()));
        }
    }

    @Nested
    class ChunkGuard {

        @Test
        @DisplayName("a chest in an unloaded chunk cancels the run and never teleports")
        void unloadedChunkCancels() {
            f.platform.butlers().instantTravel = false;
            chestAt(20, 0);
            f.world.allChunksLoaded = false;

            f.core.butlers().deposits().deposit(p);
            f.tick(40);

            assertTrue(p.wasTold("in a chunk nobody has loaded, sir."),
                    String.join("\n", p.plainMessages()));
            assertEquals(0, f.butler(p).teleports.size(), "no teleport for a far/unloaded chest");
            assertFalse(f.butler(p).navigating, "no navigation started at all");
        }

        @Test
        @DisplayName("require-loaded-chunk false ignores the chunk state and walks")
        void loadedChunkOptional() throws IOException {
            f.close();
            f = new Fixture(Fixture.DEFAULT_CONFIG
                    + "chest:\n  max-deposit-distance: 0\n  require-loaded-chunk: false\n");
            p = f.summoned("alice");
            f.butler(p).inventory.set(1, Item.of(Ids.COBBLESTONE, 40));
            f.platform.butlers().instantTravel = false;
            chestAt(20, 0);
            f.world.allChunksLoaded = false;

            f.core.butlers().deposits().deposit(p);

            assertTrue(f.butler(p).navigating, "he walked despite the unloaded chunk state");
            assertFalse(p.wasTold("chunk nobody has loaded"), String.join("\n", p.plainMessages()));
        }
    }

    @Nested
    class StuckNudge {

        private void depositInto(int x) throws IOException {
            f.close();
            f = new Fixture(Fixture.DEFAULT_CONFIG + "chest:\n  max-deposit-distance: 0\n");
            p = f.summoned("alice");
            f.butler(p).inventory.set(1, Item.of(Ids.COBBLESTONE, 40));
            f.platform.butlers().instantTravel = false;
            chestAt(x, 0);
            f.core.butlers().deposits().deposit(p);
        }

        @Test
        @DisplayName("stalled with a close chest: the short-range teleport nudge fires")
        void closeChestNudges() throws IOException {
            depositInto(20);   // ~20 blocks away, under the 32-block nudge cap
            f.tick(260);       // 11+ stalled watchdog cycles

            assertEquals(1, f.butler(p).teleports.size(), "close chest gets the nudge");
        }

        @Test
        @DisplayName("stalled with a distant chest: no teleport, just a report")
        void distantChestReportsOnly() throws IOException {
            depositInto(80);   // ~80 blocks away, beyond the nudge cap
            f.tick(260);

            assertEquals(0, f.butler(p).teleports.size(), "no nudge for a distant chest");
            assertTrue(p.wasTold("not getting any closer to the chest"),
                    String.join("\n", p.plainMessages()));
        }
    }
}
