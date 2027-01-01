package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Joining the texels of parts a gun shows only at times onto the gun's own. */
class SkinTexelsTest {
    /**
     * A texel file of one face lying flat at height {@code y}, a model unit to a texel, its corner at the texture's
     * {@code (u, v)}; the texels are given as {@code x, y, exposure} each.
     */
    private static SkinTexels flat(int width, int height, int scale, float y, int u, int v, int... texels)
            throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeBytes("DSK1");
        out.writeShort(3);
        out.writeShort(width);
        out.writeShort(height);
        out.writeByte(scale);
        out.writeByte(0);
        out.writeFloat(1f);
        out.writeShort(1);
        out.writeInt(texels.length / 3);
        // corner, the edge along u, the edge along v, then where it lies on the texture
        for (float f : new float[]{0, y, 0, 4, 0, 0, 0, 0, 4, u, v, u + 4, v + 4}) {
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

    @Test
    void moreTexelsAreJoinedOnAfterTheGunsOwn() throws IOException {
        SkinTexels gun = flat(16, 8, 1, 2f, 0, 0, 0, 0, 10, 1, 0, 200, 2, 1, 90);
        SkinTexels magazines = flat(16, 8, 1, -6f, 8, 0, 8, 0, 255, 9, 1, 40);
        SkinTexels both = gun.with(magazines);
        assertEquals(5, both.count);
        assertEquals(3, both.standing);
        assertEquals(3, gun.standing);
        SkinTexels.Samples samples = both.expand();
        assertEquals(5, samples.count);
        assertEquals(3, samples.standing);
        // the gun's own come first and as they were; the joined ones lie on their own face
        assertEquals(2.0, samples.pos(0, 1));
        assertEquals(-6.0, samples.pos(3, 1));
        assertEquals(0.5, samples.pos(3, 0));
        assertEquals(1.5, samples.pos(4, 0));
        assertEquals(8, samples.at[3]);
        assertEquals(16 + 9, samples.at[4]);
        assertEquals(255, samples.exposure[3]);
    }

    @Test
    void aPlaceBothNameStaysTheGunsOwn() throws IOException {
        SkinTexels gun = flat(16, 8, 1, 2f, 0, 0, 0, 0, 10, 1, 0, 200);
        SkinTexels magazines = flat(16, 8, 1, -6f, 0, 0, 1, 0, 77, 3, 0, 40);
        SkinTexels both = gun.with(magazines);
        assertEquals(3, both.count);
        SkinTexels.Samples samples = both.expand();
        assertEquals(200, samples.exposure[1]);
        assertEquals(2.0, samples.pos(1, 1));
        assertEquals(3, samples.at[2]);
        assertEquals(-6.0, samples.pos(2, 1));
    }

    @Test
    void texelsOfAnotherTextureOrFinenessDoNotJoin() throws IOException {
        SkinTexels gun = flat(16, 8, 2, 2f, 0, 0, 0, 0, 10);
        assertThrows(IllegalArgumentException.class, () -> gun.with(flat(16, 16, 2, 0f, 0, 0, 1, 0, 10)));
        assertThrows(IllegalArgumentException.class, () -> gun.with(flat(16, 8, 1, 0f, 0, 0, 1, 0, 10)));
    }

    @Test
    void theGunAsItStandsIsHadBackFromTheJoinedTexels() throws IOException {
        SkinTexels gun = flat(16, 8, 2, 2f, 0, 0, 0, 0, 10, 1, 0, 200, 2, 1, 90);
        assertSame(gun, gun.standingAlone());
        SkinTexels both = gun.with(flat(16, 8, 2, -6f, 8, 0, 8, 0, 255, 9, 1, 40));
        SkinTexels alone = both.standingAlone();
        assertEquals(3, alone.count);
        assertEquals(3, alone.standing);
        assertSamples(gun.expand(), alone.expand());
        assertSamples(gun.expand(3), alone.expand(3));
        // in the same arrays, which count once
        assertEquals(0, alone.heapBytes());
        assertTrue(both.heapBytes() > gun.heapBytes());
        // and may be joined to others again, as the gun itself
        SkinTexels others = flat(16, 8, 2, 9f, 4, 0, 4, 0, 128);
        assertSamples(gun.with(others).expand(), alone.with(others).expand());
        assertThrows(IllegalArgumentException.class, () -> both.with(others));
        assertThrows(IllegalArgumentException.class, () -> gun.with(both));
    }

    private static void assertSamples(SkinTexels.Samples want, SkinTexels.Samples got) {
        assertEquals(want.count, got.count);
        assertEquals(want.standing, got.standing);
        assertArrayEquals(want.at, got.at);
        assertArrayEquals(want.from, got.from);
        assertArrayEquals(want.texel, got.texel);
        assertArrayEquals(want.pos, got.pos);
        assertArrayEquals(want.axis, got.axis);
        assertArrayEquals(want.turned, got.turned);
        assertArrayEquals(want.exposure, got.exposure);
        assertArrayEquals(want.shared, got.shared);
        assertArrayEquals(want.hidden, got.hidden);
    }

    @Test
    void numbersUpToTheirFormatsLastAreReadAsWritten() throws IOException {
        // two faces and a texel on the last of a large texture that borrows from the second, as exposed as can be
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeBytes("DSK1");
        out.writeShort(3);
        out.writeShort(4096);
        out.writeShort(4096);
        out.writeByte(1);
        out.writeByte(0);
        out.writeFloat(1f);
        out.writeShort(40_000);
        out.writeInt(1);
        for (int f = 0; f < 40_000; f++) {
            for (float v : new float[]{0, f, 0, 4, 0, 0, 0, 0, 4, 4092, 4092, 4096, 4096}) {
                out.writeFloat(v);
            }
            out.writeByte(1);
        }
        out.writeShort(4095);
        out.writeShort(4095);
        out.writeShort(39_999);
        out.writeShort(39_998);
        out.writeByte(3);
        out.writeByte(255);
        SkinTexels gun = SkinTexels.read(new ByteArrayInputStream(bytes.toByteArray()));
        SkinTexels.Samples s = gun.expand();
        assertEquals(4095 * 4096 + 4095, s.at[0]);
        assertEquals(255, s.exposure[0]);
        assertEquals(39_998.0, s.pos(0, 1), "it lies where the face it borrows from does");
        assertTrue(s.shared[0] && s.hidden[0]);
        // joined, the faces are more than two bytes count: each texel still finds its own
        SkinTexels both = gun.with(texelOn(39_997, 65535, bytes.toByteArray()));
        SkinTexels.Samples t = both.expand();
        assertEquals(2, t.count);
        assertEquals(39_998.0, t.pos(0, 1));
        assertEquals(39_997.0, t.pos(1, 1));
        assertEquals(4094, t.texel[1] % 4096);
        // and so does one that borrows: from its own faces, not from the gun's of that number
        java.nio.ByteBuffer other = java.nio.ByteBuffer.wrap(bytes.toByteArray());
        other.putFloat(SkinTexels.HEAD + 39_996 * SkinTexels.FACE_BYTES + 4, -7f);
        SkinTexels.Samples u = gun.with(texelOn(39_997, 39_996, other.array())).expand();
        assertEquals(39_998.0, u.pos(0, 1));
        assertEquals(-7.0, u.pos(1, 1));
    }

    /** The same file with its one texel a place to the left, on that face and borrowing from that owner (65535: none). */
    private static SkinTexels texelOn(int face, int owner, byte[] file) throws IOException {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(file.clone());
        int at = file.length - SkinTexels.TEXEL_BYTES;
        b.putShort(at, (short) 4094).putShort(at + 4, (short) face).putShort(at + 6, (short) owner);
        return SkinTexels.read(new ByteArrayInputStream(b.array()));
    }

    @Test
    void joiningWearsTheRestOfTheGunNoDifferently() throws IOException {
        int[] own = new int[16 * 3];
        for (int k = 0; k < 16; k++) {
            own[k * 3] = k % 4;
            own[k * 3 + 1] = k / 4;
            own[k * 3 + 2] = (k * 53) % 256;
        }
        int[] more = new int[16 * 3];
        for (int k = 0; k < 16; k++) {
            more[k * 3] = 8 + k % 4;
            more[k * 3 + 1] = k / 4;
            more[k * 3 + 2] = (k * 91) % 256;
        }
        SkinTexels gun = flat(16, 8, 2, 2f, 0, 0, own);
        SkinTexels both = gun.with(flat(16, 8, 2, -6f, 8, 0, more));
        int[][] alone = SkinAlgo.wearRanks(gun.expand(), 0.5, 7, 3);
        int[][] joined = SkinAlgo.wearRanks(both.expand(), 0.5, 7, 3);
        int standing = gun.expand().count;
        assertEquals(64, standing);
        assertEquals(128, joined[0].length);
        assertArrayEquals(alone[0], Arrays.copyOf(joined[0], standing));
        assertArrayEquals(alone[1], Arrays.copyOf(joined[1], standing));
        // the joined samples take places in the same order, none past its end
        boolean early = false;
        boolean late = false;
        for (int k = standing; k < joined[0].length; k++) {
            assertTrue(joined[0][k] >= 0 && joined[0][k] <= 255);
            early |= joined[0][k] < 128;
            late |= joined[0][k] >= 128;
        }
        assertTrue(early && late);
        assertFalse(Arrays.equals(Arrays.copyOfRange(joined[0], standing, 128), alone[0]));
    }
}
