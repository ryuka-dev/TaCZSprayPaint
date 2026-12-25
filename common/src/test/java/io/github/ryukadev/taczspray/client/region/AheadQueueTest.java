package io.github.ryukadev.taczspray.client.region;

import io.github.ryukadev.taczspray.client.region.AheadQueue.Gun;
import io.github.ryukadev.taczspray.client.region.AheadQueue.Region;
import io.github.ryukadev.taczspray.client.region.AheadQueue.Step;
import io.github.ryukadev.taczspray.client.region.AheadQueue.Wishes;
import io.github.ryukadev.taczspray.region.GunSpec;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AheadQueueTest {
    private final AheadQueue queue = new AheadQueue(1000);

    private static Gun own(String gun) {
        return new Gun(gun, null);
    }

    private static Gun other(String gun) {
        return new Gun("pack:" + gun, "pack:" + gun + "_display");
    }

    private static List<Gun> owns(String... guns) {
        return List.of(guns).stream().map(AheadQueueTest::own).toList();
    }

    private Step next(long epoch) {
        return queue.next(epoch, key -> false);
    }

    /** Goes through the list, each gun with two regions and a model as large as said, and says what was done. */
    private List<String> all(long epoch, Map<String, Integer> sizes) {
        List<String> done = new ArrayList<>();
        for (Step s = next(epoch); s != null; s = next(epoch)) {
            queue.take(s);
            String gun = s.item().gun.gun();
            if (s.region() == null) {
                done.add("look " + gun);
                queue.looked(s.item(), epoch, sizes.getOrDefault(gun, 1), 0,
                        List.of(new Region(GunSpec.Cover.SHELL, gun + " s"), new Region(GunSpec.Cover.FULL, gun + " f")));
            } else {
                done.add(s.region().key());
                queue.done(s.item(), s.region(), 1);
            }
        }
        return done;
    }

    @Test
    void whatIsCarriedFirstThenSeenThenOfTheLastGameThenTheSmallest() {
        queue.last(List.of("last", "gone", "carried"));
        queue.wish(new Wishes(List.of(other("mine"), own("carried")), List.of(own("carried"), other("seen")),
                List.of(own("large"), own("last"), own("small"), own("carried"), other("medium")), false));
        assertEquals(List.of(
                        "look pack:mine", "pack:mine s", "pack:mine f", "look carried", "carried s", "carried f",
                        "look pack:seen", "pack:seen s", "pack:seen f", "look last", "last s", "last f",
                        "look large", "look small", "look pack:medium", "small s", "small f",
                        "pack:medium s", "pack:medium f", "large s", "large f"),
                all(1, Map.of("large", 9, "small", 2, "pack:medium", 5)),
                "a gun of the last game's that is not to be painted here is left out");
    }

    @Test
    void whatIsKnownOfAGunStaysWhenTheListChanges() {
        queue.wish(new Wishes(List.of(), List.of(), owns("a", "b"), false));
        all(1, Map.of());
        queue.wish(new Wishes(owns("b"), List.of(), owns("a", "c", "b"), false));
        assertEquals(List.of("look c", "c s", "c f"), all(1, Map.of()));
        assertEquals(6, all(2, Map.of()).stream().filter(s -> !s.startsWith("look")).count(),
                "the resources changed: everything is looked at afresh");
    }

    @Test
    void whatOthersAreAtIsNotGivenOutTwice() {
        queue.wish(new Wishes(List.of(), List.of(), owns("a", "b"), false));
        Step a = next(1);
        queue.take(a);
        Step b = next(1);
        queue.take(b);
        assertFalse(a.item() == b.item());
        assertNull(next(1), "others are at what is left");
        assertTrue(queue.busy());
        queue.looked(a.item(), 1, 1, 0, List.of(new Region(GunSpec.Cover.FULL, "k"),
                new Region(GunSpec.Cover.SHELL, "l")));
        assertEquals("l", queue.next(1, "k"::equals).region().key(), "being worked out for one who asked");
        assertNull(queue.next(1, key -> true));
        queue.release(b.item());
        assertNotNull(next(1));
    }

    @Test
    void oneGivenUpTwiceIsNotBegunAgain() {
        queue.wish(new Wishes(List.of(), List.of(), owns("a"), false));
        Region region = new Region(GunSpec.Cover.FULL, "k");
        for (int i = 0; i < AheadQueue.MOST_DROPS; i++) {
            Step look = next(i);
            queue.take(look);
            queue.looked(look.item(), i, 1, 0, List.of(region));
            Step make = next(i);
            assertEquals(region, make.region());
            queue.take(make);
            queue.dropped(make.item(), region);
        }
        assertNull(next(1));
        assertEquals(1, queue.skipped());
        // nor once the resources changed, the files being the same
        Step look = next(5);
        queue.take(look);
        queue.looked(look.item(), 5, 1, 0, List.of(region));
        assertNull(next(5));
        assertEquals(0, queue.toMake(5));
    }

    @Test
    void itStopsWhenItsRegionsTakeAllTheyMay() {
        queue.wish(new Wishes(List.of(), List.of(), owns("a", "b", "c"), false));
        for (Step s = next(1); s.region() == null; s = next(1)) {
            queue.take(s);
            // one of the first two's regions was found kept, of 400 bytes, and the other is not
            queue.looked(s.item(), 1, 1, s.item().gun.gun().equals("c") ? 0 : 400,
                    List.of(new Region(GunSpec.Cover.FULL, s.item().gun.gun())));
        }
        Step s = next(1);
        queue.take(s);
        queue.done(s.item(), s.region(), 200);
        assertTrue(queue.full());
        assertNull(next(1));
        assertEquals(2, queue.toMake(1));
        // a gun carried is no exception: one more kept drives out another of the list
        queue.wish(new Wishes(owns("c"), List.of(), owns("a", "b", "c"), false));
        assertNull(next(1));
    }

    @Test
    void everyDisplayStandsForAGunButTheModsOwnAndThoseOfTheOverrides() {
        assertEquals(List.of(new Gun("pack:m4_display", "pack:m4_display"), new Gun("pack:odd", "pack:odd"),
                        new Gun("tacz:custom_display", "tacz:custom_display")),
                AheadQueue.others(List.of("tacz:ak47_display", "pack:odd", "pack:m4_display", "tacz:custom_display",
                                "pack:mine_display", "Not An Id", "pack:odd", "pack:spoken_of"),
                        Set.of("ak47"), Set.of("pack:mine", "pack:spoken_of")::contains));
        assertEquals(AheadQueue.MOST_GUNS, AheadQueue.others(IntStream.range(0, 5000).mapToObj(i -> "p:" + i).toList(),
                Set.of(), gun -> false).size());
    }

    @Test
    void theDisplaysAreListedOnceInAnEpoch() {
        queue.wish(new Wishes(List.of(), List.of(), owns("a"), true));
        Step list = next(3);
        assertNull(list.item());
        queue.take(list);
        assertNull(next(3), "being listed");
        queue.listed(3, null);
        assertNull(next(4).item(), "again: the resources were reloaded meanwhile");
        queue.listed(4, List.of(new Gun("pack:m4_display", "pack:m4_display")));
        assertEquals(List.of("look a", "look pack:m4_display", "a s", "a f", "pack:m4_display s", "pack:m4_display f"),
                all(4, Map.of()));
        assertNull(next(5).item());
        queue.wish(new Wishes(List.of(), List.of(), owns("a"), false));
        assertEquals("a", next(5).item().gun.gun(), "in a world there is an index of guns");
        assertEquals(1, queue.guns());
    }

    @Test
    void thereAreOnlySoManyGuns() {
        List<Gun> many = IntStream.range(0, 5000).mapToObj(i -> own("g" + i)).toList();
        queue.wish(new Wishes(List.of(), many, owns("a"), false));
        assertEquals(AheadQueue.MOST_GUNS, queue.guns());
        assertEquals(AheadQueue.MOST_GUNS, queue.toLook(1));
    }
}
