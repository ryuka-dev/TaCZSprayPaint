package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Which texels of a gun's texture a region paints, and how each is drawn: the face it is on, the face it takes its
 * position from where faces lie on one another (the owner), whether it is so shared, and whether it is left
 * transparent under an owner that covers it. As the generator the shipped regions were made with marks them
 * ({@code paint_region}), to the last bit, with how exposed each is ({@link Exposure}).
 *
 * <p>Not painted: decals (faces mostly transparent on the texture: lettering, markings), texels a face that is not
 * painted also uses, and places a face that is not painted lies on in the same plane.
 */
public final class PaintRegion {
    /** Two faces lie in one plane: parallel and closer than this (model units, a sixteenth of a block). */
    static final double PLANE_EPS = 0.01;
    /** Two painted faces this close and parallel are drawn as one, after the face with the lower number. */
    static final double TWIN_EPS = 0.2;
    /** A painted face crossing another counts as on it within this many of the face's own texels. */
    static final double NEAR_TEXELS = 0.75;
    /** Only crossing faces count for {@link #NEAR_TEXELS}: corners on both sides of the other's plane, by this much. */
    static final double CROSS_TOL = 1e-3;
    /** Touching an edge is not lying on a face. */
    static final double INSIDE_EPS = 1e-3;
    /** Parallel, in the generator's sense: the normals' dot product past this. */
    private static final double PARALLEL = 0.999;
    /** Where the generator's texel size is when no texel is painted. */
    private static final double NO_TEXEL_SIZE = 0.1;
    /** How far in from a texel's corners its four corner points are, as a share of the texel. */
    private static final double CORNER_IN = 0.45;
    private static final double[] SIDES = {-1.0, 1.0};
    /**
     * A development check, never on in play: each least squares {@link FaceBounds} passes over is solved all the same
     * and its answer checked to be the one taken.
     */
    private static final boolean CHECK_BOUNDS = Boolean.getBoolean("taczspray.dev.regionBoundsCheck");

    private PaintRegion() {
    }

    /**
     * What to mark: the bones of the region (with everything under them), less {@code exclude}'s; or, on a far model,
     * the faces {@code only} names. {@code moving}: the bones the gun's animations move (a texel is left transparent
     * under its owner only when both follow the same moving bone). {@code magLevel}: one of
     * {@link BoneRules#MAG_LEVELS}, to mark the gun as it looks with that longer magazine on, giving only the texels
     * that magazine has to itself.
     */
    public record Selection(List<String> bones, List<String> exclude, @Nullable Set<Integer> only,
                            @Nullable Set<String> moving, @Nullable String magLevel) {
        public Selection {
            bones = List.copyOf(bones);
            exclude = List.copyOf(exclude);
            // HashSet, not Set.copyOf: its probing goes quadratic on names of one hash, which a file can be full of
            only = only == null ? null : Collections.unmodifiableSet(new HashSet<>(only));
            moving = moving == null ? null : Collections.unmodifiableSet(new HashSet<>(moving));
        }

        public static Selection bones(List<String> bones, List<String> exclude, @Nullable Set<String> moving) {
            return new Selection(bones, exclude, null, moving, null);
        }

        public static Selection faces(Set<Integer> only, @Nullable Set<String> moving) {
            return new Selection(List.of(), List.of(), only, moving, null);
        }

        public static Selection magazine(List<String> bones, String level, @Nullable Set<String> moving) {
            return new Selection(bones, List.of(), null, moving, level);
        }
    }

    /**
     * One painted texel.
     *
     * @param face     the face it is on
     * @param owner    where faces lie on one another here, the one it is drawn after (its own face when that leads);
     *                 null where it does not share
     * @param shared   whether it lies on other painted faces
     * @param hidden   whether it is left transparent, covered by its owner in the same plane
     * @param p        its centre in the model, on its owner's texel grid where it has one other than its face
     * @param exposure 0..1, how exposed the place is ({@link Exposure}, against the corners of every face seen)
     */
    public record Texel(int x, int y, Face face, @Nullable Face owner, boolean shared, boolean hidden, double[] p,
                        double exposure) {
    }

    /**
     * What the marking found, for reports.
     *
     * @param faces        painted faces
     * @param decals       faces of the region left as they are for their lettering
     * @param sharedUv     texels left bare as a face that is not painted uses them too
     * @param zFight       texels left bare as a face that is not painted lies on them
     * @param zFightBones  the bones of the faces those are on
     * @param shared       texels marked shared, counted each time one is (a texel two faces use, twice)
     * @param hidden       texels left transparent
     * @param painted      texels painted
     */
    public record Report(int faces, int decals, int sharedUv, int zFight, Set<String> zFightBones, int shared,
                         int hidden, int painted) {
    }

