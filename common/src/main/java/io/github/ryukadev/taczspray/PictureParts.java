package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * A painted finish's packed pixels in parts small enough for one network message each, and their putting together
 * again on the client: parts come in order, and no more is taken in than the server said there would be. A finish
 * with a picture for the far model as well sends the two as one run of bytes, the far one after the other, and the
 * frames of its tiles and shapes that are pictures of its own after them.
 */
public final class PictureParts {
    /** A part's size at most: well under the 1 MiB a message to a client may carry. */
    public static final int PART = 240_000;
    /** The most there is to one finish: its picture, one for the far model and its tiles' and shapes' frames. */
    public static final int MAX = 2 * Picture.MAX_PACKED + (Tiling.MAX + Shape.MAX) * Tiling.Strip.MAX_PACKED;

    private final byte[] whole;
    private int got;
    private int next;

    /** @param length how many bytes there will be in all */
    public PictureParts(int length) {
        if (length < 1 || length > MAX) {
            throw new IllegalArgumentException("a finish's pictures pack to 1 to " + MAX + " bytes, not " + length);
        }
        whole = new byte[length];
    }

    /**
     * The parts of a painted finish's pictures: the picture's packed pixels, the far model's when there is one, then
     * the packed frames of each picture of its own its tiles and shapes take, once each, in the order they are first
     * taken ({@link CustomLook#strips}).
     */
    public static List<byte[]> split(CustomLook look) {
        if (look.picture() == null) {
            throw new IllegalArgumentException("a finish without a picture has nothing to send in parts");
        }
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        all.writeBytes(look.picture().packed());
        if (look.far() != null) {
            all.writeBytes(look.far().packed());
        }
        for (Tiling.Strip strip : look.strips()) {
            all.writeBytes(strip.packed());
        }
        return split(all.toByteArray());
    }

    public static List<byte[]> split(byte[] packed) {
        List<byte[]> out = new ArrayList<>();
        for (int at = 0; at < packed.length; at += PART) {
            int n = Math.min(PART, packed.length - at);
            byte[] part = new byte[n];
            System.arraycopy(packed, at, part, 0, n);
            out.add(part);
        }
        return out;
    }

    /**
     * Takes the next part in.
     *
     * @return the whole once its last part is in, else null
     * @throws IllegalArgumentException when the part is not the next one, is empty, or is more than was said
     */
    @Nullable
    public byte[] add(int index, byte[] part) {
        if (index != next || part.length == 0 || part.length > PART || part.length > whole.length - got) {
            throw new IllegalArgumentException("part " + index + " of " + part.length + " bytes does not follow ("
                    + got + " of " + whole.length + " bytes in, part " + next + " next)");
        }
        System.arraycopy(part, 0, whole, got, part.length);
        got += part.length;
        next++;
        return got == whole.length ? whole : null;
    }
}
