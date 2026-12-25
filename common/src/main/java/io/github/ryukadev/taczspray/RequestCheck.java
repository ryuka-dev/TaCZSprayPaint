package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Whether a client's change to its own choices is allowed, and the record it gives: the server's facts decide, never
 * the client's. A request names no player, so it can only ever change the sender's record. Draws and exchanges are
 * not here: they go through the same functions as the commands.
 *
 * <p>A change of choices or favourites keeps the round: only a respawn and a reroll start a new round of random picks,
 * so setting one gun leaves the random looks on the player's other guns where they were.
 */
public final class RequestCheck {
    private RequestCheck() {
    }

    public enum Reason {
        /** The look is not one the player has. */
        NOT_UNLOCKED,
        /** The look is not in this server's finish table. */
        NOT_HERE,
        /** No such gun on this server. */
        NO_GUN,
        /** No such gun type on this server. */
        NO_TYPE,
        /** A finish painted for one gun, chosen for another gun, a type, or every gun. */
        BOUND,
        /** The pattern is not made for that gun. */
        NOT_ON_GUN,
        /** "As it is" for a type or every gun: only one gun can be chosen to be drawn so. */
        GUN_ONLY,
        /** The player has as many choices of this kind as a record holds. */
        FULL,
        /** Something the record does not allow; a check is missing here (logged). */
        INVALID;

        /** The translation key of the refusal. */
        public String key() {
            return "taczspray.unlock.request." + name().toLowerCase(Locale.ROOT);
        }
    }

    public sealed interface Outcome permits Changed, Refused {
    }

    /** @param record the new record; the same one when nothing changed */
    public record Changed(UnlockRecord record) implements Outcome {
    }

    /** @param detail for the log, on {@link Reason#INVALID} */
    public record Refused(Reason why, String detail) implements Outcome {
        public Refused(Reason why) {
            this(why, "");
        }
    }

    /** For {@link UnlockWire.Choose}, {@link UnlockWire.Favorites} and {@link UnlockWire.Reroll}. */
    public static Outcome apply(UnlockRecord r, UnlockWire.Request q, UnlockFacts facts) {
        try {
            if (q instanceof UnlockWire.Reroll) {
                return new Changed(r.nextRound());
            }
            if (q instanceof UnlockWire.Favorites f) {
                for (String look : f.looks()) {
                    if (!r.has(look)) {
                        return new Refused(Reason.NOT_UNLOCKED);
                    }
                    if (!facts.inTable(look) && !r.favorites().contains(look)) {
                        return new Refused(Reason.NOT_HERE);
                    }
                }
                return favorites(r, f.looks(), facts);
            }
            if (q instanceof UnlockWire.Choose c) {
                return choose(r, c, facts);
            }
            throw new IllegalArgumentException("not a change of choices: " + q.getClass().getSimpleName());
        } catch (IllegalArgumentException e) {
            if (q instanceof UnlockWire.Choose || q instanceof UnlockWire.Favorites) {
                return new Refused(Reason.INVALID, String.valueOf(e.getMessage()));
            }
            throw e;
        }
    }

    /**
     * The favourites as asked for, and after them the player's that are not in this server's finish table now: the
     * client is not told of those ({@link SyncState}), so leaving them out of what it sends does not mean unmarking them.
     */
    private static Outcome favorites(UnlockRecord r, List<String> asked, UnlockFacts facts) {
        Set<String> looks = new LinkedHashSet<>(asked);
        for (String look : r.favorites()) {
            if (!facts.inTable(look)) {
                looks.add(look);
            }
        }
        if (looks.size() > UnlockRecord.MAX_FAVORITES) {
            return new Refused(Reason.FULL);
        }
        return changed(r, r.withFavorites(List.copyOf(looks)));
    }

    private static Outcome choose(UnlockRecord r, UnlockWire.Choose c, UnlockFacts facts) {
        UnlockRecord.Choice choice = c.choice();
        String key = c.key();
        if (choice == null) {
            // taking a choice away needs nothing to exist any more (a gun pack may have gone)
            return changed(r, switch (c.layer()) {
                case GUN -> r.withGun(Objects.requireNonNull(key, "gun"), null);
                case TYPE -> r.withType(Objects.requireNonNull(key, "type"), null);
                case DEFAULT -> r.withFallback(null);
            });
        }
        switch (c.layer()) {
            case GUN -> {
                if (!facts.guns().contains(key)) {
                    return new Refused(Reason.NO_GUN);
                }
                if (!r.guns().containsKey(key) && r.guns().size() >= UnlockRecord.MAX_GUNS) {
                    return new Refused(Reason.FULL);
                }
            }
            case TYPE -> {
                if (!facts.types().contains(key)) {
                    return new Refused(Reason.NO_TYPE);
                }
                if (!r.types().containsKey(key) && r.types().size() >= UnlockRecord.MAX_TYPES) {
                    return new Refused(Reason.FULL);
                }
            }
            case DEFAULT -> {
            }
        }
        Reason no = switch (choice.kind()) {
            case LOOK -> refusal(r, c.layer(), key, ((UnlockRecord.Look) choice).look(), facts);
            case FAVORITES, UNLOCKED -> null;
            case PLAIN -> c.layer() == UnlockWire.Layer.GUN ? null : Reason.GUN_ONLY;
        };
        if (no != null) {
            return new Refused(no);
        }
        return changed(r, switch (c.layer()) {
            case GUN -> r.withGun(key, choice);
            case TYPE -> r.withType(key, choice);
            case DEFAULT -> r.withFallback(choice);
        });
    }

    /** Why this look may not be chosen there; null when it may. */
    @Nullable
    private static Reason refusal(UnlockRecord r, UnlockWire.Layer layer, @Nullable String key, String look,
                                  UnlockFacts facts) {
        if (!r.has(look)) {
            return Reason.NOT_UNLOCKED;
        }
        if (!facts.inTable(look)) {
            return Reason.NOT_HERE;
        }
        String boundTo = facts.bound().get(look);
        if (layer != UnlockWire.Layer.GUN) {
            return boundTo != null ? Reason.BOUND : null;
        }
        if (boundTo != null && !boundTo.equals(key)) {
            return Reason.BOUND;
        }
        return facts.on(look, key) ? null : Reason.NOT_ON_GUN;
    }

    private static Outcome changed(UnlockRecord before, UnlockRecord after) {
        return new Changed(after.equals(before) ? before : after);
    }
}
