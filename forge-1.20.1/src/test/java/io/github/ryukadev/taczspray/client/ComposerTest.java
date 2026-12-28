package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.CustomFinish;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Picture;
import io.github.ryukadev.taczspray.Reactions;
import io.github.ryukadev.taczspray.client.perf.Meter;
import io.github.ryukadev.taczspray.region.LayoutKey;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Composing from a job alone, and what composing keeps being kept under all it depends on. */
class ComposerTest {
    private static final ResourceLocation GUN = ResourceLocation.tryBuild("tacz", "textures/gun/uv/g.png");

    /**
     * A texel file of one face lying flat, a model unit to a texel, its corner at the texture's top left; the texels
     * are given as {@code x, y, exposure} each.
     */
    private static SkinTexels flat(int width, int height, int... texels) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeBytes("DSK1");
        out.writeShort(3);
        out.writeShort(width);
        out.writeShort(height);
        out.writeByte(1);
        out.writeByte(0);
        out.writeFloat(1f);
        out.writeShort(1);
        out.writeInt(texels.length / 3);
        for (float f : new float[]{0, 2, 0, 4, 0, 0, 0, 0, 4, 0, 0, 4, 4}) {
            out.writeFloat(f);
        }
        out.writeByte(1);
        for (int k = 0; k < texels.length; k += 3) {
            out.writeShort(texels[k]);
            out.writeShort(texels[k + 1]);
            out.writeShort(0);
            out.writeShort(65535);
            out.writeByte(0);
            out.writeByte(texels[k + 2]);
        }
        return SkinTexels.read(new ByteArrayInputStream(bytes.toByteArray()));
    }

    private static SkinTexels gunTexels() throws IOException {
        return flat(16, 8, 0, 0, 200, 1, 0, 255, 2, 1, 90, 3, 2, 255, 1, 3, 120);
    }

    private static int[] gunTexture() {
        int[] argb = new int[16 * 8];
        for (int i = 0; i < argb.length; i++) {
            argb[i] = 0xFF000000 | (i * 37 & 0xFF) << 16 | (i * 11 & 0xFF) << 8 | (i * 5 & 0xFF);
        }
        return argb;
    }

    private static Composer.Source source(long generation) {
        return new Composer.Source("g_stripes", "stripes", Composer.Kind.PATTERN, null, generation, 0);
    }

    private static Composer.Description pattern(Composer.Source source) {
        int[] tile = new int[4 * 4];
        for (int i = 0; i < tile.length; i++) {
            tile[i] = i % 2 == 0 ? 0xFFC03020 : 0xFF2040A0;
        }
        return new Composer.Description(new Composer.Head(source, "g_shell", null, null), tile, 4, 0.25, 0.5,
                List.of(), false, FinishTexture.Material.PAINT, null, null, Layers.SOLID, List.of(), Reactions.NONE,
                List.of(), null, List.of());
    }

    private static Composer.Job job(Composer.Description d, RegionSource.Models models, double wear, boolean lod) {
        return job(d, models, wear, lod, false);
    }

    private static Composer.Job job(Composer.Description d, RegionSource.Models models, double wear, boolean lod,
                                    boolean maps) {
        Composer.Key key = new Composer.Key("g_stripes", "stripes", GUN, lod, Double.doubleToLongBits(wear), 3, 7,
                false, maps, false);
        return new Composer.Job(key, wear, d, models, 1, 0);
    }

    private static RegionSource.Models models(SkinTexels main, SkinTexels lod) {
        return new RegionSource.Models(main, lod, main, new LayoutKey.Keys("near", null), GUN.toString(), null);
    }

    /** Caches that hold the gun's texture already: composing then reads nothing of the game's. */
    private static ComposeCaches seeded() {
        ComposeCaches caches = new ComposeCaches();
        caches.at(1);
        caches.bases.put(GUN, Optional.of(new int[][]{gunTexture(), {16, 8}}));
        return caches;
    }

    private static CustomLook look() {
        return new CustomLook(CustomLook.PREFIX + "stripes", Map.of(), true, false, CustomLook.DEFAULT_PIXEL,
                List.of(), null, CustomFinish.SWATCH, new int[CustomFinish.SWATCH * CustomFinish.SWATCH]);
    }

    /** A picture with paint on it. */
    private static Picture painting() {
        int[] argb = new int[16 * 16];
        java.util.Arrays.fill(argb, 0xFF804020);
        return Picture.of("g", 16, 16, argb);
    }

    private static Composer.Source custom(CustomLook content) {
        return new Composer.Source("g_custom_stripes", "custom_stripes", Composer.Kind.CUSTOM, content, 0, 1);
    }

    private static Composer.Composed compose(Composer.Job job, ComposeCaches caches, Composer.Warnings said) {
        return Composer.compose(job, caches, said, seg -> {
        });
    }

    @Test
    void aTextureIsOfItsJobAloneWhateverWasComposedBefore() throws IOException {
        SkinTexels texels = gunTexels();
        RegionSource.Models models = models(texels, null);
        Composer.Description d = pattern(source(1));
        Composer.Warnings said = new Composer.Warnings();
        ComposeCaches caches = seeded();
        Composer.Composed first = compose(job(d, models, 0.3, false), caches, said);
        assertNotNull(first);
        assertNotNull(compose(job(d, models, 0.9, false), caches, said));
        Composer.Composed again = compose(job(d, models, 0.3, false), caches, said);
        Composer.Composed fresh = compose(job(d, models, 0.3, false), seeded(), said);
        assertArrayEquals(first.argb(), again.argb(), "the same after another was composed");
        assertArrayEquals(first.argb(), fresh.argb(), "the same with nothing kept from before");
        assertEquals(List.of(), said.take());
        assertEquals(16, first.width());
        assertEquals(8, first.height());
        assertSame(first.argb(), first.solid(), "nothing see-through: the solid layer is the texture");
        assertNull(first.over());
    }

    @Test
    void theGunsOwnSpecularMapComesWithTheTextureWhereOneIsWanted() throws IOException {
        RegionSource.Models models = models(gunTexels(), null);
        Composer.Description d = pattern(source(1));
        Composer.Warnings said = new Composer.Warnings();
        ComposeCaches caches = seeded();
        ResourceLocation map = FinishTexture.suffixed(GUN, "_s");
        int[][] own = {{0xFF112233, 0xFF445566}, {2, 1}};
        caches.speculars.put(map, Optional.of(own));
        assertNull(compose(job(d, models, 0.3, false), caches, said).ownMap(), "none wanted");
        Composer.Composed with = compose(job(d, models, 0.3, false, true), caches, said);
        assertSame(own, with.ownMap());
        int[] made = new int[with.width() * with.height()];
        with.specular((x, y, abgr) -> made[y * with.width() + x] = abgr);
        int paint = 0;
        for (int i = 0; i < made.length; i++) {
            // the paint's where it shows, the gun's own, stretched, elsewhere (red and blue swapped)
            int gun = i % 16 < 8 ? 0xFF332211 : 0xFF665544;
            assertEquals(with.showing().get(i) ? 0xFF000A59 : gun, made[i], "at " + i);
            paint += with.showing().get(i) ? 1 : 0;
        }
        assertTrue(paint > 0, "some of it is painted");
        caches.speculars.put(map, Optional.empty());
        Composer.Composed without = compose(job(d, models, 0.3, false, true), caches, said);
        assertNotNull(without, "a gun pack without one: the paint all the same");
        assertNull(without.ownMap());
        assertEquals(List.of(), said.take());
        caches.at(2);
        assertEquals(0, caches.speculars.size(), "dropped with the rest of the resources");
    }

    @Test
    void aModelTheRegionHasNoTexelsForIsNotComposedAndSaysSo() throws IOException {
        Composer.Description d = pattern(source(1));
        Composer.Warnings said = new Composer.Warnings();
        assertNull(compose(job(d, models(gunTexels(), null), 0.3, true), seeded(), said));
        List<Composer.Warnings.Said> told = said.take();
        assertEquals(1, told.size());
        assertEquals("g_stripes (lod)", told.get(0).what());
        assertEquals(List.of(), said.take(), "said once");
    }

    @Test
    void aGunTextureOfAnotherSizeIsNotComposed() throws IOException {
        Composer.Warnings said = new Composer.Warnings();
        SkinTexels wider = flat(32, 8, 0, 0, 200);
        assertNull(compose(job(pattern(source(1)), models(wider, null), 0.3, false), seeded(), said));
        assertTrue(said.take().get(0).why().contains("the finish was made for 32x8"));
    }

    @Test
    void whatIsKeptGoesWithItsGeneration() {
        ComposeCaches caches = seeded();
        caches.at(1);
        assertEquals(1, caches.bases.size(), "kept for the same generation");
        caches.at(2);
        assertEquals(0, caches.bases.size(), "dropped for another");
    }

    @Test
    void aFinishReadIsKeptForItsLookAsItWasOnly() {
        ComposeCaches caches = new ComposeCaches();
        Composer.Source s = source(0);
        ComposeCaches.Read read = caches.read(s);
        read.head = Optional.empty();
        assertSame(read, caches.read(new Composer.Source("g_stripes", "stripes", Composer.Kind.PATTERN, null, 0, 0)));
        assertNotSame(read, caches.read(new Composer.Source("g_stripes", "stripes", Composer.Kind.PATTERN, null, 0, 1)),
                "the look was forgotten since");
        CustomLook look = look();
        ComposeCaches.Read custom = caches.read(custom(look));
        assertSame(custom, caches.read(custom(look)), "the same content");
        assertNotSame(custom, caches.read(custom(look())), "another content of the same look");
    }

    @Test
    void aPictureCarriedToTheFarModelIsKeptForWhatItWasCarriedBetweenOnly() throws IOException {
        ComposeCaches caches = new ComposeCaches();
        Picture picture = painting();
        ComposeCaches.Unpacked unpacked = caches.unpacked("g_glass", picture);
        assertSame(unpacked, caches.unpacked("g_glass", picture), "the same picture: unpacked once");
        assertNotSame(unpacked, caches.unpacked("g_glass", painting()),
                "another picture of the same finish: unpacked again");
        unpacked = caches.unpacked("g_glass", picture);
        SkinTexels near = gunTexels();
        SkinTexels far = flat(16, 8, 0, 0, 200);
        Composer.Description d = pattern(source(0));
        SkinAlgo.Carried carried = new SkinAlgo.Carried(new int[0], new byte[0], null);
        assertNull(unpacked.carried(near, far, d, 2));
        unpacked.carry(near, far, d, 2, carried, null);
        assertSame(carried, unpacked.carried(near, far, d, 2));
        assertNull(unpacked.carried(gunTexels(), far, d, 2), "the region's near texels changed");
        assertNull(unpacked.carried(near, flat(16, 8, 0, 0, 200), d, 2), "its far texels changed");
        assertNull(unpacked.carried(near, far, pattern(source(0)), 2), "the finish was read again");
        assertNull(unpacked.carried(near, far, d, 1), "drawn up another number of times");
    }

    /** That a picture cannot be carried takes long to find out: once for its texels, not for each wear of the finish. */
    @Test
    void aPictureTooThickToCarryIsNotTriedAgainForTheSameTexels() throws IOException {
        ComposeCaches.Unpacked unpacked = new ComposeCaches().unpacked("g_glass", painting());
        SkinTexels near = gunTexels();
        SkinTexels far = flat(16, 8, 0, 0, 200);
        Composer.Description d = pattern(source(0));
        SkinAlgo.TooThick no = new SkinAlgo.TooThick();
        unpacked.carry(near, far, d, 1, null, no);
        assertSame(no, assertThrows(SkinAlgo.TooThick.class, () -> unpacked.carried(near, far, d, 1)));
        SkinTexels others = gunTexels();
        assertNull(unpacked.carried(others, far, d, 1), "other texels: tried");
        SkinAlgo.Carried carried = new SkinAlgo.Carried(new int[0], null, null);
        unpacked.carry(others, far, d, 1, carried, null);
        assertSame(carried, unpacked.carried(others, far, d, 1));
    }

    /** Carrying a picture is left off half way once it is not wanted, and nothing is taken from that. */
    @Test
    void aPictureNoLongerWantedIsCarriedAnotherTime() throws IOException {
        ComposeCaches caches = seeded();
        int[] argb = new int[32 * 16];
        java.util.Arrays.fill(argb, 0xFF804020);
        Picture picture = Picture.of("g", 32, 16, argb);
        ComposeCaches.Unpacked unpacked = caches.unpacked("g_glass", picture);
        SkinTexels near = gunTexels();
        SkinTexels far = flat(16, 8, 0, 0, 200, 1, 0, 200, 2, 0, 200);
        Composer.Job job = job(pattern(source(1)), models(near, far), 0, true);
        int[] asked = new int[1];
        Composer.Laps stops = new Composer.Laps() {
            @Override
            public void lap(Meter.Seg seg) {
            }

            @Override
            public void wanted() {
                if (++asked[0] == 2) {
                    throw Composer.Stop.NOW;
                }
            }
        };
        assertSame(Composer.Stop.NOW, assertThrows(Composer.Stop.class, () -> Composer.carried(caches, unpacked, job,
                stops, picture, far.expand(1), 1, 8, far)));
        assertNull(unpacked.carried(near, far, job.description(), 1), "neither carried nor found too thick");
        SkinAlgo.Carried carried = Composer.carried(caches, unpacked, job, seg -> {
        }, picture, far.expand(1), 1, 8, far);
        assertEquals(0xFF804020, carried.argb()[0]);
        assertSame(carried, unpacked.carried(near, far, job.description(), 1));
    }

    // ---- the second layer: which one shows on which model

    /** What the pictures below are painted in: each told from the others however dirty. */
    private static final int RED = 0xFFFF0000;
    private static final int GREEN = 0xFF00FF00;
    private static final int BLUE = 0xFF0000FF;
    private static final int YELLOW = 0xFFFFFF00;

    /** Painted all over in one colour, twice as fine as the made-up gun. */
    private static Picture all(int paint, boolean wears, int under) {
        int[] argb = new int[32 * 16];
        java.util.Arrays.fill(argb, paint);
        byte[] readiness = wears ? new byte[argb.length] : null;
        int[] second = under == 0 ? null : new int[argb.length];
        for (int i = 0; i < argb.length; i++) {
            if (wears) {
                readiness[i] = (byte) 255;
            }
            if (under != 0) {
                second[i] = under;
            }
        }
        return Picture.of("g", 32, 16, argb, readiness, null, null, null, null, second);
    }

    /** The far model of {@link #gunTexels}: each of its texels where one of the gun's is. */
    private static SkinTexels farTexels() throws IOException {
        return flat(16, 8, 0, 0, 200, 1, 0, 200, 2, 1, 200, 1, 3, 200);
    }

    private static Composer.Composed painted(Picture near, Picture far, SkinTexels main, double wear, boolean lod,
                                             boolean peeled) throws IOException {
        Composer.Description d = new Composer.Description(new Composer.Head(source(1), "g_shell", null, null), null, 0,
                0.25, 0.5, List.of(), false, FinishTexture.Material.PAINT, near, far, Layers.SOLID, List.of(),
                Reactions.NONE, List.of(), null, List.of());
        SkinTexels lodTexels = farTexels();
        Composer.Key key = new Composer.Key("g_custom_x", "custom_x", GUN, lod, Double.doubleToLongBits(wear), 3, 7,
                false, true, peeled);
        Composer.Job job = new Composer.Job(key, wear, d, models(main, lodTexels), 1, 0);
        int[] grey = new int[16 * 8];
        java.util.Arrays.fill(grey, 0xFF606060);
        ComposeCaches caches = new ComposeCaches();
        caches.at(1);
        return Composer.painted(job, lod ? far : null, caches, seg -> {
        }, lod ? lodTexels : main, grey, 16, 8, new int[][]{{0xFF112233}, {1, 1}});
    }

    /**
     * The one colour its painted texels show ({@link #RED} and so on, or 0 for the gun's grey), which are of the
     * finish's material exactly when that is not the gun's.
     */
    private static int shown(Composer.Composed made) {
        int[] map = new int[made.width() * made.height()];
        made.specular((x, y, abgr) -> map[y * made.width() + x] = abgr);
        Integer one = null;
        for (int k = 0; k < made.prepared().n; k++) {
            int at = made.prepared().at[k];
            int c = made.argb()[at];
            boolean grey = (c >> 16 & 0xFF) == (c & 0xFF) && (c >> 8 & 0xFF) == (c & 0xFF) && (c & 0xFF) != 0;
            int colour = grey ? 0 : 0xFF000000 | ((c >> 16 & 0xFF) != 0 ? 0xFF0000 : 0)
                    | ((c >> 8 & 0xFF) != 0 ? 0xFF00 : 0) | ((c & 0xFF) != 0 ? 0xFF : 0);
            assertEquals(colour != 0, made.showing().get(at), "the paint and its second layer are what shows of it");
            assertEquals(colour != 0 ? 0xFF000A59 : 0xFF332211, map[at], "its material under a shader pack");
            if (one == null) {
                one = colour;
            }
            assertEquals(one, colour, "one colour all over");
        }
        assertNotNull(one, "something is painted");
        return one;
    }

    @Test
    void theSecondLayerShowsOnAWornGunInTheFinishsMaterial() throws IOException {
        SkinTexels gun = gunTexels();
        Picture near = all(RED, true, GREEN);
        assertEquals(RED, shown(painted(near, null, gun, 0, false, false)));
        assertEquals(GREEN, shown(painted(near, null, gun, 1, false, false)));
        assertEquals(0, shown(painted(all(RED, true, 0), null, gun, 1, false, false)), "without one, the gun as it is");
        assertEquals(RED, shown(painted(all(RED, false, 0), null, gun, 1, false, false)), "nothing comes off");
        assertEquals(GREEN, shown(painted(near, null, gun, 0, false, true)), "peeled, however little worn");
    }

    @Test
    void theFarModelsSecondLayerIsOfThePictureItsMarksAreOf() throws IOException {
        SkinTexels gun = gunTexels();
        Picture near = all(RED, true, GREEN);
        Picture plain = all(RED, true, 0);
        // no picture of its own: marks and second layer are carried over
        assertEquals(RED, shown(painted(near, null, gun, 0, true, false)));
        assertEquals(GREEN, shown(painted(near, null, gun, 1, true, false)));
        assertEquals(0, shown(painted(plain, null, gun, 1, true, false)));
        // one without marks: they are carried over, and what is under the paint too unless it has its own
        assertEquals(BLUE, shown(painted(near, all(BLUE, false, 0), gun, 0, true, false)));
        assertEquals(GREEN, shown(painted(near, all(BLUE, false, 0), gun, 1, true, false)));
        assertEquals(YELLOW, shown(painted(near, all(BLUE, false, YELLOW), gun, 1, true, false)));
        assertEquals(YELLOW, shown(painted(plain, all(BLUE, false, YELLOW), gun, 1, true, false)));
        assertEquals(0, shown(painted(plain, all(BLUE, false, 0), gun, 1, true, false)));
        assertEquals(BLUE, shown(painted(all(RED, false, 0), all(BLUE, false, YELLOW), gun, 1, true, false)),
                "neither is marked: nothing comes off");
        // one with marks: its own second layer or none. Nothing is carried over: there is nothing here to carry from
        assertEquals(YELLOW, shown(painted(near, all(BLUE, true, YELLOW), null, 1, true, false)));
        assertEquals(0, shown(painted(near, all(BLUE, true, 0), null, 1, true, false)));
        assertEquals(YELLOW, shown(painted(near, all(BLUE, true, YELLOW), null, 0, true, true)), "peeled");
    }

    @Test
    void whatWasSaidIsTakenInOrderOnce() {
        Composer.Warnings said = new Composer.Warnings();
        said.report("a", "one");
        said.reportShape("b", "far", "two");
        said.reportMap(GUN, "three");
        List<Composer.Warnings.Said> told = said.take();
        assertEquals(3, told.size());
        assertEquals("a", told.get(0).what());
        assertEquals(Composer.About.TEXTURE, told.get(0).about());
        assertEquals(Composer.About.SHAPE, told.get(1).about());
        assertEquals(Composer.About.MAP, told.get(2).about());
        assertEquals("b", told.get(1).finish());
        assertEquals(List.of(), said.take());
    }
}
