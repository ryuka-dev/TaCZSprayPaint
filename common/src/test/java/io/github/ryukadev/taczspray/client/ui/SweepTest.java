package io.github.ryukadev.taczspray.client.ui;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The keys alone reach everything on every screen, in every window. */
class SweepTest {
    private static final Sweep.Way[] ALL = Sweep.Way.values();
    /** What a controller sends. */
    private static final Sweep.Way[] ARROWS = {Sweep.Way.UP, Sweep.Way.DOWN, Sweep.Way.LEFT, Sweep.Way.RIGHT};

    /** Where the focus is, all that decides where it goes next. */
    private record At(String key, int scroll, Map<Node.Group, String> last) {
        @Nullable
        static At to(Scene scene, @Nullable Node n, int scroll, Map<Node.Group, String> last) {
            if (n == null) {
                return null;
            }
            Map<Node.Group, String> now = new EnumMap<>(Node.Group.class);
            now.putAll(last);
            now.put(n.group(), n.key());
            return new At(n.key(), scene.into(n, scroll), now);
        }

        @Nullable
        At go(Scene scene, Sweep.Way way) {
            return to(scene, Sweep.go(scene, scene.node(key), scroll, way, last), scroll, last);
        }
    }

    private static At start(Scene scene) {
        Node first = scene.focus() != null ? scene.node(scene.focus())
                : Sweep.go(scene, null, 0, Sweep.Way.NEXT, Map.of());
        return At.to(scene, first, 0, Map.of());
    }

    @TestFactory
    Stream<DynamicTest> everythingIsReached() {
        return Fixture.everywhere().stream().map(f -> DynamicTest.dynamicTest(f.toString(), () -> {
            Scene scene = f.scene();
            Map<String, At> reached = walk(scene, start(scene), ALL, k -> false);
            Set<String> not = new TreeSet<>();
            scene.nodes().forEach(n -> not.add(n.key()));
            not.removeAll(reached.keySet());
            assertEquals(Set.of(), not, "out of reach");
            for (At at : reached.values()) {
                whole(scene, at);
                String home = start(scene).key();
                assertTrue(walk(scene, at, ALL, home::equals).containsKey(home), "no way back from " + at.key());
            }
        }));
    }

    /** All but the stars of looks that are not previewed: those would be in the way of the arrows. */
    @TestFactory
    Stream<DynamicTest> everythingButStarsIsReachedWithoutTab() {
        return Fixture.everywhere().stream().map(f -> DynamicTest.dynamicTest(f.toString(), () -> {
            Scene scene = f.scene();
            Map<String, At> reached = walk(scene, start(scene), ARROWS, k -> false);
            Set<String> not = new TreeSet<>();
            scene.nodes().stream().filter(n -> n.role() != Node.Role.STAR
                    || scene.node(LooksPage.CELL + n.key().substring(LooksPage.STAR.length())).picked())
                    .forEach(n -> not.add(n.key()));
            not.removeAll(reached.keySet());
            assertEquals(Set.of(), not, "out of reach");
        }));
    }

    @TestFactory
    Stream<DynamicTest> theFirstFocusSpendsNothing() {
        return Fixture.everywhere().stream().map(f -> DynamicTest.dynamicTest(f.toString(), () -> {
            Scene scene = f.scene();
            boolean box = scene.nodes().stream().anyMatch(n -> n.group() == Node.Group.BOX);
            assertEquals(box, scene.focus() != null, "a box, and only one, has a focus of its own");
            for (Node n : scene.nodes()) {
                if (n.spends()) {
                    assertFalse(n.key().equals(start(scene).key()), n.key());
                    // coming into its group from another does not end on it either
                    Node entry = Sweep.entry(scene, n.group(), 0, Map.of());
                    assertFalse(entry == n, n.key());
                }
            }
        }));
    }

    /** Breadth first, by where the focus is; stops at the first that {@code end} takes. */
    private static Map<String, At> walk(Scene scene, At from, Sweep.Way[] ways, Predicate<String> end) {
        Map<String, At> seen = new LinkedHashMap<>();
        seen.put(from.key(), from);
        ArrayDeque<At> next = new ArrayDeque<>(List.of(from));
        while (!next.isEmpty()) {
            At at = next.remove();
            if (end.test(at.key())) {
                return seen;
            }
            for (Sweep.Way way : ways) {
                At to = at.go(scene, way);
                if (to != null && seen.putIfAbsent(to.key(), to) == null) {
                    next.add(to);
                }
            }
        }
        return seen;
    }

    private static void whole(Scene scene, At at) {
        Node n = scene.node(at.key());
        if (n.moving()) {
            assertTrue(n.y() - at.scroll() >= scene.scroll().top(), n.key() + " is cut off above");
            assertTrue(n.bottom() - at.scroll() <= scene.scroll().clip().y1() || n.h() > scene.scroll().view(),
                    n.key() + " is cut off below");
        }
    }

