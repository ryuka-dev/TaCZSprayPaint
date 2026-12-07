package io.github.ryukadev.taczspray.net;

import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.CustomFinish;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Moment;
import io.github.ryukadev.taczspray.Picture;
import io.github.ryukadev.taczspray.PictureParts;
import io.github.ryukadev.taczspray.Timeline;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomLookMessageTest {
    private static int[] tile(int size) {
        int[] rgb = new int[size * size];
        for (int i = 0; i < rgb.length; i++) {
            rgb[i] = i * 0x010203 & 0xFFFFFF;
        }
        return rgb;
    }

    @Test
    void aFinishIsSentAndReadBackAsItWas() {
        CustomFinish f = CustomFinish.parse("copper", JsonParser.parseString("""
                {"v": 1, "name": {"en_us": "Copper"}, "grade": 3, "cover": "full", "projection": "side",
                 "anim": [{"type": "hue", "period": 4, "degrees": 30}], "material": {"smoothness": 0.8, "metal": true}}
                """).getAsJsonObject(), 16, tile(16));
        CustomLook back = NetworkTestAccess.roundTrip(f.look());
        assertEquals(f.look().look(), back.look());
        assertEquals(f.look().names(), back.names());
        assertEquals(f.look().anim(), back.anim());
        assertEquals(f.look().material(), back.material());
        assertTrue(back.full() && back.side());
        assertArrayEquals(f.look().rgb(), back.rgb());
        assertEquals(Set.of("custom_copper"), NetworkTestAccess.roundTripCatalog(Set.of("custom_copper")));
    }

    @Test
    void aPaintedFinishIsSentInPartsAndReadBackAsItWas() {
        // noise does not pack: a picture this size takes several parts
        int[] argb = new int[512 * 512];
        java.util.Random random = new java.util.Random(11);
        for (int i = 0; i < argb.length; i += 2) {
            argb[i] = random.nextInt() | 0xFF000000;
        }
        Picture picture = Picture.of("ak47_full_12", 512, 512, argb);
        assertTrue(picture.packed().length > PictureParts.PART, picture.packed().length + " bytes packed");
        CustomFinish f = CustomFinish.parse("dragon", JsonParser.parseString("""
                {"v": 1, "name": {"en_us": "Dragon"}, "grade": 5, "gun": "tacz:ak47", "layout": "ak47_full_12",
                 "anim": [{"type": "sweep", "period": 3, "width": 2, "strength": 0.5}]}
                """).getAsJsonObject(), 16, tile(16), picture);
        CustomLook back = NetworkTestAccess.roundTripPainted(f.look());
        assertEquals(f.look().look(), back.look());
        assertEquals(f.look().anim(), back.anim());
        assertTrue(back.full());
        assertArrayEquals(f.look().rgb(), back.rgb());
        assertEquals("ak47_full_12", back.picture().layout());
        assertArrayEquals(argb, back.picture().argb());
    }

    @Test
    void glassAnItemInsideAndTheFarPictureAreSentWithAPaintedFinish() {
        int[] argb = new int[256 * 256];
        byte[] see = new byte[argb.length];
        for (int i = 0; i < argb.length; i += 3) {
            argb[i] = 0xFF4060A0;
            see[i] = (byte) 140;
        }
        see[1] = (byte) 255;
        Picture picture = Picture.of("ak47_full_12", 256, 256, argb, null, see);
        int[] farArgb = new int[128 * 128];
        java.util.Arrays.fill(farArgb, 0xFF20A090);
        Picture far = Picture.of("ak47_full_12", 128, 128, farArgb);
        CustomFinish f = CustomFinish.parse("shard", JsonParser.parseString("""
                {"v": 1, "grade": 5, "gun": "tacz:ak47", "layout": "ak47_full_12",
                 "inside": {"item": "minecraft:amethyst_shard", "at": [0.5, 8.8, -6], "size": 1.25, "spin": -4,
                            "tilt": -45, "roll": 90, "bob": [0.2, 4.5], "sway": [6, -7],
                            "bone": "handguard2"}}
                """).getAsJsonObject(), 16, tile(16), picture, far);
        CustomLook back = NetworkTestAccess.roundTripPainted(f.look());
        assertEquals(f.look().inside(), back.inside());
        assertArrayEquals(see, back.picture().pixels().see());
        assertArrayEquals(farArgb, back.far().argb());
        assertEquals(128, back.far().width());
    }

    @Test
    void severalItemsAndThePaintLitAreSentWithAPaintedFinish() {
        int[] argb = new int[256 * 256];
        int[] lit = new int[argb.length];
        for (int i = 0; i < argb.length; i += 3) {
            argb[i] = 0xFF4060A0;
        }
        for (int i = 0; i < 300; i += 3) {
            lit[i] = 0xFFF6DAB4;
        }
        Picture picture = Picture.of("ak47_full_12", 256, 256, argb, null, null, lit);
        CustomFinish f = CustomFinish.parse("lamp", JsonParser.parseString("""
                {"v": 1, "grade": 5, "gun": "tacz:ak47", "layout": "ak47_full_12", "lit": 1,
                 "inside": [{"item": "minecraft:emerald", "at": [0, 9.8, -0.7], "turn": 90, "bone": "bullet"},
                            {"item": "minecraft:emerald", "at": [0, 6.8, 2.5], "size": 3.4}],
                 "on_inspect": [{"t": 1, "roll": 0}, {"t": 1.5, "lit": 1}, {"t": 1.6, "lit": 0},
                                {"t": 2.4, "lit": 1, "ease": "out"}, {"t": 3, "roll": 720}]}
                """).getAsJsonObject(), 16, tile(16), picture);
        CustomLook back = NetworkTestAccess.roundTripPainted(f.look());
        assertEquals(2, back.inside().size());
        assertEquals(f.look().inside(), back.inside());
        assertEquals(f.look().reactions(), back.reactions());
        assertEquals(1, back.reactions().lit());
        assertEquals(3, back.reactions().on(Moment.INSPECT).seconds());
        assertEquals(0, back.reactions().on(Moment.INSPECT).at(Timeline.Channel.LIT, 1.6));
        assertArrayEquals(lit, back.picture().pixels().lit());
        assertArrayEquals(argb, back.picture().argb());
    }

    @Test
    void aPatternsGlassIsSentWithIt() {
        CustomFinish f = CustomFinish.parse("ice", JsonParser.parseString("""
                {"v": 1, "grade": 3, "glass": 0.6}
                """).getAsJsonObject(), 16, tile(16));
        assertEquals(153, NetworkTestAccess.roundTrip(f.look()).glass());
    }
}
