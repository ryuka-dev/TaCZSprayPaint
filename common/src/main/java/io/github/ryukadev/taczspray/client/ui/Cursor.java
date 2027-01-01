package io.github.ryukadev.taczspray.client.ui;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Where a player is on a scene: how far it is scrolled, what has the focus and what the mouse is on, kept while the
 * scene is laid out anew. The scene's own focus, a box's, is taken when the box comes and left when it goes.
 */
final class Cursor {
    private Scene scene;
    private int scroll;
    @Nullable
    private String focus;
    /** What had the focus when a box came. */
    @Nullable
    private String under;
    private final Map<Node.Group, String> last = new EnumMap<>(Node.Group.class);
    /** The last thing pressed was a key: the focus is shown. */
    private boolean keys;
    /** The mouse moved since the focus did: what it is on counts, not the focus. */
    private boolean mouse;
    private double mouseX = Double.NaN;
    private double mouseY = Double.NaN;
    /** What is drawn, and of what: most frames draw what the one before did. */
    private List<Op> drawn = List.of();
    @Nullable
    private Scene drawnOf;
    private int drawnAt;
    @Nullable
    private Node ringed;

    Cursor(Scene scene) {
        this.scene = scene;
        this.focus = scene.focus();
    }

    Scene scene() {
        return scene;
    }

    int scroll() {
        return scroll;
    }

    /**
     * The scene is another now. What the keys have the focus on stays where it was on the screen when what is above it
     * comes or goes, as when a gun carried is lost: it could be out of view otherwise.
     */
    void show(Scene now) {
        Scene before = scene;
        Node was = keys ? focused() : null;
        scene = now;
        if (now.focus() != null && before.focus() == null) {
            under = focus;
            focus = now.focus();
        } else if (now.focus() == null && before.focus() != null) {
            // what it was opened by may be gone with what the box did
            focus = under;
            under = null;
            if (focus != null && now.node(focus) == null) {
                Node of = Sweep.entry(now, Node.Group.LEFT, scroll, Map.of());
                focus = of == null ? null : of.key();
            }
        } else {
            Node again = Sweep.again(before, now, focus);
            focus = again == null ? now.focus() : again.key();
        }
        Node is = focused();
        if (was != null && is != null && is.key().equals(was.key()) && is.moving() && before.seen(was, scroll)) {
            scroll += Math.round(is.y() - was.y());
        }
        scroll = now.clamp(scroll);
    }

    /** Another page: at its top, or as far as it was scrolled when it was last seen. */
    void turn(int to) {
        scroll = scene.clamp(to);
        last.remove(Node.Group.LEFT);
        last.remove(Node.Group.RIGHT);
    }

    void scrollTo(int to) {
        scroll = scene.clamp(to);
    }

    // --- the focus

    @Nullable
    Node focused() {
        return scene.node(focus);
    }

    void focus(Node to) {
        focus = to.key();
        last.put(to.group(), to.key());
        scroll = scene.into(to, scroll);
        mouse = false;
    }

    /** Forgets where the focus was in a group: the next time it comes there it goes to what is of use first. */
    void forget(Node.Group group) {
        last.remove(group);
    }

    /** Into a group, to where the focus was in it, or to what is of use first. */
    void enter(Node.Group group) {
        Node to = Sweep.entry(scene, group, scroll, last);
        if (to != null) {
            focus(to);
        }
    }

    /** @return whether the focus went somewhere */
    boolean go(Sweep.Way way) {
        keys = true;
        Node from = focused();
        Node to = toward(way);
        if (to == null) {
            return false;
        }
        focus(to);
        return to != from;
    }

    /** Where the focus would go; null for nowhere. */
    @Nullable
    Node toward(Sweep.Way way) {
        return Sweep.go(scene, focused(), scroll, way, last);
    }

    /** Something else than the keys put the focus on the node of that key, if there is one. */
    void put(String key) {
        Node to = scene.node(key);
        if (to != null && !key.equals(focus)) {
            keys = true;
            focus(to);
        }
    }

    /** Scrolls by a page, and takes the focus along when it is on what scrolls. */
    boolean page(int by) {
        if (scene.scroll() == null) {
            return false;
        }
        keys = true;
        Node to = Sweep.page(scene, focused(), by);
        scroll = scene.clamp(scroll + by * (int) scene.scroll().view());
        if (to != null) {
            focus(to);
        }
        return true;
    }

    /** Scrolls to the top or the end, and takes the focus along when it is on what scrolls. */
    boolean edge(boolean end) {
        if (scene.scroll() == null) {
            return false;
        }
        keys = true;
        Node from = focused();
        scroll = scene.clamp(end ? Integer.MAX_VALUE : 0);
        if (from != null && from.moving()) {
            List<Node> all = scene.nodes().stream().filter(n -> n.moving() && n.role() != Node.Role.STAR).toList();
            int kept = scroll;
            focus(all.get(end ? all.size() - 1 : 0));
            // the end of the page is what was asked for, not only as much of it as shows the node
            scroll = kept;
        }
        return true;
    }

    void keys(boolean are) {
        keys = are;
    }

    /** The node that last had the focus in each group. */
    Map<Node.Group, String> last() {
        return Map.copyOf(last);
    }

    // --- the mouse

    void point(double x, double y) {
        if (x != mouseX || y != mouseY) {
            mouse = !Double.isNaN(mouseX) || mouse;
            mouseX = x;
            mouseY = y;
        }
    }

    @Nullable
    Node pointed() {
        return scene.at(mouseX, mouseY, scroll);
    }

    /** What the player looks at: what the mouse is on, or the focus when that moved last. */
    @Nullable
    Node looked() {
        return mouse ? pointed() : keys ? focused() : null;
    }

    /** What a key for what is looked at is for: as {@link #looked}, and what was clicked with the mouse still on it. */
    @Nullable
    Node meant() {
        return mouse || !keys ? pointed() : focused();
    }

    boolean wheel(double notches) {
        int before = scroll;
        scroll = scene.clamp(scroll - (int) Math.rint(notches * 24));
        mouse = true;
        return scroll != before;
    }

    // --- drawing

    /** The operations in order, the line around what has the focus last; the same list while they are the same. */
    List<Op> drawn() {
        Node on = focused();
        if (on != null && (!keys && scene.focus() == null || !scene.seen(on, scroll))) {
            on = null;
        }
        if (scene != drawnOf || scroll != drawnAt || on != ringed) {
            List<Op> out = new ArrayList<>();
            scene.draw(scroll, out::add);
            if (on != null) {
                out.addAll(scene.ring(on, scroll));
            }
            drawn = List.copyOf(out);
            drawnOf = scene;
            drawnAt = scroll;
            ringed = on;
        }
        return drawn;
    }
}