    /**
     * @param texels    in the order the generator first marked each texel
     * @param texelSize the median size of a painted texel on the model (model units)
     * @param hull      the outline the exposures were measured from; null when no texel is painted
     */
    public record Result(List<Texel> texels, double texelSize, Report report, @Nullable Hull3.Result hull) {
    }

    /** A texel being marked: its record may yet lose its transparency to a later face that uses it too. */
    private static final class Mark {
        final int x;
        final int y;
        final Face face;
        @Nullable final Face owner;
        final boolean shared;
        boolean hidden;
        final double[] p;

        Mark(int x, int y, Face face, @Nullable Face owner, boolean shared, boolean hidden, double[] p) {
            this.x = x;
            this.y = y;
            this.face = face;
            this.owner = owner;
            this.shared = shared;
            this.hidden = hidden;
            this.p = p;
        }
    }

    /**
     * @param base     the texture's alpha
     * @param geometry the model file's {@code minecraft:geometry} entry
     * @throws BadModelException when the model cannot be read, a bone named is not in it, the selection has no face,
     *                           or a least squares leaves the copied path
     */
    public static Result mark(TextureAlpha base, JsonObject geometry, Selection sel) {
        return mark(base, geometry, sel, RegionWork.unpaused());
    }

    /**
     * {@link #mark(TextureAlpha, JsonObject, Selection)}, counted as work.
     *
     * @throws RegionWork.TooMuch when it would take more work than a region may, or mark more than
     *                            {@link RegionLimits#TEXELS} texels
     */
    public static Result mark(TextureAlpha base, JsonObject geometry, Selection sel, RegionWork work) {
        List<Face> faces = ModelFaces.load(geometry, work);
        Set<String> hidden = BoneRules.hidden(geometry, BoneRules.HIDDEN);
        Set<String> cut = BoneRules.hidden(geometry, BoneRules.UNPAINTED);
        if (!sel.exclude().isEmpty()) {
            cut.addAll(BoneRules.subtree(geometry, sel.exclude()));
        }
        Set<String> emit = null;
        Set<String> whole = minus(BoneRules.subtree(geometry, sel.bones()), hidden, cut);
        if (sel.magLevel() != null) {
            Set<String> names = new HashSet<>();
            ModelFaces.bones(geometry).forEach(b -> names.add(ModelFaces.name(b)));
            Set<String> level = BoneRules.subtree(geometry, List.of(sel.magLevel()));
            List<String> present = new ArrayList<>();
            for (String l : BoneRules.MAG_LEVELS) {
                if (names.contains(l)) {
                    present.add(l);
                }
            }
            Set<String> mags = BoneRules.subtree(geometry, present);
            Set<String> never = BoneRules.hidden(geometry, BoneRules.NEVER);
            mags.removeAll(level);
            never.addAll(mags);
            if (names.contains(BoneRules.MAG_STANDARD)) {
                never.addAll(BoneRules.subtree(geometry, List.of(BoneRules.MAG_STANDARD)));
            }
            hidden = never;
            emit = minus(level, hidden, cut);
        }
        Set<String> paintedBones = minus(BoneRules.subtree(geometry, sel.bones()), hidden, cut);

        int n = faces.size();
        boolean[] chosen = new boolean[n];
        for (int i = 0; i < n; i++) {
            Face f = faces.get(i);
            chosen[i] = sel.only() != null ? sel.only().contains(i) : paintedBones.contains(f.bone());
        }
        int w = base.width();
        int h = base.height();
        double scale = w / textureWidth(geometry);
        // where Python overflows (an int() of inf), refuse rather than mark: no default pack's model comes near
        if (!Double.isFinite(scale)) {
            throw new BadModelException("the texture is " + w + " wide, the model says " + textureWidth(geometry));
        }
        for (Face f : faces) {
            for (double c : f.uvRect()) {
                if (!Double.isFinite(c * scale)) {
                    throw new BadModelException(f.bone() + " has a UV that does not fit a texture");
                }
            }
        }
        // the passes over every face's texels, refused before they start when they would take too much
        long spans = 0;
        for (Face f : faces) {
            spans += opaqueRect(f.uvRect(), scale, w, h).area() + span(f.uvRect(), scale, w, h).area();
        }
        work.expect(RegionWork.Kind.SPAN, spans);
        double[] opaque = new double[n];
        boolean[] painted = new boolean[n];
        for (int i = 0; i < n; i++) {
            opaque[i] = opaqueShare(base, faces.get(i).uvRect(), scale, work);
            painted[i] = chosen[i] && opaque[i] >= 0.5;
        }
        Set<String> unseen = new HashSet<>(hidden);
        unseen.addAll(BoneRules.hidden(geometry, BoneRules.WITH_ATTACHMENT));
        List<Face> mine = new ArrayList<>();
        List<Face> others = new ArrayList<>();
        int decals = 0;
        for (int i = 0; i < n; i++) {
            Face f = faces.get(i);
            if (painted[i]) {
                mine.add(f);
            } else if (!unseen.contains(f.bone())) {
                others.add(f);
            }
            if (chosen[i] && !painted[i]) {
                decals++;
            }
        }
        if (mine.isEmpty()) {
            throw new BadModelException("the region has no faces to paint");
        }
        Map<String, String> parent = parents(geometry);
        Map<String, String> rigs = new HashMap<>();

        // whether one face uses each texel or more, painted or not, drawn or not: a transparent texel is a hole in
        // each of them (bits, not a count a texel: a 2048 by 2048 texture's counts were one 16 MB table made at once)
        work.add(RegionWork.Kind.CELL, (long) w * h);
        BitSet usedOnce = new BitSet(w * h);
        BitSet usedMore = new BitSet(w * h);
        for (Face g : faces) {
            Span s = span(g.uvRect(), scale, w, h);
            for (int y = s.y0; y < s.y1; y++) {
                if (s.x1 > s.x0) {
                    int from = y * w + s.x0;
                    int to = y * w + s.x1;
                    for (int i = usedOnce.nextSetBit(from); i >= 0 && i < to; i = usedOnce.nextSetBit(i + 1)) {
                        usedMore.set(i);
                    }
                    usedOnce.set(from, to);
                }
                work.add(RegionWork.Kind.SPAN, Math.max(0, s.x1 - s.x0));   // a slice across 0 is empty
            }
        }
        // the texels the faces that are not painted take
        work.add(RegionWork.Kind.CELL, (long) w * h);
        BitSet reserved = new BitSet(w * h);
        for (Face g : others) {
            if (opaque[g.index()] < 0.5 && chosen[g.index()]) {
                continue;   // a decal of the region: its texels hold only its lettering
            }
            reserve(reserved, span(g.uvRect(), scale, w, h), w, work);
        }
        if (emit != null) {
            // marking a longer magazine only: what the whole gun paints (body, standard magazine) keeps its texels
            for (Face g : faces) {
                if (whole.contains(g.bone())) {
                    reserve(reserved, span(g.uvRect(), scale, w, h), w, work);
                }
            }
        }

        int m = mine.size();
        double[][] mC = new double[m][];
        double[] mR = new double[m];
        double[] mLa2 = new double[m];
        double[] mLb2 = new double[m];
        for (int i = 0; i < m; i++) {
            work.add(RegionWork.Kind.PASS, 1);
            Face g = mine.get(i);
            mC[i] = mean4(g.v());
            mR[i] = radius(g.v(), mC[i]);
            mLa2[i] = maximum(1e-12, Blas.dot3(g.ea(), g.ea()));
            mLb2[i] = maximum(1e-12, Blas.dot3(g.eb(), g.eb()));
        }

        TexelGrid<Mark> texels = new TexelGrid<>(w, h, work);
        // what each texel takes, made once: the least squares' solver, the four corner points, the faces covering it,
        // each face's box (by its place in the list)
        Gelsd32 ls = new Gelsd32();
        FaceBounds[] boxes = new FaceBounds[n];
        for (int i = 0; i < n; i++) {
            work.add(RegionWork.Kind.PASS, 2);
            boxes[i] = new FaceBounds(faces.get(i));
        }
        double[][] corners = new double[5][];
        for (int k = 1; k < 5; k++) {
            corners[k] = new double[3];
        }
        List<Face> covering = new ArrayList<>();
        // which faces are in covering, by their place in the model: covering[...] holds them when stamped this texel's
        int[] coveringStamp = new int[n];
        int stamp = 0;
        // the texels the marking will look at, refused before it starts when they would take too much
        long pixels = 0;
        for (Face f : mine) {
            if (emit == null || emit.contains(f.bone())) {
                pixels += markRect(f.uvRect(), scale, w, h);
            }
        }
        work.expect(RegionWork.Kind.PIXEL, pixels);
        work.marking(pixels);
        // each face's texel size and how many texels it gave (puts over another's count too, as the generator's list
        // had one entry for each): the median is taken of that many of each
        double[] faceTexel = new double[m];
        long[] faceGave = new long[m];
        long sizeCount = 0;
        int sharedUv = 0;
        int zFight = 0;
        int shared = 0;
        int hiddenCount = 0;
        Set<String> zFightBones = new TreeSet<>();
        Set<String> moving = sel.moving();
        for (int fi = 0; fi < m; fi++) {
            Face f = mine.get(fi);
            if (emit != null && !emit.contains(f.bone())) {
                continue;   // a longer magazine's own texels only
            }
            // others.size() + 2m pairs in all, counted as they are compared: one face's comparisons with a large model
            // are long enough to want a checkpoint among them
            work.add(RegionWork.Kind.PAIR, m);
            List<Face> coplanar = overlapping(f, others, PLANE_EPS, work);
            List<Face> twins = overlapping(f, mine, TWIN_EPS, work);
            double fTexel = texelSize(f, scale);
            faceTexel[fi] = fTexel;
            double nearEps = NEAR_TEXELS * fTexel;
            double[] fC = mean4(f.v());
            double fR = radius(f.v(), fC);
            List<Integer> cand = new ArrayList<>();
            for (int i = 0; i < m; i++) {
                double dc0 = mC[i][0] - fC[0];
                double dc1 = mC[i][1] - fC[1];
                double dc2 = mC[i][2] - fC[2];
                if (Math.sqrt(((0.0 + dc0 * dc0) + dc1 * dc1) + dc2 * dc2) <= (mR[i] + fR) + nearEps && i != fi
                        && Math.abs(Blas.dot3(f.n(), mine.get(i).n())) < PARALLEL && crosses(f, mine.get(i))) {
                    cand.add(i);
                }
            }
            double[] r = f.uvRect();
            // the generator walks int(x0*s)..ceil(x1*s) and skips what is off the texture before anything else
            long xs0 = Math.max(0, (long) (r[0] * scale));
            long xs1 = Math.min(w, (long) Math.ceil(r[2] * scale));
            long ys0 = Math.max(0, (long) (r[1] * scale));
            long ys1 = Math.min(h, (long) Math.ceil(r[3] * scale));
            double du = CORNER_IN / scale / Math.abs(f.u2() - f.u1());
            double dv = CORNER_IN / scale / Math.abs(f.v2() - f.v1());
            boolean fUnseen = unseen.contains(f.bone());
            for (long yl = ys0; yl < ys1; yl++) {
                for (long xl = xs0; xl < xs1; xl++) {
                    work.add(RegionWork.Kind.PIXEL, 1);
                    int x = (int) xl;
                    int y = (int) yl;
                    if (!base.at(x, y)) {
                        continue;
                    }
                    if (reserved.get(y * w + x)) {
                        sharedUv++;
                        continue;
                    }
                    double a = ((x + 0.5) / scale - f.u1()) / (f.u2() - f.u1());
                    double b = ((y + 0.5) / scale - f.v1()) / (f.v2() - f.v1());
                    double[] p = f.point(a, b);
                    corners[0] = p;
                    int k = 1;
                    for (double sa : SIDES) {
                        for (double sb : SIDES) {
                            f.point(a + sa * du, b + sb * dv, corners[k++]);
                        }
                    }
                    // a texel any corner of which a face that is not painted covers is left bare
                    if (!coplanar.isEmpty() && anyCovers(coplanar, corners, scale, w, h, base, ls, boxes, work)) {
                        zFight++;
                        zFightBones.add(f.bone());
                        continue;
                    }
                    covering.clear();
                    stamp++;
                    for (Face g : twins) {
                        for (double[] c : corners) {
                            if (inside(g, c, ls, boxes, work)) {
                                covering.add(g);
                                coveringStamp[g.index()] = stamp;
                                break;
                            }
                        }
                    }
                    if (!cand.isEmpty()) {
                        work.add(RegionWork.Kind.NEAR, cand.size());
                        double[] centre = p;
                        for (int i : cand) {
                            Face g = mine.get(i);
                            if (near(centre, g, mLa2[i], mLb2[i], nearEps) && coveringStamp[g.index()] != stamp) {
                                covering.add(g);
                                coveringStamp[g.index()] = stamp;
                            }
                        }
                    }
                    boolean isShared = !covering.isEmpty();
                    Face owner = null;
                    boolean isHidden = false;
                    if (isShared) {
                        shared++;
                        owner = f;
                        for (Face g : covering) {
                            if (before(g, owner, unseen)) {
                                owner = g;
                            }
                        }
                        if (owner != f) {
                            p = snapTo(owner, p, scale, ls, work);
                            isHidden = !fUnseen && !unseen.contains(owner.bone())
                                    && (moving == null || sameRig(f.bone(), owner.bone(), moving, parent, rigs))
                                    && usedOnce.get(y * w + x) && !usedMore.get(y * w + x)
                                    && Math.abs(Blas.dot3(owner.n(), f.v()[1]) - owner.d()) < PLANE_EPS
                                    && Blas.dot3(f.n(), owner.n()) > PARALLEL
                                    && allInside(owner, corners, ls, boxes, work)
                                    && allOpaque(owner, corners, scale, w, h, base, ls, work);
                        }
                    }
                    Mark rec = new Mark(x, y, f, owner, isShared, isHidden, p);
                    int key = y * w + x;
                    Mark old = texels.get(key);
                    if (old != null) {
                        // a texel several painted faces use: seen on each, so never transparent; its colour follows
                        // the face that lies on others, and a face drawn by default before one that is not
                        hiddenCount -= old.hidden ? 1 : 0;
                        old.hidden = false;
                        rec.hidden = false;
                        if (rankAbove(!unseen.contains(old.face.bone()), old.shared, !fUnseen, isShared)) {
                            continue;
                        }
                    }
                    texels.put(key, rec);
                    if (texels.size() > RegionLimits.TEXELS) {
                        throw new RegionWork.TooMuch("more than " + RegionLimits.TEXELS + " texels to paint");
                    }
                    hiddenCount += rec.hidden ? 1 : 0;
                    faceGave[fi]++;
                    sizeCount++;
                }
            }
        }
        double texelSize = NO_TEXEL_SIZE;
        if (sizeCount > 0) {
            work.add(RegionWork.Kind.PASS, m);
            texelSize = median(faceTexel, faceGave, sizeCount);
        }
        List<Texel> out = new ArrayList<>(texels.size());
        Hull3.Result hull = null;
        if (!texels.isEmpty()) {
            // the corners of every face seen (in the model's order, four each): the outline the exposure measures from
            List<double[]> seen = new ArrayList<>();
            work.add(RegionWork.Kind.PASS, faces.size());
            for (Face f : faces) {
                if (!unseen.contains(f.bone())) {
                    seen.addAll(Arrays.asList(f.v()));
                }
            }
            double[][] points = new double[texels.size()][];
            int i = 0;
            for (Mark t : texels.values()) {
                work.add(RegionWork.Kind.PASS, 1);
                points[i++] = t.p;
            }
            hull = Hull3.of(seen.toArray(new double[0][]), work);
            double[] e = Exposure.of(points, hull.planes(), work);
            i = 0;
            for (Mark t : texels.values()) {
                work.add(RegionWork.Kind.PASS, 1);
                out.add(new Texel(t.x, t.y, t.face, t.owner, t.shared, t.hidden, t.p, e[i++]));
            }
        }
        Report report = new Report(m, decals, sharedUv, zFight, Collections.unmodifiableSet(zFightBones), shared,
                hiddenCount, texels.size());
        return new Result(Collections.unmodifiableList(out), texelSize, report, hull);
    }

