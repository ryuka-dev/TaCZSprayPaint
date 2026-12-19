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
         * Cheap: whether a gun of this finish is known to be drawn with glass or an item inside it. Such a gun has to
         * be drawn at once, part by part, for those to come after it.
         */
        boolean layered(Finish finish);

        /** How a gun of this finish is drawn, or null to keep TaCZ's own texture. */
        @Nullable
        Drawn drawn(Finish finish, ResourceLocation original, boolean lod);

        /** Whether {@link #drawn} would draw it now, for a gun on a display block, which may wait longer. */
        default boolean ready(Finish finish, ResourceLocation original, boolean lod) {
            return drawn(finish, original, lod) != null;
        }
    }

    private static final Source NONE = new Source() {
        @Override
        public Finish finish(ItemStack gun, Holder holder) {
            return null;
        }

        @Override
        public boolean layered(Finish finish) {
            return false;
        }

        @Override
        public Drawn drawn(Finish finish, ResourceLocation original, boolean lod) {
            return null;
        }
    };

    /**
     * Development: the last full-detail model given its texture in the player's own hand in first person: for whom
     * the drawing was entered, the id of the finish it had (null for none) and whether it was drawn with one.
     */
    public record Seen(Holder holder, @Nullable String finish, boolean drawn) {
    }

    /** One gun being drawn. */
    private static final class Frame {
        final ItemStack gun;
        /** Whether TaCZ's accelerated drawing was switched off for this gun, to be switched back on after it. */
        final boolean plain;
        /** For whom it is drawn, as the hook that entered it worked out before it did. */
        final Holder holder;
        /** The finish it is drawn with, for that holder; null when it keeps TaCZ's own texture. */
        @Nullable
        final Finish finish;
        /** What the gun was given when TaCZ last read its texture; null when it kept TaCZ's own. */
        @Nullable
        Drawn last;
        /** Whether it is drawn in the player's own hand in first person. */
        boolean firstPerson;

        Frame(ItemStack gun, boolean plain, Holder holder, @Nullable Finish finish) {
            this.gun = gun;
            this.plain = plain;
            this.holder = holder;
            this.finish = finish;
        }
    }

    /** Deeper than guns are ever drawn inside one another: more than this, and drawings were left without being ended. */
    private static final int DEEPEST = 8;

    private static Source source = NONE;
    private static final ArrayDeque<Frame> drawing = new ArrayDeque<>();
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
     */
    public static void enter(ItemStack gun, Holder holder) {
        if (drawing.size() >= DEEPEST) {
            // a drawing that threw never reached its end: what it left is not being drawn any more
            while (!drawing.isEmpty()) {
                exit();
            }
        }
        Finish finish = finish(gun, holder);
        boolean plain = false;
        if (finish != null && layered(finish)) {
            plain = Acceleration.off();
        }
        drawing.push(new Frame(gun == null ? ItemStack.EMPTY : gun, plain, holder, finish));
    }

    /** A gun drawn in the player's own hand in first person, for the player ({@link Holder#own}). */
    public static void enterFirstPerson(ItemStack gun, Holder holder) {
        enter(gun, holder);
        drawing.peek().firstPerson = true;
    }

    /**
     * Between two frames nothing is being drawn: a drawing that threw, and so never reached its end, is ended here
     * rather than left to answer for guns drawn after it.
     */
    public static void settle() {
        while (!drawing.isEmpty()) {
            exit();
        }
    }

    public static void exit() {
        Frame frame = drawing.poll();
        if (frame != null && frame.plain) {
            Acceleration.back();
        }
    }

    /** The texture for the gun being drawn now; {@code original} when it has none of its own. */
    public static ResourceLocation resolve(ResourceLocation original, boolean lod) {
        Frame frame = drawing.peek();
        if (frame == null) {
            return original;
        }
        // whatever it was given before is over: TaCZ is choosing again (the far model first, then the gun's own)
        frame.last = null;
        Drawn drawn = null;
        if (original != null && frame.finish != null) {
            try {
                drawn = source.drawn(frame.finish, original, lod);
                frame.last = drawn;
            } catch (RuntimeException e) {
                disable(e);
                return original;
            }
        }
        // outside the try: whatever the meter does must never turn painting off
        if (frame.firstPerson && !lod) {
            if (frame.finish != null && original != null) {
                PerfWatch.drawn(frame.gun, drawn);
            }
            if (noting) {
                seen = new Seen(frame.holder, frame.finish == null ? null : frame.finish.id(), drawn != null);
            }
        }
        return drawn == null ? original : drawn.texture();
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

    /**
     * Whether this gun is repainted as the drawing it is part of has it: the gun being drawn now, when it is this very
     * stack, by the finish it was entered with; any other as drawn for no one. For a hook TaCZ calls inside that gun's
     * drawing, which has nothing else to tell it.
     */
    public static boolean paintsAsDrawn(ItemStack gun) {
        Frame frame = drawing.peek();
        if (frame != null && frame.gun == gun) {
            return frame.finish != null && source != NONE;
        }
        return paints(gun, Holder.NONE);
    }

    /** How the gun being drawn now was last told to be drawn; null when it keeps TaCZ's own texture. */
    @Nullable
    public static Drawn drawn() {
        Frame frame = drawing.peek();
        return frame == null ? null : frame.last;
    }

    /**
     * Whether this gun, drawn for this holder, is repainted; such guns skip TaCZ's cached-mesh path, which bakes the
     * display's texture.
     */
    public static boolean paints(ItemStack gun, Holder holder) {
        return finish(gun, holder) != null;
    }

    /**
     * Whether this gun's texture for that model of it is composed and kept, asking for it to be composed when not:
     * TaCZ's display blocks draw a gun the regular way only once its texture is ready ({@link PaintedDisplays}).
     *
     * @param original TaCZ's own texture for that model
     */
    public static boolean ready(ItemStack gun, Holder holder, @Nullable ResourceLocation original, boolean lod) {
        Finish finish = original == null ? null : finish(gun, holder);
        if (finish == null) {
            return false;
        }
        try {
            return source.ready(finish, original, lod);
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

    private static boolean layered(Finish finish) {
        try {
            return source.layered(finish);
        } catch (RuntimeException e) {
            disable(e);
            return false;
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
