package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.LookPick;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * One screen as it is drawn and used, worked out once and drawn until something of it changes. What scrolls is laid out
 * whole with nothing scrolled ({@code moving}) and drawn shifted, so scrolling works nothing out again.
 *
 * @param under  drawn first
 * @param scroll where {@code moving} is seen; null when nothing scrolls
 * @param moving drawn in there, up by how far it is scrolled
 * @param over   drawn last (a box, what it dims)
 * @param nodes  in reading order; one that lies on another comes after it
 * @param stage  the one gun in the round, or null
 * @param focus  the node that has the focus at first; null for none. Never one that spends.
 */
public record Scene(int width, int height, List<Op> under, @Nullable Scroll scroll, List<Op> moving, List<Op> over,
                    List<Node> nodes, @Nullable Stage stage, @Nullable String focus) {
    /** Two lines of a name and a price under a cell. */
    private static final int BELOW = 32;

    /**
     * @param clip  what is drawn in; it may begin a little above {@code top}, for borders around what is at the top
     * @param top   where the content begins with nothing scrolled
     * @param total how high the content is
     * @param barX  where the scroll bar goes when it does not all fit
     */
    public record Scroll(Op.Clip clip, float top, int total, float barX) {
        public float view() {
            return clip.y1() - top;
        }

        /** How far it can be scrolled; 0 when everything fits. */
        public int most() {
            return Math.max(0, (int) Math.ceil(total - view()));
        }
    }

    /**
     * The gun drawn in the round.
     *
     * @param pick    the look it is drawn with; null for the gun as it is
     * @param painted drawn with the paint on it instead (spray mode's), whatever {@code pick}
     */
    public record Stage(String gun, @Nullable LookPick.Pick pick, boolean painted) {
    }

    public Scene {
        under = List.copyOf(under);
        moving = List.copyOf(moving);
        over = List.copyOf(over);
        nodes = List.copyOf(nodes);
        Set<String> keys = new HashSet<>();
        for (Node n : nodes) {
            if (!keys.add(n.key())) {
                throw new IllegalArgumentException("two nodes " + n.key());
            }
            if (n.key().equals(focus) && n.spends()) {
                throw new IllegalArgumentException("the first focus on " + focus + ", which spends");
            }
        }
        if (focus != null && !keys.contains(focus)) {
            throw new IllegalArgumentException("the first focus on " + focus + ", which is not there");
        }
    }

    @Nullable
    public Node node(@Nullable String key) {
        for (Node n : nodes) {
            if (n.key().equals(key)) {
                return n;
            }
        }
        return null;
    }

    public int clamp(int at) {
        return scroll == null ? 0 : Math.max(0, Math.min(at, scroll.most()));
    }

    /** The node at a point of the screen, the topmost; null for none. */
    @Nullable
    public Node at(double x, double y, int at) {
        boolean inside = scroll != null && x >= scroll.clip().x0() && x < scroll.clip().x1()
                && y >= scroll.top() && y < scroll.clip().y1();
        for (int i = nodes.size() - 1; i >= 0; i--) {
            Node n = nodes.get(i);
            if (n.moving() ? inside && n.covers(x, y + at) : n.covers(x, y)) {
                return n;
            }
        }
        return null;
    }

    /** Whether any of the node is seen. */
    public boolean seen(Node n, int at) {
        return !n.moving() || scroll != null && n.bottom() - at > scroll.top() && n.y() - at < scroll.clip().y1();
    }

    /**
     * How far to scroll, from {@code at}, for the whole node to be seen, and with it the border above a cell and the
     * name and price below; its top, when it is too high for that.
     */
    public int into(Node n, int at) {
        if (!n.moving() || scroll == null) {
            return at;
        }
        boolean cell = n.role() == Node.Role.CELL || n.role() == Node.Role.STAR;
        float top = n.y() - scroll.top() - 2;
        float end = Math.max(n.bottom() - scroll.top() + 2,
                Math.min(top + scroll.view(), n.bottom() - scroll.top() + (cell ? BELOW : 2)));
        int to = at;
        if (end > to + scroll.view()) {
            to = (int) Math.ceil(end - scroll.view());
        }
        if (top < to) {
            to = (int) Math.floor(top);
        }
        return clamp(to);
    }

    /** What is drawn at this scroll, in order; of what scrolls, only what can be seen. */
    public void draw(int at, Consumer<Op> out) {
        under.forEach(out);
        if (scroll != null) {
            Op.Clip clip = scroll.clip();
            out.accept(clip);
            for (Op op : moving) {
                if (op.bottom() - at > clip.y0() && op.top() - at < clip.y1()) {
                    out.accept(at == 0 ? op : op.down(-at));
                }
            }
            out.accept(new Op.Unclip());
            if (scroll.total() > scroll.view()) {
                double view = scroll.view();
                double total = scroll.total();
                out.accept(new Op.Bar(scroll.barX(), scroll.top(), clip.y1(),
                        scroll.top() + (float) Math.rint(view * (at / total)),
                        scroll.top() + (float) Math.rint(view * Math.min(1, (at + view) / total))));
            }
        }
        over.forEach(out);
    }

    /** {@link #draw} as a list. */
    public List<Op> drawn(int at) {
        List<Op> out = new ArrayList<>();
        draw(at, out::add);
        return out;
    }

    /**
     * What shows that a node has the focus: a line around a button and around what is only read, whose text may begin at
     * its very edge; in anything else one a pixel in, since a cell being previewed has a border of its own around it.
     * Drawn when the last input was a key, and in a box always.
     */
    public List<Op> ring(Node n, int at) {
        float y = n.moving() ? n.y() - at : n.y();
        int white = Tone.solid(Tone.WHITE);
        if (n.role() == Node.Role.BUTTON || n.role() == Node.Role.LINE) {
            return List.of(new Op.Frame(n.x() - 1, y - 1, n.x() + n.w() + 1, y + n.h() + 1, white));
        }
        List<Op> ring = new ArrayList<>(List.of(
                new Op.Frame(n.x() + 1, y + 1, n.x() + n.w() - 1, y + n.h() - 1, white),
                new Op.Frame(n.x() + 2, y + 2, n.x() + n.w() - 2, y + n.h() - 2, Tone.BLACK)));
        n.over().forEach(op -> ring.add(n.moving() && at != 0 ? op.down(-at) : op));
        return ring;
    }
}
