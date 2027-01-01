package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.RequestCheck;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockWire;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;

/**
 * What the player wants chosen, favoured or drawn at random anew, on its way to the server. The server takes only so
 * many requests at once ({@code UnlockRequests#CAPACITY}), and a player clicks faster: of each {@link Target} only what
 * was wanted last is kept, one request is under way at a time, and one the server had no time for is sent again after a
 * while, as it is wanted by then. One that goes unanswered is not sent again. None of this spends anything; what does
 * is {@link Asking}'s. The client's game thread's.
 */
public final class Wishes {
    /** Ticks to wait once the server said it was asked too much: it takes one more in that time. */
    public static final int AGAIN = 20;
    /** Outcomes kept until they are taken, each tick; past these the oldest go first. */
    private static final int MOST_OUTCOMES = 16;

    /** What a wish is about. */
    public sealed interface Target permits Layered, Whole {
    }

    /** A layer of the player's choices. @param key the gun's id or the type; null for the default layer */
    public record Layered(UnlockWire.Layer layer, @Nullable String key) implements Target {
        public Layered {
            if ((key == null) != (layer == UnlockWire.Layer.DEFAULT)) {
                throw new IllegalArgumentException(layer + " " + key);
            }
        }
    }

    /** The list of favourites; the random picks, to be drawn anew. */
    public enum Whole implements Target { FAVORITES, REROLL }

    /**
     * How a wish ended.
     *
     * @param status null when no answer came that could be read: the player's own view says what is so, as it does for
     *               {@code UNAVAILABLE}
     * @param reason why, as a language key; empty unless refused
     */
    public record Outcome(Target target, @Nullable UnlockWire.Status status, String reason) {
    }

    /**
     * @param choice what a layer is to hold; null to clear it
     * @param stars  for the favourites, the looks to add (true) or take away
     */
    private record Wish(@Nullable UnlockRecord.Choice choice, Map<String, Boolean> stars) {
        static final Wish ANEW = new Wish(null, Map.of());
    }

    private record Sent(int nonce, Target target, Wish wish) {
    }

    private final Map<Target, Wish> wanted = new LinkedHashMap<>();
    @Nullable
    private Sent sent;
    private boolean held;
    private int heldUntil;
    private final ArrayDeque<Outcome> outcomes = new ArrayDeque<>();
    @Nullable
    private UnlockWire.Config over;
    @Nullable
    private UnlockWire.Config overOf;

    /** @param choice null to clear the layer; the gun's own alone may hold {@link UnlockRecord.Plain} */
    public void choose(UnlockWire.Layer layer, @Nullable String key, @Nullable UnlockRecord.Choice choice) {
        if (choice == UnlockRecord.Plain.PLAIN && layer != UnlockWire.Layer.GUN) {
            throw new IllegalArgumentException("only a gun can be chosen to be drawn as it is");
        }
        Layered target = new Layered(layer, key);
        // a gun pack may call a gun anything. What the server does not read it does not answer either, and nothing else
        // that is wanted would be sent meanwhile
        if (key != null && !(layer == UnlockWire.Layer.GUN ? UnlockRecord.GUN : UnlockRecord.TYPE).matcher(key)
                .matches()) {
            refused(target, layer == UnlockWire.Layer.GUN ? RequestCheck.Reason.NO_GUN : RequestCheck.Reason.NO_TYPE);
            return;
        }
        want(target, new Wish(choice, Map.of()));
    }

    public void favorite(String look, boolean on) {
        if (!UnlockRecord.LOOK.matcher(look).matches()) {
            refused(Whole.FAVORITES, RequestCheck.Reason.NOT_HERE);
            return;
        }
        Map<String, Boolean> stars = new LinkedHashMap<>();
        Wish before = wanted.get(Whole.FAVORITES);
        if (before != null) {
            stars.putAll(before.stars());
        }
        stars.put(look, on);
        want(Whole.FAVORITES, new Wish(null, stars));
    }

    public void reroll() {
        want(Whole.REROLL, Wish.ANEW);
    }

    private void want(Target target, Wish wish) {
        wanted.put(target, wish);
        over = null;
    }

    /** Whether something of this is wanted or under way that the player's own view does not show yet. */
    public boolean pending(Target target) {
        return wanted.containsKey(target) || sent != null && sent.target().equals(target);
    }

    /**
     * The player's choices as they will be: {@code config}, what the server has, with all that is under way and wanted
     * done to it. The same object while neither changes, and {@code config} itself when there is nothing to do.
     */
    public UnlockWire.Config over(UnlockWire.Config config) {
        if (sent == null && wanted.isEmpty()) {
            return config;
        }
        if (over == null || overOf != config) {
            UnlockWire.Config c = sent == null ? config : with(config, sent.target(), sent.wish());
            for (Map.Entry<Target, Wish> w : wanted.entrySet()) {
                c = with(c, w.getKey(), w.getValue());
            }
            over = c;
            overOf = config;
        }
        return over;
    }

    private static UnlockWire.Config with(UnlockWire.Config c, Target target, Wish wish) {
        if (target instanceof Layered l) {
            return with(c, l.layer(), l.key(), wish.choice());
        }
        return target == Whole.FAVORITES
                ? new UnlockWire.Config(starred(c.favorites(), wish.stars()), c.guns(), c.types(), c.fallback()) : c;
    }

