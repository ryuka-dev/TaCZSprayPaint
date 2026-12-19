package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.LookOrder;
import io.github.ryukadev.taczspray.LookPicks;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * The finish a gun is drawn with, in {@link LookOrder}'s order: the studio's painting, the finish on the gun, the
 * holder's choice. The world's mode is the server's ({@link ClientCatalog#mode}): in spray mode no choice is ever
 * read. In unlock mode a gun whose holder's choices are known to apply ({@link Holder#chooser}) gets what those give
 * it, from the views and table the server sent ({@link ClientUnlocks}); the holder's own client reads its own view as
 * every other client does. Client thread only.
 */
final class LookResolver {
    private static final LookPicks PICKS = new LookPicks();

    private LookResolver() {
    }

    @Nullable
    static Finish of(ItemStack gun, Holder holder) {
        UUID chooser = holder.chooser();
        return LookOrder.resolve(ClientCatalog.mode(), () -> Studio.preview(gun), () -> FinishTag.of(gun),
                chooser != null, () -> chosen(gun, chooser));
    }

    @Nullable
    private static Finish chosen(ItemStack gun, UUID chooser) {
        String id = FinishTables.gunId(gun);
        return id == null ? null : PICKS.finish(ClientUnlocks.projection(), chooser, id, ClientCatalog.bandsAsKept());
    }

    /** What the server sent is gone (left, or a server in spray mode): no pick worked out from it is kept. */
    static void forget() {
        PICKS.clear();
    }
}
