package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Which look a player's choices give a gun in unlock mode: the gun's own layer, then its type's, then the default, the
 * first that can be used on this gun winning; none when no layer can, or when the gun's own layer says the gun is to be
 * drawn as it is ({@link UnlockRecord.Plain}: no layer after it is asked). A layer can be used when it names a look the
 * table has on the gun (a look bound to one gun, a finish painted for it, only in that gun's own layer), or picks at
 * random from a set of which one or more looks are on the gun: the player's favourites, or every look they have
 * unlocked. A random pick in any layer takes a look bound to this gun as it takes any other on it.
 *
 * <p>{@link #explain} says which layer gave the look and why each layer before it did not; {@link #pick} is its
 * answer, so a screen that shows the layer shows what this step gives the gun. (What the gun is drawn with can still
 * be other: paint on the gun itself, the workbench's preview, choices turned off after an error, wear bands that are
 * not bands, or a finish this client cannot draw.)
 *
 * <p>A random pick is the same on every client and on the server, for as long as the player's round is: each candidate
 * is scored by a hash of (player, round, look, gun) and the highest wins, so the order of the candidates does not
 * matter and adding one changes the pick only on the guns it wins. Everything here comes from what the server sent
 * (the player's view, the table): nothing this client has or has not got of a finish takes part.
 *
 * <p><b>The hash and the candidates are part of the protocol.</b> Clients that work them out differently show a
 * player's guns differently: once a release has them, any change to {@link #base}, {@link #gun}, {@link #score} or
 * to which looks a layer may take goes with a new {@link UnlockWire#TABLE_VERSION}.
 */
public final class LookPick {
    private static final long FNV_OFFSET = 0xcbf29ce484222325L;
    private static final long FNV_PRIME = 0x100000001b3L;
    private static final long GOLDEN = 0x9e3779b97f4a7c15L;

    private LookPick() {
    }

    /**
     * The finish a pick gives on a gun: new (at the look's starting wear there, pattern and wear numbers 0).
     *
     * @param id the finish's id; null on a gun the table has no rows for ({@link LookTable#packGuns}), where each client
     *           has a name of its own for it
     */
    public record Pick(String look, @Nullable String id, int grade, double wearMin) {
        /**
         * Only for a pick with an id.
         *
         * @param bandUppers where the server's wear bands end
         */
        public Finish finish(double[] bandUppers) {
            return finish(id, bandUppers);
        }

        /** The finish by the name this client has for it. */
        public Finish finish(String id, double[] bandUppers) {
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

    /** A layer of a player's choices, in the order they are asked. */
    public enum Layer {
        /** What the player chose for this gun. */
        GUN,
        /** What the player chose for this gun's type (TaCZ's, as the server's table has it). */
        TYPE,
        /** What the player chose for every gun. */
        DEFAULT
    }

    /** Why a layer gave the gun nothing, and the next one was asked. */
    public enum Skip {
        /** The server's table has no look on this gun at all: no layer can give it one. Every layer says so. */
        NO_LOOKS_ON_GUN,
        /** Nothing is chosen in this layer. */
        NOT_SET,
        /** The type layer, for a gun the table gives no type. */
        NO_TYPE,
        /** The look chosen is not on this gun (among them, a finish made for another gun alone). */
        NOT_ON_GUN,
        /**
         * The look chosen is on this gun but made for it alone, and only the gun's own layer may name such a finish
         * (a type's or the default's random pick may still take it).
         */
        ONE_GUN_FINISH,
        /** Random from the favourites, and none of them is on this gun. */
        NO_FAVORITE_ON_GUN,
        /** Random from everything unlocked, and nothing unlocked is on this gun. */
        NO_UNLOCKED_ON_GUN
    }

    /**
     * One layer as it was asked.
     *
     * @param choice  what the player chose there; null for nothing
     * @param skipped why it gave nothing; null for the layer that decided: it gave the look, or it is the gun's own
     *                layer saying the gun is drawn as it is
     */
    public record Step(Layer layer, @Nullable UnlockRecord.Choice choice, @Nullable Skip skipped) {
    }

    /**
     * What a player's choices give a gun, and how.
     *
     * @param pick  the look; null when no layer gives one, or the gun's own says so (the gun is then drawn as it is)
     * @param steps the layers asked, in order: every one but the last skipped; the last decided ({@code pick}, or null
     *              for {@link UnlockRecord.Plain}), or was skipped too when no layer did. Empty when there is no view
     *              of the player.
     */
    public record Outcome(@Nullable Pick pick, List<Step> steps) {
        public static final Outcome NO_VIEW = new Outcome(null, List.of());

        public Outcome {
            steps = List.copyOf(steps);
        }

        /** The layer that decided: gave the look, or has the gun drawn as it is; null when none did. */
        @Nullable
        public Layer layer() {
            Step last = steps.isEmpty() ? null : steps.get(steps.size() - 1);
            return last == null || last.skipped() != null ? null : last.layer();
        }
    }

    /** What the player's view gives the gun; null when it gives nothing or says so (the gun is drawn as it is). */
    @Nullable
    public static Pick pick(@Nullable UnlockProjection.View view, LookTable table, UUID player, String gun) {
        return view == null ? null : pick(new Chooser(player, view), table, gun);
    }

    @Nullable
    public static Pick pick(Chooser chooser, LookTable table, String gun) {
        return explain(chooser, table, gun).pick();
    }

    /** {@link #pick}'s answer with how it came about; {@link Outcome#NO_VIEW} without a view of the player. */
    public static Outcome explain(@Nullable UnlockProjection.View view, LookTable table, UUID player, String gun) {
        return view == null ? Outcome.NO_VIEW : explain(new Chooser(player, view), table, gun);
    }

    public static Outcome explain(Chooser chooser, LookTable table, String gun) {
        UnlockWire.Config config = chooser.view().config();
        List<Step> steps = new ArrayList<>(3);
        String type = table.typeOf(gun);
        boolean noLooks = table.looksOn(gun).isEmpty();
        for (Layer layer : Layer.values()) {
            UnlockRecord.Choice choice = switch (layer) {
                case GUN -> config.guns().get(gun);
                case TYPE -> type == null ? null : config.types().get(type);
                case DEFAULT -> config.fallback();
            };
            // nothing on the gun: every layer would give nothing, whatever it holds, and this is the reason to show
            if (noLooks) {
                steps.add(new Step(layer, choice, Skip.NO_LOOKS_ON_GUN));
                continue;
            }
            if (layer == Layer.TYPE && type == null) {
                steps.add(new Step(layer, null, Skip.NO_TYPE));
                continue;
            }
            if (choice == null) {
                steps.add(new Step(layer, null, Skip.NOT_SET));
                continue;
            }
            String look = switch (choice.kind()) {
                case LOOK -> ((UnlockRecord.Look) choice).look();
                case FAVORITES -> random(chooser.favorites(), chooser, table, gun);
                case UNLOCKED -> random(chooser.unlocked(), chooser, table, gun);
                case PLAIN -> null;
            };
            Skip skip = switch (choice.kind()) {
                case LOOK -> !table.on(look, gun) ? Skip.NOT_ON_GUN
                        : layer != Layer.GUN && table.bound(look) ? Skip.ONE_GUN_FINISH : null;
                case FAVORITES -> look == null ? Skip.NO_FAVORITE_ON_GUN : null;
                case UNLOCKED -> look == null ? Skip.NO_UNLOCKED_ON_GUN : null;
                case PLAIN -> null;
            };
            steps.add(new Step(layer, choice, skip));
            if (skip == null) {
                return new Outcome(look == null ? null : new Pick(look, table.id(look, gun), table.grade(look),
                        table.wearMin(look, gun)), steps);
            }
        }
        return new Outcome(null, steps);
    }

    /** The look a random pick from {@code from} gives the gun: of those on it, the highest score; null for none. */
    @Nullable
    private static String random(Set<String> from, Chooser chooser, LookTable table, String gun) {
        Set<String> on = table.looksOn(gun);
        long g = gun(gun);
        String best = null;
        long bestScore = 0;
        // whichever set is the smaller is gone through: the same candidates either way, and the highest score wins
        boolean fromSide = from.size() <= on.size();
        for (String look : fromSide ? from : on) {
            if (!(fromSide ? table.on(look, gun) : from.contains(look))) {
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
