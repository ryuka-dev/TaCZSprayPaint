package io.github.ryukadev.taczspray.client.ui;

import java.util.List;

/**
 * One thing to draw, in the screen's own pixels: what is where is worked out here, a loader's painter only draws the
 * operations in order. Texts are already broken into lines and cut, so a painter never measures one.
 */
public sealed interface Op {
    /** A piece of a text in one colour ({@code 0xRRGGBB}). */
    record Run(String text, int colour) {
    }

    /** The small pictures drawn in one colour: the star of a favourite and of the others (9 by 9), a lock (7 by 8). */
    enum Mark { STAR, STAR_EMPTY, LOCK }

    /** How a button looks. One that cannot be pressed now is {@code OFF}, though it can be focused and pointed at. */
    enum Face { OFF, ON, HOVER }

    /** The highest pixel it draws on. */
    float top();

    /** Below the lowest pixel it draws on. */
    float bottom();

    /** The same, {@code dy} further down. */
    Op down(float dy);

    /** @param argb with its alpha */
    record Fill(float x0, float y0, float x1, float y1, int argb) implements Op {
        @Override
        public float top() {
            return y0;
        }

        @Override
        public float bottom() {
            return y1;
        }

        @Override
        public Fill down(float dy) {
            return new Fill(x0, y0 + dy, x1, y1 + dy, argb);
        }
    }

    /** A border one pixel wide, inside the rectangle. */
    record Frame(float x0, float y0, float x1, float y1, int argb) implements Op {
        @Override
        public float top() {
            return y0;
        }

        @Override
        public float bottom() {
            return y1;
        }

        @Override
        public Frame down(float dy) {
            return new Frame(x0, y0 + dy, x1, y1 + dy, argb);
        }
    }

    /** One line, its runs after one another. */
    record Text(List<Run> runs, float x, float y, int scale, boolean shadow) implements Op {
        public Text {
            runs = List.copyOf(runs);
        }

        @Override
        public float top() {
            return y;
        }

        @Override
        public float bottom() {
            return y + 9 * scale;
        }

        @Override
        public Text down(float dy) {
            return new Text(runs, x, y + dy, scale, shadow);
        }

        /** The whole line without its colours. */
        public String text() {
            if (runs.size() == 1) {
                return runs.get(0).text();
            }
            StringBuilder all = new StringBuilder();
            runs.forEach(r -> all.append(r.text()));
            return all.toString();
        }
    }

    /**
     * A button of the game's look, its label in the middle: at {@code rint(x + w / 2 - width / 2)},
     * {@code y + floor((h - 8) / 2)}, grey when it is {@code OFF}.
     *
     * @param node the {@link Node} it is drawn for: a painter draws it as {@code HOVER} while that is pointed at or
     *             focused and can be pressed
     */
    record Button(String label, float x, float y, float w, float h, Face face, String node) implements Op {
        @Override
        public float top() {
            return y;
        }

        @Override
        public float bottom() {
            return y + h;
        }

        @Override
        public Button down(float dy) {
            return new Button(label, x, y + dy, w, h, face, node);
        }
    }

    /**
     * A field to type in: a border one pixel wide around it, black inside, the hint while it is empty. The text typed
     * is the field's own to draw, 4 pixels in.
     */
    record Edit(float x, float y, float w, float h, String hint) implements Op {
        @Override
        public float top() {
            return y - 1;
        }

        @Override
        public float bottom() {
            return y + h + 1;
        }

        @Override
        public Edit down(float dy) {
            return new Edit(x, y + dy, w, h, hint);
        }
    }

    /**
     * A look's pattern filling the rectangle: tiled, at twice its size when it is under 64 pixels wide, or, for a look
     * with an icon, the icon in the middle on a dark ground ({@code 0x1B1B1F}, {@code 0x101012} when tinted).
     *
     * @param tint how bright, 1 for as it is
     */
    record Swatch(String look, float x, float y, float w, float h, float tint) implements Op {
        @Override
        public float top() {
            return y;
        }

        @Override
        public float bottom() {
            return y + h;
        }

        @Override
        public Swatch down(float dy) {
            return new Swatch(look, x, y + dy, w, h, tint);
        }
    }

    /** The one gun drawn in the round ({@link Scene#stage}), as large as fits, clipped 4 pixels around it (2 above and below). */
    record Gun(float x0, float y0, float x1, float y1) implements Op {
        @Override
        public float top() {
            return y0 - 2;
        }

        @Override
        public float bottom() {
            return y1 + 2;
        }

        @Override
        public Gun down(float dy) {
            return new Gun(x0, y0 + dy, x1, y1 + dy);
        }
    }

    /** A gun's outline from its inventory picture, as large as fits, in the middle of the rectangle. */
    record Silhouette(String gun, float x, float y, float w, float h) implements Op {
        @Override
        public float top() {
            return y;
        }

        @Override
        public float bottom() {
            return y + h;
        }

        @Override
        public Silhouette down(float dy) {
            return new Silhouette(gun, x, y + dy, w, h);
        }
    }

    /** @param outlined whether it has a black outline one pixel wide */
    record Icon(Mark mark, float x, float y, int colour, boolean outlined) implements Op {
        @Override
        public float top() {
            return y - 1;
        }

        @Override
        public float bottom() {
            return y + 10;
        }

        @Override
        public Icon down(float dy) {
            return new Icon(mark, x, y + dy, colour, outlined);
        }
    }

    /** A scroll bar 6 pixels wide: black from {@code y0} to {@code y1}, its handle from {@code from} to {@code to}. */
    record Bar(float x, float y0, float y1, float from, float to) implements Op {
        @Override
        public float top() {
            return y0;
        }

        @Override
        public float bottom() {
            return y1;
        }

        @Override
        public Bar down(float dy) {
            return new Bar(x, y0 + dy, y1 + dy, from + dy, to + dy);
        }
    }

    /** Nothing outside the rectangle is drawn until the {@link Unclip}; never one inside another. */
    record Clip(float x0, float y0, float x1, float y1) implements Op {
        @Override
        public float top() {
            return y0;
        }

        @Override
        public float bottom() {
            return y1;
        }

        @Override
        public Clip down(float dy) {
            return new Clip(x0, y0 + dy, x1, y1 + dy);
        }
    }

    record Unclip() implements Op {
        @Override
        public float top() {
            return Float.NEGATIVE_INFINITY;
        }

        @Override
        public float bottom() {
            return Float.POSITIVE_INFINITY;
        }

        @Override
        public Unclip down(float dy) {
            return this;
        }
    }
}
