package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * A {@link Picture}'s packed pixels in parts small enough for one network message each, and their putting together
 * again on the client: parts come in order, and no more is taken in than the server said there would be.
 */
public final class PictureParts {
    /** A part's size at most: well under the 1 MiB a message to a client may carry. */
    public static final int PART = 240_000;

    private final byte[] whole;
    private int got;
    private int next;

    /** @param length how many bytes there will be in all */
    public PictureParts(int length) {
        if (length < 1 || length > Picture.MAX_PACKED) {
            throw new IllegalArgumentException("a picture packs to 1 to " + Picture.MAX_PACKED + " bytes, not " + length);
        }
        whole = new byte[length];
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
