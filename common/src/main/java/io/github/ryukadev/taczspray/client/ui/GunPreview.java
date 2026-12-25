package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.LookPick;
import io.github.ryukadev.taczspray.LookTable;
import io.github.ryukadev.taczspray.UnlockProjection;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockWire;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * What a gun would be drawn with if the player chose otherwise, found out the way it will be once they have: the same
 * pick from the same table and round, over the choices as they would be. A random pick shown ahead is so the one that
 * then comes.
 */
public final class GunPreview {
    private GunPreview() {
    }

    /**
     * What these choices give the gun.
     *
     * @param view   the player's own view, for its round
     * @param config the choices: what the server has, or {@link Wishes#over} of it
     * @param mine   the player's own looks. The view has them only while a choice takes from all of them, so that one
     *               not made yet would find none there
     */
    public static LookPick.Outcome of(UUID player, @Nullable UnlockProjection.View view, UnlockWire.Config config,
                                      @Nullable UnlockWire.Mine mine, LookTable table, String gun) {
        return view == null || mine == null ? LookPick.Outcome.NO_VIEW : LookPick.explain(
                new UnlockProjection.View(view.round(), config, mine.unlocked()), table, player, gun);
    }

    /** {@link #of}, with one layer of {@code config} chosen so; a null choice clears it. */
    public static LookPick.Outcome with(UUID player, @Nullable UnlockProjection.View view, UnlockWire.Config config,
                                        @Nullable UnlockWire.Mine mine, LookTable table, String gun,
                                        UnlockWire.Layer layer, @Nullable String key,
                                        @Nullable UnlockRecord.Choice choice) {
        return of(player, view, Wishes.with(config, layer, key, choice), mine, table, gun);
    }
}
