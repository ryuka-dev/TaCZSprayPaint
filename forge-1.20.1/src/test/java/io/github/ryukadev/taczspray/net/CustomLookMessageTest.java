package io.github.ryukadev.taczspray.net;

import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.CustomFinish;
import io.github.ryukadev.taczspray.CustomLook;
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
}
