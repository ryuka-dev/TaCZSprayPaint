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
        List<byte[]> parts = PictureParts.split(look(folder).withPictures(picture, far));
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

    /** What is under paint that comes off nowhere is never seen: no server packs one. The far model's goes by these. */
    @Test
    void aSecondLayerUnderPaintThatComesOffNowhereIsRefused() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_dragon"));
        int[] argb = new int[64 * 64];
        Arrays.fill(argb, 0xFF806040);
        int[] under = new int[argb.length];
        under[3] = 0xFFD0A030;
        Picture unmarked = Picture.of("ak47_full_12", 64, 64, argb, null, null, null, null, null, under);
        assertEquals("a second layer goes with marks of where the paint comes off",
                assertThrows(IllegalArgumentException.class, () -> send(inbox, "dragon", unmarked)).getMessage());
        byte[] marks = new byte[argb.length];
        marks[3] = 1;
        Picture marked = Picture.of("ak47_full_12", 64, 64, argb, marks, null, null, null, null, under);
        CustomLook dragon = sendBoth(inbox, "dragon", marked, unmarked);
        assertArrayEquals(under, dragon.picture().pixels().under());
        assertArrayEquals(under, dragon.far().pixels().under());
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

    /** A painted finish with two tiles: the first a picture of its own, the second a texture of the game's. */
    private static CustomLook tiled(String folder, Picture far, Tiling.Strip strip) {
        int[] argb = new int[64 * 64];
        Arrays.fill(argb, 0xFF2060C0);
        byte[] which = new byte[argb.length];
        byte[] shade = new byte[argb.length];
        which[5] = 1;
        shade[5] = (byte) 255;
        which[6] = 2;
        shade[6] = (byte) 128;
        Picture picture = Picture.of("ak47_full_12", 64, 64, argb, null, null, null, which, shade);
        List<Tiling> tilings = List.of(new Tiling("xp.png", "flow.png", strip, new int[]{0x103010, 0x80FF80}, 4),
                new Tiling("lava.png", "minecraft:block/lava_still", null, null, 8));
        return new CustomLook(CustomLook.PREFIX + folder, Map.of(), true, false, CustomLook.DEFAULT_PIXEL, List.of(),
                null, CustomFinish.SWATCH, new int[CustomFinish.SWATCH * CustomFinish.SWATCH], picture, far,
                List.of(), 0, Reactions.NONE, null, tilings);
    }

    private static Tiling.Strip strip() {
        int[] frames = new int[8 * 8 * 3];
        Random random = new Random(3);
        for (int i = 0; i < frames.length; i++) {
            frames[i] = random.nextInt();
        }
        return Tiling.Strip.of(8, 8, 3, 2, true, new int[]{2, 0}, new int[]{5, 9}, frames);
    }

    /** Sends a finish as a server does: its message without its pictures, then their parts. */
    private static CustomLook sendLook(LookInbox inbox, CustomLook look) {
        Picture.Head far = look.far() == null ? null : Picture.Head.of(look.far());
        assertNull(inbox.look(look.carrier(), Picture.Head.of(look.picture()), far));
        List<byte[]> parts = PictureParts.split(look);
        CustomLook whole = null;
        for (int i = 0; i < parts.size(); i++) {
            assertNull(whole);
            whole = inbox.part(look.look(), i, parts.get(i));
        }
        return whole;
    }

    @Test
    void aTilesOwnFramesComeInTheSamePartsAfterThePictures() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_xp"));
        Tiling.Strip strip = strip();
        CustomLook sent = tiled("xp", far(64), strip);
        // what the client waits for is what the server counts, less the icon this one has not
        assertEquals(sent.picture().packed().length + sent.far().packed().length + strip.size(),
                CustomFinish.packed(sent));
        CustomLook got = sendLook(inbox, sent);
        assertNotNull(got);
        assertEquals(sent.tilings(), got.tilings());
        assertArrayEquals(strip.argb(), got.tilings().get(0).strip().argb());
        assertArrayEquals(sent.far().argb(), got.far().argb());
        Picture.Pixels pixels = got.picture().pixels();
        assertEquals(1, pixels.tiling()[5]);
        assertEquals(2, pixels.tiling()[6]);
        assertEquals(128, pixels.shade()[6] & 0xFF);
        // without a far picture they follow the picture itself
        assertNotNull(sendLook(inbox, tiled("xp", null, strip)));
    }

    /** A painted finish with these tiles, each marking a pixel of its own. */
    private static CustomLook tiledWith(List<Tiling> tilings) {
        int[] argb = new int[64 * 64];
        Arrays.fill(argb, 0xFF2060C0);
        byte[] which = new byte[argb.length];
        byte[] shade = new byte[argb.length];
        for (int t = 0; t < tilings.size(); t++) {
            which[t] = (byte) (t + 1);
            shade[t] = (byte) 255;
        }
        Picture picture = Picture.of("ak47_full_12", 64, 64, argb, null, null, null, which, shade);
        return new CustomLook(CustomLook.PREFIX + "xp", Map.of(), true, false, CustomLook.DEFAULT_PIXEL, List.of(),
                null, CustomFinish.SWATCH, new int[CustomFinish.SWATCH * CustomFinish.SWATCH], picture, null,
                List.of(), 0, Reactions.NONE, null, tilings);
    }

    private static Tiling.Strip large(int seed) {
        int[] frames = new int[64 * 64 * 9];
        Random random = new Random(seed);
        for (int i = 0; i < frames.length; i++) {
            frames[i] = random.nextInt();
        }
        return Tiling.Strip.of(64, 64, 9, 1, false, new int[0], new int[0], frames);
    }

    @Test
    void aPictureTwoTilesTakeIsSentAndCountedOnce() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_xp"));
        Tiling.Strip strip = strip();
        CustomLook sent = tiledWith(List.of(new Tiling("a.png", "flow.png", strip, null, 4),
                new Tiling("b.png", "flow.png", strip, new int[]{0x103010, 0x80FF80}, 8)));
        assertEquals(1, sent.strips().size());
        assertEquals(sent.picture().packed().length + strip.size(), CustomFinish.packed(sent));
        CustomLook got = sendLook(inbox, sent);
        assertNotNull(got);
        assertEquals(sent.tilings(), got.tilings());
        assertSame(got.tilings().get(0).strip(), got.tilings().get(1).strip(), "unpacked once, taken by both");
        // a picture of the most frames a finish may have, taken by two tiles, is that many frames
        Tiling.Strip big = large(1);
        assertEquals(1, tiledWith(List.of(new Tiling("a.png", "big.png", big, null, 4),
                new Tiling("b.png", "big.png", big, null, 4))).strips().size());
        // two pictures of that many are too many together
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> tiledWith(List.of(new Tiling("a.png", "big.png", big, null, 4),
                        new Tiling("b.png", "other.png", large(2), null, 4))));
        assertTrue(e.getMessage().contains("73728 pixels together"), e.getMessage());
        // one picture said to be two sets of frames is refused
        assertThrows(IllegalArgumentException.class, () -> tiledWith(List.of(new Tiling("a.png", "flow.png", strip,
                null, 4), new Tiling("b.png", "flow.png", big, null, 4))));
    }

    @Test
    void framesThatAreNotWhatTheFinishSaidAreRefused() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_xp"));
        Tiling.Strip strip = strip();
        // the same bytes said to be two frames: they unpack to three
        Tiling.Strip fewer = new Tiling.Strip(8, 8, 2, 2, true, new int[]{1, 0}, new int[]{5, 9}, strip.size(),
                strip.packed());
        assertThrows(IllegalArgumentException.class, () -> sendLook(inbox, tiled("xp", null, fewer)));
        assertNull(inbox.part("custom_xp", 0, new byte[]{1}), "and the finish is not waited for any longer");
        // a finish that carries its frames with it, not in parts, is refused at once
        CustomLook carrying = tiled("xp", null, strip);
        assertThrows(IllegalArgumentException.class, () -> inbox.look(carrying.withPictures(null, null),
                Picture.Head.of(carrying.picture())));
    }

    @Test
    void aFarPictureMarkedForTilesIsRefused() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_xp"));
        int[] argb = new int[64 * 64];
        Arrays.fill(argb, 0xFF806040);
        byte[] which = new byte[argb.length];
        which[0] = 1;
        Picture marked = Picture.of("ak47_full_12", 64, 64, argb, null, null, null, which, which.clone());
        assertThrows(IllegalArgumentException.class, () -> sendLook(inbox, tiled("xp", marked, strip())));
    }

    @Test
    void tilesWithoutThePaintTheyTakeAreRefused() {
        LookInbox inbox = new LookInbox();
        inbox.list(Set.of("custom_xp"));
        CustomLook look = tiled("xp", null, strip());
        // a pattern has no tiles
        CustomLook pattern = new CustomLook(look.look(), Map.of(), true, false, CustomLook.DEFAULT_PIXEL, List.of(),
                null, CustomFinish.SWATCH, new int[CustomFinish.SWATCH * CustomFinish.SWATCH], null, null, List.of(),
                0, Reactions.NONE, null, List.of(new Tiling("lava.png", "minecraft:block/lava_still", null, null, 8)));
        assertThrows(IllegalArgumentException.class, () -> inbox.look(pattern, null));
        // a picture that marks no pixel for one of them
        int[] argb = new int[64 * 64];
        Arrays.fill(argb, 0xFF2060C0);
        CustomLook unmarked = look.withPictures(Picture.of("ak47_full_12", 64, 64, argb), null);
        assertThrows(Tiling.Unread.class, () -> sendLook(inbox, unmarked));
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