    // --- particular ways

    private static Node go(Scene scene, String from, Sweep.Way way) {
        return Sweep.go(scene, scene.node(from), 0, way, new HashMap<>());
    }

    @Test
    void tabGoesBetweenTheParts() {
        Scene s = Fixture.read("01").scene();
        Map<Node.Group, String> last = new HashMap<>(Map.of(Node.Group.RIGHT, "look:sakura"));
        assertEquals(Node.Group.LEFT, Sweep.go(s, s.node("tab:looks"), 0, Sweep.Way.NEXT, last).group());
        assertEquals("look:sakura", Sweep.go(s, s.node("layer:gun"), 0, Sweep.Way.NEXT, last).key());
        assertEquals("star:sakura", Sweep.go(s, s.node("look:sakura"), 0, Sweep.Way.NEXT, last).key());
        assertEquals(Node.Group.TABS, Sweep.go(s, s.node("star:sakura"), 0, Sweep.Way.NEXT, last).group());
        assertEquals("look:sakura", Sweep.go(s, s.node("star:sakura"), 0, Sweep.Way.PREVIOUS, last).key());
        assertEquals(Node.Group.LEFT, Sweep.go(s, s.node("look:sakura"), 0, Sweep.Way.PREVIOUS, last).group());
    }

    @Test
    void aPreviewedLookIsOneTabFromApplying() {
        Fixture f = Fixture.read("02");
        Scene s = f.scene();
        Node cell = s.nodes().stream().filter(n -> n.picked() && n.role() == Node.Role.CELL).findFirst().orElseThrow();
        assertEquals("layer:gun", go(s, cell.key(), Sweep.Way.PREVIOUS).key());
        assertEquals("star:" + cell.key().substring(5), go(s, cell.key(), Sweep.Way.RIGHT).key());
    }

    @Test
    void arrowsPassTheStarsOfOtherLooks() {
        Scene s = Fixture.read("01").scene();
        List<Node> cells = s.nodes().stream().filter(n -> n.role() == Node.Role.CELL && n.key().startsWith("look:"))
                .toList();
        Node first = cells.get(0);
        Node second = cells.get(1);
        assertEquals(first.y(), second.y());
        assertEquals(second, go(s, first.key(), Sweep.Way.RIGHT));
        assertEquals(first, go(s, second.key(), Sweep.Way.LEFT));
    }

    // --- laid out anew

    @Test
    void theFocusStaysOnTheSameThing() {
        Fixture f = Fixture.read("01");
        Scene before = f.scene();
        for (Node n : before.nodes()) {
            Scene now = f.as(f.facts.words(), 640, 360).scene();
            if (now.node(n.key()) != null) {
                assertEquals(n.key(), Sweep.again(before, now, n.key()).key());
            }
        }
        assertNull(Sweep.again(before, before, null));
    }

    @Test
    void theFocusGoesToWhatIsNearestOfWhatIsLeft() {
        Fixture looks = Fixture.read("05");
        Scene box = looks.scene();
        Scene page = Fixture.read("04").scene();
        // of another group nothing is
        assertNull(Sweep.again(box, page, Dialogs.YES));
        Scene draw = Fixture.read("08").scene();
        List<Node> gone = new ArrayList<>(draw.nodes());
        Node ten = draw.node(DrawPage.TEN);
        gone.remove(ten);
        Scene without = new Scene(draw.width(), draw.height(), List.of(), null, List.of(), List.of(), gone, null, null);
        Node now = Sweep.again(draw, without, DrawPage.TEN);
        assertNotNull(now);
        assertFalse(now.spends(), now.key());
        assertEquals(Node.Group.LEFT, now.group());
    }

    @Test
    void aPageTakesTheFocusAlong() {
        for (Fixture f : Fixture.everywhere()) {
            Scene s = f.scene();
            if (s.scroll() == null || s.scroll().most() == 0 || s.focus() != null) {
                continue;
            }
            Set<String> met = new HashSet<>();
            Node n = s.nodes().stream().filter(Node::moving).findFirst().orElseThrow();
            while (met.add(n.key())) {
                n = Sweep.page(s, n, 1);
            }
            float lowest = (float) s.nodes().stream().filter(o -> o.moving() && o.role() != Node.Role.STAR)
                    .mapToDouble(Node::y).max().orElseThrow();
            assertEquals(lowest, n.y(), f + ": the last page does not end at the last row");
            assertTrue(met.size() <= s.scroll().total() / s.scroll().view() + 3, f + ": " + met.size() + " pages");
        }
    }
}
