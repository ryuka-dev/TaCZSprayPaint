package io.github.ryukadev.taczspray.client.region;

import io.github.ryukadev.taczspray.region.GunInputs;
import io.github.ryukadev.taczspray.region.GunSpec;
import io.github.ryukadev.taczspray.region.PackGun;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * The guns whose regions are worked out before anything asks for them, and which comes next: those the player carries,
 * then those seen on others, then the mod's own guns the last game asked for, each in the order given; then every
 * other, the ones with the smallest models first (their size goes with how long a gun takes). Each gun's files are
 * looked at first, to find what is kept on disk already; those of the last kind all are before any of it is worked out.
 *
 * <p>Only says what is to be done; {@link RegionService} does it, and guards this with its lock.
 */
public final class AheadQueue {
    /** At most this many guns, and displays of other packs: a server or a resource pack may name any number. */
    static final int MOST_GUNS = 4096;
    /** A region given up this often for want of memory is not worked out ahead again in this game. */
    static final int MOST_DROPS = 2;
    private static final String DISPLAY = "_display";

    /**
     * A gun as its files are found.
     *
     * @param gun     as {@link RegionNames.Target#gun}
     * @param display as {@link RegionNames.Target#display}
     */
    public record Gun(String gun, @Nullable String display) {
    }

    /**
     * The guns the game may come to paint, as the render thread last saw them; one may be in several lists.
     *
     * @param rest  every gun that may be painted here
     * @param every whether that is also every gun of the packs loaded, by their display files: on the title screen,
     *              where there is no index of guns yet
     */
    public record Wishes(List<Gun> carried, List<Gun> seen, List<Gun> rest, boolean every) {
        public static final Wishes NONE = new Wishes(List.of(), List.of(), List.of(), false);
    }

    /** A region of a gun that is not kept, under the key it would be. */
    record Region(GunSpec.Cover cover, String key) {
    }

    /** What to do next: list the displays (no gun), look at a gun's files (no region), or work a region out. */
    record Step(@Nullable Item item, @Nullable Region region) {
    }

    private enum Tier {
        CARRIED, SEEN, LAST, REST
    }

    /** A gun on the list, and how far it is. */
    static final class Item {
        final Gun gun;
        private Tier tier;
        private int order;
        /** A thread is at it. */
        private boolean taken;
        /** The epoch its files were looked at in; -1 for not yet. */
        private long lookedIn = -1;
        private long size;
        private long kept;
        private List<Region> missing = List.of();

        private Item(Gun gun) {
            this.gun = gun;
        }
    }

    private final long most;
    private Wishes wishes = Wishes.NONE;
    private List<String> last = List.of();
    private Map<Gun, Item> items = new LinkedHashMap<>();
    /** The guns the displays listed stand for, and the epoch they were listed in; -1 for not yet. */
    private List<Gun> listed = List.of();
    private long listedIn = -1;
    private boolean listing;
    /** How often each region was given up for want of memory, by its key; as good as too often for one gone wrong. */
    private final Map<String, Integer> drops = new HashMap<>();

    /** @param most the bytes the regions of the list may take on disk together: past them no more are worked out */
    AheadQueue(long most) {
        this.most = most;
    }

    /** @param last the guns the last game asked for, first the one asked for first */
    void last(List<String> last) {
        this.last = List.copyOf(last);
        arrange();
    }

    void wish(Wishes w) {
        if (!w.equals(wishes)) {
            wishes = w;
            arrange();
        }
    }

    /** Puts the guns wished for in order; what is known of one already on the list stays known. */
    private void arrange() {
        Map<Gun, Item> now = new LinkedHashMap<>();
        put(now, wishes.carried(), Tier.CARRIED);
        put(now, wishes.seen(), Tier.SEEN);
        Set<Gun> rest = new HashSet<>(wishes.rest());
        put(now, last.stream().map(g -> new Gun(g, null)).filter(rest::contains).toList(), Tier.LAST);
        put(now, wishes.rest(), Tier.REST);
        if (wishes.every()) {
            put(now, listed, Tier.REST);
        }
        items = now;
    }

    private void put(Map<Gun, Item> now, List<Gun> guns, Tier tier) {
        for (Gun gun : guns) {
            if (now.size() >= MOST_GUNS || now.containsKey(gun)) {
                continue;
            }
            Item item = items.get(gun);
            if (item == null) {
                item = new Item(gun);
            }
            item.tier = tier;
            item.order = now.size();
            now.put(gun, item);
        }
    }

    /**
     * The guns the displays listed stand for: not the mod's own (which are wished for by name), nor one the player's
     * override files speak of, whose region the display alone does not tell. Which gun a display is of is not known;
     * its region does not depend on it, so it goes by the display's id.
     *
     * @param own        the mod's own guns, by their short names
     * @param overridden whether an override file speaks of a gun; asked as gun packs name displays, {@code
     *                   <gun>_display}
     */
    static List<Gun> others(Collection<String> displays, Set<String> own, Predicate<String> overridden) {
        List<Gun> out = new ArrayList<>();
        for (String display : new TreeSet<>(displays)) {
            String gun = display.endsWith(DISPLAY) ? display.substring(0, display.length() - DISPLAY.length()) : display;
            boolean ours = gun.startsWith(GunInputs.NAMESPACE + ":")
                    && own.contains(gun.substring(GunInputs.NAMESPACE.length() + 1));
            if (ours || !PackGun.isId(display) || overridden.test(gun) || overridden.test(display)) {
                continue;
            }
            if (out.size() == MOST_GUNS) {
                break;
            }
            out.add(new Gun(display, display));
        }
        return out;
    }

