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
import java.util.TreeMap;
import java.util.UUID;

/**
 * A client's copy of the unlock views the server sent: every player's round, choices and (while a choice needs them)
 * looks, and the player's own balances, pity and looks. Read only: what the server says is taken as it is, nothing
 * here is an authority. The client's game thread's.
 */
public final class UnlockProjection {
    /** One player's view as sent: a part not sent yet is the empty one. */
    public record View(int round, UnlockWire.Config config, List<String> unlocked) {
        static final View NONE = new View(0, UnlockWire.Config.NONE, List.of());
    }

    private final Map<UUID, View> views = new LinkedHashMap<>();
    @Nullable
    private UnlockWire.Mine mine;

    /** A {@link UnlockWire#encode(UnlockWire.Looks) Looks} message: decoded and taken, or refused whole. */
    public void acceptLooks(byte[] bytes) {
        UnlockWire.Looks looks = UnlockWire.decodeLooks(bytes);
        if (looks.reset()) {
            views.clear();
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
    }

    /** A {@link UnlockWire#encode(UnlockWire.Mine) Mine} message: decoded and taken, or refused whole. */
    public void acceptMine(byte[] bytes) {
        mine = UnlockWire.decodeMine(bytes);
    }

    public void clear() {
        views.clear();
        mine = null;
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
