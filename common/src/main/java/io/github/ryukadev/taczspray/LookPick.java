package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Which look a player's choices give a gun in unlock mode: the gun's own layer, then its type's, then the default, the
 * first that can be used on this gun winning; none when no layer can. A layer can be used when it names a look the
 * table has on the gun (a look bound to one gun only in that gun's own layer), or picks at random from a set of which
 * one or more is such a look: the player's favourites, or every look they have unlocked.
 *
 * <p>A random pick is the same on every client and on the server, for as long as the player's round is: each candidate
 * is scored by a hash of (player, round, look, gun) and the highest wins, so the order of the candidates does not
 * matter and adding one changes the pick only on the guns it wins. Everything here comes from what the server sent
 * (the player's view, the table): nothing this client has or has not got of a finish takes part.
 *
 * <p><b>The hash is part of the protocol.</b> A client and a server that work it out differently show different guns:
 * any change to {@link #base}, {@link #gun} or {@link #score} goes with a new {@link UnlockWire#TABLE_VERSION}.
 */
public final class LookPick {
    private static final long FNV_OFFSET = 0xcbf29ce484222325L;
    private static final long FNV_PRIME = 0x100000001b3L;
    private static final long GOLDEN = 0x9e3779b97f4a7c15L;

    private LookPick() {
    }

    /** The finish a pick gives on a gun: new (at the look's starting wear there, pattern and wear numbers 0). */
    public record Pick(String look, String id, int grade, double wearMin) {
        /** @param bandUppers where the server's wear bands end */
        public Finish finish(double[] bandUppers) {
            return new Finish(id, look, grade, Finish.band(wearMin, bandUppers), wearMin, 0, 0);
        }
    }

    /**
     * A player and their view, with what picks need of the view worked out as it is asked for: the favourites and the
     * looks unlocked as sets, and each look's part of the score. Kept for as long as the view is the same one.
     */
    public static final class Chooser {
        private final UUID player;
        private final UnlockProjection.View view;
        @Nullable
        private Set<String> favorites;
        @Nullable
        private Set<String> unlocked;
        private final Map<String, Long> base = new HashMap<>();

        public Chooser(UUID player, UnlockProjection.View view) {
            this.player = player;
            this.view = view;
        }

        public UUID player() {
            return player;
        }

        public UnlockProjection.View view() {
            return view;
        }

        Set<String> favorites() {
            if (favorites == null) {
                favorites = new HashSet<>(view.config().favorites());
            }
            return favorites;
        }

        Set<String> unlocked() {
            if (unlocked == null) {
                unlocked = new HashSet<>(view.unlocked());
            }
            return unlocked;
        }

        long base(String look) {
            Long b = base.get(look);
            if (b == null) {
                b = LookPick.base(player, view.round(), look);
                base.put(look, b);
            }
            return b;
        }
    }

    /** What the player's view gives the gun; null when it gives nothing (the gun is then drawn as it is). */
    @Nullable
    public static Pick pick(@Nullable UnlockProjection.View view, LookTable table, UUID player, String gun) {
        return view == null ? null : pick(new Chooser(player, view), table, gun);
    }

    @Nullable
    public static Pick pick(Chooser chooser, LookTable table, String gun) {
        UnlockWire.Config config = chooser.view().config();
        String look = layer(config.guns().get(gun), true, chooser, table, gun);
        if (look == null) {
            String type = table.typeOf(gun);
            if (type != null) {
                look = layer(config.types().get(type), false, chooser, table, gun);
            }
        }
        if (look == null) {
            look = layer(config.fallback(), false, chooser, table, gun);
        }
        return look == null ? null : new Pick(look, table.id(look, gun), table.grade(look), table.wearMin(look, gun));
    }

    /** The look a layer's choice gives the gun; null when the layer cannot be used on it. */
    @Nullable
    private static String layer(@Nullable UnlockRecord.Choice choice, boolean gunsOwn, Chooser chooser,
                                LookTable table, String gun) {
        if (choice == null) {
            return null;
        }
        if (choice instanceof UnlockRecord.Look l) {
            return usable(l.look(), gunsOwn, table, gun) ? l.look() : null;
        }
        Set<String> from = choice == UnlockRecord.Random.FAVORITES ? chooser.favorites() : chooser.unlocked();
        Set<String> on = table.looksOn(gun);
        long g = gun(gun);
        String best = null;
        long bestScore = 0;
        // whichever set is the smaller is gone through: the same candidates either way, and the highest score wins
        boolean fromSide = from.size() <= on.size();
        for (String look : fromSide ? from : on) {
            if (!(fromSide ? usable(look, gunsOwn, table, gun) : from.contains(look) && (gunsOwn
                    || !table.bound(look)))) {
                continue;
            }
            long s = score(chooser.base(look), g);
            int c = Long.compareUnsigned(s, bestScore);
            if (best == null || c > 0 || c == 0 && look.compareTo(best) < 0) {
                best = look;
                bestScore = s;
            }
        }
        return best;
    }

    /** A look on the gun in the table, and not one bound to it unless this is the gun's own layer. */
    private static boolean usable(String look, boolean gunsOwn, LookTable table, String gun) {
        return table.on(look, gun) && (gunsOwn || !table.bound(look));
    }

    // --- the hash: part of the protocol (see the class)

    /** The look's part of a player's scores this round: {@code mix(fnv(player ‖ round ‖ look))}. */
    static long base(UUID player, int round, String look) {
        long h = FNV_OFFSET;
        h = fnv64(h, player.getMostSignificantBits());
        h = fnv64(h, player.getLeastSignificantBits());
        h = fnv32(h, round);
        h = fnvText(h, look);
        return mix(h);
    }

    /** The gun's part of every score: {@code mix(fnv(gun) ^ golden)}. */
    static long gun(String gun) {
        return mix(fnvText(FNV_OFFSET, gun) ^ GOLDEN);
    }

    /** A candidate's score on a gun; compared unsigned, the highest wins. */
    static long score(long base, long gun) {
        return mix(base ^ gun);
    }

    /** FNV-1a over a text's UTF-8 bytes, after their count as two bytes, high first. */
    private static long fnvText(long h, String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        h = fnvByte(h, b.length >>> 8);
        h = fnvByte(h, b.length);
        for (byte x : b) {
            h = fnvByte(h, x);
        }
        return h;
    }

    private static long fnv64(long h, long v) {
        for (int shift = 56; shift >= 0; shift -= 8) {
            h = fnvByte(h, (int) (v >>> shift));
        }
        return h;
    }

    private static long fnv32(long h, int v) {
        for (int shift = 24; shift >= 0; shift -= 8) {
            h = fnvByte(h, v >>> shift);
        }
        return h;
    }

    private static long fnvByte(long h, int b) {
        return (h ^ (b & 0xFF)) * FNV_PRIME;
    }

    /** MurmurHash3's 64-bit finaliser. */
    static long mix(long k) {
        k ^= k >>> 33;
        k *= 0xff51afd7ed558ccdL;
        k ^= k >>> 33;
        k *= 0xc4ceb53fe1a85ec3L;
        k ^= k >>> 33;
        return k;
    }
}
