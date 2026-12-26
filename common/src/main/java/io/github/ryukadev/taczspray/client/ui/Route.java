package io.github.ryukadev.taczspray.client.ui;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Which keys take the focus from where it is to a node, by where {@link Sweep} says each goes: for the development check
 * that then presses them in the game, one by one. The fewest there are.
 */
public final class Route {
    private Route() {
    }

    /** Where the focus is, and all that decides where it goes next. */
    private record At(String key, int scroll, Map<Node.Group, String> last, @Nullable At before, @Nullable Sweep.Way by) {
        @Nullable
        At go(Scene scene, Sweep.Way way) {
            Node to = Sweep.go(scene, scene.node(key), scroll, way, last);
            if (to == null) {
                return null;
            }
            return new At(to.key(), scene.into(to, scroll), with(last, to), this, way);
        }

        /** Not {@code last}: with it there would be too many, and it only makes a way shorter. */
        String place() {
            return key + "@" + scroll;
        }

        List<Sweep.Way> way() {
            List<Sweep.Way> out = new ArrayList<>();
            for (At at = this; at.before != null; at = at.before) {
                out.add(0, at.by);
            }
            return out;
        }
    }

    private static Map<Node.Group, String> with(Map<Node.Group, String> last, Node now) {
        Map<Node.Group, String> out = new EnumMap<>(Node.Group.class);
        out.putAll(last);
        out.put(now.group(), now.key());
        return out;
    }

    /** @return the keys, none when the focus is there; null when there is no such node, or no way to it */
    @Nullable
    public static List<Sweep.Way> to(ScreenState s, String key) {
        return to(s.scene(), s.focused(), s.scroll(), s.cursor().last(), key);
    }

    /** {@link #to(ScreenState, String)}, on what a draw gave. */
    @Nullable
    public static List<Sweep.Way> to(ResultState s, String key) {
        return to(s.scene(), s.focused(), 0, s.cursor().last(), key);
    }

    @Nullable
    static List<Sweep.Way> to(Scene scene, @Nullable Node from, int scroll, Map<Node.Group, String> last, String key) {
        if (scene.node(key) == null) {
            return null;
        }
        if (from == null) {
            // the first key only brings the focus there, wherever it was
            Node first = Sweep.go(scene, null, scroll, Sweep.Way.NEXT, last);
            if (first == null) {
                return null;
            }
            // and from there on it was in that group: Shift and Tab come back to it
            List<Sweep.Way> on = to(scene, first, scene.into(first, scroll), with(last, first), key);
            if (on != null) {
                on.add(0, Sweep.Way.NEXT);
            }
            return on;
        }
        At start = new At(from.key(), scroll, last, null, null);
        Map<String, At> seen = new HashMap<>();
        seen.put(start.place(), start);
        ArrayDeque<At> next = new ArrayDeque<>(List.of(start));
        while (!next.isEmpty()) {
            At at = next.remove();
            if (at.key().equals(key)) {
                return at.way();
            }
            for (Sweep.Way way : Sweep.Way.values()) {
                At to = at.go(scene, way);
                if (to != null && seen.putIfAbsent(to.place(), to) == null) {
                    next.add(to);
                }
            }
        }
        return null;
    }
}
