package com.gadgetman.jarvis.npc;

import com.gadgetman.jarvis.ConfirmationManager;
import com.gadgetman.jarvis.building.BuildPolicy;
import com.gadgetman.jarvis.building.PreviewService;
import com.gadgetman.jarvis.building.UndoService;
import com.gadgetman.jarvis.core.platform.Config;
import com.gadgetman.jarvis.core.platform.Entity;
import com.gadgetman.jarvis.core.platform.Owner;
import com.gadgetman.jarvis.core.platform.Platform;
import com.gadgetman.jarvis.core.platform.Task;
import com.gadgetman.jarvis.core.platform.World;
import com.gadgetman.jarvis.core.text.Colors;
import com.gadgetman.jarvis.core.text.RichLine;
import com.gadgetman.jarvis.core.world.BlockPos;
import com.gadgetman.jarvis.core.world.BlockState;
import com.gadgetman.jarvis.core.world.Item;
import com.gadgetman.jarvis.core.world.Vec3;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manual block operations (FB-23): place, break, fill, clear, replace.
 *
 * <p>The AI model and the slash commands both land here. Every op goes through
 * {@link BuildPolicy} and {@link UndoService}, shows a ghost-block preview
 * (FB-21's {@link World#ghostBlocks}, or a line outline above
 * {@code block-ops.max-ghost-blocks}), and waits for yes/no via
 * {@link ConfirmationManager} when {@code block-ops.confirm} is on.
 *
 * <p>Placed blocks come out of Jarvis's inventory (no conjuring unless an op
 * forces {@code block-ops.source: conjure}); broken blocks go into his bags
 * through the normal drop-pickup path.
 */
public class BlockOpsService {

    /** The confirmation action a waiting block op answers to. */
    public static final String CONFIRM_ACTION = "block_ops";

    private final Platform platform;
    private final ButlerHost host;
    private UndoService undo;
    private ConfirmationManager confirmations;
    private final Map<UUID, PendingOp> pending = new ConcurrentHashMap<>();

    public BlockOpsService(Platform platform, ButlerHost host, UndoService undo) {
        this.platform = platform;
        this.host = host;
        this.undo = undo;
    }

    /** Undo is built after the butlers in {@code start()}; wired here. */
    public void setUndo(UndoService undo) {
        this.undo = undo;
    }

    public void setConfirmations(ConfirmationManager confirmations) {
        this.confirmations = confirmations;
    }

    public boolean hasPending(Owner player) {
        return pending.containsKey(player.id());
    }

    // ==================== ENTRY ====================

    /**
     * Run one block op. {@code actionType} is one of place_block, break_block,
     * fill_area, clear_area, replace_area; the JSONObject holds its coordinates
     * and block names.
     */
    public void run(Owner player, String actionType, JSONObject params) {
        ButlerHost host = this.host;
        var butler = host.butler(player);
        if (!butler.isSpawned()) {
            host.say(player, "Summon me first, sir — /jarvis summon.");
            return;
        }
        World world = platform.world(player.world()).orElse(null);
        if (world == null) return;

        boolean place = actionType.equals("place_block") || actionType.equals("fill_area")
                || actionType.equals("replace_area");
        Plan plan = plan(world, actionType, params, player.pos().block());
        if (plan == null) {
            host.say(player, "I need a block name and coordinates for that, sir.");
            return;
        }

        Config cfg = platform.config();
        int maxBlocks = cfg.getInt("block-ops.max-blocks", 512);
        if (plan.positions().size() > maxBlocks) {
            host.say(player, "That's " + plan.positions().size() + " blocks; the limit is " + maxBlocks + ", sir.");
            return;
        }
        if (plan.positions().isEmpty()) {
            host.say(player, "Nothing to do there, sir.");
            return;
        }

        List<String> violations = place
                ? BuildPolicy.check(BuildPolicy.from(cfg), plan.positions(), plan.specs(),
                        player.pos().block(), world.minY(), world.maxY())
                : BuildPolicy.check(BuildPolicy.from(cfg), plan.positions(), List.of(),
                        player.pos().block(), world.minY(), world.maxY());
        if (!violations.isEmpty()) {
            host.say(player, "I can't do that, sir: " + String.join("; ", violations) + ".");
            return;
        }

        if (place && !conjureAllowed(player, cfg)) {
            String shortfall = shortfall(butler, plan.specs());
            if (!shortfall.isEmpty()) {
                host.say(player, "I'm short " + shortfall + ", sir.");
                return;
            }
        }

        boolean needConfirm = cfg.getBoolean("block-ops.confirm", true);
        long expiresAt = System.currentTimeMillis() + 30_000L;
        PendingOp op = new PendingOp(player, actionType, params, world, plan.positions(), plan.specs(), place, expiresAt);
        pending.put(player.id(), op);
        showGhosts(op);
        if (needConfirm && confirmations != null) {
            confirmations.setPending(player.id(), CONFIRM_ACTION, params, describe(actionType, plan));
            player.message(Colors.GOLD + "Jarvis: " + Colors.WHITE + describe(actionType, plan) + "?");
            player.rich(new RichLine()
                    .link(Colors.GREEN + "[Ya]", "/jarvis confirm", "Jalankan aksi blok ini")
                    .link(Colors.RED + " [Tidak]", "/jarvis cancel", "Batalkan aksi blok"));
            player.message(Colors.GRAY + "Ghost blocks show " + (cfg.getInt("block-ops.max-ghost-blocks", 200) > 0 ? "in place" : "") + " until you answer.");
        } else {
            execute(player, op);
        }
    }

