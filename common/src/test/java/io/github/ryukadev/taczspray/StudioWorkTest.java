package io.github.ryukadev.taczspray;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StudioWorkTest {
    private static final String GEO = """
            {"format_version": "1.12.0", "minecraft:geometry": [{
              "description": {"identifier": "geometry.unknown", "texture_width": 256, "texture_height": 256},
              "bones": [{"name": "root", "pivot": [0, 0, 0]}]}]}
            """;
    private static final String GUN = "tacz:ak47";

    private long clock = 1_700_000_000_000L;

    private static Layouts layouts() throws IOException {
        return Layouts.load("1.2.0");
    }

    private static int[] ownTexture(int[] size) {
        int[] own = new int[size[0] * size[1]];
        for (int i = 0; i < own.length; i++) {
            // solid on the left, bare on the right, as a gun's texture has both
            own[i] = i % size[0] < size[0] / 2 ? 0xFF303840 + (i % 7) : 0;
        }
        return own;
    }

    private StudioWork start(Path dir, String name) throws IOException, StudioWork.Refused {
        Layouts layouts = layouts();
        int[] size = layouts.size(layouts.of(GUN));
        return StudioWork.start(dir.resolve("studio"), dir.resolve("finishes"), layouts, name, GUN, GEO,
                ownTexture(size), size[0], size[1]);
    }

    /** Saves the texture as an editor would, at a time of its own, so that the change is seen whatever the clock. */
    private void save(Path texture, BufferedImage image) throws IOException {
        ImageIO.write(image, "png", texture.toFile());
        clock += 5000;
        Files.setLastModifiedTime(texture, FileTime.fromMillis(clock));
    }

    /** Looks until the change has settled and been read. */
    private static StudioWork.Seen settle(StudioWork work) {
        StudioWork.Seen first = work.poll();
        return first != null ? first : work.poll();
    }

    private static String refusal(org.junit.jupiter.api.function.Executable run) {
        return assertThrows(StudioWork.Refused.class, run).note().key();
    }

    @Test
    void startingWritesAFolderTheEditorOpens(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path folder = dir.resolve("studio/dragon");
        assertEquals(folder.resolve("models/gun.geo.json"), work.model());
        assertEquals("geometry.gun", JsonParser.parseString(Files.readString(work.model())).getAsJsonObject()
                .getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonObject("description")
                .get("identifier").getAsString());
        BufferedImage texture = ImageIO.read(folder.resolve("textures/entity/gun.png").toFile());
        assertEquals(256, texture.getWidth());
        assertEquals(0xFF303840, texture.getRGB(0, 0));
        assertEquals(List.of("dragon"), StudioWork.names(dir.resolve("studio")));
        // nothing is a finish until something is painted
        assertNull(settle(work));
        assertNull(work.look());
        assertFalse(work.hasFinish());
        assertFalse(Files.exists(dir.resolve("finishes/dragon")));
    }

    @Test
    void whatIsPaintedBecomesAFinishAServerReads(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path texture = dir.resolve("studio/dragon/textures/entity/gun.png");
        BufferedImage image = ImageIO.read(texture.toFile());
        for (int x = 10; x < 20; x++) {
            image.setRGB(x, 5, 0xFFE02020);
        }
        save(texture, image);
        // the first look only notes the change; the next, finding it settled, reads it
        assertNull(work.poll());
        StudioWork.Seen seen = work.poll();
        assertNotNull(seen);
        assertTrue(seen.changed());
        assertNull(seen.problem());
        assertEquals(StudioWork.Note.of("taczspray.studio.updated", 10), seen.status());
        assertNotNull(work.look());
        assertEquals("custom_dragon", work.look().look());
        assertNull(work.poll());

        // the finish folder holds the paint alone, and reads as a server reads it
        assertTrue(work.hasFinish());
        List<CustomFinish> read = CustomFinish.readAll(dir.resolve("finishes"), layouts());
        assertEquals(1, read.size());
        Picture picture = read.get(0).look().picture();
        assertNotNull(picture);
        int[] paint = picture.argb();
        assertEquals(0xFFE02020, paint[5 * 256 + 12]);
        assertEquals(0, paint[5 * 256 + 30]);
        assertEquals(10, StudioFiles.painted(paint));
        assertEquals(java.util.Set.of(GUN), read.get(0).guns());

        // painting it back to the gun's own colours leaves nothing
        for (int x = 10; x < 20; x++) {
            image.setRGB(x, 5, 0xFF303840 + ((5 * 256 + x) % 7));
        }
        save(texture, image);
        StudioWork.Seen bare = settle(work);
        assertNotNull(bare);
        assertTrue(bare.changed());
        assertNull(work.look());
        // and nothing for a server to load: the paint written before is taken away, the player's finish.json stays
        assertFalse(work.hasFinish());
        assertFalse(Files.exists(dir.resolve("finishes/dragon/paint.png")));
        assertTrue(Files.exists(dir.resolve("finishes/dragon/finish.json")));
        assertEquals(List.of(), CustomFinish.readAll(dir.resolve("finishes"), layouts()));
    }

    @Test
    void aPaintingOpenedAgainWithItsPaintErasedLeavesNoFinish(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path texture = dir.resolve("studio/dragon/textures/entity/gun.png");
        BufferedImage own = ImageIO.read(texture.toFile());
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(12, 5, 0xFFE02020);
        save(texture, image);
        assertNotNull(settle(work));
        assertTrue(work.hasFinish());

        save(texture, own);
        StudioWork again = StudioWork.open(dir.resolve("studio"), dir.resolve("finishes"), layouts(), "dragon");
        StudioWork.Seen seen = settle(again);
        assertNotNull(seen);
        assertEquals(StudioWork.Note.of("taczspray.studio.bare"), seen.status());
        assertFalse(again.hasFinish());
    }

    @Test
    void aFinishFolderThatIsNotThePaintingsIsNeverWrittenOver(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "camo");
        Path texture = dir.resolve("studio/camo/textures/entity/gun.png");
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(12, 5, 0xFFE02020);
        save(texture, image);
        assertNotNull(settle(work));
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        Path json = finishes.resolve("camo/finish.json");
        Path paint = finishes.resolve("camo/paint.png");

        // someone else's finish of that name put in its place: a pattern, or a painting for another gun
        byte[] theirs = {1, 2, 3};
        Files.write(paint, theirs);
        for (String other : new String[]{"{\"v\": 1, \"grade\": 3}",
                "{\"v\": 1, \"grade\": 3, \"gun\": \"tacz:m4a1\", \"layout\": \"ak47_full_12\"}",
                "{\"v\": 1, \"grade\": 3, \"gun\": \"tacz:ak47\", \"layout\": \"ak47_full_10\"}"}) {
            Files.writeString(json, other);
            assertEquals("taczspray.studio.other_finish", refusal(() -> StudioWork.open(studio, finishes, layouts(),
                    "camo")), other);
        }
        assertArrayEquals(theirs, Files.readAllBytes(paint));

        // the painting's own, even with a mistake made editing it, is gone on with
        Files.writeString(json, "{\"v\": 1, \"grade\": 3, \"gun\": \"tacz:ak47\", \"layout\": \"ak47_full_12\", }");
        assertNotNull(StudioWork.open(studio, finishes, layouts(), "camo"));
        Files.writeString(json, "{\"v\": 1, \"name\": \"Camo\", \"grade\": 3, \"gun\": \"tacz:ak47\", "
                + "\"layout\": \"ak47_full_12\"}");
        StudioWork again = StudioWork.open(studio, finishes, layouts(), "camo");
        assertNotNull(settle(again));
        assertEquals("Camo", again.look().name("en_us"));
    }

    @Test
    void aTextureTooLargeOrTooDetailedIsSaidAndThePaintingStaysAsItWas(@TempDir Path dir) throws Exception {
        Layouts layouts = layouts();
        String gun = "tacz:aa12";
        int[] size = layouts.size(layouts.of(gun));
        assertEquals(512, size[0], "a gun whose texture cannot be made four times finer");
        StudioWork work = StudioWork.start(dir.resolve("studio"), dir.resolve("finishes"), layouts, "big", gun, GEO,
                ownTexture(size), size[0], size[1]);
        Path texture = dir.resolve("studio/big/textures/entity/gun.png");
        save(texture, new BufferedImage(2048, 2048, BufferedImage.TYPE_INT_ARGB));
        StudioWork.Seen seen = settle(work);
        assertNotNull(seen);
        assertEquals(StudioWork.Note.of("taczspray.studio.too_large", 2048, 2048, 1024), seen.problem());

        // noise all over at twice the size packs to more than a picture may
        BufferedImage noise = new BufferedImage(1024, 1024, BufferedImage.TYPE_INT_ARGB);
        java.util.Random random = new java.util.Random(1);
        for (int y = 0; y < 1024; y++) {
            for (int x = 0; x < 1024; x++) {
                noise.setRGB(x, y, 0xFF000000 | random.nextInt(0x1000000));
            }
        }
        save(texture, noise);
        seen = settle(work);
        assertNotNull(seen);
        assertFalse(seen.changed());
        assertEquals(StudioWork.Note.of("taczspray.studio.too_detailed"), seen.problem());
        assertFalse(work.hasFinish());
        assertNull(work.look());
    }

    @Test
    void aFinishJsonThatIsNotTextIsSaidAndThePaintingShown(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path texture = dir.resolve("studio/dragon/textures/entity/gun.png");
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(12, 5, 0xFFE02020);
        save(texture, image);
        assertNotNull(settle(work));
        Path json = dir.resolve("finishes/dragon/finish.json");
        Files.write(json, new byte[]{(byte) 0xFF, (byte) 0xFE, '{', 0, '}', 0});
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock += 5000));
        StudioWork.Seen seen = settle(work);
        assertNotNull(seen);
        assertEquals("taczspray.studio.bad_finish", seen.problem().key());
        assertNotNull(work.look());
        assertTrue(work.hasFinish());
    }

    @Test
    void whatAFailedStartWroteIsTakenBack(@TempDir Path dir) throws Exception {
        Path work = dir.resolve("studio/dragon");
        for (String file : new String[]{"models/gun.geo.json", "textures/entity/gun.png", "original.png"}) {
            Files.createDirectories(work.resolve(file).getParent());
            Files.writeString(work.resolve(file), "x");
        }
        StudioWork.discard(work);
        assertFalse(Files.exists(work));

        // never more than it wrote
        Files.createDirectories(work.resolve("models"));
        Files.writeString(work.resolve("models/gun.geo.json"), "x");
        Files.writeString(work.resolve("models/notes.txt"), "mine");
        StudioWork.discard(work);
        assertFalse(Files.exists(work.resolve("models/gun.geo.json")));
        assertEquals("mine", Files.readString(work.resolve("models/notes.txt")));
    }

    @Test
    void theFinishJsonIsThePlayersToEdit(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path texture = dir.resolve("studio/dragon/textures/entity/gun.png");
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(3, 3, 0xFFFFFFFF);
        save(texture, image);
        assertNotNull(settle(work));
        Path json = dir.resolve("finishes/dragon/finish.json");
        Files.writeString(json, """
                {"v": 1, "name": "Red Dragon", "grade": 4, "gun": "tacz:ak47", "layout": "ak47_full_12"}
                """);
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock += 5000));
        StudioWork.Seen seen = settle(work);
        assertNotNull(seen);
        assertNull(seen.problem());
        assertEquals("Red Dragon", work.look().name("en_us"));

        // a mistake in it is said, and the painting is shown all the same; the file is left as the player wrote it
        Files.writeString(json, "{\"v\": 1, \"grade\": 9}");
        Files.setLastModifiedTime(json, FileTime.fromMillis(clock += 5000));
        seen = settle(work);
        assertNotNull(seen);
        assertEquals("taczspray.studio.bad_finish", seen.problem().key());
        assertNotNull(work.look());
        assertEquals("{\"v\": 1, \"grade\": 9}", Files.readString(json));
    }

    @Test
    void aPaintingGoesOnWhereItWasLeft(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path texture = dir.resolve("studio/dragon/textures/entity/gun.png");
        BufferedImage image = ImageIO.read(texture.toFile());
        image.setRGB(200, 100, 0xFF00C000);
        save(texture, image);
        assertNotNull(settle(work));

        StudioWork again = StudioWork.open(dir.resolve("studio"), dir.resolve("finishes"), layouts(), "dragon");
        assertEquals(GUN, again.gun());
        StudioWork.Seen seen = settle(again);
        assertNotNull(seen);
        assertEquals(StudioWork.Note.of("taczspray.studio.updated", 1), seen.status());
        // paint where the gun's texture is bare is paint too
        assertEquals(0xFF00C000, again.look().picture().argb()[100 * 256 + 200]);
    }

    @Test
    void aTextureOfAnotherSizeIsSaidAndNothingIsWritten(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path texture = dir.resolve("studio/dragon/textures/entity/gun.png");
        save(texture, new BufferedImage(300, 300, BufferedImage.TYPE_INT_ARGB));
        StudioWork.Seen seen = settle(work);
        assertNotNull(seen);
        assertFalse(seen.changed());
        assertEquals(StudioWork.Note.of("taczspray.studio.bad_size", 300, 300, 256, 256), seen.problem());
        assertFalse(work.hasFinish());
    }

    @Test
    void aTextureEnlargedWithoutScalingIsSaidAndNotReadAsPaint(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path texture = dir.resolve("studio/dragon/textures/entity/gun.png");
        BufferedImage own = ImageIO.read(texture.toFile());
        // twice the size with the gun's texture left in the corner, as an editor's resize does when it does not scale
        BufferedImage padded = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
        padded.getGraphics().drawImage(own, 0, 0, null);
        padded.setRGB(3, 3, 0xFFFF0000);
        save(texture, padded);
        StudioWork.Seen seen = settle(work);
        assertNotNull(seen);
        assertFalse(seen.changed());
        assertEquals(StudioWork.Note.of("taczspray.studio.not_scaled"), seen.problem());
        assertFalse(work.hasFinish());

        // scaled, it is the same gun twice as fine, and only what was painted is paint
        BufferedImage scaled = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 512; y++) {
            for (int x = 0; x < 512; x++) {
                scaled.setRGB(x, y, own.getRGB(x / 2, y / 2));
            }
        }
        scaled.setRGB(3, 3, 0xFFFF0000);
        save(texture, scaled);
        seen = settle(work);
        assertNotNull(seen);
        assertNull(seen.problem());
        assertEquals(StudioWork.Note.of("taczspray.studio.updated", 1), seen.status());
    }

    @Test
    void whatCannotBeAPaintingIsRefused(@TempDir Path dir) throws Exception {
        Layouts layouts = layouts();
        Path studio = dir.resolve("studio");
        Path finishes = dir.resolve("finishes");
        int[] size = layouts.size(layouts.of(GUN));
        int[] own = ownTexture(size);
        assertEquals("taczspray.studio.bad_name", refusal(() -> StudioWork.start(studio, finishes, layouts,
                "Bad Name", GUN, GEO, own, size[0], size[1])));
        assertEquals("taczspray.studio.unsupported", refusal(() -> StudioWork.start(studio, finishes, layouts,
                "dragon", "other:gun", GEO, own, size[0], size[1])));
        // a resource pack's texture of another size is not the one the finishes are made for
        assertEquals("taczspray.studio.other_texture", refusal(() -> StudioWork.start(studio, finishes, layouts,
                "dragon", GUN, GEO, new int[64 * 64], 64, 64)));
        assertEquals("taczspray.studio.failed", refusal(() -> StudioWork.start(studio, finishes, layouts,
                "dragon", GUN, "{}", own, size[0], size[1])));
        // a model that is JSON but no model is said too, not thrown
        for (String odd : new String[]{"{\"minecraft:geometry\": [{\"description\": 5, \"bones\": []}]}",
                "{\"minecraft:geometry\": [{\"description\": {}, \"bones\": [5]}]}", "[]"}) {
            assertEquals("taczspray.studio.failed", refusal(() -> StudioWork.start(studio, finishes, layouts,
                    "dragon", GUN, odd, own, size[0], size[1])), odd);
        }
        // a start that failed leaves the name free
        assertFalse(Files.exists(studio.resolve("dragon")));
        // a folder of that name that is no painting is not written into; an empty one is taken over
        Files.createDirectories(studio.resolve("notes"));
        Files.writeString(studio.resolve("notes/todo.txt"), "mine");
        assertEquals("taczspray.studio.failed", refusal(() -> StudioWork.start(studio, finishes, layouts,
                "notes", GUN, GEO, own, size[0], size[1])));
        Files.createDirectories(studio.resolve("empty"));
        assertNotNull(StudioWork.start(studio, finishes, layouts, "empty", GUN, GEO, own, size[0], size[1]));
        // a finish folder made some other way is never painted into
        Files.createDirectories(finishes.resolve("stripes"));
        assertEquals("taczspray.studio.taken", refusal(() -> StudioWork.start(studio, finishes, layouts,
                "stripes", GUN, GEO, own, size[0], size[1])));

        start(dir, "dragon");
        assertEquals("taczspray.studio.exists", refusal(() -> start(dir, "dragon")));
        assertEquals("taczspray.studio.no_such", refusal(() -> StudioWork.open(studio, finishes, layouts, "wolf")));
        assertEquals("taczspray.studio.no_such", refusal(() -> StudioWork.open(studio, finishes, layouts, "../x")));
        // another TaCZ release lays this gun's texture out differently
        assertEquals("taczspray.studio.other_layout", refusal(() -> StudioWork.open(studio, finishes,
                Layouts.load("1.1.8"), "dragon")));
    }

    @Test
    void marksOfWhereThePaintComesOffGoWithTheFinish(@TempDir Path dir) throws Exception {
        StudioWork work = start(dir, "dragon");
        Path texture = dir.resolve("studio/dragon/" + StudioFiles.TEXTURE);
        Path wear = dir.resolve("studio/dragon/" + StudioFiles.WEAR);
        // a painting starts with nothing marked: a dim copy of the gun, there to be opened and marked on
        BufferedImage marks = ImageIO.read(wear.toFile());
        assertEquals(256, marks.getWidth());
        int ground = marks.getRGB(12, 5);
        assertEquals(0xFF, ground >>> 24);
        assertTrue((ground & 0xFF) > ((ground >> 16) & 0xFF), "bluer than it is red: never a grey");
        assertEquals(0, marks.getRGB(200, 5) >>> 24);
        BufferedImage image = ImageIO.read(texture.toFile());
        for (int x = 10; x < 20; x++) {
            image.setRGB(x, 5, 0xFFE02020);
        }
        save(texture, image);
        assertNotNull(settle(work));
        assertNull(work.look().picture().pixels().readiness());
        assertFalse(Files.exists(dir.resolve("finishes/dragon/wear.png")));

        // marking is a change of its own: the finish is read again, and the marks are a server's to load
        int[] under = marks.getRGB(10, 5, 5, 1, null, 0, 5);
        for (int x = 10; x < 15; x++) {
            marks.setRGB(x, 5, 0xFFFFFFFF);
        }
        save(wear, marks);
        StudioWork.Seen seen = settle(work);
        assertNotNull(seen);
        assertTrue(seen.changed());
        assertNull(seen.problem());
        byte[] readiness = work.look().picture().pixels().readiness();
        assertNotNull(readiness);
        assertEquals(255, readiness[5 * 256 + 12] & 0xFF);
        assertEquals(0, readiness[5 * 256 + 17]);
        byte[] served = CustomFinish.readAll(dir.resolve("finishes"), layouts()).get(0).look().picture().pixels()
                .readiness();
        assertArrayEquals(readiness, served);
        // what a server is handed is the marks alone, none of the gun
        BufferedImage handed = ImageIO.read(dir.resolve("finishes/dragon/wear.png").toFile());
        assertEquals(0xFFFFFFFF, handed.getRGB(12, 5));
        assertEquals(0, handed.getRGB(40, 5) >>> 24);

        // marks of another shape are told, and the finish stays as it was
        save(wear, new BufferedImage(100, 60, BufferedImage.TYPE_INT_ARGB));
        StudioWork.Seen bad = settle(work);
        assertNotNull(bad);
        assertFalse(bad.changed());
        assertNotNull(bad.problem());
        assertNotNull(work.look().picture().pixels().readiness());

        // back as it began, the marks leave the finish folder too
        save(wear, ImageIO.read(dir.resolve("studio/dragon/original.png").toFile()));
        assertNotNull(settle(work));
        assertNotNull(work.look().picture().pixels().readiness(), "the gun's own texture is not the ground");
        marks.setRGB(10, 5, 5, 1, under, 0, 5);
        save(wear, marks);
        assertNotNull(settle(work));
        assertNull(work.look().picture().pixels().readiness());
        assertFalse(Files.exists(dir.resolve("finishes/dragon/wear.png")));
        assertTrue(work.hasFinish());
    }
}