    /** The texture's width in the model's texture units, which the texture's own width is a multiple of. */
    static double textureWidth(JsonObject geometry) {
        JsonElement d = geometry.get("description");
        if (d == null || !d.isJsonObject()) {
            throw new BadModelException("the model has no description");
        }
        double tw = ModelFaces.number(d.getAsJsonObject().get("texture_width"), "texture_width");
        if (!(tw > 0)) {
            throw new BadModelException("texture_width is not above 0");
        }
        return tw;
    }

    private static Set<String> minus(Set<String> from, Set<String> a, Set<String> b) {
        Set<String> out = new HashSet<>(from);
        out.removeAll(a);
        out.removeAll(b);
        return out;
    }

    /** Each bone's parent as written (absent: null), the later of two bones with one name winning. */
    private static Map<String, String> parents(JsonObject geometry) {
        Map<String, String> out = new HashMap<>();
        for (JsonObject b : ModelFaces.bones(geometry)) {
            JsonElement p = b.get("parent");
            out.put(ModelFaces.name(b), p == null || p.isJsonNull() ? null : rawName(b));
        }
        return out;
    }

    private static String rawName(JsonObject bone) {
        String parent = ModelFaces.parent(bone);   // checks it is a name
        return parent == null ? "" : parent;
    }

    /** The share of the face's texture rectangle that is opaque (rounded to whole texels; none: 0). */
    private static double opaqueShare(TextureAlpha base, double[] uv, double scale, RegionWork work) {
        Span s = opaqueRect(uv, scale, base.width(), base.height());
        if (s.x0 >= s.x1 || s.y0 >= s.y1) {
            return 0.0;
        }
        long count = 0;
        for (int y = s.y0; y < s.y1; y++) {
            for (int x = s.x0; x < s.x1; x++) {
                if (base.at(x, y)) {
                    count++;
                }
            }
            work.add(RegionWork.Kind.SPAN, s.x1 - s.x0);
        }
        return (double) count / (double) ((long) (s.x1 - s.x0) * (s.y1 - s.y0));
    }