    // ==================== PLANNING ====================

    /** A parsed op: where, what (null spec for breaks), and whether it places. */
    record Plan(List<BlockPos> positions, List<String> specs, boolean place) {
    }

    private Plan plan(World world, String actionType, JSONObject p, BlockPos player) {
        switch (actionType) {
            case "place_block" -> {
                String block = p.optString("block", "");
                if (block.isEmpty()) return null;
                return new Plan(List.of(pos(p, player, false)), List.of(block), true);
            }
            case "break_block" -> {
                return new Plan(List.of(pos(p, player, false)), List.of(), false);
            }
            case "fill_area", "clear_area" -> {
                BlockPos a = pos(p, player, true);
                BlockPos b = corner(p, player);
                if (a == null || b == null) return null;
                List<BlockPos> box = box(a, b);
                if (actionType.equals("clear_area")) return new Plan(box, List.of(), false);
                String block = p.optString("block", "");
                if (block.isEmpty()) return null;
                return new Plan(box, repeat(block, box.size()), true);
            }
            case "replace_area" -> {
                BlockPos a = pos(p, player, true);
                BlockPos b = corner(p, player);
                String from = p.optString("from", "");
                String to = p.optString("to", "");
                if (a == null || b == null || from.isEmpty() || to.isEmpty()) return null;
                List<BlockPos> positions = new ArrayList<>();
                List<String> specs = new ArrayList<>();
                for (BlockPos at : box(a, b)) {
                    if (BuildPolicy.bareId(world.block(at).id()).equals(BuildPolicy.bareId(from))) {
                        positions.add(at);
                        specs.add(to);
                    }
                }
                return new Plan(positions, specs, true);
            }
            default -> {
                return null;
            }
        }
    }

    /** The first coordinate block: x,y,z params, defaulting to the player's pos when absent. */
    private BlockPos pos(JSONObject p, BlockPos player, boolean required) {
        if (p.has("x") && p.has("y") && p.has("z")) {
            return new BlockPos(p.getInt("x"), p.getInt("y"), p.getInt("z"));
        }
        if (required) return null;
        return player;
    }

    /** The second corner of a box: x2,y2,z2 (or the first when absent). */
    private BlockPos corner(JSONObject p, BlockPos player) {
        if (p.has("x2") && p.has("y2") && p.has("z2")) {
            return new BlockPos(p.getInt("x2"), p.getInt("y2"), p.getInt("z2"));
        }
        if (p.has("x") && p.has("y") && p.has("z")) {
            return new BlockPos(p.getInt("x"), p.getInt("y"), p.getInt("z"));
        }
        return player;
    }

    private static List<BlockPos> box(BlockPos a, BlockPos b) {
        List<BlockPos> out = new ArrayList<>();
        for (int x = Math.min(a.x(), b.x()); x <= Math.max(a.x(), b.x()); x++)
            for (int y = Math.min(a.y(), b.y()); y <= Math.max(a.y(), b.y()); y++)
                for (int z = Math.min(a.z(), b.z()); z <= Math.max(a.z(), b.z()); z++)
                    out.add(new BlockPos(x, y, z));
        return out;
    }

