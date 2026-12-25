package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.client.ui.Node.Group;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Where the focus goes from a node: every node can be reached with the keys, whether or not it can be pressed and
 * however far it is scrolled away. Tab goes from one {@link Group} to the next, back to where the focus was in it, since
 * a page has too many cells to go through one by one; arrows go to the nearest node that way in the same group, and
 * from its edge into another. In a box there is only the box.
 */
public final class Sweep {
    public enum Way {
        /** Tab. */
        NEXT,
        /** Shift and Tab. */
        PREVIOUS, UP, DOWN, LEFT, RIGHT
    }

    private static final Group[] PAGE = {Group.TABS, Group.LEFT, Group.RIGHT};

    private Sweep() {
    }

    /**
     * @param from the node with the focus; null for none
     * @param at   how far the scene is scrolled
     * @param last the node that last had the focus in each group
     * @return null when there is nothing that way
     */
    @Nullable
    public static Node go(Scene scene, @Nullable Node from, int at, Way way, Map<Group, String> last) {
        boolean box = scene.nodes().stream().anyMatch(n -> n.group() == Group.BOX);
        boolean tab = way == Way.NEXT || way == Way.PREVIOUS;
        if (box) {
            return from == null ? first(scene, Group.BOX, at) : tab ? inBox(scene, from, way) : near(scene, from, at, way);
        }
        if (from == null) {
            return entry(scene, way == Way.NEXT ? Group.TABS : Group.RIGHT, at, last);
        }
        if (tab) {
            return tab(scene, from, at, way, last);
        }
        if (from.role() == Node.Role.STAR) {
            Node cell = cellOf(scene, from);
            if (cell != null && way == Way.LEFT) {
                return cell;
            }
            from = cell == null ? from : cell;
        } else if (way == Way.RIGHT && picked(from)) {
            // without Tab (a controller) the star of the look being previewed would be out of reach
            Node star = starOf(scene, from);
            if (star != null) {
                return star;
            }
        }
        if (from.group() == Group.TABS && (way == Way.UP || way == Way.DOWN)) {
            // in a narrow window the tabs are at the top and the balances at the bottom: what is between comes first
            Node over = over(scene, from, at, way, last);
            return over != null ? over : near(scene, from, at, way);
        }
        Node in = near(scene, from, at, way);
        return in != null ? in : over(scene, from, at, way, last);
    }

    // --- Tab

    /** Through the box's nodes as they are read: row by row. */
    @Nullable
    private static Node inBox(Scene scene, Node from, Way way) {
        List<Node> all = scene.nodes().stream().filter(n -> n.group() == Group.BOX)
                .sorted(Comparator.comparing(Node::y).thenComparing(Node::x)).toList();
        int i = all.indexOf(from) + (way == Way.NEXT ? 1 : -1);
        return all.get(Math.floorMod(i, all.size()));
    }

    @Nullable
    private static Node tab(Scene scene, Node from, int at, Way way, Map<Group, String> last) {
        if (way == Way.NEXT && from.role() == Node.Role.CELL) {
            Node star = starOf(scene, from);
            if (star != null) {
                return star;
            }
        }
        if (way == Way.PREVIOUS && from.role() == Node.Role.STAR) {
            return cellOf(scene, from);
        }
        int i = from.group().ordinal();
        for (int step = 1; step < PAGE.length; step++) {
            Node to = entry(scene, PAGE[Math.floorMod(way == Way.NEXT ? i + step : i - step, PAGE.length)], at, last);
            if (to != null) {
                return to;
            }
        }
        return from;
    }

    /** Where the focus comes into a group: where it was, else the first that something can be done with. */
    @Nullable
    static Node entry(Scene scene, Group group, int at, Map<Group, String> last) {
        Node was = scene.node(last.get(group));
        return was != null && was.group() == group ? was : first(scene, group, at);
    }

    @Nullable
    private static Node first(Scene scene, Group group, int at) {
        Node first = null;
        for (Node n : scene.nodes()) {
            if (n.group() != group || n.spends() || !scene.seen(n, at)) {
                continue;
            }
            Act.Kind does = n.act().kind();
            if (n.enabled() && (does == Act.Kind.APPLY || does == Act.Kind.ASK_LOOK || does == Act.Kind.OTHER_GUN)) {
                return n;
            }
            if (first == null || n.enabled() && !first.enabled()) {
                first = n;
            }
        }
        return first;
    }

    // --- stars

    private static boolean picked(Node cell) {
        return cell.picked() && cell.role() == Node.Role.CELL;
    }

    @Nullable
    private static Node starOf(Scene scene, Node cell) {
        return cell.key().startsWith(LooksPage.CELL)
                ? scene.node(LooksPage.STAR + cell.key().substring(LooksPage.CELL.length())) : null;
    }

    @Nullable
    private static Node cellOf(Scene scene, Node star) {
        return scene.node(LooksPage.CELL + star.key().substring(LooksPage.STAR.length()));
    }

    // --- arrows

