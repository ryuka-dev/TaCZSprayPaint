package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.LookPick;
import io.github.ryukadev.taczspray.LookPicks;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.Optional;

/**
 * A gun as a screen shows it with a look it does not have: the look its holder's choices would give it, on whichever
 * gun, or none. The finish is the one {@link LookResolver} would make of the same pick, so that its textures are the
 * ones the gun in hand is drawn with. Made when what is shown changes, not each frame. Render thread.
 */
public final class PreviewedGun {
    private final ItemStack gun;
    private final Optional<Finish> finish;
    private final boolean named;
    @Nullable
    private final String mounted;

    private PreviewedGun(ItemStack gun, Optional<Finish> finish, boolean named) {
        this.gun = gun;
        this.finish = finish;
        this.named = named;
        this.mounted = GunModel.mounted(gun);
    }

    /** The gun as it is, with the paint on it. */
    static PreviewedGun painted(ItemStack gun) {
        ItemStack copy = gun.copy();
        return new PreviewedGun(copy, Optional.ofNullable(FinishTextures.finishOf(copy, Holder.NONE)), true);
    }

    /**
     * @param gun  any gun: it is not changed. Paint on it is left out
     * @param pick what it is to be shown with ({@link LookPick.Outcome#pick}); null for the gun as it is
     */
    public static PreviewedGun of(ItemStack gun, @Nullable LookPick.Pick pick) {
        ItemStack bare = gun.copy();
        FinishTag.remove(bare);
        Finish finish = pick == null ? null : finish(bare, pick);
        return new PreviewedGun(bare, Optional.ofNullable(finish), pick == null || finish != null);
    }

    @Nullable
    private static Finish finish(ItemStack gun, LookPick.Pick pick) {
        double[] bands = ClientCatalog.bandsAsKept();
        String id = pick.id();
        if (id == null) {
            String gunId = FinishTables.gunId(gun);
            id = gunId == null ? null : PackGuns.id(gun, gunId, pick.look());
        } else if (LookPicks.isOwn(id)) {
            return null;
        }
        return id == null || !Finish.validBandUppers(bands) ? null : pick.finish(id, bands);
    }

    /** False when the look cannot be drawn on this gun here: it is then shown as it is. */
    public boolean named() {
        return named;
    }

    /** The finish it is shown with; null for none. */
    @Nullable
    public Finish finish() {
        return finish.orElse(null);
    }

    /** Asks for its textures ahead of drawing it. Asked again each tick while it is shown. */
    public void want(ComposeQueue.Rank rank) {
        LookResolver.shownAs(gun, finish, () -> {
            FinishTextures.instance().want(gun, Holder.NONE, rank);
            return null;
        });
    }

    /** How far its finish is: until it is there, {@link #draw} draws the gun as it is. */
    public LookState state() {
        return LookResolver.shownAs(gun, finish, () -> FinishTextures.instance().state(gun, Holder.NONE));
    }

    /** Whether no finish at all goes on this gun here ({@link PackGuns#unsupported}). */
    boolean refused() {
        return PackGuns.unsupported(gun);
    }

    /**
     * Asks for what {@link #draw} draws it with, for a screen that shows something else until that is ready; asked again
     * for as long as it is not.
     *
     * @return false when only drawing it tells what that is
     */
    boolean ask() {
        return finish.isEmpty() || FinishTextures.instance().aheadOnStage(finish.get());
    }

    /** Whether {@link #draw} draws it, and not only has it measured. */
    boolean measured() {
        return GunModel.measured(mounted);
    }

    /**
     * Has it measured ahead of drawing it, once for its kind and what is mounted on it.
     *
     * @return whether that was done now: it takes as long as drawing it
     */
    boolean prepare() {
        return LookResolver.shownAs(gun, finish, () -> GunModel.prepareNear(gun, mounted));
    }

    /** {@link GunModel#drawNear} of it. */
    boolean draw(GuiGraphics g, float x, float y, float w, float h, float yaw) {
        return LookResolver.shownAs(gun, finish, () -> GunModel.drawNear(g, gun, mounted, x, y, w, h, yaw));
    }
}
