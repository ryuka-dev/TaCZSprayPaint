package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a client takes in of a server owner's finishes, as the server sends them: a list of the finishes there are,
 * then each finish, and after a painted one its picture in parts. Nothing the server sends is trusted: a finish that
 * was not listed, a picture that cannot belong to its finish, parts out of order or pictures larger together than a
 * server may have are refused, and no more is kept waiting than that.
 *
 * <p>It only says what is whole; the finishes themselves are kept by whoever asks. Whoever that is goes on showing
 * a finish from the list before until the server sends it again, so those count as well: when they and the new ones
 * together are more than a server may have, the old ones are {@link #outdated} and to be let go.
 */
public final class LookInbox {
    /**
     * A painted finish on its way: the finish without its pictures, what they are to be (the far model's may be
     * null), and their parts so far. Its tiles' frames, those that are pictures of its own, follow the pictures in
     * the same parts.
     */
    private record Coming(CustomLook look, Picture.Head head, @Nullable Picture.Head far, PictureParts parts) {
        int bytes() {
            return bytes(look, head, far);
        }

        /**
         * How many bytes there are to come: the pictures' and the tiles' frames', packed. A server counts the same
         * and more ({@link CustomFinish#packed}).
         */
        static int bytes(CustomLook look, Picture.Head head, @Nullable Picture.Head far) {
            int bytes = head.packed() + (far == null ? 0 : far.packed());
            for (Tiling.Strip strip : look.strips()) {
                bytes += strip.size();
            }
            return bytes;
        }
    }

    private Set<String> listed = Set.of();
    private final Map<String, Coming> coming = new HashMap<>();
    /** The packed size of each finish's pictures taken in since the last list. */
    private final Map<String, Integer> taken = new HashMap<>();
    /** The same for finishes of lists before that are still listed, and so still shown. */
    private final Map<String, Integer> kept = new HashMap<>();
    private final List<String> outdated = new ArrayList<>();

    /**
     * A new list: what was still coming belongs to the list before it and is dropped. What was taken in and is
     * still listed is still shown, until the server sends it again.
     */
    public void list(Set<String> looks) {
        listed = Set.copyOf(looks);
        coming.clear();
        kept.putAll(taken);
        taken.clear();
        kept.keySet().retainAll(listed);
        outdated.clear();
    }

    /**
     * The finishes of lists before that are to be shown no longer, to make room for the ones coming now; each is
     * said once.
     */
    public List<String> outdated() {
        List<String> out = List.copyOf(outdated);
        outdated.clear();
        return out;
    }

    public boolean lists(String look) {
        return listed.contains(look);
    }

    /**
     * A finish, and for a painted one what picture follows it.
     *
     * @return the finish when it is whole as it is (a pattern); null when its picture is still to come
     * @throws IllegalArgumentException when it is refused; whatever was known of that finish is out of date then
     */
    @Nullable
    public CustomLook look(CustomLook look, @Nullable Picture.Head head) {
        return look(look, head, null);
    }

    /**
     * The same for a finish that may have a picture for the gun's far model as well: {@code far} says what it is to
     * be, and its packed pixels follow the picture's in the same parts.
     */
    @Nullable
    public CustomLook look(CustomLook look, @Nullable Picture.Head head, @Nullable Picture.Head far) {
        coming.remove(look.look());
        // the one sent before is shown until this one is whole, or refused: it goes on counting until then
        Integer shown = taken.remove(look.look());
        Integer before = kept.remove(look.look());
        shown = shown != null ? shown : before;
        if (!listed.contains(look.look())) {
            throw new IllegalArgumentException("the server sent it without listing it");
        }
        if (look.carriesPictures()) {
            throw new IllegalArgumentException("its pictures travel in parts, not with it");
        }
        if (far != null && (head == null || !far.layout().equals(head.layout()))) {
            throw new IllegalArgumentException("a picture for the far model goes with one for the same gun");
        }
        // refused now rather than after its pictures have come in
        look.checkCarrier(head != null);
        if (head == null) {
            return look;
        }
        // counted against what a server may have before anything is made room for
        int needed = Coming.bytes(look, head, far);
        long bytes = needed;
        for (Coming other : coming.values()) {
            bytes += other.bytes();
        }
        for (int size : taken.values()) {
            bytes += size;
        }
        if (bytes > CustomFinish.MAX_PICTURES) {
            throw new IllegalArgumentException("with it the server's painted finishes are over "
                    + (CustomFinish.MAX_PICTURES >> 20) + " MB together");
        }
        Coming c = new Coming(look, head, far, new PictureParts(needed));
        if (shown != null) {
            kept.put(look.look(), shown);
        }
        coming.put(look.look(), c);
        // one shown until the picture sent in its place is whole takes the room of the larger of the two
        for (Map.Entry<String, Integer> e : kept.entrySet()) {
            Coming inItsPlace = coming.get(e.getKey());
            bytes += inItsPlace == null ? e.getValue() : Math.max(0, e.getValue() - inItsPlace.bytes());
        }
        if (bytes > CustomFinish.MAX_PICTURES) {
            // a server sends all of its finishes after a list: those of the list before give way to them
            outdated.addAll(kept.keySet());
            kept.clear();
        }
        return null;
    }

    /**
     * The next part of a painted finish's picture.
     *
     * @return the finish with its picture once the last part is in; null before, and for a finish that is not
     *         being waited for (refused, or dropped by a list since)
     * @throws IllegalArgumentException when the part does not follow or the picture is not what was said; the
     *                                  finish is not waited for any longer
     */
    @Nullable
    public CustomLook part(String look, int index, byte[] part) {
        Coming c = coming.get(look);
        if (c == null) {
            return null;
        }
        try {
            byte[] whole = c.parts().add(index, part);
            if (whole == null) {
                return null;
            }
            coming.remove(look);
            int near = c.head().packed();
            Picture picture = c.head().with(Arrays.copyOf(whole, near));
            // unpacked once, to exactly that size, or refused; what it is checked for below is checked on this
            Picture.Pixels pixels = picture.pixels();
            // the far model's may go by the marks of this one; this one has none but its own to go by
            if (pixels.under() != null && pixels.readiness() == null) {
                throw new IllegalArgumentException("a second layer goes with marks of where the paint comes off");
            }
            int at = near;
            Picture far = null;
            if (c.far() != null) {
                far = c.far().with(Arrays.copyOfRange(whole, at, at + c.far().packed()));
                at += c.far().packed();
                Picture.Pixels farPixels = far.pixels();
                // the far model is drawn solid, and from this picture alone
                if (farPixels.see() != null || farPixels.tiling() != null || !farPixels.painted()) {
                    throw new IllegalArgumentException("the far model's picture is paint, and nothing see-through "
                            + "or tiled");
                }
            }
            // each picture of a tile's or a shape's own once, in the order they are first taken, tiles first
            Map<String, Tiling.Strip> came = new java.util.HashMap<>();
            for (Map.Entry<String, Tiling.Strip> e : c.look().stripsByPicture().entrySet()) {
                Tiling.Strip said = e.getValue();
                Tiling.Strip strip = said.withPacked(Arrays.copyOfRange(whole, at, at + said.size()));
                at += said.size();
                strip.argb();   // unpacks to exactly its frames, or is refused
                came.put(e.getKey(), strip);
            }
            CustomLook made = c.look().withFrames(picture, far, came);
            // a finish that is lit came with what it looks like lit, or is refused
            made.checkLit(pixels);
            // and one with tiles came with where they go, or is refused
            made.checkTilings(pixels);
            kept.remove(look);
            taken.put(look, whole.length);
            return made;
        } catch (IllegalArgumentException e) {
            coming.remove(look);
            // the one shown before it is shown no longer
            kept.remove(look);
            throw e;
        }
    }

    /** Left the server: nothing of it is kept. */
    public void clear() {
        list(Set.of());
    }
}
