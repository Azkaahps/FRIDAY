package com.gadgetman.jarvis.intent;

import com.gadgetman.jarvis.core.testing.FakeOwner;
import com.gadgetman.jarvis.core.testing.FakePlatform;
import com.gadgetman.jarvis.core.testing.FakePlayers;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FB-22 — ReplySink routes each AI reply privately or publicly per player.
 */
class ReplySinkTest {

    private FakePlatform platform;
    private FakePlayers players;
    private FakeOwner alice;
    private FakeOwner bob;
    private ReplySink sink;

    private void boot(String yaml) throws IOException {
        Path dataDir = Files.createTempDirectory("reply-sink-test");
        platform = new FakePlatform(yaml, dataDir);
        players = platform.players();
        alice = players.join("alice");
        bob = players.join("bob");
        sink = new ReplySink(platform, new ReplyVisibilityStore(platform.config(), null), platform.config());
    }

    @Test
    void privateModeReachesOnlyTheAsker() throws IOException {
        boot("ai:\n  reply-visibility: private\n");

        sink.deliver(alice, "Hello, sir.", ReplySink.Kind.ANSWER);

        assertTrue(alice.plainMessages().contains("Jarvis: Hello, sir."), alice.plainMessages().toString());
        assertTrue(bob.messages.isEmpty(), "bob must not hear a private reply");
        assertTrue(players.broadcasts.isEmpty(), "no broadcast in private mode");
    }

    @Test
    void publicModeReachesEveryoneWithPlainJarvisPrefix() throws IOException {
        boot("ai:\n  reply-visibility: public\n");

        sink.deliver(alice, "Hello, everyone.", ReplySink.Kind.ANSWER);

        assertEquals(1, players.broadcasts.size(), players.broadcasts.toString());
        assertTrue(players.broadcasts.get(0).startsWith("Jarvis: Hello, everyone."));
        assertFalse(players.broadcasts.get(0).contains("[Server]"),
                "public replies use Jarvis's format, not the vanilla broadcast");
        assertTrue(bob.plainMessages().contains("Jarvis: Hello, everyone."),
                "bob heard the public reply");
        assertTrue(alice.plainMessages().contains("Jarvis: Hello, everyone."),
                "alice heard it too");
    }

    @Test
    void thinkingStaysPrivateWhenPublicThinkingIsOff() throws IOException {
        boot("ai:\n  reply-visibility: public\n  public-includes-thinking: false\n");

        sink.deliver(alice, "One moment...", ReplySink.Kind.THINKING);

        assertTrue(players.broadcasts.isEmpty(), "thinking must stay private with the flag off");
        assertTrue(alice.plainMessages().contains("Jarvis: One moment..."));
        assertTrue(bob.messages.isEmpty());
    }

    @Test
    void errorGoesPublicWhenPublicErrorsAreOn() throws IOException {
        boot("ai:\n  reply-visibility: public\n  public-includes-errors: true\n");

        sink.deliver(alice, "Jarvis: The provider gave out, sir.", ReplySink.Kind.ERROR);

        assertEquals(1, players.broadcasts.size());
        assertTrue(players.broadcasts.get(0).startsWith("Jarvis: The provider gave out, sir."));
    }

    @Test
    void actionResultNeverEchoesToEveryone() throws IOException {
        boot("ai:\n  reply-visibility: public\n");

        // A broadcast action already told everyone; the result line is the
        // requester's confirmation and must not be broadcast a second time.
        sink.deliver(alice, "Jarvis: Announced to the server.", ReplySink.Kind.ACTION);

        assertTrue(players.broadcasts.isEmpty(), "an action result must not double-broadcast");
        assertTrue(alice.plainMessages().contains("Jarvis: Announced to the server."));
        assertTrue(bob.messages.isEmpty());
    }

    @Test
    void toggleFlipsThePlayersStoredMode() throws IOException {
        boot("ai:\n  reply-visibility: private\n");

        assertEquals("private", sink.mode(alice));
        assertEquals("public", sink.toggle(alice.id()));
        assertEquals("public", sink.mode(alice));
        assertEquals("private", sink.mode(bob), "toggling alice must not touch bob");
    }
}
