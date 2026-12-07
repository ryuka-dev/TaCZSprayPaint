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
