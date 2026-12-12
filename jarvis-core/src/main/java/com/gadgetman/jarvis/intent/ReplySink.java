package com.gadgetman.jarvis.intent;

import com.gadgetman.jarvis.core.platform.Config;
import com.gadgetman.jarvis.core.platform.Owner;
import com.gadgetman.jarvis.core.platform.Platform;
import com.gadgetman.jarvis.core.text.Colors;

import java.util.UUID;

/**
 * The one place that knows where an AI reply goes (FB-22).
 *
 * <p>Every reply Jarvis produces as a chat line — the final answer, the
 * streamed sentence, a provider error and an action result — is routed here.
 * The sender's per-player choice (see {@link ReplyVisibilityStore}, default
 * from {@code ai.reply-visibility}) decides between:
 *
 * <ul>
 *   <li>{@code private} — exactly what the plugin did before: the line is
 *       sent to the player who asked, formatted as today.</li>
 *   <li>{@code public} — the line is broadcast to every online player with
 *       a plain {@code Jarvis: } prefix (not the vanilla {@code [Server]}
 *       format), gated per kind by {@code ai.public-includes-thinking} and
 *       {@code ai.public-includes-errors}.</li>
 * </ul>
 *
 * <p>{@link Kind#ACTION} results are always delivered to the requester only:
 * an action that was itself public (a broadcast, a server announcement) must
 * not be echoed to everyone a second time.
 *
 * <p>Platform-free: everything goes through {@link Platform} and {@link Owner}.
 */
public final class ReplySink {

    /** What kind of line is being delivered; decides the public-mode gates. */
    public enum Kind {
        /** The AI's finished answer. */
        ANSWER,
        /** A sentence streamed while the model is still writing (FB-05). */
        THINKING,
        /** A provider error or refusal. */
        ERROR,
        /** The mechanical result of an action the player asked for. */
        ACTION
    }

    private final Platform platform;
    private final Config config;
    private final ReplyVisibilityStore store;

    public ReplySink(Platform platform, ReplyVisibilityStore store, Config config) {
        this.platform = platform;
        this.store = store;
        this.config = config;
    }

    /** Deliver a reply line to {@code player}, honouring their visibility mode. */
    public void deliver(Owner player, String text, Kind kind) {
        boolean publicMode = ReplyVisibilityStore.PUBLIC.equals(store.effective(player.id()));
        if (publicMode && allowedPublic(kind)) {
            String prefix = config.getString("ai.public-reply-prefix", "");
            platform.players().broadcast(prefix + publicLine(text, kind));
        } else {
            player.message(displayLine(text, kind));
        }
    }

    /** Toggle one player's mode; returns the new mode. Menu convenience. */
    public String toggle(UUID player) {
        return store.toggle(player);
    }

    /** The player's effective mode: "private" or "public". */
    public String mode(Owner player) {
        return store.effective(player.id());
    }

    /** Whether a kind is broadcast at all in public mode. */
    private boolean allowedPublic(Kind kind) {
        return switch (kind) {
            case ANSWER -> true;
            case THINKING -> config.getBoolean("ai.public-includes-thinking", true);
            case ERROR -> config.getBoolean("ai.public-includes-errors", true);
            case ACTION -> false;   // never echo an action's own public broadcast
        };
    }

    /** How the requester sees the line: same formatting as the pre-FB-22 chat. */
    private String displayLine(String text, Kind kind) {
        return switch (kind) {
            case ANSWER, THINKING -> Colors.jarvis(text);
            case ERROR, ACTION -> text;
        };
    }

    /** How everyone sees it: a plain Jarvis prefix, once. */
    private String publicLine(String text, Kind kind) {
        String line = displayLine(text, kind);
        String stripped = Colors.strip(line);
        if (stripped.startsWith("Jarvis: ")) {
            return line;                       // already prefixed (ERROR/ACTION lines)
        }
        return Colors.AQUA + "Jarvis: " + Colors.WHITE + text;
    }
}
