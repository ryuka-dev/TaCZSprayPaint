package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * A client's copy of the unlock views the server sent: every player's round, choices and (while a choice needs them)
 * looks, the player's own balances, pity and looks, which guns each look of the server's table goes on, and the rules
 * and pools draws go by there. Read only: what the server says is taken as it is, nothing here is an authority. The
 * client's game thread's.
 *
 * <p>The answer to a request comes after what it changed ({@code UnlockSync}): on {@code DONE} this holds the new state.
 * {@link #version} changes with anything here, for whoever keeps what they worked out from it.
 */
public final class UnlockProjection {
    /** One player's view as sent: a part not sent yet is the empty one. */
    public record View(int round, UnlockWire.Config config, List<String> unlocked) {
        static final View NONE = new View(0, UnlockWire.Config.NONE, List.of());
    }

    private final Map<UUID, View> views = new LinkedHashMap<>();
    @Nullable
    private UnlockWire.Mine mine;
    private LookTable table = LookTable.NONE;
    @Nullable
    private RulesWire.Rules rules;
    private long version;

    /** A {@link UnlockWire#encode(UnlockWire.Looks) Looks} message: decoded and taken, or refused whole. */
    public void acceptLooks(byte[] bytes) {
        UnlockWire.Looks looks = UnlockWire.decodeLooks(bytes);
        if (looks.reset()) {
            // the first thing a server says of players: the balances of one before it are not this one's
            views.clear();
            mine = null;
        }
        for (UnlockWire.Entry e : looks.entries()) {
            if (e.forget()) {
                views.remove(e.player());
                continue;
            }
            View was = views.getOrDefault(e.player(), View.NONE);
            views.put(e.player(), new View(e.round() != null ? e.round() : was.round(),
                    e.config() != null ? e.config() : was.config(),
                    e.unlocked() != null ? e.unlocked() : was.unlocked()));
        }
        version++;
    }

    /** A {@link UnlockWire#encode(UnlockWire.Mine) Mine} message: decoded and taken, or refused whole. */
    public void acceptMine(byte[] bytes) {
        mine = UnlockWire.decodeMine(bytes);
        version++;
    }

    /**
     * The catalog's table of which guns each look goes on ({@link UnlockWire#encodeTable}); empty bytes for none (spray
     * mode). One that does not read leaves no table, and is refused. Each one taken is a new {@link #table()}, even
     * when it says the same.
     */
    public void acceptTable(byte[] bytes) {
        version++;
        table = LookTable.NONE;
        if (bytes.length > 0) {
            table = UnlockWire.decodeTable(bytes);
        }
    }

    /**
     * What the catalog has of unlock mode, taken together, so that nobody sees the new table with the rules before it:
     * the table ({@link #acceptTable}) and the rules ({@link RulesWire#encode}, empty bytes for none). One that does
     * not read is left out alone and told to {@code refused}, with what it is.
     */
    public void acceptCatalog(byte[] tableBytes, byte[] rulesBytes, BiConsumer<String, UnlockWire.Bad> refused) {
        rules = null;
        try {
            acceptTable(tableBytes);
        } catch (UnlockWire.Bad e) {
            refused.accept("table of guns", e);
        }
        if (rulesBytes.length > 0) {
            try {
                rules = RulesWire.decode(rulesBytes, table.bound());
            } catch (UnlockWire.Bad e) {
                refused.accept("rules", e);
            }
        }
    }

    /** Forgets everything the server sent (leaving it, or a server in spray mode). */
    public void clear() {
        views.clear();
        mine = null;
        table = LookTable.NONE;
        rules = null;
        version++;
    }

    /** Which guns each look of the server's table goes on; empty in spray mode. */
    public Map<String, Set<String>> gunsOfLook() {
        return table.gunsOfLook();
    }

    /** The server's table of which looks go on which guns; {@link LookTable#NONE} in spray mode. */
    public LookTable table() {
        return table;
    }

    /**
     * What draws and exchanges go by on this server; null in spray mode, and when the server could not send them. Each
     * catalog's is a new one, even when it says the same.
     */
    @Nullable
    public RulesWire.Rules rules() {
        return rules;
    }

    /** A number that changes whenever anything here does. */
    public long version() {
        return version;
    }

    @Nullable
    public View view(UUID player) {
        return views.get(player);
    }

    public Map<UUID, View> views() {
        return Collections.unmodifiableMap(views);
    }

    /** The player's own balances, pity and looks; null until the server has sent them. */
    @Nullable
    public UnlockWire.Mine mine() {
        return mine;
    }

    /**
     * A digest of every view, by player, in the bytes the server sends them as: the same as {@link SyncState#digest}
     * when the client holds what the server sent.
     */
    public String digest() {
        Map<UUID, byte[][]> parts = new TreeMap<>();
        views.forEach((p, v) -> parts.put(p, new byte[][] {UnlockWire.round(v.round()), UnlockWire.config(v.config()),
                UnlockWire.unlocked(v.unlocked())}));
        return digest(parts);
    }

    static String digest(Map<UUID, byte[][]> parts) {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            parts.forEach((p, bytes) -> {
                d.update(p.toString().getBytes(StandardCharsets.US_ASCII));
                for (byte[] b : bytes) {
                    d.update(b);
                }
            });
            return HexFormat.of().formatHex(d.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Players by id, for a check's log line. */
    public List<UUID> players() {
        return new ArrayList<>(views.keySet());
    }
}
