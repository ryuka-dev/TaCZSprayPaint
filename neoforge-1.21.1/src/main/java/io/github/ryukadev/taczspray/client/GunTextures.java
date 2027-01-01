package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.Inside;
import io.github.ryukadev.taczspray.Reactions;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.compat.Acceleration;
import io.github.ryukadev.taczspray.client.perf.PerfWatch;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Which texture a gun is drawn with, and what else is drawn with it. TaCZ only knows textures per gun display, so
 * the renderer hooks note which gun stack is being drawn, and for whom ({@link Holder}: worked out by the hook before
 * the gun is entered, and kept with it), ({@link #enter}, {@link #exit}) and ask here whenever TaCZ reads that
 * display's texture. The finish the gun is drawn with is worked out once, as it is entered, and everything asked
 * while it is drawn is answered from that one (nothing it comes from changes in the middle of a drawing). What the
 * gun was last given is kept while it is drawn, for the hook that draws its glass and the item inside it once TaCZ
 * has drawn the gun ({@link #drawn}, {@link #finish()}).
 *
 * <p>Guns are drawn one inside another's drawing at times (an item that is itself a gun), so what is being drawn is
 * a stack. Render thread only.
 *
 * <p>A gun may be drawn as it is although it has a finish ({@link #shownPlain}): on someone else, beyond the player's
 * limit of such guns, or left in TaCZ 1.2.0's cached meshes until its texture is ready. Its texture is then TaCZ's own
 * and nothing is drawn with it. While TaCZ's cached-mesh path has a gun ({@link #intoMesh}), whatever it reads of the
 * gun's display has to be TaCZ's own: a mesh is shared by every gun of its kind and kept for minutes, so paint read
 * into it would show on them all.
 */
public final class GunTextures {
    /** The glass of a gun: the texture that holds only its glass texels, and which faces take any of them. */
    public record Glass(ResourceLocation texture, GlassMap map) {
    }

    /**
     * How a gun is drawn.
     *
     * @param texture what TaCZ draws it with, in place of the gun's own
     * @param glass   drawn over it afterwards, blended; null for a gun with no glass
     * @param inside  the items drawn inside it; none for a gun without
     * @param reactions what the finish does of its own, of which the items' part is played as they are drawn
     */
    public record Drawn(ResourceLocation texture, @Nullable Glass glass, List<Inside> inside,
                        Reactions reactions, @Nullable GunShapes shapes) {
        /** Whether there is more to it than the texture. */
        public boolean layered() {
            return glass != null || !inside.isEmpty() || shapes != null;
        }
    }

    /**
     * Repaints some guns. The finish a gun is drawn with is asked for the gun as drawn for its holder, which may decide
     * its look; the rest is asked for that finish.
     */
    public interface Source {
        /** Cheap: the finish this gun is drawn with for this holder; null when it keeps TaCZ's own texture. */
        @Nullable
        Finish finish(ItemStack gun, Holder holder);

        /**
         * How a gun of this finish is drawn for this holder, or null to keep TaCZ's own texture: on someone else
         * ({@link Holder.Hands#OTHER}) it is given less room among the textures kept, and a moving finish does not move
         * on.
         */
        @Nullable
        Drawn drawn(Finish finish, Holder holder, ResourceLocation original, boolean lod);

        /** Whether {@link #drawn} would draw it now, for a gun on a display block, which may wait longer. */
        default boolean ready(Finish finish, ResourceLocation original, boolean lod, double distanceSq) {
            return drawn(finish, Holder.NONE, original, lod) != null;
        }

        /**
         * {@link #readyAhead} or {@link #ready} (the latter {@code onDisplay}), without the texture TaCZ would draw it
         * with being known: by the names in the gun pack's files, so that TaCZ, which may not have loaded the gun's
         * model yet, is not made to load it now.
         *
         * @param beyond whether the gun is as far as its low-detail model is drawn at, if it has one
         * @return null when those names are not to go by: to be asked with TaCZ's own texture
         */
        @Nullable
        default Boolean readyByName(Finish finish, Holder holder, boolean beyond, boolean onDisplay,
                                    double distanceSq) {
            return null;
        }

        /**
         * Whether {@link #drawn} would draw it now, for this holder, composing it if it may be: asked ahead of the
         * drawing that then asks {@link #drawn}, so a texture given is not counted here, only a wait.
         */
        default boolean readyAhead(Finish finish, Holder holder, ResourceLocation original, boolean lod) {
            return drawn(finish, holder, original, lod) != null;
        }
    }

    private static final Source NONE = new Source() {
        @Override
        public Finish finish(ItemStack gun, Holder holder) {
            return null;
        }

        @Override
        public Drawn drawn(Finish finish, Holder holder, ResourceLocation original, boolean lod) {
            return null;
        }
    };

    /**
     * Development: the last full-detail model given its texture in the player's own hand in first person: for whom
     * the drawing was entered, the id of the finish it had (null for none) and whether it was drawn with one.
     */
    public record Seen(Holder holder, @Nullable String finish, boolean drawn) {
    }

    /** What TaCZ 1.2.0's cached-mesh path was left to do with a gun ({@link #intoMesh}, {@link #leftMesh}). */
    public enum Mesh {
        /** Not asked: no cached-mesh path, or not one of the ways it draws. */
        NOT_ASKED,
        /** Taken out of it, to be drawn the regular way with its paint. */
        LEFT,
        /** Left to it, drawn as it is. */
        KEPT
    }

    /**
     * Development ({@link #watch}): told of every gun drawn, as it begins and as it ends. Nothing drawn depends on it.
     */
    public interface Watch {
        /** @param finish the finish it is drawn with for that holder; null for none */
        void entered(ItemStack gun, Holder holder, @Nullable Finish finish, boolean firstPerson);

        /**
         * @param finish      whether it had a finish for its holder
         * @param beyondLimit whether it was drawn as it is for being beyond the player's limit of guns on others
         * @param mesh        what TaCZ's cached-mesh path was left to do with it
         * @param ours        how many times TaCZ read its texture and was given one of this mod's
         * @param own         how many times TaCZ read its texture and was given its own
         */
        void exited(boolean finish, boolean beyondLimit, Mesh mesh, int ours, int own);
    }

    /** One gun being drawn. */
    private static final class Frame {
        final ItemStack gun;
        /**
         * Whether TaCZ's accelerated drawing was switched off for this gun, to be switched back on after it: from when
         * it was given a texture that has more drawn after it ({@link #resolve}).
         */
        boolean plain;
        /** For whom it is drawn, as the hook that entered it worked out before it did. */
        final Holder holder;
        /** The finish it is drawn with, for that holder; null when it keeps TaCZ's own texture. */
        @Nullable
        final Finish finish;
        /** What the gun was given when TaCZ last read its texture; null when it kept TaCZ's own. */
        @Nullable
        Drawn last;
        /** Whether that was for its low-detail model. */
        boolean far;
        /** Whether it is drawn in the player's own hand in first person. */
        final boolean firstPerson;
        /**
         * Whether it is drawn as it is although it has a finish: beyond the limit of guns on others, or left in TaCZ's
         * cached meshes. Not {@link #plain}, which is about TaCZ's accelerated drawing.
         */
        boolean shownPlain;
        /** Whether it was shown plain for being beyond the limit of guns on others. */
        final boolean beyondLimit;
        /** The living thing it is drawn on, for the meter only ({@link PerfWatch#drawnOn}); null for none. */
        @Nullable
        final Object on;
        /** Whether TaCZ's cached-mesh path has it now: what TaCZ reads of its display must be TaCZ's own. */
        boolean inMesh;
        Mesh mesh = Mesh.NOT_ASKED;
        /** Development: how many times its texture was read, and given ours or TaCZ's own. */
        int ours;
        int own;

        Frame(ItemStack gun, Holder holder, @Nullable Finish finish, boolean firstPerson,
              boolean beyondLimit, @Nullable Object on) {
            this.gun = gun;
            this.holder = holder;
            this.finish = finish;
            this.firstPerson = firstPerson;
            this.beyondLimit = beyondLimit;
            this.shownPlain = beyondLimit;
            this.on = on;
        }
    }

    /** Deeper than guns are ever drawn inside one another: more than this, and drawings were left without being ended. */
    private static final int DEEPEST = 8;

    private static Source source = NONE;
    private static final ArrayDeque<Frame> drawing = new ArrayDeque<>();
    /** Whether a hook is reading a display's own textures ({@link #beginReadingOwn}): they are TaCZ's, untouched. */
    private static boolean readingOwn;
    /**
     * How many times TaCZ's cached-mesh path, while it had a gun, read a texture of this mod's from the gun's display.
     * Must stay 0: such a texture would be baked into a mesh other guns share. Counted always: it is one compare.
     */
    private static long meshLeaks;
    @Nullable
    private static Watch watch;
    /** Development: whether first-person drawings are noted ({@link #note}); off, nothing is. */
    private static boolean noting;
    @Nullable
    private static Seen seen;

    private GunTextures() {
    }

    public static void setSource(@Nullable Source newSource) {
        source = newSource == null ? NONE : newSource;
    }

    /**
     * A gun begins to be drawn, for {@code holder}: its finish is worked out for that holder before it is noted, and
     * whether it is drawn in layers, and everything asked while it is drawn, goes by that finish.
     *
     * @param admitted for a gun on someone else, drawn with its finish only within the player's limit of such guns:
     *                 asked only when the gun has a finish for its holder, before anything else is done for it,
     *                 whether it is within that limit. Null for a gun not counted against it
     * @param on       the living thing it is drawn on, kept only for the meter ({@link PerfWatch#drawnOn}): nothing
     *                 drawn depends on it. Null for none
     */
    public static void enter(ItemStack gun, Holder holder, @Nullable BooleanSupplier admitted, @Nullable Object on) {
        push(gun, holder, admitted, false, on);
    }

    /** A gun drawn in the player's own hand in first person, for the player ({@link Holder#own}). */
    public static void enterFirstPerson(ItemStack gun, Holder holder) {
        push(gun, holder, null, true, null);
    }

    private static void push(ItemStack gun, Holder holder, @Nullable BooleanSupplier admitted, boolean firstPerson,
                             @Nullable Object on) {
        if (drawing.size() >= DEEPEST) {
            // a drawing that threw never reached its end: what it left is not being drawn any more
            while (!drawing.isEmpty()) {
                exit();
            }
        }
        Finish finish = finish(gun, holder);
        // asked before anything is done for it: one beyond the limit is drawn as it is, so it is not drawn in layers
        boolean beyond = finish != null && admitted != null && !admitted.getAsBoolean();
        ItemStack stack = gun == null ? ItemStack.EMPTY : gun;
        drawing.push(new Frame(stack, holder, finish, firstPerson, beyond, on));
        if (watch != null) {
            watch.entered(stack, holder, finish, firstPerson);
        }
    }

    /** Whether the gun being drawn now is in the player's own hand in first person. */
    static boolean firstPerson() {
        Frame frame = drawing.peek();
        return frame != null && frame.firstPerson;
    }

    /** Whether a gun is being drawn now on a stage of one of this mod's screens: with the model it has in the hand. */
    public static boolean onStage() {
        return GunModel.near();
    }

    /**
     * Whether a gun being drawn now for one of this mod's screens is TaCZ's full model, or its low-detail one; null for
     * one that is in none of them, for TaCZ to choose.
     */
    @Nullable
    public static Boolean fullModel() {
        return GunModel.full();
    }

    /** Whether a gun is being drawn now: one that begins now is drawn inside it. */
    public static boolean drawingAny() {
        return !drawing.isEmpty();
    }

    /**
     * Between two frames nothing is being drawn: a drawing that threw, and so never reached its end, is ended here
     * rather than left to answer for guns drawn after it.
     *
     * @return whether anything was left
     */
    public static boolean settle() {
        boolean left = !drawing.isEmpty();
        while (!drawing.isEmpty()) {
            exit();
        }
        return left;
    }

    public static void exit() {
        Frame frame = drawing.poll();
        if (frame == null) {
            return;
        }
        if (frame.plain) {
            Acceleration.back();
        }
        if (frame.on != null && frame.finish != null && frame.holder.hands() == Holder.Hands.OTHER) {
            // outside the drawing: whatever the meter does must never turn painting off
            PerfWatch.drawnOn(frame.on, frame.gun, frame.ours > 0, frame.beyondLimit);
        }
        if (watch != null) {
            watch.exited(frame.finish != null, frame.beyondLimit, frame.mesh, frame.ours, frame.own);
        }
    }

    /** The texture for the gun being drawn now; {@code original} when it has none of its own. */
    public static ResourceLocation resolve(ResourceLocation original, boolean lod) {
        Frame frame = drawing.peek();
        if (frame == null || readingOwn) {
            // a hook reading the display's own textures: TaCZ's, and nothing noted
            return original;
        }
        // whatever it was given before is over: TaCZ is choosing again (the far model first, then the gun's own)
        frame.last = null;
        frame.far = lod;
        Drawn drawn = null;
        if (original != null && frame.finish != null && !frame.shownPlain) {
            try {
                drawn = source.drawn(frame.finish, frame.holder, original, lod);
                frame.last = drawn;
            } catch (RuntimeException e) {
                disable(e);
                return original;
            }
        }
        if (drawn != null) {
            if (drawn.layered() && !frame.plain) {
                // TaCZ asks for a gun's texture, then draws its model, and asks as it does whether to be accelerated
                frame.plain = Acceleration.off();
            }
            frame.ours++;
            if (frame.inMesh) {
                // never so while shownPlain keeps it TaCZ's own: a regression to be seen in every check
                meshLeaks++;
            }
        } else {
            frame.own++;
        }
        // outside the try: whatever the meter does must never turn painting off
        if (frame.firstPerson && !lod) {
            if (frame.finish != null && original != null) {
                PerfWatch.drawn(frame.gun, frame.finish, drawn);
            }
            if (noting) {
                seen = new Seen(frame.holder, frame.finish == null ? null : frame.finish.id(), drawn != null);
            }
        }
        return drawn == null ? original : drawn.texture();
    }

    /**
     * The texture of this mod's the gun being drawn now was given for its low-detail model, when there is no more to
     * how it is drawn; null otherwise.
     */
    @Nullable
    static ResourceLocation far() {
        Frame frame = drawing.peek();
        return frame != null && frame.far && !frame.inMesh && frame.last != null && !frame.last.layered()
                ? frame.last.texture() : null;
    }

    /** The gun being drawn now; empty when none is. */
    public static ItemStack gun() {
        Frame frame = drawing.peek();
        return frame == null ? ItemStack.EMPTY : frame.gun;
    }

    /** The finish the gun being drawn now is drawn with; null when none is being drawn, or it keeps its own. */
    @Nullable
    public static Finish finish() {
        Frame frame = drawing.peek();
        return frame == null ? null : frame.finish;
    }

    /** What TaCZ 1.2.0's cached-mesh path is to do with a gun it is about to draw ({@link #intoMesh}). */
    public enum MeshCase {
        /** Leave it to the path: it draws the gun as it is. */
        KEEP,
        /** Take it out: it is drawn the regular way, with its paint. */
        LEAVE,
        /** Its paint is drawn only once its texture is ready ({@link #readyAsDrawn}). */
        ASK
    }

    /**
     * TaCZ 1.2.0's cached-mesh path is about to draw {@code gun}: what to do with it. The gun being drawn now must be
     * this very stack: any other is not known here, and is left to the path as it is. A gun without a finish is left
     * as it is; a gun drawn in this mod's own screens always leaves it (a mesh is built over some frames, in which the
     * gun would not be drawn at all, and the screens measure what they draw); one beyond the limit of guns on others
     * stays, as it is.
     *
     * @param ownScreen whether it is drawn in one of this mod's screens
     */
    public static MeshCase meshCase(ItemStack gun, boolean ownScreen) {
        Frame frame = drawing.peek();
        if (frame == null) {
            return MeshCase.KEEP;
        }
        if (frame.gun != gun) {
            frame.shownPlain = true;
            return MeshCase.KEEP;
        }
        if (ownScreen) {
            return MeshCase.LEAVE;
        }
        if (frame.finish == null || source == NONE || frame.shownPlain) {
            return MeshCase.KEEP;
        }
        return MeshCase.ASK;
    }

    /** {@link #readyAsDrawn} by the names in the gun pack's files ({@link Source#readyByName}); null: not by those. */
    @Nullable
    public static Boolean readyByName(boolean beyond) {
        Frame frame = drawing.peek();
        if (frame == null || frame.finish == null || frame.shownPlain) {
            return false;
        }
        try {
            return source.readyByName(frame.finish, frame.holder, beyond, false, 0);
        } catch (RuntimeException e) {
            disable(e);
            return false;
        }
    }

    /** {@link #ready} by the names in the gun pack's files ({@link Source#readyByName}); null: not by those. */
    @Nullable
    public static Boolean readyByName(ItemStack gun, Holder holder, boolean beyond, double distanceSq) {
        Finish finish = finish(gun, holder);
        if (finish == null) {
            return false;
        }
        try {
            return source.readyByName(finish, holder, beyond, true, distanceSq);
        } catch (RuntimeException e) {
            disable(e);
            return false;
        }
    }

    /**
     * Whether the gun being drawn now has its texture for that model ready, for its holder, composing it if it may be.
     *
     * @param original TaCZ's own texture for the model TaCZ's regular path would draw
     */
    public static boolean readyAsDrawn(@Nullable ResourceLocation original, boolean lod) {
        Frame frame = drawing.peek();
        if (frame == null || frame.finish == null || frame.shownPlain || original == null) {
            return false;
        }
        try {
            return source.readyAhead(frame.finish, frame.holder, original, lod);
        } catch (RuntimeException e) {
            disable(e);
            return false;
        }
    }

    /**
     * The gun being drawn now is left to TaCZ's cached-mesh path ({@code keepPlain}: as it is, though it has a
     * finish) or taken out of it ({@link Mesh#LEFT}). Left to it, everything TaCZ reads of the gun's display until
     * {@link #outOfMesh} is TaCZ's own.
     */
    public static void intoMesh(boolean keepPlain) {
        Frame frame = drawing.peek();
        if (frame != null) {
            if (keepPlain) {
                frame.shownPlain = true;
            }
            frame.inMesh = true;
            frame.mesh = Mesh.KEPT;
        }
    }

    /** The gun being drawn now was taken out of TaCZ's cached-mesh path, to be drawn the regular way. */
    public static void leftMesh() {
        Frame frame = drawing.peek();
        if (frame != null) {
            frame.mesh = Mesh.LEFT;
        }
    }

    /** TaCZ's cached-mesh path is done with the gun being drawn now. */
    public static void outOfMesh() {
        Frame frame = drawing.peek();
        if (frame != null) {
            frame.inMesh = false;
        }
    }

    /**
     * From now until {@link #endReadingOwn}, the texture hooks give a gun display's own textures, composing nothing
     * and noting nothing: for a hook that needs to know which texture TaCZ would draw. Called in a try, the end in its
     * finally.
     *
     * @return what to give {@link #endReadingOwn}
     */
    public static boolean beginReadingOwn() {
        boolean before = readingOwn;
        readingOwn = true;
        return before;
    }

    public static void endReadingOwn(boolean before) {
        readingOwn = before;
    }

    /** How many times a texture of this mod's was read into TaCZ's cached-mesh path ({@link #meshLeaks}). */
    public static long meshLeaks() {
        return meshLeaks;
    }

    /** Development: tells {@code w} of every gun drawn from now on; null tells no one. */
    public static void watch(@Nullable Watch w) {
        watch = w;
    }

    /** How the gun being drawn now was last told to be drawn; null when it keeps TaCZ's own texture. */
    @Nullable
    public static Drawn drawn() {
        Frame frame = drawing.peek();
        return frame == null ? null : frame.last;
    }

    /** Whether this gun, drawn for this holder, has a finish. */
    public static boolean paints(ItemStack gun, Holder holder) {
        return finish(gun, holder) != null;
    }

    /**
     * Whether this gun's texture for that model of it is composed and kept, asking for it to be composed when not:
     * TaCZ's display blocks draw a gun the regular way only once its texture is ready ({@link PaintedDisplays}).
     *
     * @param original   TaCZ's own texture for that model
     * @param distanceSq how far the gun is from the camera, squared: the nearer is composed first
     */
    public static boolean ready(ItemStack gun, Holder holder, @Nullable ResourceLocation original, boolean lod,
                                double distanceSq) {
        Finish finish = original == null ? null : finish(gun, holder);
        if (finish == null) {
            return false;
        }
        try {
            return source.ready(finish, original, lod, distanceSq);
        } catch (RuntimeException e) {
            disable(e);
            return false;
        }
    }

    @Nullable
    private static Finish finish(@Nullable ItemStack gun, Holder holder) {
        if (gun == null || gun.isEmpty()) {
            return null;
        }
        try {
            return source.finish(gun, holder);
        } catch (RuntimeException e) {
            disable(e);
            return null;
        }
    }

    /**
     * Development: notes from now on, or no longer, how the player's own gun is drawn in first person ({@link #seen}),
     * forgetting what was noted before. Nothing drawn depends on it.
     */
    public static void note(boolean on) {
        noting = on;
        seen = null;
    }

    /** Development: what was noted last ({@link #note}); null when nothing has been since. */
    @Nullable
    public static Seen seen() {
        return seen;
    }

    /** A broken source must not take gun rendering down with it: log once and draw TaCZ's own textures. */
    static void disable(RuntimeException e) {
        if (source != NONE) {
            TaczSpray.LOG.error("Gun repainting failed; guns are drawn with TaCZ's own textures until restart", e);
            source = NONE;
        }
    }
}
