package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * What a client takes in of a server owner's finishes, as the server sends them: a list of the finishes there are,
 * then each finish, and after a painted one its picture in parts. Nothing the server sends is trusted: a finish that
 * was not listed, a picture that cannot belong to its finish, parts out of order or pictures larger together than a
 * server may have are refused, and no more is kept waiting than that.
 *
 * <p>It only says what is whole; the finishes themselves are kept by whoever asks.
 */
public final class LookInbox {
    /** A painted finish on its way: the finish without its picture, what the picture is to be, and its parts so far. */
    private record Coming(CustomLook look, Picture.Head head, PictureParts parts) {
    }

    private Set<String> listed = Set.of();
    private final Map<String, Coming> coming = new HashMap<>();
    /** The packed size of each picture taken in since the last list. */
    private final Map<String, Integer> taken = new HashMap<>();

    /** A new list: what was still coming belongs to the list before it and is dropped. */
    public void list(Set<String> looks) {
        listed = Set.copyOf(looks);
        coming.clear();
        taken.clear();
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
        coming.remove(look.look());
        taken.remove(look.look());
        if (!listed.contains(look.look())) {
            throw new IllegalArgumentException("the server sent it without listing it");
        }
        if (head == null) {
            return look;
        }
        // refused now rather than after its picture has come in
        look.checkPaintable();
        long bytes = head.packed();
        for (Coming c : coming.values()) {
            bytes += c.head().packed();
        }
        for (int size : taken.values()) {
            bytes += size;
        }
        if (bytes > CustomFinish.MAX_PICTURES) {
            throw new IllegalArgumentException("with it the server's painted finishes are over "
                    + (CustomFinish.MAX_PICTURES >> 20) + " MB together");
        }
        coming.put(look.look(), new Coming(look, head, new PictureParts(head.packed())));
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
            Picture picture = new Picture(c.head().layout(), c.head().width(), c.head().height(), whole);
            picture.argb();   // unpacks to exactly that size, or is refused
            taken.put(look, whole.length);
            return c.look().withPicture(picture);
        } catch (IllegalArgumentException e) {
            coming.remove(look);
            throw e;
        }
    }

    /** Left the server: nothing of it is kept. */
    public void clear() {
        list(Set.of());
    }
}