    /** The texels {@link #opaqueShare} counts: the rectangle rounded to whole texels, within the texture. */
    private static Span opaqueRect(double[] uv, double scale, int w, int h) {
        long x0 = Math.max(0, (long) Math.rint(uv[0] * scale));
        long y0 = Math.max(0, (long) Math.rint(uv[1] * scale));
        long x1 = Math.min(w, Math.max(0, (long) Math.rint(uv[2] * scale)));
        long y1 = Math.min(h, Math.max(0, (long) Math.rint(uv[3] * scale)));
        // x0 and y0 may be past the texture: an empty rectangle then (x0 >= x1), kept within an int
        return new Span((int) Math.min(x0, w), (int) Math.min(y0, h), (int) x1, (int) y1);
    }

    /** How many texels the marking walks for a face: {@code int(x0*s)..ceil(x1*s)} within the texture, each way. */
    private static long markRect(double[] r, double scale, int w, int h) {
        long xs0 = Math.max(0, (long) (r[0] * scale));
        long xs1 = Math.min(w, (long) Math.ceil(r[2] * scale));
        long ys0 = Math.max(0, (long) (r[1] * scale));
        long ys1 = Math.min(h, (long) Math.ceil(r[3] * scale));
        return Math.max(0, xs1 - xs0) * Math.max(0, ys1 - ys0);
    }

