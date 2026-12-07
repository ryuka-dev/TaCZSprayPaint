package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a client takes of a server's finishes, and what it refuses. */
class LookInboxTest {
    private static CustomLook look(String folder) {
        return look(folder, true, List.of());
    }

    private static CustomLook look(String folder, boolean full, List<Anim> anim) {
        return new CustomLook(CustomLook.PREFIX + folder, Map.of(), full, false, CustomLook.DEFAULT_PIXEL, anim, null,
                CustomFinish.SWATCH, new int[CustomFinish.SWATCH * CustomFinish.SWATCH]);
    }

    /** A picture with paint on it; noise makes it as large packed as its pixels are. */
    private static Picture picture(int side, boolean noise) {
        int[] argb = new int[side * side];
        Random random = new Random(side);
        for (int i = 0; i < argb.length; i++) {
            argb[i] = 0xFF000000 | (noise ? random.nextInt(0x1000000) : 0x2060C0);
        }
        return Picture.of("ak47_full_12", side, side, argb);
    }

    /** Sends a whole painted finish; the finish as the inbox gives it with its last part. */
    private static CustomLook send(LookInbox inbox, String folder, Picture picture) {
        assertNull(inbox.look(look(folder), Picture.Head.of(picture)));
        List<byte[]> parts = PictureParts.split(picture.packed());
        CustomLook whole = null;
        for (int i = 0; i < parts.size(); i++) {
            assertNull(whole);
            whole = inbox.part(CustomLook.PREFIX + folder, i, parts.get(i));
        }
        return whole;
    }

    @Test
    void aPatternIsWholeAtOnceAndAPaintedFinishWithItsLastPart() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_stripes", "custom_dragon"));
        CustomLook stripes = look("stripes", false, List.of());
        assertSame(stripes, inbox.look(stripes, null));