    /**
     * What to do next in this epoch; null when nothing is left, or others are at what is.
     *
     * @param busy whether a region under that key is being worked out, or waits to be for one who asked
     */
    @Nullable
    Step next(long epoch, Predicate<String> busy) {
        if (wishes.every() && listedIn != epoch) {
            return listing ? null : new Step(null, null);
        }
        boolean full = full();
        Item look = null;
        Item make = null;
        Region of = null;
        for (Item item : items.values()) {
            if (item.taken) {
                continue;
            }
            boolean looked = item.lookedIn == epoch;
            if (item.tier != Tier.REST) {
                // one after the other, each done with before the next
                if (!looked) {
                    return new Step(item, null);
                }
                Region region = full ? null : first(item, busy);
                if (region != null) {
                    return new Step(item, region);
                }
            } else if (!looked) {
                look = look == null ? item : look;
            } else if (!full && (make == null || item.size < make.size)) {
                Region region = first(item, busy);
                if (region != null) {
                    make = item;
                    of = region;
                }
            }
        }
        if (look != null) {
            return new Step(look, null);
        }
        return make == null ? null : new Step(make, of);
    }

    @Nullable
    private static Region first(Item item, Predicate<String> busy) {
        for (Region region : item.missing) {
            if (!busy.test(region.key())) {
                return region;
            }
        }
        return null;
    }

    /** A thread takes a step up: nobody else is given it until it says what came of it. */
    void take(Step step) {
        if (step.item() == null) {
            listing = true;
        } else {
            step.item().taken = true;
        }
    }

    /** The displays were listed; {@code guns} null when the resources were reloaded as they were. */
    void listed(long epoch, @Nullable List<Gun> guns) {
        listing = false;
        if (guns != null) {
            listed = guns;
            listedIn = epoch;
            arrange();
        }
    }

    /**
     * A gun's files were looked at.
     *
     * @param size    of its models' files
     * @param kept    what its regions already kept take on disk
     * @param missing the regions not kept
     */
    void looked(Item item, long epoch, long size, long kept, List<Region> missing) {
        item.taken = false;
        item.lookedIn = epoch;
        item.size = size;
        item.kept = kept;
        item.missing = missing.stream().filter(r -> drops.getOrDefault(r.key(), 0) < MOST_DROPS).toList();
    }

    /** A gun's files would not read: nothing of it until the resources change. */
    void unread(Item item, long epoch) {
        looked(item, epoch, 0, 0, List.of());
    }

    /** What was taken up was left as it was: the same step is given again. */
    void release(Item item) {
        item.taken = false;
    }

    /** The files are not what they were when they were looked at: they are again. */
    void again(Item item) {
        item.taken = false;
        item.lookedIn = -1;
    }

    /** Nothing more is to be done for a region here: it is kept (taking so many bytes), or not to be had. */
    void done(Item item, Region region, long kept) {
        item.taken = false;
        item.kept += Math.max(0, kept);
        item.missing = item.missing.stream().filter(r -> !r.equals(region)).toList();
    }

    /** A region was given up half way for want of memory. */
    void dropped(Item item, Region region) {
        if (drops.merge(region.key(), 1, Integer::sum) >= MOST_DROPS) {
            done(item, region, 0);
        } else {
            item.taken = false;
        }
    }

    /** A region could not be worked out for a reason of this mod's own: not again in this game. */
    void never(Item item, Region region) {
        drops.put(region.key(), MOST_DROPS);
        done(item, region, 0);
    }

    /** Whether a thread is at any of it. */
    boolean busy() {
        return listing || items.values().stream().anyMatch(item -> item.taken);
    }

    /** Everything is to be looked at afresh (development: the list is gone through again and again). */
    void afresh() {
        for (Item item : items.values()) {
            item.lookedIn = -1;
            item.kept = 0;
            item.missing = List.of();
        }
    }

    /** The bytes the regions of the list take on disk, as far as they were looked for or worked out. */
    long kept() {
        long bytes = 0;
        for (Item item : items.values()) {
            bytes += item.kept;
        }
        return bytes;
    }

    /** Whether the regions of the list take all they may: one more would drive out another of them. */
    boolean full() {
        return kept() >= most;
    }

    int guns() {
        return items.size();
    }

    /** How many guns' files are still to be looked at. */
    int toLook(long epoch) {
        int n = 0;
        for (Item item : items.values()) {
            n += item.lookedIn == epoch ? 0 : 1;
        }
        return n;
    }

    /** How many regions of those looked at are not kept. */
    int toMake(long epoch) {
        int n = 0;
        for (Item item : items.values()) {
            n += item.lookedIn == epoch ? item.missing.size() : 0;
        }
        return n;
    }

    /** How many regions are not worked out ahead in this game, given up too often. */
    int skipped() {
        return (int) drops.values().stream().filter(n -> n >= MOST_DROPS).count();
    }
}
