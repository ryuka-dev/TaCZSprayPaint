package io.github.ryukadev.taczspray.client;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Which bone of a model each bone hangs on, read from the bones' children going down from the bones the model draws
 * first. A gun's model in the older file format notes no parent on its bones, only children, and its bones would
 * otherwise seem to hang on nothing.
 */
public final class Parents {
    /** Deeper than this no model goes: a bone further down is taken to hang on nothing. */
    public static final int DEEPEST = 64;

    private Parents() {
    }

    /**
     * @param roots    the bones the model draws first, which hang on none
     * @param children the bones that hang on a bone
     * @return each bone that hangs on one, by itself, the bones being told apart by identity; a bone two others hold
     *         is taken as the first one met holds it
     */
    public static <T> Map<T, T> of(Iterable<T> roots, Function<T, Iterable<T>> children) {
        Map<T, T> out = new IdentityHashMap<>();
        Deque<T> open = new ArrayDeque<>();
        Deque<Integer> depth = new ArrayDeque<>();
        for (T root : roots) {
            if (root != null) {
                open.addLast(root);
                depth.addLast(0);
            }
        }
        while (!open.isEmpty()) {
            T bone = open.removeFirst();
            int at = depth.removeFirst();
            if (at >= DEEPEST) {
                continue;
            }
            for (T child : children.apply(bone)) {
                if (child != null && child != bone && !out.containsKey(child)) {
                    out.put(child, bone);
                    open.addLast(child);
                    depth.addLast(at + 1);
                }
            }
        }
        return out;
    }
}