    /** A face's texels, as the generator's slice {@code [int(y0*s):ceil(y1*s), int(x0*s):ceil(x1*s)]} takes them. */
    private record Span(int x0, int y0, int x1, int y1) {
        long area() {
            return x1 > x0 && y1 > y0 ? (long) (x1 - x0) * (y1 - y0) : 0;
        }
    }

    private static Span span(double[] uv, double scale, int w, int h) {
        return new Span(slice((long) (uv[0] * scale), w), slice((long) (uv[1] * scale), h),
                slice((long) Math.ceil(uv[2] * scale), w), slice((long) Math.ceil(uv[3] * scale), h));
    }

    /** A slice bound as Python takes it: negative ones count from the end, and all are kept within the length. */
    private static int slice(long i, int length) {
        if (i < 0) {
            i += length;
            return (int) Math.max(0, i);
        }
        return (int) Math.min(i, length);
    }

    private static void reserve(BitSet reserved, Span s, int w, RegionWork work) {
        for (int y = s.y0; y < s.y1; y++) {
            if (s.x1 > s.x0) {
                reserved.set(y * w + s.x0, y * w + s.x1);
            }
            work.add(RegionWork.Kind.SPAN, Math.max(0, s.x1 - s.x0));
        }
    }

    /** The larger of the face's two texel sizes on the model. */
    private static double texelSize(Face f, double scale) {
        double a = f.la() / maximum(1e-6, Math.abs(f.u2() - f.u1()) * scale);
        double b = f.lb() / maximum(1e-6, Math.abs(f.v2() - f.v1()) * scale);
        return b > a ? b : a;
    }