    /** The choices with one layer set, or cleared for a null choice. */
    static UnlockWire.Config with(UnlockWire.Config c, UnlockWire.Layer layer, @Nullable String key,
                                  @Nullable UnlockRecord.Choice choice) {
        return switch (layer) {
            case GUN -> new UnlockWire.Config(c.favorites(), with(c.guns(), key, choice), c.types(), c.fallback());
            case TYPE -> new UnlockWire.Config(c.favorites(), c.guns(), with(c.types(), key, choice), c.fallback());
            case DEFAULT -> new UnlockWire.Config(c.favorites(), c.guns(), c.types(), choice);
        };
    }

    private static Map<String, UnlockRecord.Choice> with(Map<String, UnlockRecord.Choice> of, @Nullable String key,
                                                         @Nullable UnlockRecord.Choice choice) {
        Map<String, UnlockRecord.Choice> out = new LinkedHashMap<>(of);
        if (choice == null) {
            out.remove(key);
        } else {
            out.put(key, choice);
        }
        return out;
    }

    private static List<String> starred(List<String> favorites, Map<String, Boolean> stars) {
        List<String> out = new ArrayList<>(favorites);
        stars.forEach((look, on) -> {
            if (!on) {
                out.remove(look);
            } else if (!out.contains(look)) {
                out.add(look);
            }
        });
        return out;
    }

    /**
     * What to send now, if anything: to be sent at once, being under way from here on. Asked every tick, once the
     * server has sent the player's choices.
     *
     * @param config what the server has of them as of now: a list of favourites replaces the whole list, so it is made
     *               from this one and not from what a screen opened with
     * @param nonce  a new number for a request
     */
    @Nullable
    public UnlockWire.Request next(int tick, UnlockWire.Config config, IntSupplier nonce) {
        if (sent != null || held && tick - heldUntil < 0) {
            return null;
        }
        held = false;
        for (Map.Entry<Target, Wish> w : List.copyOf(wanted.entrySet())) {
            Target target = w.getKey();
            UnlockWire.Request q;
            if (target instanceof Layered l) {
                q = new UnlockWire.Choose(nonce.getAsInt(), l.layer(), l.key(), w.getValue().choice());
            } else if (target == Whole.REROLL) {
                q = new UnlockWire.Reroll(nonce.getAsInt());
            } else {
                List<String> looks = starred(config.favorites(), w.getValue().stars());
                boolean tooMany = looks.size() > UnlockRecord.MAX_FAVORITES;
                if (tooMany || looks.equals(config.favorites())) {
                    // a list the server would not read, and so not answer; or a look added and taken away again
                    wanted.remove(target);
                    over = null;
                    if (tooMany) {
                        refused(target, RequestCheck.Reason.FULL);
                    }
                    continue;
                }
                q = new UnlockWire.Favorites(nonce.getAsInt(), looks);
            }
            wanted.remove(target);
            sent = new Sent(q.nonce(), target, w.getValue());
            return q;
        }
        return null;
    }

    /**
     * An answer came to the request of that number, whichever it was: one to a later request than the one under way
     * means that its own will not come, the server answering in the order it is asked.
     *
     * @param reply null when it could not be read past its number
     */
    public void answered(int nonce, @Nullable UnlockWire.Reply reply, int tick) {
        Sent s = sent;
        if (s == null || nonce < s.nonce()) {
            return;
        }
        sent = null;
        over = null;
        UnlockWire.Reply own = nonce == s.nonce() ? reply : null;
        if (own != null && own.status() == UnlockWire.Status.LIMITED) {
            // not done: wanted still, unless something else has been since
            Map<Target, Wish> later = new LinkedHashMap<>(wanted);
            wanted.clear();
            Wish newer = later.remove(s.target());
            wanted.put(s.target(), newer == null ? s.wish() : over(s.wish(), newer));
            wanted.putAll(later);
            held = true;
            heldUntil = tick + AGAIN;
            return;
        }
        ended(new Outcome(s.target(), own == null ? null : own.status(), own == null ? "" : own.reason()));
    }

    /** Not asked for at all: the server would only leave it unanswered. */
    private void refused(Target target, RequestCheck.Reason why) {
        ended(new Outcome(target, UnlockWire.Status.REFUSED, why.key()));
    }

    private void ended(Outcome outcome) {
        if (outcomes.size() == MOST_OUTCOMES) {
            outcomes.removeFirst();
        }
        outcomes.add(outcome);
    }

    private static Wish over(Wish before, Wish newer) {
        if (before.stars().isEmpty()) {
            return newer;
        }
        Map<String, Boolean> stars = new LinkedHashMap<>(before.stars());
        stars.putAll(newer.stars());
        return new Wish(null, stars);
    }

    /** The next outcome that was not taken yet, for {@link Endings} to tell; null for none. */
    @Nullable
    Outcome take() {
        return outcomes.poll();
    }

    /** The connection ended, or the server is in spray mode: nothing is wanted of the next one. */
    public void clear() {
        wanted.clear();
        sent = null;
        held = false;
        outcomes.clear();
        over = null;
        overOf = null;
    }
}
