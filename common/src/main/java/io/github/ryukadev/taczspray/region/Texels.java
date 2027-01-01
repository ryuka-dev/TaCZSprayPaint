package io.github.ryukadev.taczspray.region;

import javax.annotation.Nullable;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.RandomAccess;

/**
 * The texels a marking paints, in the order each was first marked, one for each place on the texture; what they are
 * is kept as numbers in arrays, {@link #CHUNK} texels to a piece. A gun has up to a million of them, and an object for
 * each (with another for its centre) lives long enough for the collector to copy every one of them, several times over
 * while the game stands still; a piece is copied as one.
 *
 * <p>As a list it gives each as a {@link PaintRegion.Texel}, made when asked for: for tests and reports.
 */
public final class Texels extends AbstractList<PaintRegion.Texel> implements RandomAccess {
    private static final int BITS = 12;
    private static final int CHUNK = 1 << BITS;
    private static final int SHARED = 1;
    private static final int HIDDEN = 2;

    private static final class Chunk {
        final int[] place = new int[CHUNK];
        final int[] face = new int[CHUNK];
        final int[] owner = new int[CHUNK];
        final byte[] flags = new byte[CHUNK];
        final double[] centre = new double[3 * CHUNK];
        final double[] exposure = new double[CHUNK];
    }

    private final int width;
    private final List<Face> faces;
    /** Which texel is where; let go once all are marked ({@link #marked}). */
    @Nullable
    private TexelGrid grid;
    private Chunk[] chunks = new Chunk[4];
    private int size;

    /**
     * None yet.
     *
     * @param faces the faces a texel's numbers mean, by their place in the list; {@link #join} adds to it
     */
    Texels(int width, int height, List<Face> faces, RegionWork work) {
        this.width = width;
        this.faces = faces;
        this.grid = new TexelGrid(width, height, work);
    }

    /** These texels, for a texture that large; faces are told apart by identity. */
    static Texels of(List<PaintRegion.Texel> texels, int width, int height) {
        Texels out = new Texels(width, height, new ArrayList<>(), RegionWork.unpaused());
        Map<Face, Integer> numbers = new IdentityHashMap<>();
        for (PaintRegion.Texel t : texels) {
            if (t.x() < 0 || t.x() >= width || t.y() < 0 || t.y() >= height) {
                throw new IllegalArgumentException("a texel at " + t.x() + ", " + t.y() + " of a " + width + " by "
                        + height + " texture");
            }
            int i = out.add(t.y() * width + t.x());
            out.set(i, out.number(t.face(), numbers), t.owner() == null ? -1 : out.number(t.owner(), numbers),
                    t.shared(), t.hidden(), t.p());
            out.exposure(i, t.exposure());
        }
        return out;
    }

    private int number(Face f, Map<Face, Integer> numbers) {
        return numbers.computeIfAbsent(f, k -> {
            faces.add(k);
            return faces.size() - 1;
        });
    }

    /** The number of the texel at {@code place} ({@code y * width + x}), or -1 while it is not marked. */
    int find(int place) {
        return grid.get(place);
    }

    /** Marks a place that is not yet: it comes last. */
    int add(int place) {
        int i = size;
        if (i >> BITS == chunks.length) {
            chunks = Arrays.copyOf(chunks, chunks.length * 2);
        }
        grid.put(place, i);
        if ((i & (CHUNK - 1)) == 0) {
            chunks[i >> BITS] = new Chunk();
        }
        chunks[i >> BITS].place[i & (CHUNK - 1)] = place;
        size++;
        return i;
    }

    /**
     * What a texel is, over what it was.
     *
     * @param owner -1 for none
     * @param p     its centre, copied
     */
    void set(int i, int face, int owner, boolean shared, boolean hidden, double[] p) {
        Chunk c = chunks[i >> BITS];
        int at = i & (CHUNK - 1);
        c.face[at] = face;
        c.owner[at] = owner;
        c.flags[at] = (byte) ((shared ? SHARED : 0) | (hidden ? HIDDEN : 0));
        System.arraycopy(p, 0, c.centre, 3 * at, 3);
    }

    /** It is not left transparent after all. */
    void show(int i) {
        chunks[i >> BITS].flags[i & (CHUNK - 1)] &= ~HIDDEN;
    }

    void exposure(int i, double exposure) {
        chunks[i >> BITS].exposure[i & (CHUNK - 1)] = exposure;
    }

    /**
     * The texels of {@code from} at places not marked here yet, after these; its faces are other faces than these, even
     * where they are equal. Only the faces its texels name are kept.
     */
    void join(Texels from, RegionWork work) {
        int[] numbers = new int[from.faces.size()];
        Arrays.fill(numbers, -1);
        double[] p = new double[3];
        for (int i = 0; i < from.size; i++) {
            work.add(RegionWork.Kind.PASS, 1);
            int place = from.place(i);
            if (find(place) < 0) {
                int at = add(place);
                from.centre(i, p);
                int owner = from.owner(i);
                set(at, taken(from, from.face(i), numbers), owner < 0 ? -1 : taken(from, owner, numbers),
                        from.shared(i), from.hidden(i), p);
                exposure(at, from.exposure(i));
            }
        }
    }

    /** The number here of a face of {@code from}'s, added when it has none yet. */
    private int taken(Texels from, int face, int[] numbers) {
        if (numbers[face] < 0) {
            numbers[face] = faces.size();
            faces.add(from.faces.get(face));
        }
        return numbers[face];
    }

    /** No more will be marked: what finds them by place, up to four bytes for each of the texture's texels, goes. */
    void marked() {
        grid = null;
    }

    /** {@code y * width + x}. */
    int place(int i) {
        return chunks[i >> BITS].place[i & (CHUNK - 1)];
    }

    /** The number of its face in {@link #faces}. */
    int face(int i) {
        return chunks[i >> BITS].face[i & (CHUNK - 1)];
    }

    /** The number of its owner in {@link #faces}, or -1. */
    int owner(int i) {
        return chunks[i >> BITS].owner[i & (CHUNK - 1)];
    }

    boolean shared(int i) {
        return (chunks[i >> BITS].flags[i & (CHUNK - 1)] & SHARED) != 0;
    }

    boolean hidden(int i) {
        return (chunks[i >> BITS].flags[i & (CHUNK - 1)] & HIDDEN) != 0;
    }

    double exposure(int i) {
        return chunks[i >> BITS].exposure[i & (CHUNK - 1)];
    }

    /** Its centre, into {@code out}. */
    void centre(int i, double[] out) {
        System.arraycopy(chunks[i >> BITS].centre, 3 * (i & (CHUNK - 1)), out, 0, 3);
    }

    /** The faces the numbers mean. */
    List<Face> faces() {
        return Collections.unmodifiableList(faces);
    }

    int width() {
        return width;
    }

    @Override
    public int size() {
        return size;
    }

    @Override
    public PaintRegion.Texel get(int i) {
        if (i < 0 || i >= size) {
            throw new IndexOutOfBoundsException(i + " of " + size);
        }
        double[] p = new double[3];
        centre(i, p);
        int owner = owner(i);
        return new PaintRegion.Texel(place(i) % width, place(i) / width, faces.get(face(i)),
                owner < 0 ? null : faces.get(owner), shared(i), hidden(i), p, exposure(i));
    }
}