    /** The nearest in the same group: for left and right only of what is beside it. */
    @Nullable
    private static Node near(Scene scene, Node from, int at, Way way) {
        boolean across = way == Way.LEFT || way == Way.RIGHT;
        return best(scene, from, from.y(), way, n -> n.group() == from.group() && n.moving() == from.moving()
                && (!across || beside(from, n)), 0)
                // what stands still above or below what scrolls, and back into what is seen of it
                .or(() -> across ? Optional.empty() : best(scene, from, onScreen(from, at), way,
                        n -> n.group() == from.group() && n.moving() != from.moving() && scene.seen(n, at), at))
                .orElse(null);
    }

    /** From the edge of a group into another: to where the focus was there if that lies this way. */
    @Nullable
    private static Node over(Scene scene, Node from, int at, Way way, Map<Group, String> last) {
        boolean across = way == Way.LEFT || way == Way.RIGHT;
        float y = onScreen(from, at);
        Predicate<Node> other = n -> n.group() != from.group() && scene.seen(n, at)
                && (!across || from.group() != Group.TABS && n.group() != Group.TABS);
        Node near = best(scene, from, y, way, other, at).orElse(null);
        if (near == null) {
            return null;
        }
        Node was = scene.node(last.get(near.group()));
        return was != null && was.group() == near.group() && other.test(was)
                && score(from, y, was, onScreen(was, at), way) < Float.MAX_VALUE ? was : near;
    }

    private static Optional<Node> best(Scene scene, Node from, float y, Way way, Predicate<Node> among,
                                                 int at) {
        Node best = null;
        float least = Float.MAX_VALUE;
        for (Node n : scene.nodes()) {
            if (n == from || n.role() == Node.Role.STAR || !among.test(n)) {
                continue;
            }
            float s = score(from, y, n, at == 0 ? n.y() : onScreen(n, at), way);
            if (s < least) {
                least = s;
                best = n;
            }
        }
        return Optional.ofNullable(best);
    }

    private static float onScreen(Node n, int at) {
        return n.moving() ? n.y() - at : n.y();
    }

    private static boolean beside(Node a, Node b) {
        return b.y() < a.bottom() && b.bottom() > a.y();
    }

    /** How far {@code to} lies that way; what is not straight that way counts as farther. */
    private static float score(Node from, float fy, Node to, float ty, Way way) {
        boolean across = way == Way.LEFT || way == Way.RIGHT;
        float a0 = across ? from.x() : fy;
        float a1 = across ? from.right() : fy + from.h();
        float b0 = across ? to.x() : ty;
        float b1 = across ? to.right() : ty + to.h();
        // small buttons on lines of a row may lie over each other by a pixel or two
        float ahead = way == Way.RIGHT || way == Way.DOWN ? b0 - a1 : a0 - b1;
        boolean beyond = way == Way.RIGHT || way == Way.DOWN ? b0 + b1 > a0 + a1 : b0 + b1 < a0 + a1;
        if (ahead < -3 || !beyond) {
            return Float.MAX_VALUE;
        }
        float c0 = across ? fy : from.x();
        float c1 = across ? fy + from.h() : from.right();
        float d0 = across ? ty : to.x();
        float d1 = across ? ty + to.h() : to.right();
        float aside = Math.max(0, Math.max(d0 - c1, c0 - d1));
        return Math.max(0, ahead) + 2 * aside + Math.abs(c0 + c1 - d0 - d1) / 2000;
    }

    // --- when a scene is laid out anew

    /**
     * Where the focus goes when the scene is another: the same thing, wherever it is now; if it is gone, the nearest of
     * its group; else nowhere. Never to something that spends when it was on something else.
     */
    @Nullable
    public static Node again(Scene before, Scene now, @Nullable String key) {
        if (key == null) {
            return null;
        }
        Node same = now.node(key);
        Node was = before.node(key);
        if (same != null || was == null) {
            return same;
        }
        Node best = null;
        double least = Double.MAX_VALUE;
        for (Node n : now.nodes()) {
            if (n.group() == was.group() && !n.spends() && n.role() != Node.Role.STAR) {
                double d = Math.hypot(n.x() + n.w() / 2 - was.x() - was.w() / 2, n.y() + n.h() / 2 - was.y() - was.h() / 2);
                if (d < least) {
                    least = d;
                    best = n;
                }
            }
        }
        return best;
    }

    /**
     * A page further, or back: the node that then lies about where the focus was.
     *
     * @param by pages; negative for back
     * @return null when nothing scrolls, or the focus is not in what does
     */
    @Nullable
    public static Node page(Scene scene, @Nullable Node from, int by) {
        if (from == null || !from.moving() || scene.scroll() == null) {
            return null;
        }
        float x = from.x() + from.w() / 2;
        float y = from.y() + by * scene.scroll().view();
        Node best = from;
        double least = Double.MAX_VALUE;
        for (Node n : scene.nodes()) {
            if (n.moving() && n.role() != Node.Role.STAR && (by > 0 ? n.y() >= from.y() : n.y() <= from.y())) {
                // the row first: a short row at the end is the end all the same
                double d = Math.abs(n.y() - y) * 1000 + Math.max(0, Math.max(n.x() - x, x - n.right()));
                if (d < least) {
                    least = d;
                    best = n;
                }
            }
        }
        return best;
    }
}
