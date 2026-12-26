package io.github.ryukadev.taczspray.client.ui;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * What a scene draws, put together by how it is drawn. Every change between fills, letters and pictures is a call to
 * the graphics card of its own, and a page is laid out cell by cell, each with some of all: drawn in that order it takes
 * some ninety calls. Here what does not lie on anything is drawn with its like instead, and whatever lies on something
 * else is still drawn after it, so that the picture is the same.
 *
 * <p>Worked out for a list of operations once, and kept until it is asked for another.
 */
public final class Layers {
    /** What is handed to the graphics card together. */
    public enum Kind {
        /** {@link Op.Fill}, {@link Op.Frame}, {@link Op.Icon}, {@link Op.Bar}. */
        FILL,
        TEXT,
        /** The faces of buttons, without what is written on them: that is an {@link Op.Text} of a later layer. */
        BUTTON,
        /** {@link Op.Swatch}, {@link Op.Silhouette}: each with a texture of its own. */
        PICTURE,
        /** {@link Op.Gun}, {@link Op.Edit}: drawn by the screen. */
        OWN,
        /** One {@link Op.Clip} or {@link Op.Unclip}: nothing is moved past it. */
        CLIP
    }

    /** @param ops in the order they came in: one may lie on another of its layer, as a fill on a fill */
    public record Layer(Kind kind, List<Op> ops) {
    }

    /** Letters reach a little past the width they are told to have, and past their line. */
    private static final float OVER = 2;
    private static final int LINE = 9;
    private static final int LABEL = 0xFFFFFF;
    private static final int LABEL_OFF = 0xA0A0A0;

    private final Metrics font;
    @Nullable
    private List<Op> of;
    private List<Layer> kept = List.of();

    public Layers(Metrics font) {
        this.font = font;
    }

    /** @param ops not to be changed afterwards: the same list again is taken to be the same operations */
    public List<Layer> of(List<Op> ops) {
        if (ops != of) {
            kept = new Sorting(font).sorted(ops);
            of = ops;
        }
        return kept;
    }

    /** An operation with where it is drawn: some rectangles, each {@code x0, y0, x1, y1}. */
    private record Stroke(Op op, float[] where) {
        boolean over(Stroke o) {
            for (int i = 0; i < where.length; i += 4) {
                for (int j = 0; j < o.where.length; j += 4) {
                    if (where[i] < o.where[j + 2] && o.where[j] < where[i + 2]
                            && where[i + 1] < o.where[j + 3] && o.where[j + 1] < where[i + 3]) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private static final class Sorting {
        private final Metrics font;
        private final List<Layer> out = new ArrayList<>();
        /** The layers since the last clip, and what is in each. */
        private final List<Kind> kinds = new ArrayList<>();
        private final List<List<Stroke>> strokes = new ArrayList<>();

        Sorting(Metrics font) {
            this.font = font;
        }

        List<Layer> sorted(List<Op> ops) {
            for (Op op : ops) {
                if (op instanceof Op.Clip || op instanceof Op.Unclip) {
                    end();
                    out.add(new Layer(Kind.CLIP, List.of(op)));
                } else if (op instanceof Op.Button b) {
                    // drawn on whole pixels
                    put(Kind.BUTTON, b, b.x() - 1, b.y() - 1, b.x() + b.w() + 1, b.y() + b.h() + 1);
                    text(label(b));
                } else if (op instanceof Op.Text t) {
                    text(t);
                } else if (op instanceof Op.Fill f) {
                    put(Kind.FILL, f, f.x0(), f.y0(), f.x1(), f.y1());
                } else if (op instanceof Op.Frame f) {
                    // most of what a frame is around does not touch it
                    put(Kind.FILL, f, f.x0(), f.y0(), f.x1(), f.y0() + 1, f.x0(), f.y1() - 1, f.x1(), f.y1(),
                            f.x0(), f.y0(), f.x0() + 1, f.y1(), f.x1() - 1, f.y0(), f.x1(), f.y1());
                } else if (op instanceof Op.Icon i) {
                    put(Kind.FILL, i, i.x() - 1, i.top(), i.x() + 10, i.bottom());
                } else if (op instanceof Op.Bar b) {
                    put(Kind.FILL, b, b.x(), b.y0(), b.x() + 6, b.y1());
                } else if (op instanceof Op.Swatch s) {
                    put(Kind.PICTURE, s, s.x(), s.y(), s.x() + s.w(), s.y() + s.h());
                } else if (op instanceof Op.Silhouette s) {
                    put(Kind.PICTURE, s, s.x(), s.y(), s.x() + s.w(), s.y() + s.h());
                } else if (op instanceof Op.Gun g) {
                    // what is said of it is written along its bottom, and may be wider than its place
                    put(Kind.OWN, g, g.x0() - 5, g.top() - 1, g.x1() + 5, g.bottom() + 1, Float.NEGATIVE_INFINITY,
                            g.y1() - LINE - OVER, Float.POSITIVE_INFINITY, g.bottom() + OVER);
                } else if (op instanceof Op.Edit e) {
                    put(Kind.OWN, e, e.x() - 1, e.top(), e.x() + e.w() + 1, e.bottom());
                } else {
                    throw new IllegalArgumentException(op.toString());
                }
            }
            end();
            return List.copyOf(out);
        }

        private void text(Op.Text t) {
            int width = 0;
            for (Op.Run run : t.runs()) {
                width += font.width(run.text());
            }
            put(Kind.TEXT, t, t.x() - OVER, t.y() - OVER, t.x() + width * t.scale() + OVER,
                    t.y() + LINE * t.scale() + OVER);
        }

        private Op.Text label(Op.Button b) {
            return new Op.Text(List.of(new Op.Run(b.label(), b.face() == Op.Face.OFF ? LABEL_OFF : LABEL)),
                    (float) Math.rint(b.x() + b.w() / 2 - font.width(b.label()) / 2f),
                    b.y() + (float) Math.floor((b.h() - 8) / 2), 1, true);
        }

        /** Into the first layer of its kind that is after everything it lies on, or a new one. */
        private void put(Kind kind, Op op, float... where) {
            Stroke s = new Stroke(op, where);
            int to = -1;
            for (int i = kinds.size() - 1; i >= 0; i--) {
                if (kinds.get(i) == kind) {
                    to = i;
                }
                if (strokes.get(i).stream().anyMatch(s::over)) {
                    break;
                }
            }
            if (to < 0) {
                to = kinds.size();
                kinds.add(kind);
                strokes.add(new ArrayList<>());
            }
            strokes.get(to).add(s);
        }

        private void end() {
            for (int i = 0; i < kinds.size(); i++) {
                out.add(new Layer(kinds.get(i), strokes.get(i).stream().map(Stroke::op).toList()));
            }
            kinds.clear();
            strokes.clear();
        }
    }
}