    /** Python's {@code max(a, b)} (and numpy's {@code maximum} for numbers): {@code b} only when it is larger. */
    private static double maximum(double a, double b) {
        return b > a ? b : a;
    }

    /** The mean of the four corners: added in order, then divided by 4. */
    private static double[] mean4(double[][] v) {
        double[] c = new double[3];
        for (int i = 0; i < 3; i++) {
            c[i] = (((0.0 + v[0][i]) + v[1][i]) + v[2][i] + v[3][i]) / 4;
        }
        return c;
    }

    /** The largest distance of a corner from {@code c} (the first of equal ones). */
    private static double radius(double[][] v, double[] c) {
        double r = 0;
        for (int k = 0; k < 4; k++) {
            double d = Blas.norm3(new double[]{v[k][0] - c[0], v[k][1] - c[1], v[k][2] - c[2]});
            r = k == 0 ? d : maximum(r, d);
        }
        return r;
    }

    /** Faces compared between two counts. */
    private static final int PAIRS_COUNTED = 4096;

    /**
     * The other faces in the face's plane, either way round, closer than {@code eps}; each face compared counted as a
     * {@link RegionWork.Kind#PAIR}, {@link #PAIRS_COUNTED} at a time.
     */
    static List<Face> overlapping(Face face, List<Face> others, double eps, RegionWork work) {
        List<Face> out = new ArrayList<>();
        int n = others.size();
        for (int from = 0; from < n; from += PAIRS_COUNTED) {
            int to = Math.min(n, from + PAIRS_COUNTED);
            work.add(RegionWork.Kind.PAIR, to - from);
            for (Face g : others.subList(from, to)) {
                if (g != face && Math.abs(Blas.dot3(face.n(), g.n())) > PARALLEL
                        && Math.abs(Blas.dot3(face.n(), g.v()[1]) - face.d()) < eps) {
                    out.add(g);
                }
            }
        }
        return out;
    }

