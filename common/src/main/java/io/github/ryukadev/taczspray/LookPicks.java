package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The picks a client has worked out ({@link LookPick}), kept for as long as what they came from is: each is for a
 * player and a gun, and is worked out again once the server has sent that player a new view or a new table (told by
 * the very objects, not their contents: a view or table taken in is always a new one). A player's change of choices
 * so only costs their own picks. There is no limit on how many are worked out in a frame: every pass of a frame
 * (a shader pack's shadow pass and the one after it) gets the same answer. At most {@link #MOST} are kept, the least
 * recently asked for going first. The client's own thread only.
 */
public final class LookPicks {
    public static final int MOST = 4096;

    /** What this client's own names start with, a number and an underscore next: {@code _pack<number>_<look>}. */
    public static final String OWN = "_pack";
    /** The digits of the longest number in one. */
    public static final int OWN_DIGITS = 6;

    /**
     * Whether a finish is called as this client calls those it names itself ({@link Names}), whether it has given that
     * name yet or not. No gun holds such a finish and no table has one: the numbers are given in turn, so anyone can
     * tell which come next, and what was drawn under one from elsewhere would be taken for the gun that gets it later.
     */
    public static boolean isOwn(String finish) {
        if (!finish.startsWith(OWN)) {
            return false;
        }
        int at = OWN.length();
        while (at < finish.length() && finish.charAt(at) >= '0' && finish.charAt(at) <= '9') {
            at++;
        }
        int digits = at - OWN.length();
        return digits > 0 && digits <= OWN_DIGITS && at < finish.length() && finish.charAt(at) == '_';
    }

    /** This client's names for the finishes of guns the table has no rows for ({@link LookPick.Pick#id}). */
    @FunctionalInterface
    public interface Names {
        /** What the finish of the look on the gun is called; null when it has no name, and so is not drawn. */
        @Nullable
        String id(String gun, String look);
    }

    private record Key(UUID player, String gun) {
    }

    private static final class Kept {
        final UnlockProjection.View view;
        final LookTable table;
        @Nullable
        final LookPick.Pick pick;
        @Nullable
        double[] bands;
        @Nullable
        Finish finish;

        Kept(UnlockProjection.View view, LookTable table, @Nullable LookPick.Pick pick) {
            this.view = view;
            this.table = table;
            this.pick = pick;
        }
    }

    private final Map<Key, Kept> kept = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, Kept> eldest) {
            return size() > MOST;
        }
    };
    /** Each player's view as last asked for, with what was worked out of it. */
    private final Map<UUID, LookPick.Chooser> choosers = new HashMap<>();
    private long projectionVersion = -1;
    /** The table the kept picks were worked out from: a new one lets them all go, rather than keep the old alive. */
    @Nullable
    private LookTable table;
    private long worked;

    /** What the player's choices give the gun, as {@link LookPick#pick}; null when nothing. */
    @Nullable
    public LookPick.Pick pick(UnlockProjection projection, UUID player, String gun) {
        Kept k = kept(projection, player, gun);
        return k == null ? null : k.pick;
    }

    /**
     * Which layer of the player's choices gives the gun its look and why each before it does not, from the same view and
     * table {@link #pick} answers from, and with the same worked-out favourites and unlocked looks: what a screen says
     * of a gun is what this step gives it. Not kept (for a screen, not for drawing); {@link LookPick.Outcome#NO_VIEW}
     * when this client has no view of the player.
     */
    public LookPick.Outcome explain(UnlockProjection projection, UUID player, String gun) {
        LookPick.Chooser chooser = chooser(projection, player);
        return chooser == null ? LookPick.Outcome.NO_VIEW : LookPick.explain(chooser, projection.table(), gun);
    }

    /**
     * The finish the player's choices give the gun, new, its wear band placed by where the server's bands end; null when
     * nothing, or the bands are not bands ({@link Finish#validBandUppers}): no finish could be made with them.
     */
    @Nullable
    public Finish finish(UnlockProjection projection, UUID player, String gun, double[] bandUppers) {
        return finish(projection, player, gun, bandUppers, (g, look) -> null);
    }

    /**
     * {@link #finish(UnlockProjection, UUID, String, double[])}, on a gun the table has no rows for too.
     *
     * @param names what the finish is called there: asked each time, since one gun id may be drawn from one display file
     *              in this hand and another in that
     */
    @Nullable
    public Finish finish(UnlockProjection projection, UUID player, String gun, double[] bandUppers, Names names) {
        Kept k = kept(projection, player, gun);
        if (k == null || k.pick == null) {
            return null;
        }
        String id = k.pick.id() != null ? k.pick.id() : names.id(gun, k.pick.look());
        if (id == null || k.pick.id() != null && isOwn(id)) {
            return null;
        }
        if (k.finish == null || !k.finish.id().equals(id) || !Arrays.equals(k.bands, bandUppers)) {
            if (!Finish.validBandUppers(bandUppers)) {
                return null;
            }
            k.bands = bandUppers.clone();
            k.finish = k.pick.finish(id, bandUppers);
        }
        return k.finish;
    }

    @Nullable
    private Kept kept(UnlockProjection projection, UUID player, String gun) {
        follow(projection);
        LookTable table = projection.table();
        UnlockProjection.View view = projection.view(player);
        if (view == null) {
            return null;
        }
        Key key = new Key(player, gun);
        Kept k = kept.get(key);
        if (k != null && k.view == view && k.table == table) {
            return k;
        }
        k = new Kept(view, table, LookPick.pick(chooser(projection, player), table, gun));
        worked++;
        kept.put(key, k);
        return k;
    }

    /** Lets go of what the projection no longer has: views replaced or gone, and every pick when the table is new. */
    private void follow(UnlockProjection projection) {
        if (projection.version() != projectionVersion) {
            projectionVersion = projection.version();
            // players gone, or sent anew: what was worked out of their views is let go
            choosers.values().removeIf(c -> projection.view(c.player()) != c.view());
        }
        LookTable table = projection.table();
        if (table != this.table) {
            // every pick is worked out again from a new table anyway: none kept holds on to the old one
            kept.clear();
            this.table = table;
        }
    }

    /** The player's chooser for their view as the projection has it now; null when it has none. */
    @Nullable
    private LookPick.Chooser chooser(UnlockProjection projection, UUID player) {
        follow(projection);
        UnlockProjection.View view = projection.view(player);
        if (view == null) {
            return null;
        }
        LookPick.Chooser chooser = choosers.get(player);
        if (chooser == null || chooser.view() != view) {
            chooser = new LookPick.Chooser(player, view);
            choosers.put(player, chooser);
        }
        return chooser;
    }

    /** Left the server: nothing worked out for it is kept. */
    public void clear() {
        kept.clear();
        choosers.clear();
        projectionVersion = -1;
        table = null;
    }

    /** How many picks are kept. For tests and diagnostics. */
    public int size() {
        return kept.size();
    }

    /** How many picks have been worked out since this was made. For tests and diagnostics. */
    public long worked() {
        return worked;
    }
}
