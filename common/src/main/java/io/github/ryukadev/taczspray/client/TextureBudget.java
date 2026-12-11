package io.github.ryukadev.taczspray.client;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which composed textures are kept. A texture drawn in the last {@code busyMs} is never let go: it may be in a buffer
 * still to be drawn, and letting it go only to compose it again next frame is what made a wall of painted guns cost a
 * texture a frame. Of the others, the {@code idleKept} drawn last are kept, so that a gun put away and taken out again
 * is not composed again; the rest go, and while the textures together take more than {@code maxBytes}, idle ones go
 * first, eldest first. When every texture is busy and the bytes are spent, there is no room for another
 * ({@link #roomFor}), and a gun waits, drawn as it was, rather than taking a texture from a gun being drawn.
 *
 * <p>The textures themselves are the caller's; this only keeps their sizes and when each was last drawn. Not
 * thread-safe.
 */
public final class TextureBudget<K> {
    private static final class Entry {
        final long bytes;
        long used;

        Entry(long bytes, long used) {
            this.bytes = bytes;
            this.used = used;
        }
    }

    private final Map<K, Entry> entries = new LinkedHashMap<>(32, 0.75f, true);
    private final long maxBytes;
    private final int idleKept;
    private final long busyMs;
    private long total;

    /**
     * @param maxBytes how much the textures may take together, beyond which idle ones go and no new one is made while
     *                 none is idle
     * @param idleKept how many textures not drawn of late are kept anyway
     * @param busyMs   how long after it was last drawn a texture counts as being drawn
     */
    public TextureBudget(long maxBytes, int idleKept, long busyMs) {
        if (maxBytes <= 0 || idleKept < 0 || busyMs <= 0) {
            throw new IllegalArgumentException("maxBytes " + maxBytes + ", idleKept " + idleKept + ", busyMs " + busyMs);
        }
        this.maxBytes = maxBytes;
        this.idleKept = idleKept;
        this.busyMs = busyMs;
    }

    /** The texture of this key was drawn now; nothing for a key not kept. */
    public void used(K key, long now) {
        Entry entry = entries.get(key);
        if (entry != null) {
            entry.used = now;
        }
    }

    /** Whether another texture may be made: {@link #roomFor(long, long)} within all the bytes there are. */
    public boolean roomFor(long now) {
        return roomFor(now, maxBytes);
    }

    /**
     * Whether another texture may be made, the textures being drawn kept below {@code ceiling} bytes (no more than
     * all there are): those being drawn take less, once the idle ones go. One may go over by the one texture made.
     */
    public boolean roomFor(long now, long ceiling) {
        long cap = Math.min(ceiling, maxBytes);
        long busy = total;
        if (busy < cap) {
            return true;
        }
        for (Entry entry : entries.values()) {
            if (now - entry.used >= busyMs) {
                busy -= entry.bytes;
            }
        }
        return busy < cap;
    }

    /** A texture made now, of this many bytes; then {@link #overflow} says what goes to make room. */
    public void add(K key, long bytes, long now) {
        if (bytes < 0) {
            throw new IllegalArgumentException("bytes " + bytes);
        }
        Entry old = entries.put(key, new Entry(bytes, now));
        if (old != null) {
            total -= old.bytes;
        }
        total += bytes;
    }

    /**
     * Lets go of what is over: idle textures beyond the {@code idleKept} drawn last, and more idle ones, eldest first,
     * while the bytes are over. Busy textures are never among them.
     *
     * @return the keys let go, eldest first, for the caller to release their textures
     */
    public List<K> overflow(long now) {
        List<K> idle = new ArrayList<>();
        for (Map.Entry<K, Entry> e : entries.entrySet()) {
            if (now - e.getValue().used >= busyMs) {
                idle.add(e.getKey());
            }
        }
        List<K> out = new ArrayList<>();
        int left = idle.size();
        for (K key : idle) {
            if (left <= idleKept && total <= maxBytes) {
                break;
            }
            remove(key);
            out.add(key);
            left--;
        }
        return out;
    }

    /** Forgets a texture the caller let go of on its own. */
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

    /** The bytes the kept textures take together. */
    public long bytes() {
        return total;
    }

    public int size() {
        return entries.size();
    }
}
