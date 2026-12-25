package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * What every client has been sent of the players' views, and what to send next. Not an authority: the records are
 * ({@code UnlockStore}); this only keeps the bytes last sent, so a part that did not change is not sent again and a
 * player joining gets everyone's view without encoding it again.
 *
 * <p>A view has three parts, sent apart: the round (a respawn or a reroll changes only that), the choices, and the
 * looks the player has (sent to others only while a choice is "random from everything unlocked", which needs them).
 * What a player is sent of their own (balances, pity, every look) is apart again. Only looks of the finish table and
 * guns of the server go out: a client could show nothing else.
 *
 * <p>The changes of one tick go out together, in messages of at most {@link UnlockWire#BUDGET} bytes. The server
 * thread's.
 */
public final class SyncState {
    private record Sent(byte[] round, byte[] config, byte[] unlocked) {
    }

    /**
     * What goes out ahead of the answer to a player's request ({@link #early}).
     *
     * @param mine  the player's own data, for them alone; null when unchanged
     * @param looks their view, for everyone; null when unchanged
     */
    public record Early(@Nullable byte[] mine, @Nullable byte[] looks) {
        public static final Early NONE = new Early(null, null);
    }

    /** @param toAll messages for every client; @param mine a message for each of these players alone */
    public record Flush(List<byte[]> toAll, Map<UUID, byte[]> mine) {
    }

    private UnlockFacts facts = UnlockFacts.NONE;
    private final Map<UUID, Sent> sent = new LinkedHashMap<>();
    private final Map<UUID, byte[]> mine = new HashMap<>();
    private final Set<UUID> dirty = new LinkedHashSet<>();
    private final Set<UUID> gone = new LinkedHashSet<>();

    /** New facts (the finish table or the gun packs changed): everyone's view is worked out again. */
    public void facts(UnlockFacts facts) {
        this.facts = facts;
        dirty.addAll(sent.keySet());
        dirty.addAll(mine.keySet());
    }

    /** The player's record changed. */
    public void changed(UUID player) {
        dirty.add(player);
    }

    /**
     * The player joined: what everyone else's view is, for them alone, the first message starting over. Their own view
     * goes to everyone with the next {@link #flush}.
     */
    public List<byte[]> joined(UUID player) {
        gone.remove(player);
        dirty.add(player);
        // the client starts over and knows nothing of them: neither does this, whatever was kept since they left
        // (a request of theirs handled after they left keeps their own data again)
        sent.remove(player);
        mine.remove(player);
        List<byte[]> entries = new ArrayList<>();
        sent.forEach((p, s) -> {
            if (!p.equals(player)) {
                entries.add(entry(p, s, null));
            }
        });
        List<byte[]> out = batches(entries, true);
        return out.isEmpty() ? List.of(UnlockWire.looks(true, List.of())) : out;
    }

    /** The player left: everyone forgets their view with the next {@link #flush}. */
    public void left(UUID player) {
        if (sent.remove(player) != null) {
            gone.add(player);
        }
        mine.remove(player);
        dirty.remove(player);
    }

    public void clear() {
        sent.clear();
        mine.clear();
        dirty.clear();
        gone.clear();
        facts = UnlockFacts.NONE;
    }

    /**
     * What changed since the last flush.
     *
     * @param records  each player's record
     * @param online   whether a player is still on (one who is not is skipped)
     * @param problems a view too large to send, one sentence each (the player's view is then not sent)
     */
    public Flush flush(Function<UUID, UnlockRecord> records, Predicate<UUID> online, Consumer<String> problems) {
        List<byte[]> entries = new ArrayList<>();
        for (UUID p : gone) {
            entries.add(UnlockWire.head(p, true, false, false, false));
        }
        Map<UUID, byte[]> own = new LinkedHashMap<>();
        for (UUID p : dirty) {
            if (!online.test(p)) {
                continue;
            }
            UnlockRecord r = records.apply(p);
            byte[] entry = viewEntry(p, r, problems);
            if (entry != null) {
                entries.add(entry);
            }
            byte[] m = UnlockWire.encode(new UnlockWire.Mine(r.balances(), r.pity(), looks(r.unlocked())));
            if (!Arrays.equals(m, mine.get(p))) {
                if (m.length > UnlockWire.BUDGET) {
                    problems.accept(p + "'s own unlock data is " + m.length + " bytes, more than a message holds: "
                            + "not sent");
                } else {
                    mine.put(p, m);
                    own.put(p, m);
                }
            }
        }
        dirty.clear();
        gone.clear();
        return new Flush(batches(entries, false), Collections.unmodifiableMap(own));
    }

    /**
     * What goes ahead of the answer to the player's request, so that the answer does not arrive before what the request
     * changed: their own data and their view as they are now, each only if it differs from what was last sent; what is
     * sent here is not sent again at the next {@link #flush}. Nothing when the player's record has not changed since the
     * last flush (a request held back by the rate limit, refused, or made in spray mode, where nothing is marked changed);
     * the record is then not even read.
     */
    public Early early(UUID player, Supplier<UnlockRecord> record, Consumer<String> problems) {
        if (!dirty.contains(player)) {
            return Early.NONE;
        }
        UnlockRecord r = record.get();
        return new Early(own(player, r), viewNow(player, r, problems));
    }

    /** The player's own data, now, when it differs from what they were last sent (null when it does not, or is too large). */
    @Nullable
    byte[] own(UUID player, UnlockRecord r) {
        byte[] m = UnlockWire.encode(new UnlockWire.Mine(r.balances(), r.pity(), looks(r.unlocked())));
        if (m.length > UnlockWire.BUDGET || Arrays.equals(m, mine.get(player))) {
            return null;
        }
        mine.put(player, m);
        return m;
    }

    /**
     * The player's view, now, as a message for everyone, when parts of it differ from what was last sent (null when none
     * do, or it is too large to send): for an answer to their request, which should not arrive before the view it
     * changed. What it holds is not sent again at the next {@link #flush}.
     */
    @Nullable
    byte[] viewNow(UUID player, UnlockRecord r, Consumer<String> problems) {
        byte[] entry = viewEntry(player, r, problems);
        return entry == null ? null : UnlockWire.looks(false, List.of(entry));
    }

    /** The entry for the parts of the player's view that changed, kept as sent; null when none did or it is too large. */
    @Nullable
    private byte[] viewEntry(UUID p, UnlockRecord r, Consumer<String> problems) {
        UnlockProjection.View v = view(r);
        Sent now = new Sent(UnlockWire.round(v.round()), UnlockWire.config(v.config()),
                UnlockWire.unlocked(v.unlocked()));
        byte[] entry = entry(p, now, sent.get(p));
        if (entry == null) {
            return null;
        }
        if (UnlockWire.looksSize(1, entry.length) > UnlockWire.BUDGET) {
            problems.accept(p + "'s unlock view is " + entry.length + " bytes, more than a message holds: not sent");
            return null;
        }
        sent.put(p, now);
        return entry;
    }

    /** A digest of every view sent, as {@link UnlockProjection#digest} has it on a client that took them all. */
    public String digest() {
        Map<UUID, byte[][]> parts = new java.util.TreeMap<>();
        sent.forEach((p, s) -> parts.put(p, new byte[][] {s.round, s.config, s.unlocked}));
        return UnlockProjection.digest(parts);
    }

    /** Whether a view has been sent for the player (for checks). */
    public boolean hasSent(UUID player) {
        return sent.containsKey(player);
    }

    // --- views

    /**
     * The player's view as clients are sent it now, as {@link UnlockProjection} holds it once they took it in: for
     * working out on the server what clients pick from it ({@link LookPick}). What is sent is encoded from this, so the
     * two cannot differ.
     */
    public UnlockProjection.View view(UnlockRecord r) {
        UnlockWire.Config config = config(r);
        return new UnlockProjection.View(r.round(), config, needsUnlocked(config) ? looks(r.unlocked()) : List.of());
    }

    /** The player's choices as clients can use them: only looks of the table, guns and types of the server. */
    UnlockWire.Config config(UnlockRecord r) {
        List<String> favorites = looks(r.favorites());
        Map<String, UnlockRecord.Choice> guns = new LinkedHashMap<>();
        r.guns().forEach((gun, c) -> {
            if (facts.guns().contains(gun) && shown(c)) {
                guns.put(gun, c);
            }
        });
        Map<String, UnlockRecord.Choice> types = new LinkedHashMap<>();
        r.types().forEach((type, c) -> {
            if (facts.types().contains(type) && shown(c)) {
                types.put(type, c);
            }
        });
        UnlockRecord.Choice fallback = r.fallback() != null && shown(r.fallback()) ? r.fallback() : null;
        return new UnlockWire.Config(favorites, guns, types, fallback);
    }

    private boolean shown(UnlockRecord.Choice c) {
        return switch (c.kind()) {
            case LOOK -> facts.inTable(((UnlockRecord.Look) c).look());
            case FAVORITES, UNLOCKED, PLAIN -> true;
        };
    }

    private List<String> looks(Iterable<String> looks) {
        List<String> out = new ArrayList<>();
        looks.forEach(l -> {
            if (facts.inTable(l)) {
                out.add(l);
            }
        });
        return out;
    }

    private static boolean needsUnlocked(UnlockWire.Config c) {
        return c.guns().containsValue(UnlockRecord.Random.UNLOCKED)
                || c.types().containsValue(UnlockRecord.Random.UNLOCKED)
                || c.fallback() == UnlockRecord.Random.UNLOCKED;
    }

    // --- bytes

    /** The entry for the parts of {@code now} that differ from {@code before} (all when null); null when none do. */
    @Nullable
    private static byte[] entry(UUID p, Sent now, @Nullable Sent before) {
        boolean round = before == null || !Arrays.equals(now.round, before.round);
        boolean config = before == null || !Arrays.equals(now.config, before.config);
        boolean unlocked = before == null || !Arrays.equals(now.unlocked, before.unlocked);
        if (!round && !config && !unlocked) {
            return null;
        }
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.writeBytes(UnlockWire.head(p, false, round, config, unlocked));
        if (round) {
            o.writeBytes(now.round);
        }
        if (config) {
            o.writeBytes(now.config);
        }
        if (unlocked) {
            o.writeBytes(now.unlocked);
        }
        return o.toByteArray();
    }

    /** The entries in messages of at most the budget, in order; the first starts over when {@code reset}. */
    private static List<byte[]> batches(List<byte[]> entries, boolean reset) {
        List<byte[]> out = new ArrayList<>();
        List<byte[]> batch = new ArrayList<>();
        int bytes = 0;
        for (byte[] e : entries) {
            if (!batch.isEmpty() && UnlockWire.looksSize(batch.size() + 1, bytes + e.length) > UnlockWire.BUDGET) {
                out.add(UnlockWire.looks(reset && out.isEmpty(), batch));
                batch = new ArrayList<>();
                bytes = 0;
            }
            batch.add(e);
            bytes += e.length;
        }
        if (!batch.isEmpty()) {
            out.add(UnlockWire.looks(reset && out.isEmpty(), batch));
        }
        return out;
    }
}
