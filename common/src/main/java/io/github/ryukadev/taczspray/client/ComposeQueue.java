package io.github.ryukadev.taczspray.client;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * What is waiting to be composed (or read), and whose turn is next: by how much it is wanted ({@link Rank}), the
 * nearer first within a rank, then the first asked. The same thing asked for from several places is one item, wanted as
 * much as where it is wanted most.
 *
 * <p>What is drawn is wanted for a while after it was last asked for ({@link Rank#keptMs}); what the player carries
 * is wanted for as long as it is carried ({@link #carry}). An item handed over stays here until it is done with, so
 * that how much it is wanted goes on being known: for its turn to be uploaded, and to wait again when it gave way.
 *
 * <p>Holds nothing of the game's. Not thread-safe: the render thread's.
 */
public final class ComposeQueue<K> {
    /** How much something is wanted, the most first. */
    public enum Rank {
        /** Drawn in one of this mod's own screens: looked at now. */
        SCREEN(2000),
        /** In the player's own hands, or just taken into them. */
        HAND(2000),
        /** Elsewhere in the player's hotbar, or the player's own gun at a distance. */
        HOTBAR(1000),
        /** Elsewhere in what the player carries. */
        PACK(1000),
        /** In someone else's hands. */
        OTHERS_HELD(1000),
        /** On someone else, not in their hands. */
        ON_OTHERS(1000),
        /** On nobody: on the ground, in an item frame, on a display block. */
        WORLD(1000),
        /** Not drawn: in someone else's hands, asked for ahead of being drawn. */
        AHEAD(2000);

        /** How long it stays wanted after it was last asked for. */
        final long keptMs;

        Rank(long keptMs) {
            this.keptMs = keptMs;
        }

        /** Whether work of this rank gives way to waiting work of the other. */
        public boolean givesWayTo(Rank other) {
            return ordinal() > HAND.ordinal() && other.ordinal() < ordinal() && other.ordinal() <= HOTBAR.ordinal();
        }
    }

    private static final Rank[] RANKS = Rank.values();
    private static final long NEVER = Long.MIN_VALUE;
    private static final Comparator<Item<?>> FIRST = Comparator.<Item<?>, Rank>comparing(i -> i.now)
            .thenComparingDouble(i -> i.distanceSq).thenComparingLong(i -> i.order);

    private static final class Item<K> {
        final K key;
        final long order;
        /** When it was last asked for, by rank. */
        final long[] asked = new long[RANKS.length];
        /** Where the player carries it; null when they do not. */
        @Nullable
        Rank carried;
        double distanceSq;
        /** When the distance was last taken: the nearest of those asking within one frame counts. */
        long distanceAt = NEVER;
        /** What it was handed over as; null while it waits. */
        @Nullable
        Object handed;
        boolean gaveWay;
        /** {@link #order}: how much it is wanted as the order is made. */
        @Nullable
        Rank now;

        Item(K key, long order) {
            this.key = key;
            this.order = order;
            Arrays.fill(asked, NEVER);
        }

        /** How much it is wanted now; null when it is not any more. */
        @Nullable
        Rank rank(long now) {
            for (Rank r : RANKS) {
                if (carried == r || asked[r.ordinal()] != NEVER && now - asked[r.ordinal()] <= r.keptMs) {
                    return r;
                }
            }
            return null;
        }
    }

    private final Map<K, Item<K>> items = new LinkedHashMap<>();
    private long orders;

    /**
     * Something is wanted now.
     *
     * @param distanceSq how far it is from the camera, squared; 0 for what is not in the world
     * @return whether it was not wanted before
     */
    public boolean ask(K key, Rank rank, double distanceSq, long now) {
        Item<K> item = items.get(key);
        boolean anew = item == null;
        if (anew) {
            item = new Item<>(key, orders++);
            items.put(key, item);
        }
        item.asked[rank.ordinal()] = now;
        if (item.distanceAt != now || distanceSq < item.distanceSq) {
            item.distanceSq = distanceSq;
            item.distanceAt = now;
        }
        return anew;
    }

    /** The player carries it there: wanted that much until told otherwise ({@link #putDown}). */
    public void carry(K key, Rank rank) {
        Item<K> item = items.get(key);
        if (item == null) {
            item = new Item<>(key, orders++);
            items.put(key, item);
        }
        carried(item, rank);
    }

    /** {@link #carry}, only when it is waiting here already. */
    public void carryOn(K key, Rank rank) {
        Item<K> item = items.get(key);
        if (item != null) {
            carried(item, rank);
        }
    }

    private static void carried(Item<?> item, Rank rank) {
        if (item.carried == null || rank.ordinal() < item.carried.ordinal()) {
            item.carried = rank;
        }
    }

    /**
     * Nothing is carried any more, until it is said again what is: what was only carried is not wanted then. What was
     * in the hands counts as elsewhere at once, not two seconds later, handed over already or not: what is in them now
     * is not to wait for guns swapped past.
     */
    public void putDown() {
        for (Item<K> item : items.values()) {
            item.carried = null;
            item.asked[Rank.HAND.ordinal()] = NEVER;
        }
    }

    /**
     * What waits, in the order it is to be handed over: the most wanted first. What is not wanted any more is
     * dropped.
     */
    public List<K> order(long now) {
        if (items.isEmpty()) {
            return List.of();
        }
        List<Item<K>> waiting = new ArrayList<>();
        for (Iterator<Item<K>> it = items.values().iterator(); it.hasNext(); ) {
            Item<K> item = it.next();
            if (item.handed != null) {
                continue;
            }
            item.now = item.rank(now);
            if (item.now == null) {
                it.remove();
            } else {
                waiting.add(item);
            }
        }
        if (waiting.isEmpty()) {
            return List.of();
        }
        waiting.sort(FIRST);
        List<K> out = new ArrayList<>(waiting.size());
        for (Item<K> item : waiting) {
            out.add(item.key);
        }
        return out;
    }

    /** It is handed over, as {@code task}: it waits no longer. */
    public void handed(K key, Object task) {
        Item<K> item = items.get(key);
        if (item != null) {
            item.handed = task;
        }
    }

    /**
     * What was handed over as {@code task} came to nothing: it waits again, as long as it is wanted.
     *
     * @param gaveWay it gave way to something wanted more; it does so once ({@link #gaveWay})
     * @return whether that is what it was handed over as (and not forgotten since, or handed over anew)
     */
    public boolean back(K key, Object task, boolean gaveWay) {
        Item<K> item = items.get(key);
        if (item == null || item.handed != task) {
            return false;
        }
        item.handed = null;
        item.gaveWay |= gaveWay;
        return true;
    }

    /** Whether it is here only for being carried: nothing has asked for it to be drawn of late. */
    public boolean onlyCarried(K key, long now) {
        Item<K> item = items.get(key);
        if (item == null || item.carried == null) {
            return false;
        }
        for (Rank r : RANKS) {
            if (item.asked[r.ordinal()] != NEVER && now - item.asked[r.ordinal()] <= r.keptMs) {
                return false;
            }
        }
        return true;
    }

    /** What it is handed over as; null while it waits, or is not here. */
    @Nullable
    public Object task(K key) {
        Item<K> item = items.get(key);
        return item == null ? null : item.handed;
    }

    /** Whether it has given way already since it was first asked for. */
    public boolean gaveWay(K key) {
        Item<K> item = items.get(key);
        return item != null && item.gaveWay;
    }

    /** Done with: made, or never to be. */
    public void remove(K key) {
        items.remove(key);
    }

    public void removeIf(Predicate<K> which) {
        items.keySet().removeIf(which);
    }

    public void clear() {
        items.clear();
    }

    /** How much it is wanted now; the least for what is not wanted, or not here. */
    public Rank rank(K key, long now) {
        Item<K> item = items.get(key);
        Rank rank = item == null ? null : item.rank(now);
        return rank == null ? Rank.AHEAD : rank;
    }

    public boolean has(K key) {
        return items.containsKey(key);
    }

    /** What is waiting, not handed over; in the order first asked. */
    public List<K> waiting() {
        List<K> out = new ArrayList<>();
        for (Item<K> item : items.values()) {
            if (item.handed == null) {
                out.add(item.key);
            }
        }
        return out;
    }

    /** Everything here, waiting or handed over. */
    public Set<K> all() {
        return Collections.unmodifiableSet(items.keySet());
    }

    public int size() {
        return items.size();
    }
}
