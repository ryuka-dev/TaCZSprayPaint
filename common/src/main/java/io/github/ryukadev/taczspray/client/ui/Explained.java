package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.LookPick;
import io.github.ryukadev.taczspray.UnlockWire;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What each gun shows by the player's choices and why, asked of {@link LookPick#explain} once a gun and kept for as
 * long as the choices are the same.
 */
final class Explained {
    /** @param skipped why the layer gave nothing; null for the one that decided */
    record Step(LookPick.Layer layer, @Nullable Chosen choice, @Nullable LookPick.Skip skipped) {
        /** Whether something is chosen here and does nothing for the gun. */
        boolean idle() {
            return choice != null && skipped != null && skipped != LookPick.Skip.NOT_SET;
        }
    }

    /**
     * @param pick  the look; null for the gun as it is
     * @param steps the layers asked, in order, up to the one that decided
     */
    record Shown(@Nullable LookPick.Pick pick, List<Step> steps) {
        static final Shown PLAIN = new Shown(null, List.of(new Step(LookPick.Layer.GUN, Chosen.PLAIN, null)));

        Shown {
            steps = List.copyOf(steps);
        }

        @Nullable
        String look() {
            return pick == null ? null : pick.look();
        }

        /** The layer that decided what the gun shows (a look, or the gun as it is); null when none did. */
        @Nullable
        LookPick.Layer decided() {
            for (Step s : steps) {
                if (s.skipped == null) {
                    return s.layer;
                }
            }
            return null;
        }

        /** Null for a layer that was not asked. */
        @Nullable
        Step step(LookPick.Layer layer) {
            for (Step s : steps) {
                if (s.layer == layer) {
                    return s;
                }
            }
            return null;
        }
    }

    private final Facts facts;
    private final Map<String, Shown> kept = new HashMap<>();
    private int asked;

    Explained(Facts facts) {
        this.facts = facts;
    }

    /** These answers when they hold for {@code now} too, else none yet. */
    static Explained of(@Nullable Explained before, Facts now) {
        return before != null && before.facts.sameLooks(now) ? before : new Explained(now);
    }

    Shown of(String gun) {
        Shown s = kept.get(gun);
        if (s == null) {
            asked++;
            s = plain(gun) ? Shown.PLAIN : shown(GunPreview.of(facts.player(), facts.view(), facts.config(),
                    facts.mine(), facts.table(), gun));
            kept.put(gun, s);
        }
        return s;
    }

    /** What the gun would show with one layer's choice another; null for the layer without a choice. */
    Shown with(String gun, LookPick.Layer layer, @Nullable Chosen choice) {
        boolean own = layer == LookPick.Layer.GUN;
        if (own ? choice == Chosen.PLAIN && facts.takes(gun) : plain(gun)) {
            return Shown.PLAIN;
        }
        String key = key(facts, layer, gun);
        if (!own && layer != LookPick.Layer.DEFAULT && key == null) {
            return of(gun);
        }
        return shown(GunPreview.with(facts.player(), facts.view(), facts.config(), facts.mine(), facts.table(), gun,
                UnlockWire.Layer.valueOf(layer.name()), key, choice == null ? null : choice.choice()));
    }

    /** What the player chose in a layer for the gun, whether or not it was asked. */
    @Nullable
    Chosen choice(LookPick.Layer layer, String gun) {
        if (layer == LookPick.Layer.GUN && facts.plain().contains(gun)) {
            return Chosen.PLAIN;
        }
        String key = key(facts, layer, gun);
        return switch (layer) {
            case GUN -> Chosen.of(facts.config().guns().get(key));
            case TYPE -> key == null ? null : Chosen.of(facts.config().types().get(key));
            case DEFAULT -> Chosen.of(facts.config().fallback());
        };
    }

    /** What the layer's choice for the gun is kept under; null for the default's, and for a gun without a type. */
    @Nullable
    static String key(Facts facts, LookPick.Layer layer, String gun) {
        return switch (layer) {
            case GUN -> gun;
            case TYPE -> facts.table().typeOf(gun);
            case DEFAULT -> null;
        };
    }

    private boolean plain(String gun) {
        return facts.plain().contains(gun) && facts.takes(gun);
    }

    private static Shown shown(LookPick.Outcome outcome) {
        List<Step> steps = new ArrayList<>();
        outcome.steps().forEach(s -> steps.add(new Step(s.layer(), Chosen.of(s.choice()), s.skipped())));
        return new Shown(outcome.pick(), steps);
    }

    /** How often {@link LookPick#explain} was asked for what a gun shows, for a check that a still screen asks nothing. */
    int asked() {
        return asked;
    }
}
