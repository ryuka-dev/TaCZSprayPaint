package io.github.ryukadev.taczspray.net;

import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.CustomFinish;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Moment;
import io.github.ryukadev.taczspray.Picture;
import io.github.ryukadev.taczspray.PictureParts;
import io.github.ryukadev.taczspray.Shape;
import io.github.ryukadev.taczspray.ShapeModel;
import io.github.ryukadev.taczspray.Tiling;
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

    /** That there is a second layer is said apart from the pictures' data, which does not read without knowing it. */
    @Test
    void theSecondLayersOfBothPicturesAreSentWithAPaintedFinish() {
        int[] argb = new int[256 * 256];
        java.util.Arrays.fill(argb, 0xFF4060A0);
        byte[] marks = new byte[argb.length];
        java.util.Arrays.fill(marks, 0, 500, (byte) 90);
        int[] under = new int[argb.length];
        java.util.Arrays.fill(under, 0, 400, 0xFFD0A030);
        int[] farArgb = new int[128 * 128];
        java.util.Arrays.fill(farArgb, 0xFF20A090);
        int[] farUnder = new int[farArgb.length];
        java.util.Arrays.fill(farUnder, 100, 130, 0xFF30C0D0);
        for (int which = 1; which < 4; which++) {
            boolean near = (which & 1) != 0;
            boolean far = (which & 2) != 0;
            CustomFinish f = CustomFinish.parse("worn", JsonParser.parseString("""
                    {"v": 1, "grade": 5, "gun": "tacz:ak47", "layout": "ak47_full_12"}
                    """).getAsJsonObject(), 16, tile(16), Picture.of("ak47_full_12", 256, 256, argb, marks, null, null,
                    null, null, near ? under : null), Picture.of("ak47_full_12", 128, 128, farArgb, null, null, null,
                    null, null, far ? farUnder : null));
            CustomLook back = NetworkTestAccess.roundTripPainted(f.look());
            assertEquals(near, back.picture().under());
            assertEquals(far, back.far().under());
            assertArrayEquals(near ? under : null, back.picture().pixels().under());
            assertArrayEquals(far ? farUnder : null, back.far().pixels().under());
            assertArrayEquals(marks, back.picture().pixels().readiness());
        }
    }

    @Test
    void thePaperAPaintingWasPaintedOnIsSentWithIt() {
        int[] argb = new int[256 * 256];
        java.util.Arrays.fill(argb, 0, 300, 0xFF4060A0);
        int[] farArgb = new int[128 * 128];
        java.util.Arrays.fill(farArgb, 0xFF20A090);
        String near = "a".repeat(64);
        String farPaper = "b".repeat(64);
        Picture picture = Picture.of("ak47_full_12", 256, 256, argb).onPaper(near);
        Picture far = Picture.of("ak47_full_12", 128, 128, farArgb).onPaper(farPaper);
        CustomFinish f = CustomFinish.parse("paper", JsonParser.parseString("""
                {"v": 1, "grade": 5, "gun": "tacz:ak47", "layout": "ak47_full_12"}
                """).getAsJsonObject(), 16, tile(16), picture, far);
        CustomLook back = NetworkTestAccess.roundTripPainted(f.look());
        assertEquals(near, back.picture().paper());
        assertEquals(farPaper, back.far().paper());
        // and none is none
        CustomFinish none = CustomFinish.parse("plain", JsonParser.parseString("""
                {"v": 1, "grade": 5, "gun": "tacz:ak47", "layout": "ak47_full_12"}
                """).getAsJsonObject(), 16, tile(16), Picture.of("ak47_full_12", 256, 256, argb));
        assertEquals(null, NetworkTestAccess.roundTripPainted(none.look()).picture().paper());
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
    void theTilesAndTheirOwnFramesAreSentWithAPaintedFinish() {
        int[] argb = new int[256 * 256];
        byte[] which = new byte[argb.length];
        byte[] shade = new byte[argb.length];
        for (int i = 0; i < 600; i++) {
            argb[i] = 0xFF4060A0;
            which[i] = (byte) (i < 300 ? 1 : 2);
            shade[i] = (byte) (100 + i % 100);
        }
        Picture picture = Picture.of("ak47_full_12", 256, 256, argb, null, null, null, which, shade);
        int[] frames = new int[8 * 8 * 4];
        java.util.Random random = new java.util.Random(5);
        for (int i = 0; i < frames.length; i++) {
            frames[i] = random.nextInt();
        }
        Tiling.Strip strip = Tiling.Strip.of(8, 8, 4, 3, true, new int[]{3, 1, 2}, new int[]{3, 10, 3}, frames);
        CustomFinish f = CustomFinish.parse("xp", JsonParser.parseString("""
                {"v": 1, "grade": 5, "gun": "tacz:ak47", "layout": "ak47_full_12",
                 "tiles": [{"marks": "lava.png", "texture": "minecraft:block/lava_still", "scale": 0.5},
                           {"marks": "xp.png", "texture": "flow.png", "colours": ["#103010", "#40C040", "#C0FFC0"],
                            "animation": {"frametime": 3, "interpolate": true,
                                          "frames": [3, {"index": 1, "time": 10}, 2]}}]}
                """).getAsJsonObject(), 16, tile(16), picture, null, null,
                new Tiling.Folder(2, java.util.Arrays.asList(null, strip)));
        CustomLook back = NetworkTestAccess.roundTripPainted(f.look());
        assertEquals(f.look().tilings(), back.tilings());
        assertEquals(2, back.tilings().get(0).quarters());
        assertArrayEquals(frames, back.tilings().get(1).strip().argb());
        assertArrayEquals(which, back.picture().pixels().tiling());
        assertArrayEquals(shade, back.picture().pixels().shade());
    }

    @Test
    void theShapesAndTheirOwnFramesAreSentWithAPaintedFinish() {
        int[] argb = new int[256 * 256];
        java.util.Arrays.fill(argb, 0, 600, 0xFF4060A0);
        Picture picture = Picture.of("ak47_full_12", 256, 256, argb);
        int[] frames = new int[16 * 16 * 3];
        java.util.Random random = new java.util.Random(7);
        for (int i = 0; i < frames.length; i++) {
            frames[i] = random.nextInt();
        }
        Tiling.Strip strip = Tiling.Strip.of(16, 16, 3, 2, false, new int[0], new int[0], frames);
        java.util.Map<String, ShapeModel.Group> groups = ShapeModel.read("""
                {"minecraft:geometry": [{"bones": [
                  {"name": "shape_xp", "parent": "Mag", "cubes": [
                    {"origin": [-0.8, 8.9, -1.3], "size": [1.6, 0.7, 10.4], "inflate": -0.05},
                    {"origin": [-0.5, 9.7, -1.3], "size": [0.2, 0.1, 11], "pivot": [-0.06, 8.1, 5.4],
                     "rotation": [0, 0, 45]}]},
                  {"name": "shape_lava", "parent": "octagon2", "cubes": [
                    {"origin": [-1, 8, 7], "size": [2, 2, 2]}]}]}]}
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        CustomFinish f = CustomFinish.parse("xp", JsonParser.parseString("""
                {"v": 1, "grade": 5, "gun": "tacz:p90", "layout": "ak47_full_12",
                 "shapes": {"shape_xp": {"texture": "flow.png", "colours": ["#103010", "#80FF80"], "light": 15,
                                         "animation": {"frametime": 2}},
                            "shape_lava": {"texture": "minecraft:block/lava_still", "scale": 0.5}}}
                """).getAsJsonObject(), 16, tile(16), picture, null, null, null,
                new Shape.Folder(groups, java.util.Map.of("flow.png", strip)));
        CustomLook back = NetworkTestAccess.roundTripPainted(f.look());
        assertEquals(f.look().shapes(), back.shapes());
        assertEquals(2, back.shapes().size());
        assertEquals(45, back.shapes().get(0).cubes().get(1).rz());
        assertEquals("octagon2", back.shapes().get(1).bone());
        assertEquals(2, back.shapes().get(1).quarters());
        assertArrayEquals(frames, back.shapes().get(0).strip().argb());
    }

    /**
     * A pattern's message with a shape, before its tiles, as a server that is not this mod's might write it: of this
     * name, on this bone, of this many cubes whose first number is this, and this light.
     */
    private static String forgedShape(int count, String name, String bone, int cubes, float first, int light) {
        CustomFinish f = CustomFinish.parse("ice", JsonParser.parseString("""
                {"v": 1, "grade": 3}
                """).getAsJsonObject(), 16, tile(16));
        io.netty.buffer.ByteBuf bytes = io.netty.buffer.Unpooled.buffer();
        net.minecraft.network.FriendlyByteBuf buf = new net.minecraft.network.FriendlyByteBuf(bytes);
        CustomLookMessage.of(f.look()).encode(buf);
        // no shapes and no tiles: the last two bytes
        assertEquals(0, buf.getByte(buf.writerIndex() - 2));
        buf.writerIndex(buf.writerIndex() - 2);
        buf.writeByte(count);
        buf.writeUtf(name);
        buf.writeUtf(bone);
        buf.writeByte(cubes);
        for (int c = 0; c < cubes; c++) {
            float[] cube = {first, 0, 0, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0};
            for (float v : cube) {
                buf.writeFloat(v);
            }
        }
        buf.writeUtf("minecraft:block/lava_still");
        buf.writeByte(0);
        buf.writeByte(4);
        buf.writeByte(light);
        buf.writeBoolean(false);
        buf.writeByte(0);
        // refused as a finish's own file would be, or as a name longer than any is
        return org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                () -> CustomLookMessage.decode(buf)).getMessage();
    }

    @Test
    void shapesNoFinishCouldHaveAreRefusedAsTheyAreRead() {
        assertEquals("bad shape count 5", forgedShape(5, "shape_xp", "Mag", 1, 0, 0));
        assertEquals("bad cube count 0", forgedShape(1, "shape_xp", "Mag", 0, 0, 0));
        assertEquals("bad cube count 17", forgedShape(1, "shape_xp", "Mag", 17, 0, 0));
        assertEquals("a cube's numbers are all numbers, and finite",
                forgedShape(1, "shape_xp", "Mag", 1, Float.NaN, 0));
        assertTrue(forgedShape(1, "shape_xp", "Mag", 1, 1e9f, 0).contains("from the model's origin"));
        assertEquals("bad shape name shape_XP", forgedShape(1, "shape_XP", "Mag", 1, 0, 0));
        assertTrue(forgedShape(1, "shape_xp", "shape_other", 1, 0, 0).contains("cubes only"));
        assertEquals("\"light\" is 0 to 15", forgedShape(1, "shape_xp", "Mag", 1, 0, 16));
        // a name longer than any shape's is not read at all
        String tooLong = forgedShape(1, "shape_" + "x".repeat(40), "Mag", 1, 0, 0);
        assertTrue(tooLong.contains(String.valueOf(Shape.MAX_NAME)), tooLong);
    }

    @Test
    void moreTilesThanAFinishMayHaveAreRefusedBeforeAnyIsRead() {
        CustomFinish f = CustomFinish.parse("ice", JsonParser.parseString("""
                {"v": 1, "grade": 3}
                """).getAsJsonObject(), 16, tile(16));
        io.netty.buffer.ByteBuf bytes = io.netty.buffer.Unpooled.buffer();
        net.minecraft.network.FriendlyByteBuf buf = new net.minecraft.network.FriendlyByteBuf(bytes);
        CustomLookMessage.of(f.look()).encode(buf);
        // the tiles are the last thing: a count of none
        assertEquals(0, buf.getByte(buf.writerIndex() - 1));
        buf.setByte(buf.writerIndex() - 1, Tiling.MAX + 1);
        IllegalArgumentException e = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> CustomLookMessage.decode(buf));
        assertEquals("bad tile count " + (Tiling.MAX + 1), e.getMessage());
    }

    /**
     * A pattern's message with its tiles, the last thing in it, as a server that is not this mod's might write them:
     * one tile of a picture of its own, with this many colours, steps, quarters and bytes of frames.
     */
    private static String forged(int colours, int steps, int quarters, int size) {
        CustomFinish f = CustomFinish.parse("ice", JsonParser.parseString("""
                {"v": 1, "grade": 3}
                """).getAsJsonObject(), 16, tile(16));
        io.netty.buffer.ByteBuf bytes = io.netty.buffer.Unpooled.buffer();
        net.minecraft.network.FriendlyByteBuf buf = new net.minecraft.network.FriendlyByteBuf(bytes);
        CustomLookMessage.of(f.look()).encode(buf);
        buf.writerIndex(buf.writerIndex() - 1);
        buf.writeByte(1);
        buf.writeUtf("xp.png");
        buf.writeUtf("flow.png");
        buf.writeByte(colours);
        for (int i = 0; i < colours; i++) {
            buf.writeMedium(0x808080);
        }
        buf.writeByte(quarters);
        buf.writeBoolean(true);
        buf.writeVarInt(8);
        buf.writeVarInt(8);
        buf.writeVarInt(2);
        buf.writeVarInt(1);
        buf.writeBoolean(false);
        buf.writeVarInt(steps);
        for (int i = 0; i < steps; i++) {
            buf.writeVarInt(i % 2);
            buf.writeVarInt(1);
        }
        buf.writeVarInt(size);
        return org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> CustomLookMessage.decode(buf)).getMessage();
    }

    @Test
    void tilesNoFinishCouldHaveAreRefusedAsTheyAreRead() {
        assertEquals("bad colour count 1", forged(1, 2, 4, 100));
        assertEquals("bad colour count 17", forged(17, 2, 4, 100));
        assertEquals("bad step count 129", forged(2, 129, 4, 100));
        assertEquals("bad scale of 3 quarters", forged(2, 2, 3, 100));
        assertEquals("bad frames of " + (Tiling.Strip.MAX_PACKED + 1) + " bytes",
                forged(2, 2, 4, Tiling.Strip.MAX_PACKED + 1));
    }

    @Test
    void aPatternsGlassIsSentWithIt() {
        CustomFinish f = CustomFinish.parse("ice", JsonParser.parseString("""
                {"v": 1, "grade": 3, "glass": 0.6}
                """).getAsJsonObject(), 16, tile(16));
        assertEquals(153, NetworkTestAccess.roundTrip(f.look()).glass());
    }
}
