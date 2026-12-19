package io.github.ryukadev.taczspray.client;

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
 * display's texture. What the gun was last given is kept while it is drawn, for the hook that draws its
 * glass and the item inside it once TaCZ has drawn the gun ({@link #drawn}).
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

    /** Repaints some guns. Each is asked for a gun as drawn for its holder, which may decide its look. */
    public interface Source {
        /** Cheap: whether this gun gets a texture of its own at all. */
        boolean paints(ItemStack gun, Holder holder);

        /**
         * Cheap: whether this gun is known to be drawn with glass or an item inside it. Such a gun has to be drawn
         * at once, part by part, for those to come after it.
         */
        boolean layered(ItemStack gun, Holder holder);

        /** How this gun is drawn, or null to keep TaCZ's own texture. Only asked when {@link #paints} said yes. */
        @Nullable
        Drawn drawn(ItemStack gun, Holder holder, ResourceLocation original, boolean lod);

        /** Whether {@link #drawn} would draw it now, for a gun on a display block, which may wait longer. */
        default boolean ready(ItemStack gun, Holder holder, ResourceLocation original, boolean lod) {
            return drawn(gun, holder, original, lod) != null;
        }
    }

    private static final Source NONE = new Source() {
        @Override
        public boolean paints(ItemStack gun, Holder holder) {
            return false;
        }

        @Override
        public boolean layered(ItemStack gun, Holder holder) {
            return false;
        }

        @Override
        public Drawn drawn(ItemStack gun, Holder holder, ResourceLocation original, boolean lod) {
            return null;
        }
    };

    /** One gun being drawn. */
    private static final class Frame {
        final ItemStack gun;
        /** Whether TaCZ's accelerated drawing was switched off for this gun, to be switched back on after it. */
        final boolean plain;
        /** For whom it is drawn, as the hook that entered it worked out before it did. */
        final Holder holder;
        /** What the gun was given when TaCZ last read its texture; null when it kept TaCZ's own. */
        @Nullable
        Drawn last;
        /** Whether it is drawn in the player's own hand in first person. */
        boolean firstPerson;

        Frame(ItemStack gun, boolean plain, Holder holder) {
            this.gun = gun;
            this.plain = plain;
            this.holder = holder;
        }
    }

    /** Deeper than guns are ever drawn inside one another: more than this, and drawings were left without being ended. */
    private static final int DEEPEST = 8;

    private static Source source = NONE;
    private static final ArrayDeque<Frame> drawing = new ArrayDeque<>();

    private GunTextures() {
    }

    public static void setSource(@Nullable Source newSource) {
        source = newSource == null ? NONE : newSource;
    }

    /**
     * A gun begins to be drawn, for {@code holder}: whether it is drawn in layers is decided for that holder before it
     * is noted, and everything asked while it is drawn is asked for the same holder.
     */
    public static void enter(ItemStack gun, Holder holder) {
        if (drawing.size() >= DEEPEST) {
            // a drawing that threw never reached its end: what it left is not being drawn any more
            while (!drawing.isEmpty()) {
                exit();
            }
        }
        boolean plain = false;
        if (gun != null && !gun.isEmpty() && layered(gun, holder)) {
            plain = Acceleration.off();
        }
        drawing.push(new Frame(gun == null ? ItemStack.EMPTY : gun, plain, holder));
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
        if (original == null || frame.gun.isEmpty() || !paints(frame.gun, frame.holder)) {
            return original;
        }
        Drawn drawn;
        try {
            drawn = source.drawn(frame.gun, frame.holder, original, lod);
            frame.last = drawn;
        } catch (RuntimeException e) {
            disable(e);
            return original;
        }
        // outside the try: whatever the meter does must never turn painting off
        if (frame.firstPerson && !lod) {
            PerfWatch.drawn(frame.gun, drawn);
        }
        return drawn == null ? original : drawn.texture();
    }

    /** The gun being drawn now; empty when none is. */
    public static ItemStack gun() {
        Frame frame = drawing.peek();
        return frame == null ? ItemStack.EMPTY : frame.gun;
    }

    /**
     * For whom the gun being drawn now is drawn, when it is this very stack; {@link Holder#NONE} otherwise. For a hook
     * TaCZ calls inside that gun's drawing, which has nothing else to tell it.
     */
    public static Holder heldAs(ItemStack gun) {
        Frame frame = drawing.peek();
        return frame != null && frame.gun == gun ? frame.holder : Holder.NONE;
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
        if (gun == null || gun.isEmpty()) {
            return false;
        }
        try {
            return source.paints(gun, holder);
        } catch (RuntimeException e) {
            disable(e);
            return false;
        }
    }

    /**
     * Whether this gun's texture for that model of it is composed and kept, asking for it to be composed when not:
     * TaCZ's display blocks draw a gun the regular way only once its texture is ready ({@link PaintedDisplays}).
     *
     * @param original TaCZ's own texture for that model
     */
    public static boolean ready(ItemStack gun, Holder holder, @Nullable ResourceLocation original, boolean lod) {
        if (original == null || !paints(gun, holder)) {
            return false;
        }
        try {
            return source.ready(gun, holder, original, lod);
        } catch (RuntimeException e) {
            disable(e);
            return false;
        }
    }

    private static boolean layered(ItemStack gun, Holder holder) {
        try {
            return source.layered(gun, holder);
        } catch (RuntimeException e) {
            disable(e);
            return false;
        }
    }

    /** A broken source must not take gun rendering down with it: log once and draw TaCZ's own textures. */
    static void disable(RuntimeException e) {
        if (source != NONE) {
            TaczSpray.LOG.error("Gun repainting failed; guns are drawn with TaCZ's own textures until restart", e);
            source = NONE;
        }
    }
}