    /** {@code g} crosses {@code f}: each has corners on both sides of the other's plane. */
    static boolean crosses(Face f, Face g) {
        double[] df = new double[4];
        double[] dg = new double[4];
        for (int k = 0; k < 4; k++) {
            df[k] = Blas.dot3(f.n(), g.v()[k]) - f.d();
            dg[k] = Blas.dot3(g.n(), f.v()[k]) - g.d();
        }
        return min(df) < -CROSS_TOL && max(df) > CROSS_TOL && min(dg) < -CROSS_TOL && max(dg) > CROSS_TOL;
    }

    private static double min(double[] v) {
        double out = v[0];
        for (int i = 1; i < v.length; i++) {
            if (v[i] < out) {
                out = v[i];
            }
        }
        return out;
    }

    private static double max(double[] v) {
        double out = v[0];
        for (int i = 1; i < v.length; i++) {
            if (v[i] > out) {
                out = v[i];
            }
        }
        return out;
    }

    /** {@link #inside(Face, double[], Gelsd32, RegionWork)}, without solving where the face's box says no. */
    static boolean inside(Face g, double[] p, Gelsd32 ls, FaceBounds[] boxes, RegionWork work) {
        if (boxes[g.index()].certainlyOff(p)) {
            work.add(RegionWork.Kind.BOX, 1);
            if (CHECK_BOUNDS) {
                boolean in;
                try {
                    // on a meter of its own: the check must not move the checkpoints or the limit
                    in = inside(g, p, ls, RegionWork.unpaused());
                } catch (Gelsd32.OutsideCopiedPath e) {
                    throw new AssertionError("passed over a least squares that refuses: " + e.getMessage(), e);
                }
                if (in) {
                    throw new AssertionError("passed over a point on a face");
                }
            }
            return false;
        }
        return inside(g, p, ls, work);
    }

    /** {@code p} is on {@code g}, not merely at its edge. */
    static boolean inside(Face g, double[] p, Gelsd32 ls, RegionWork work) {
        work.add(RegionWork.Kind.SOLVE, 1);
        g.params(p, ls);
        double a = ls.a();
        double b = ls.b();
        return INSIDE_EPS < a && a < 1 - INSIDE_EPS && INSIDE_EPS < b && b < 1 - INSIDE_EPS;
    }

    /** Whether the texel under {@code p} on {@code g} is opaque. */
    private static boolean opaqueAt(Face g, double[] p, double scale, int w, int h, TextureAlpha base, Gelsd32 ls,
                                    RegionWork work) {
        work.add(RegionWork.Kind.SOLVE, 1);
        g.params(p, ls);
        double u = g.u1() + ls.a() * (g.u2() - g.u1());
        double v = g.v1() + ls.b() * (g.v2() - g.v1());
        return base.at(clampIndex(u * scale, w), clampIndex(v * scale, h));
    }

    /** {@code min(n - 1, max(0, int(t)))}. */
    private static int clampIndex(double t, int n) {
        if (!Double.isFinite(t)) {
            throw new BadModelException("a texture position is not a finite number");
        }
        double i = t < 0 ? Math.ceil(t) : Math.floor(t);
        if (!(i > 0)) {
            return 0;
        }
        return i < n - 1 ? (int) i : n - 1;
    }