        Picture picture = picture(512, true);
        assertTrue(picture.packed().length > PictureParts.PART, "a picture of more than one part");
        CustomLook dragon = send(inbox, "dragon", picture);
        assertNotNull(dragon);
        assertArrayEquals(picture.argb(), dragon.picture().argb());
    }

    /** A picture for the far model: paint, with where it comes off. */
    private static Picture far(int side) {
        int[] argb = new int[side * side];
        byte[] readiness = new byte[argb.length];
        Arrays.fill(argb, 0xFF806040);
        readiness[3] = (byte) 200;
        return Picture.of("ak47_full_12", side, side, argb, readiness);
    }

    private static CustomLook sendBoth(LookInbox inbox, String folder, Picture picture, Picture far) {
        assertNull(inbox.look(look(folder), Picture.Head.of(picture), Picture.Head.of(far)));
        List<byte[]> parts = PictureParts.split(picture, far);
        CustomLook whole = null;
        for (int i = 0; i < parts.size(); i++) {
            assertNull(whole);
            whole = inbox.part(CustomLook.PREFIX + folder, i, parts.get(i));
        }
        return whole;
    }

    @Test
    void aPictureForTheFarModelComesInTheSamePartsAfterTheOther() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_dragon"));
        Picture picture = picture(512, true);
        Picture far = far(128);
        CustomLook dragon = sendBoth(inbox, "dragon", picture, far);
        assertNotNull(dragon);
        assertArrayEquals(picture.argb(), dragon.picture().argb());
        assertArrayEquals(far.argb(), dragon.far().argb());
        assertEquals(200, dragon.far().pixels().readiness()[3] & 0xFF);
    }

    @Test
    void aFarPictureThatIsNoPaintOrSeeThroughIsRefused() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_dragon"));
        Picture picture = picture(64, false);
        byte[] see = new byte[64 * 64];
        see[0] = (byte) 128;
        int[] argb = new int[64 * 64];
        Arrays.fill(argb, 0xFF806040);
        Picture glassy = Picture.of("ak47_full_12", 64, 64, argb, null, see);
        assertThrows(IllegalArgumentException.class, () -> sendBoth(inbox, "dragon", picture, glassy));
        // and the finish is not waited for any longer
        assertNull(inbox.part("custom_dragon", 0, new byte[]{1}));
        // a far picture without the picture it goes with, or for another layout, is refused at once
        assertThrows(IllegalArgumentException.class,
                () -> inbox.look(look("dragon"), null, Picture.Head.of(far(128))));
        Picture other = Picture.of("m4a1_full", 64, 64, argb);
        assertThrows(IllegalArgumentException.class,
                () -> inbox.look(look("dragon"), Picture.Head.of(picture), Picture.Head.of(other)));
    }

    @Test
    void bothPicturesCountAgainstWhatAServerMayHave() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_a", "custom_b", "custom_c", "custom_d", "custom_e"));
        Picture big = picture(512, true);
        assertTrue(big.packed().length > 700_000, "nearly as large as a picture may be");
        // 2 a finish: four fit in 8 MiB (about 6.3), the fifth with its two does not
        for (String folder : new String[]{"a", "b", "c", "d"}) {
            assertNotNull(sendBoth(inbox, folder, big, big));
        }
        assertNotNull(sendBoth(inbox, "e", big, far(128)), "one more picture still fits");
        inbox.list(Set.of("custom_a", "custom_b", "custom_c", "custom_d", "custom_e", "custom_f"));
        assertThrows(IllegalArgumentException.class, () -> {
            for (String folder : new String[]{"a", "b", "c", "d", "e", "f"}) {
                sendBoth(inbox, folder, big, big);
            }
        });
    }

    @Test
    void oneShownUntilWhatIsSentInItsPlaceIsWholeStillCounts() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_a", "custom_b", "custom_c", "custom_d", "custom_e"));
        Picture big = picture(512, true);
        // each sent whole, then said again as a small one that never comes: the large one is shown all the while
        for (String folder : new String[]{"a", "b", "c", "d"}) {
            assertNotNull(sendBoth(inbox, folder, big, big));
            assertNull(inbox.look(look(folder), Picture.Head.of(picture(16, false))));
        }
        assertTrue(inbox.outdated().isEmpty());
        // a fifth does not fit beside the four still shown, so they are shown no longer
        assertNotNull(sendBoth(inbox, "e", big, big));
        assertEquals(Set.of("custom_a", "custom_b", "custom_c", "custom_d"), Set.copyOf(inbox.outdated()));
    }

    @Test
    void whatIsStillShownFromTheListBeforeCountsAndGivesWay() {
        LookInbox inbox = new LookInbox();
        Set<String> all = Set.of("custom_a", "custom_b", "custom_c", "custom_d", "custom_e");
        inbox.list(all);
        Picture big = picture(512, true);
        for (String folder : new String[]{"a", "b", "c", "d"}) {
            assertNotNull(sendBoth(inbox, folder, big, big));
        }
        // the same list again: the four are still shown, and nothing is outdated while what comes fits with them
        inbox.list(all);
        assertNotNull(sendBoth(inbox, "a", big, big), "sent again in place of itself");
        assertTrue(inbox.outdated().isEmpty());
        // a fifth as large does not fit with the old ones: they give way, once
        assertNotNull(sendBoth(inbox, "e", big, big));
        assertEquals(Set.of("custom_b", "custom_c", "custom_d"), Set.copyOf(inbox.outdated()));
        assertTrue(inbox.outdated().isEmpty());
        // one no longer listed is not counted any more
        inbox.list(Set.of("custom_a"));
        assertNotNull(sendBoth(inbox, "a", big, big));
        assertTrue(inbox.outdated().isEmpty());
    }

    @Test
    void whatOnlyOneKindOfFinishHasIsRefusedOfTheOther() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_x"));
        Inside inside = new Inside("minecraft:stick", 0, 0, 0, 1, 0, 0, "root");
        CustomLook withItem = new CustomLook("custom_x", Map.of(), true, false, CustomLook.DEFAULT_PIXEL, List.of(),
                null, CustomFinish.SWATCH, new int[CustomFinish.SWATCH * CustomFinish.SWATCH], null, null, inside, 0);
        assertThrows(IllegalArgumentException.class, () -> inbox.look(withItem, null), "a pattern with an item");
        assertNull(inbox.look(withItem, Picture.Head.of(picture(64, false))));
        CustomLook glass = new CustomLook("custom_x", Map.of(), true, false, CustomLook.DEFAULT_PIXEL, List.of(),
                null, CustomFinish.SWATCH, new int[CustomFinish.SWATCH * CustomFinish.SWATCH], null, null, null, 153);
        assertSame(glass, inbox.look(glass, null));
        assertThrows(IllegalArgumentException.class, () -> inbox.look(glass, Picture.Head.of(picture(64, false))),
                "a painting with a pattern's glass");
    }

    @Test
    void whatWasNotListedIsRefused() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_dragon"));
        assertThrows(IllegalArgumentException.class, () -> inbox.look(look("wolf"), null));
        assertThrows(IllegalArgumentException.class,
                () -> inbox.look(look("wolf"), Picture.Head.of(picture(64, false))));
        // and its parts are let pass
        assertNull(inbox.part("custom_wolf", 0, new byte[]{1}));
    }

    @Test
    void aFinishThatCouldCarryNoPictureIsRefusedBeforeItsPictureComes() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_dragon"));
        Picture.Head head = Picture.Head.of(picture(64, false));
        assertThrows(IllegalArgumentException.class, () -> inbox.look(look("dragon", false, List.of()), head));
        Anim flow = Anim.parse(com.google.gson.JsonParser.parseString("{\"type\": \"flow\", \"speed\": 1}")
                .getAsJsonObject());
        assertThrows(IllegalArgumentException.class, () -> inbox.look(look("dragon", true, List.of(flow)), head));
        assertNull(inbox.part("custom_dragon", 0, new byte[]{1}));
    }

    @Test
    void partsOutOfOrderOrOfAnotherPictureEndTheWait() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_dragon"));
        Picture picture = picture(512, true);
        List<byte[]> parts = PictureParts.split(picture.packed());
        assertNull(inbox.look(look("dragon"), Picture.Head.of(picture)));
        assertThrows(IllegalArgumentException.class, () -> inbox.part("custom_dragon", 1, parts.get(1)));
        // the rest of it is let pass, not put together
        assertNull(inbox.part("custom_dragon", 0, parts.get(0)));

        // the right number of bytes that are not a picture of the size said
        byte[] junk = new byte[1000];
        Arrays.fill(junk, (byte) 7);
        assertNull(inbox.look(look("dragon"), new Picture.Head("ak47_full_12", 64, 64, junk.length)));
        assertThrows(IllegalArgumentException.class, () -> inbox.part("custom_dragon", 0, junk));

        // a finish sent again starts again: the first telling's parts do not count for it
        assertNull(inbox.look(look("dragon"), Picture.Head.of(picture)));
        assertNull(inbox.part("custom_dragon", 0, parts.get(0)));
        assertNull(inbox.look(look("dragon"), Picture.Head.of(picture)));
        assertThrows(IllegalArgumentException.class, () -> inbox.part("custom_dragon", 1, parts.get(1)));
    }

    @Test
    void aNewListDropsWhatWasStillComing() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_dragon"));
        Picture picture = picture(512, true);
        List<byte[]> parts = PictureParts.split(picture.packed());
        assertNull(inbox.look(look("dragon"), Picture.Head.of(picture)));
        assertNull(inbox.part("custom_dragon", 0, parts.get(0)));
        inbox.list(Set.of("custom_dragon"));
        assertNull(inbox.part("custom_dragon", 1, parts.get(1)));
        // sent again after the list, it comes in whole
        assertNotNull(send(inbox, "dragon", picture));
    }

    @Test
    void picturesOverWhatAServerMayHaveAreRefusedAndANewListCountsAfresh() {
        LookInbox inbox = new LookInbox();
        Set<String> listed = new java.util.HashSet<>();
        for (int i = 0; i < 12; i++) {
            listed.add("custom_p" + i);
        }
        inbox.list(listed);
        // noise packs badly: each of these is most of what one picture may be
        Picture large = picture(508, true);
        int fit = (int) (CustomFinish.MAX_PICTURES / large.packed().length);
        assertTrue(fit >= 8 && fit < 11, fit + " pictures of " + large.packed().length + " bytes fit");
        for (int i = 0; i < fit; i++) {
            assertNotNull(send(inbox, "p" + i, large), "picture " + i);
        }
        Picture.Head head = Picture.Head.of(large);
        assertThrows(IllegalArgumentException.class, () -> inbox.look(look("p" + fit), head));
        // one still on its way counts as well as those taken in
        Picture small = picture(64, false);
        assertNull(inbox.look(look("p" + fit), Picture.Head.of(small)));
        assertThrows(IllegalArgumentException.class, () -> inbox.look(look("p" + (fit + 1)), head));
        // sent again, a finish takes the room it had, no more
        assertNotNull(send(inbox, "p0", large));

        // after /reload the server sends everything again: none of what came before counts against it
        inbox.list(listed);
        for (int i = 0; i < fit; i++) {
            assertNotNull(send(inbox, "p" + i, large), "picture " + i + " after the new list");
        }
    }
}
