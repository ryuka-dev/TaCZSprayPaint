package io.github.ryukadev.taczspray.net;

import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.CustomFinish;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Picture;
import io.github.ryukadev.taczspray.PictureParts;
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
}