    private static List<String> repeat(String spec, int n) {
        List<String> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) out.add(spec);
        return out;
    }

    private static String describe(String actionType, Plan plan) {
        return switch (actionType) {
            case "place_block" -> "Taruh " + plan.positions().size() + " blok " + BuildPolicy.bareId(plan.specs().get(0))
                    + " di " + plan.positions().get(0).x() + " " + plan.positions().get(0).y() + " " + plan.positions().get(0).z();
            case "break_block" -> "Hancurkan blok di " + plan.positions().get(0).x() + " "
                    + plan.positions().get(0).y() + " " + plan.positions().get(0).z();
            case "fill_area" -> "Isi " + plan.positions().size() + " blok " + BuildPolicy.bareId(plan.specs().get(0));
            case "clear_area" -> "Bersihkan " + plan.positions().size() + " blok";
            case "replace_area" -> "Ganti " + plan.positions().size() + " blok "
                    + BuildPolicy.bareId(plan.specs().get(0));
            default -> "Aksi blok";
        };
    }

    // ==================== INVENTORY ====================

    private boolean conjureAllowed(Owner player, Config cfg) {
        return cfg.getString("block-ops.source", "jarvis-inventory").equals("conjure")
                && player.hasPermission("jarvis.admin");
    }

    /** "4 stone, 2 planks" for the blocks he lacks; empty when he has everything. */
    private String shortfall(com.gadgetman.jarvis.core.platform.Butler butler, List<String> specs) {
        Map<String, Integer> needed = new java.util.LinkedHashMap<>();
        for (String spec : specs) {
            needed.merge(BuildPolicy.bareId(spec), 1, Integer::sum);
        }
        Map<String, Integer> have = new java.util.HashMap<>();
        for (Item item : butler.inventory()) {
            if (!item.isEmpty()) have.merge(BuildPolicy.bareId(item.id()), item.count(), Integer::sum);
        }
        List<String> missing = new ArrayList<>();
        for (Map.Entry<String, Integer> e : needed.entrySet()) {
            int n = have.getOrDefault(e.getKey(), 0);
            if (n < e.getValue()) missing.add((e.getValue() - n) + " " + e.getKey());
        }
        return String.join(", ", missing);
    }

    /** Take the used blocks out of Jarvis's bags (slots 1+; his hand stays). */
    private void consume(com.gadgetman.jarvis.core.platform.Butler butler, List<String> specs) {
        List<Item> inv = new ArrayList<>(butler.inventory());
        Map<String, Integer> need = new java.util.HashMap<>();
        for (String spec : specs) need.merge(BuildPolicy.bareId(spec), 1, Integer::sum);
        for (int i = 1; i < Math.min(36, inv.size()) && !need.isEmpty(); i++) {
            Item item = inv.get(i);
            if (item.isEmpty()) continue;
            String bare = BuildPolicy.bareId(item.id());
            int take = Math.min(item.count(), need.getOrDefault(bare, 0));
            if (take > 0) {
                need.merge(bare, -take, Integer::sum);
                if (need.get(bare) <= 0) need.remove(bare);
                int left = item.count() - take;
                inv.set(i, left <= 0 ? Item.EMPTY : item.withCount(left));
            }
        }
        butler.setInventory(inv);
    }

    // ==================== PREVIEW ====================

    private static final class PendingOp {
        final Owner player;
        final String actionType;
        final JSONObject params;
        final World world;
        final List<BlockPos> positions;
        final List<String> specs;
        final boolean place;
        long expiresAt;
        Task outline;
        List<Entity> ghosts = List.of();

        PendingOp(Owner player, String actionType, JSONObject params, World world,
                  List<BlockPos> positions, List<String> specs, boolean place, long expiresAt) {
            this.player = player;
            this.actionType = actionType;
            this.params = params;
            this.world = world;
            this.positions = positions;
            this.specs = specs;
            this.place = place;
            this.expiresAt = expiresAt;
        }
    }

    private void showGhosts(PendingOp op) {
        Config cfg = platform.config();
        int maxGhosts = cfg.getInt("block-ops.max-ghost-blocks", 200);
        boolean glowing = cfg.getBoolean("block-ops.ghost-glowing", true);
        if (op.outline != null) op.outline.cancel();
        for (Entity g : op.ghosts) g.remove();
        op.ghosts = List.of();

        if (op.positions.size() <= maxGhosts) {
            int rgb = op.place ? 0x66FF66 : 0xFFB03B;
            op.ghosts = op.world.ghostBlocks(op.positions, glowing, rgb);
            op.outline = platform.scheduler().every(0L, 10L, t -> {
                if (System.currentTimeMillis() > op.expiresAt) {
                    expire(op);
                    return;
                }
            });
        } else {
            // Too many blocks for ghost displays: fall back to the line outline (FB-21).
            List<Vec3> outline = PreviewService.outline(op.positions, "box", 2);
            op.outline = platform.scheduler().every(0L, 10L, t -> {
                if (System.currentTimeMillis() > op.expiresAt) {
                    expire(op);
                    return;
                }
                for (Vec3 v : outline) op.world.particleDust(v, 0x33CCFF, 1.0f);
            });
        }
    }

    private void expire(PendingOp op) {
        if (!pending.remove(op.player.id(), op)) return;
        if (op.outline != null) op.outline.cancel();
        for (Entity g : op.ghosts) g.remove();
        clearPendingConfirmation(op.player);
        op.player.message(Colors.GRAY + "Jarvis: The preview ran out; nothing was changed.");
    }

    // ==================== CONFIRM / CANCEL / EXECUTE ====================

    public boolean confirm(Owner player) {
        PendingOp op = pending.remove(player.id());
        if (op == null) return false;
        if (op.outline != null) op.outline.cancel();
        for (Entity g : op.ghosts) g.remove();
        clearPendingConfirmation(player);
        execute(player, op);
        return true;
    }

    public boolean cancel(Owner player) {
        PendingOp op = pending.remove(player.id());
        if (op == null) return false;
        if (op.outline != null) op.outline.cancel();
        for (Entity g : op.ghosts) g.remove();
        clearPendingConfirmation(player);
        player.message(Colors.GRAY + "Jarvis: Dropped, sir. Nothing was changed.");
        return true;
    }

    private void clearPendingConfirmation(Owner player) {
        if (confirmations != null && CONFIRM_ACTION.equals(confirmations.getPendingAction(player.id()))) {
            confirmations.clearPending(player.id());
        }
    }

    /** Place or break the plan. Server thread; the host's undo records everything. */
    private void execute(Owner player, PendingOp op) {
        var butler = host.butler(player);
        World world = op.world;
        UndoService.Recorder record = undo.begin(player, world, "block-ops: " + op.actionType, false);

        if (op.place) {
            if (!conjureAllowed(player, platform.config())) {
                consume(butler, op.specs);
            }
            int placed = 0;
            for (int i = 0; i < op.positions.size(); i++) {
                BlockPos at = op.positions.get(i);
                BlockState state = resolve(op.specs.get(i));
                if (state == null || state.isAir()) continue;
                BlockState was = world.block(at);
                if (!was.equals(state)) record.record(at, was, state.id());
                world.setBlock(at, state, false);
                placed++;
            }
            undo.commit(record);
            host.say(player, "Placed " + placed + " blocks, sir. /jarvis undo puts them back.");
        } else {
            Item tool = butler.heldItem();
            int broken = 0;
            for (BlockPos at : op.positions) {
                BlockState was = world.block(at);
                if (was.isAir()) continue;
                record.record(at, was, "air");
                world.breakNaturally(at, tool);
                broken++;
            }
            undo.commit(record);
            // Drops land in his bags through the normal pickup path (junk included:
            // a manual break is deliberate).
            int brokenCount = broken;
            if (broken > 0) {
                platform.scheduler().later(10L, () -> {
                    host.pickupNearbyItems(player, butler.pos(), true);
                    host.say(player, "Broke " + brokenCount + " blocks, sir. The spoils are in my bags.");
                });
            } else {
                host.say(player, "Nothing there to break, sir.");
            }
        }
    }

    private BlockState resolve(String spec) {
        String full = spec.contains(":") ? spec : "minecraft:" + spec;
        return platform.blockTypes().parse(full).orElseGet(() -> BlockState.of(full));
    }
}
