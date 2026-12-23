package io.github.ryukadev.taczspray.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which composed textures are kept. A texture drawn in the last {@code busyMs} is never let go: it may be in a buffer
 * still to be drawn, and letting it go only to compose it again next frame is what made a wall of painted guns cost a
 * texture a frame. Of the others, those drawn last are kept, so that a gun put away and taken out again is not
 * composed again, up to so many bytes for each {@link Group} they were drawn for: guns on others, or in the world,
 * going out of sight never take the place of the player's own. While the textures together take more than {@code
 * maxBytes}, idle ones go first, eldest first. When every texture is busy and the bytes are spent, there is no room
 * for another ({@link #roomFor}), and a gun waits, drawn as it was, rather than taking a texture from a gun being
 * drawn.
 *
 * <p>A texture being composed takes its bytes from when it is handed over ({@link #reserve}), and counts as busy until
 * it is made ({@link #add}) or comes to nothing ({@link #remove}).
 *
 * <p>The textures themselves are the caller's; this only keeps their sizes and when each was last drawn. Not
 * thread-safe.
 */
public final class TextureBudget<K> {
    /** For whom a gun is drawn, the nearest to the player first. */
    public enum Group {
        /** On the player themself, or in one of this mod's screens. */
        OWN,
        /** On someone else. */
        OTHERS,
        /** On nobody. */
        WORLD
    }

    private static final Group[] GROUPS = Group.values();
    private static final long NEVER = Long.MIN_VALUE;

    private static final class Entry {
        final long bytes;
        final boolean reserved;
        /** When it was last drawn, for each group; {@link #NEVER} for one it was not. */
        final long[] used = {NEVER, NEVER, NEVER};
        long last;

        Entry(long bytes, boolean reserved, Group group, long now) {
            this.bytes = bytes;
            this.reserved = reserved;
            use(group, now);
        }

        void use(Group group, long now) {
            used[group.ordinal()] = now;
            last = now;
        }
    }

    private final Map<K, Entry> entries = new LinkedHashMap<>(32, 0.75f, true);
    private final long maxBytes;
    private final long[] idleBytes;
    private final long easyBytes;
    private final long busyMs;
    private long total;

    /**
     * @param maxBytes  how much the textures may take together, beyond which idle ones go and no new one is made while
     *                  none is idle
     * @param idleBytes for each group, how much its textures not drawn of late may take and be kept anyway
     * @param easyBytes while the textures take no more than this together, none goes for being idle
     * @param busyMs    how long after it was last drawn a texture counts as being drawn
     */
    public TextureBudget(long maxBytes, long[] idleBytes, long easyBytes, long busyMs) {
        if (maxBytes <= 0 || idleBytes.length != GROUPS.length || Arrays.stream(idleBytes).anyMatch(b -> b < 0)
                || busyMs <= 0) {
            throw new IllegalArgumentException("maxBytes " + maxBytes + ", idleBytes " + Arrays.toString(idleBytes)
                    + ", busyMs " + busyMs);
        }
        this.maxBytes = maxBytes;
        this.idleBytes = idleBytes.clone();
        this.easyBytes = easyBytes;
        this.busyMs = busyMs;
    }

    private boolean busy(Entry entry, long now) {
        return entry.reserved || now - entry.last < busyMs;
    }

    /** The group a texture counts for: the nearest of those it was drawn for within {@code busyMs} of its last. */
    private Group group(Entry entry) {
        for (Group g : GROUPS) {
            long used = entry.used[g.ordinal()];
            if (used != NEVER && entry.last - used < busyMs) {
                return g;
            }
        }
        throw new AssertionError("never used");
    }

    /** The texture of this key was drawn now, for this group; nothing for a key not kept. */
    public void used(K key, Group group, long now) {
        Entry entry = entries.get(key);
        if (entry != null) {
            entry.use(group, now);
        }
    }

    /** The textures drawn of late, and those being composed: none of them is let go now. */
    public List<K> drawn(long now) {
        List<K> out = new ArrayList<>();
        entries.forEach((key, entry) -> {
            if (busy(entry, now)) {
                out.add(key);
            }
        });
        return out;
    }

    /** Whether a texture is kept that was not drawn of late: one that may go for another. For a check. */
    public boolean idle(K key, long now) {
        for (Map.Entry<K, Entry> e : entries.entrySet()) {
            // looked through, not looked up: that would make it the last used
            if (e.getKey().equals(key)) {
                return !busy(e.getValue(), now);
            }
        }
        return false;
    }

    /** Whether another texture may be made: {@link #roomFor(long, long)} within all the bytes there are. */
    public boolean roomFor(long now) {
        return roomFor(now, maxBytes);
    }

    /**
     * Whether another texture may be made, the textures being drawn (and composed) kept below {@code ceiling} bytes
     * (no more than all there are): those being drawn take less, once the idle ones go. One may go over by the one
     * texture made.
     */
    public boolean roomFor(long now, long ceiling) {
        long cap = Math.min(ceiling, maxBytes);
        long busy = total;
        if (busy < cap) {
            return true;
        }
        for (Entry entry : entries.values()) {
            if (!busy(entry, now)) {
                busy -= entry.bytes;
            }
        }
        return busy < cap;
    }

    /**
     * Whether a texture of this many bytes, not drawn yet, would be kept for this group without another of its going
     * for it.
     */
    public boolean spare(Group group, long bytes) {
        long of = bytes;
        for (Entry entry : entries.values()) {
            if (group(entry) == group) {
                of += entry.bytes;
            }
        }
        return of <= idleBytes[group.ordinal()] && total + bytes <= maxBytes;
    }

    /** {@link #spare}, or there is so little kept in all that nothing goes for being idle. */
    public boolean kept(Group group, long bytes) {
        return total + bytes <= easyBytes || spare(group, bytes);
    }

    /** A texture made now, of this many bytes; then {@link #overflow} says what goes to make room. */
    public void add(K key, long bytes, Group group, long now) {
        put(key, bytes, false, group, now);
    }

    /** A texture about to be composed: about how many bytes it will take, held until it is made or removed. */
    public void reserve(K key, long bytes, Group group, long now) {
        put(key, bytes, true, group, now);
    }

    private void put(K key, long bytes, boolean reserved, Group group, long now) {
        if (bytes < 0) {
            throw new IllegalArgumentException("bytes " + bytes);
        }
        Entry old = entries.put(key, new Entry(bytes, reserved, group, now));
        if (old != null) {
            total -= old.bytes;
        }
        total += bytes;
    }

    /**
     * Lets go of what is over: each group's idle textures beyond its bytes (while all take more than the easy bytes),
     * and more idle ones of any, eldest first,
     * while the bytes are over in all. Busy textures are never among them.
     *
     * @return the keys let go, eldest first, for the caller to release their textures
     */
    public List<K> overflow(long now) {
        long[] idle = new long[GROUPS.length];
        List<Map.Entry<K, Entry>> of = new ArrayList<>();
        for (Map.Entry<K, Entry> e : entries.entrySet()) {
            if (!busy(e.getValue(), now)) {
                of.add(e);
                idle[group(e.getValue()).ordinal()] += e.getValue().bytes;
            }
        }
        List<K> out = new ArrayList<>();
        long left = total;
        for (Map.Entry<K, Entry> e : of) {
            int g = group(e.getValue()).ordinal();
            long bytes = e.getValue().bytes;
            if (idle[g] > idleBytes[g] && left > easyBytes || left > maxBytes) {
                idle[g] -= bytes;
                left -= bytes;
                out.add(e.getKey());
            }
        }
        out.forEach(this::remove);
        return out;
    }

    /** Forgets a texture the caller let go of on its own, or one that was not composed after all. */
    public void remove(K key) {
        Entry entry = entries.remove(key);
        if (entry != null) {
            total -= entry.bytes;
        }
    }

    /** Forgets every texture whose key passes; the caller releases them. */
    public void removeIf(java.util.function.Predicate<K> which) {
        for (Iterator<Map.Entry<K, Entry>> it = entries.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<K, Entry> e = it.next();
            if (which.test(e.getKey())) {
                total -= e.getValue().bytes;
                it.remove();
            }
        }
    }

    public void clear() {
        entries.clear();
        total = 0;
    }

    /** The bytes the kept textures take together, those being composed among them. */
    public long bytes() {
        return total;
    }

    public int size() {
        return entries.size();
    }
}
