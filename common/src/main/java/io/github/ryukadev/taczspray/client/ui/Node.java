package io.github.ryukadev.taczspray.client.ui;

import java.util.List;

/**
 * Something on a screen that can be pointed at, focused and read out. A loader makes one widget of each, always active:
 * the game neither focuses nor reads an inactive one, and then nobody without a mouse would learn why a button cannot be
 * pressed. {@code enabled} says whether pressing it does anything, {@code why} what is said when it does not.
 *
 * @param key    the same thing's key in every scene ({@code look:waves}), by which the focus is found again
 * @param x      its rectangle; what scrolls ({@code moving}) as it is with nothing scrolled
 * @param spends whether pressing it at once spends something or does what cannot be undone: never the first focus
 * @param picked whether it is the one of its kind being shown: the tab, the look previewed, the pool, the pull
 * @param speech what a narrator reads: what it is and how it stands
 * @param why    why it cannot be pressed; empty when it can, or when there is nothing to press
 * @param tip    the lines shown beside the mouse; empty for none
 * @param over   what of it stays over the line that shows the focus, drawn already
 */
public record Node(String key, Group group, Role role, float x, float y, float w, float h, boolean moving,
                   boolean enabled, boolean spends, boolean picked, String speech, String why, List<List<Op.Run>> tip, Act act,
                   List<Op> over) {
    /** What Tab goes between; arrows go around in one. */
    public enum Group { TABS, LEFT, RIGHT, BOX }

    public enum Role {
        TAB, BUTTON,
        /** A look, a random pick, a pool, a gun's row: focused by a ring inside it. */
        CELL,
        /** The star on a look's cell: arrows stop at it only from the cell being previewed. */
        STAR,
        FIELD,
        /** Only read out: a line of the table of odds, what did not fit. */
        LINE
    }

    /** Small buttons are 12 high; a pixel above and below still counts as them. */
    private static final float SMALL = 12;

    public Node {
        tip = tip.stream().map(List::copyOf).toList();
        over = List.copyOf(over);
        if (enabled && !why.isEmpty()) {
            throw new IllegalArgumentException(key + ": a reason not to press what can be pressed");
        }
    }

    /** Whether a point, in the coordinates of the rectangle, is on it. */
    public boolean covers(double px, double py) {
        float more = role == Role.BUTTON && h <= SMALL ? 1 : 0;
        return px >= x && px < x + w && py >= y - more && py < y + h + more;
    }

    public float bottom() {
        return y + h;
    }

    public float right() {
        return x + w;
    }
}
