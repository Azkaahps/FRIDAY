package com.gadgetman.jarvis.intent;

import com.gadgetman.jarvis.DatabaseManager;
import com.gadgetman.jarvis.core.platform.Config;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Where each player's AI-reply visibility lives (FB-22).
 *
 * <p>Per-player choice of {@code private} (only the asker sees Jarvis's
 * replies) or {@code public} (every online player sees them), persisted in
 * the {@code reply_visibility} table so a restart does not reset it. Reads
 * are served from an in-memory cache; writes are cached and written through.
 * With no database (tests, platforms without SQLite) the cache is the store.
 */
public final class ReplyVisibilityStore {

    /** Values stored, mirroring the config option {@code ai.reply-visibility}. */
    public static final String PRIVATE = "private";
    public static final String PUBLIC = "public";

    private final DatabaseManager database;
    private final Config config;
    private final ConcurrentMap<UUID, String> cache = new ConcurrentHashMap<>();

    public ReplyVisibilityStore(Config config, DatabaseManager database) {
        this.config = config;
        this.database = database;
    }

    /** The player's stored mode, or null when they never chose one (use the config default). */
    public String mode(UUID player) {
        String cached = cache.get(player);
        if (cached != null) return cached;
        if (database == null) return null;
        String stored = read(player);
        if (stored != null) cache.put(player, stored);
        return stored;
    }

    /** The mode in effect, falling back to {@code ai.reply-visibility}. Never null. */
    public String effective(UUID player) {
        String mode = mode(player);
        return mode != null ? mode : config.getString("ai.reply-visibility", PRIVATE);
    }

    /** Flip this player's mode; returns the new one. */
    public String toggle(UUID player) {
        String next = PUBLIC.equals(effective(player)) ? PRIVATE : PUBLIC;
        set(player, next);
        return next;
    }

    public void set(UUID player, String mode) {
        cache.put(player, mode);
        if (database == null) return;
        try (Connection c = database.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO reply_visibility (player_id, mode) VALUES (?, ?) "
                             + "ON CONFLICT(player_id) DO UPDATE SET mode = excluded.mode")) {
            ps.setString(1, player.toString());
            ps.setString(2, mode);
            ps.executeUpdate();
        } catch (Exception e) {
            // A failed write must not cost a reply; the cache still serves this session.
            cache.remove(player);
        }
    }

    private String read(UUID player) {
        try (Connection c = database.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT mode FROM reply_visibility WHERE player_id = ?")) {
            ps.setString(1, player.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        } catch (Exception e) {
            return null;
        }
    }
}