    /** A face that is not painted, really drawn at one of the corners (a transparent texel of a decal is not). */
    private static boolean anyCovers(List<Face> coplanar, double[][] corners, double scale, int w, int h,
                                     TextureAlpha base, Gelsd32 ls, FaceBounds[] boxes, RegionWork work) {
        for (Face g : coplanar) {
            for (double[] q : corners) {
                if (inside(g, q, ls, boxes, work) && opaqueAt(g, q, scale, w, h, base, ls, work)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean allInside(Face g, double[][] corners, Gelsd32 ls, FaceBounds[] boxes, RegionWork work) {
        for (double[] c : corners) {
            if (!inside(g, c, ls, boxes, work)) {
                return false;
            }
        }
        return true;
    }

    private static boolean allOpaque(Face g, double[][] corners, double scale, int w, int h, TextureAlpha base,
                                     Gelsd32 ls, RegionWork work) {
        for (double[] c : corners) {
            if (!opaqueAt(g, c, scale, w, h, base, ls, work)) {
                return false;
            }
        }
        return true;
    }

    /** Whether {@code p} is closer than {@code eps} to the rectangle {@code g}. */
    private static boolean near(double[] p, Face g, double la2, double lb2, double eps) {
        double[] v1 = g.v()[1];
        double[] ea = g.ea();
        double[] eb = g.eb();
        double d0 = p[0] - v1[0];
        double d1 = p[1] - v1[1];
        double d2 = p[2] - v1[2];
        double ua = clip01(Blas.dot3(d0, d1, d2, ea) / la2);
        double ub = clip01(Blas.dot3(d0, d1, d2, eb) / lb2);
        double e0 = p[0] - ((v1[0] + ua * ea[0]) + ub * eb[0]);
        double e1 = p[1] - ((v1[1] + ua * ea[1]) + ub * eb[1]);
        double e2 = p[2] - ((v1[2] + ua * ea[2]) + ub * eb[2]);
        return ((0.0 + e0 * e0) + e1 * e1) + e2 * e2 < eps * eps;
    }

    /** numpy's {@code clip(t, 0, 1)}. */
    private static double clip01(double t) {
        if (Double.isNaN(t)) {
            return t;
        }
        double lo = t > 0.0 ? t : 0.0;
        return lo < 1.0 ? lo : 1.0;
    }

    /**
     * The element at {@code total / 2} of the list sorted ({@link Arrays#sort(double[])}'s order) that has
     * {@code count[i]} of each {@code value[i]}.
     */
    static double median(double[] value, long[] count, long total) {
        Integer[] order = new Integer[value.length];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        Arrays.sort(order, (i, j) -> Double.compare(value[i], value[j]));
        long want = total / 2;
        for (int i : order) {
            if (want < count[i]) {
                return value[i];
            }
            want -= count[i];
        }
        throw new IllegalArgumentException("fewer than " + total);
    }

    /** {@code g} takes the lead over {@code than}: drawn by default where the other is not, else the lower number. */
    private static boolean before(Face g, Face than, Set<String> unseen) {
        boolean gu = unseen.contains(g.bone());
        boolean tu = unseen.contains(than.bone());
        if (gu != tu) {
            return !gu;
        }
        return g.index() < than.index();
    }

    /** The texel already marked keeps it: (drawn by default, shared) above the new one's, as tuples compare. */
    private static boolean rankAbove(boolean oldSeen, boolean oldShared, boolean newSeen, boolean newShared) {
        if (oldSeen != newSeen) {
            return oldSeen;
        }
        return oldShared && !newShared;
    }

    /** Both bones follow the same moving bone (themselves or their nearest moving ancestor), or neither moves. */
    private static boolean sameRig(String a, String b, Set<String> moving, Map<String, String> parent,
                                   Map<String, String> rigs) {
        String ra = rig(a, moving, parent, rigs);
        String rb = rig(b, moving, parent, rigs);
        return ra == null ? rb == null : ra.equals(rb);
    }

    @Nullable
    /** {@link #rig(String, Set, Map)}, each bone's worked out once (moving and parent do not change in a marking). */
    private static String rig(String name, Set<String> moving, Map<String, String> parent, Map<String, String> rigs) {
        if (rigs.containsKey(name)) {
            return rigs.get(name);
        }
        String r = rig(name, moving, parent);
        rigs.put(name, r);
        return r;
    }

    private static String rig(String name, Set<String> moving, Map<String, String> parent) {
        int steps = 0;
        while (name != null && !moving.contains(name)) {
            name = parent.get(name);
            if (++steps > parent.size() + 1) {
                throw new BadModelException("the bones' parents go round in a circle");
            }
        }
        return name;
    }

    /**
     * Where {@code p} falls on {@code owner}'s texel grid: the centre of that texel, on the owner. Faces lying on one
     * another take their pattern, scratches and dirt from there, so each place is drawn alike on all of them.
     */
    static double[] snapTo(Face owner, double[] p, double scale, Gelsd32 ls, RegionWork work) {
        work.add(RegionWork.Kind.SOLVE, 1);
        owner.params(p, ls);
        double a = clamp01(ls.a());
        double b = clamp01(ls.b());
        double u = owner.u1() + a * (owner.u2() - owner.u1());
        double v = owner.v1() + b * (owner.v2() - owner.v1());
        double[] r = owner.uvRect();
        long x = Math.min(Math.max((long) Math.floor(u * scale), (long) (r[0] * scale)),
                (long) Math.ceil(r[2] * scale) - 1);
        long y = Math.min(Math.max((long) Math.floor(v * scale), (long) (r[1] * scale)),
                (long) Math.ceil(r[3] * scale) - 1);
        double ac = ((x + 0.5) / scale - owner.u1()) / (owner.u2() - owner.u1());
        double bc = ((y + 0.5) / scale - owner.v1()) / (owner.v2() - owner.v1());
        return owner.point(ac, bc);
    }

    /** Python's {@code min(1.0, max(0.0, c))}. */
    private static double clamp01(double c) {
        double t = c > 0.0 ? c : 0.0;
        return t < 1.0 ? t : 1.0;
    }
}
