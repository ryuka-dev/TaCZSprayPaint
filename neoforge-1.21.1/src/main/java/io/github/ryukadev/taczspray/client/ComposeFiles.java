package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.client.region.ResourceEpoch;
import io.github.ryukadev.taczspray.client.region.ResourceUnavailable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/**
 * The game's resources as composing reads them, the way the region service's reader does ({@link GunFilesReader}):
 * each file opened, read whole (up to a limit for its kind) and closed in one go, nothing of the game's kept. Three
 * ways a read can fail, kept apart:
 *
 * <ul>
 * <li>{@link Swapping}: new packs are being put in place, or were while it was read. Says nothing of the file: read
 * again, not counted as a try.</li>
 * <li>{@link ResourceUnavailable}: the game's resources would not give the file (a pack being closed, a zip that does
 * not open, a file another program holds). Tried again a few times ({@link Backoff}); then taken as not readable
 * until the resources change.</li>
 * <li>{@link BadFile}: the file is there and is no good (too long for its kind, a {@code .mcmeta} that does not
 * parse, an image too large); and so is whatever its reader finds wrong with the bytes. The file's own: said once,
 * kept until the resources change.</li>
 * </ul>
 */
final class ComposeFiles {
    /** {@code finish.json}, {@code regions.json}: the mod's own are a few kilobytes. */
    static final int JSON_BYTES = 1 << 20;
    /** A pattern's {@code pattern.png}: the mod's own are a few kilobytes. */
    static final int PATTERN_BYTES = 1 << 20;
    /**
     * A texture of the game's a tile takes: an uncompressed one of the most pixels a tile takes ({@link
     * TilingTextures#MAX_PIXELS}) comes to about 17 MiB.
     */
    static final int TILE_BYTES = 20 << 20;
    /** No image of more pixels than this is decoded: a gun's texture is far smaller (4096 square at most). */
    static final long MAX_IMAGE_PIXELS = 4096L * 4096L;
    /** Any image of so many pixels, uncompressed. */
    static final int IMAGE_BYTES = textureBytes(4096, 4096);
    /** How many bytes of a PNG say its size. */
    static final int PNG_HEAD = 24;

    /** How many files were opened, whatever came of it: for the caller to tell a read from a refusal up front. */
    private static final AtomicLong OPENED = new AtomicLong();

    private ComposeFiles() {
    }

    /** The resource epoch composing reads in. */
    static ResourceEpoch epoch() {
        return ClientRegions.EPOCH;
    }

    /** Development: how long each file is held open before it is read, for a check to come in the middle of it. */
    static volatile int heldMs;

    /** How many files were opened so far. */
    static long opened() {
        return OPENED.get();
    }

    /**
     * The most bytes a gun's texture of this size takes: its pixels uncompressed, a filter byte a row, and room for
     * what else a PNG carries.
     */
    static int textureBytes(int width, int height) {
        return (int) Math.min(Integer.MAX_VALUE - 8, 4L * width * height + height + (1 << 20));
    }

    /** A file's bytes as the resources hold them now; null when there is no such file. */
    @Nullable
    static byte[] read(ResourceLocation at, int maxBytes) {
        Read read = read(at, maxBytes, false, null);
        return read == null ? null : read.bytes();
    }

    /**
     * A file's bytes and how its {@code .mcmeta} says it is animated ({@link AnimationMetadataSection#EMPTY} for not);
     * {@code first} sees the file's first {@link #PNG_HEAD} bytes and its animation before the rest is read, and may
     * refuse it ({@link BadFile}) or say that no more is wanted (false: the bytes given are only those). Null when
     * there is no such file.
     */
    @Nullable
    static Read readAnimated(ResourceLocation at, int maxBytes, First first) {
        return read(at, maxBytes, true, first);
    }

    /** What a file's first bytes and animation decide. */
    interface First {
        /** @return whether the rest of the file is wanted */
        boolean wantRest(byte[] head, AnimationMetadataSection animation);
    }

    /**
     * @param bytes     the file, or its first bytes when no more was wanted
     * @param animation what the file's {@code .mcmeta} says of its frames
     */
    record Read(byte[] bytes, AnimationMetadataSection animation) {
    }

    @Nullable
    private static Read read(ResourceLocation at, int maxBytes, boolean animated, @Nullable First first) {
        // a stray interrupt on a thread of the mod's would close a zipped pack's channel for every reader until the
        // next reload: never carried into a read (the render thread's is the game's, and left alone)
        if (!Minecraft.getInstance().isSameThread()) {
            Thread.interrupted();
        }
        if (epoch().swapping()) {
            throw new Swapping(at.toString());
        }
        Optional<Resource> r;
        try {
            r = Minecraft.getInstance().getResourceManager().getResource(at);
        } catch (Exception e) {
            throw unavailable(at, e);
        }
        if (r.isEmpty()) {
            return null;
        }
        OPENED.incrementAndGet();
        AnimationMetadataSection animation = AnimationMetadataSection.EMPTY;
        if (animated) {
            try {
                animation = r.get().metadata().getSection(AnimationMetadataSection.SERIALIZER)
                        .orElse(AnimationMetadataSection.EMPTY);
            } catch (IOException e) {
                throw unavailable(at, e);
            } catch (RuntimeException e) {
                // the .mcmeta's contents (JSON that does not parse, a frame time of 0): the file's own
                throw new BadFile(at + ": its .mcmeta does not read (" + e + ")");
            }
        }
        try (InputStream in = r.get().open()) {
            // (parked again until then: each task handed over wakes the thread)
            for (long until = System.nanoTime() + heldMs * 1_000_000L, left;
                 (left = until - System.nanoTime()) > 0; ) {
                LockSupport.parkNanos(left);
            }
            byte[] bytes;
            if (first != null) {
                byte[] head = in.readNBytes(PNG_HEAD);
                if (!first.wantRest(head, animation)) {
                    return new Read(head, animation);
                }
                byte[] rest = in.readNBytes(maxBytes + 1 - head.length);
                bytes = new byte[head.length + rest.length];
                System.arraycopy(head, 0, bytes, 0, head.length);
                System.arraycopy(rest, 0, bytes, head.length, rest.length);
            } else {
                bytes = in.readNBytes(maxBytes + 1);
            }
            if (bytes.length > maxBytes) {
                throw new BadFile(at + " is longer than " + maxBytes + " bytes, more than such a file takes");
            }
            return new Read(bytes, animation);
        } catch (BadFile e) {
            throw e;
        } catch (Exception e) {
            throw unavailable(at, e);
        }
    }

    private static RuntimeException unavailable(ResourceLocation at, Exception e) {
        // the packs may have been swapped under the read: that is not the file's, nor the resources' failing
        return epoch().swapping() ? new Swapping(at.toString()) : new ResourceUnavailable(at.toString(), e);
    }

    /**
     * An image's size from its first bytes; refused when it is not a PNG or has more pixels than {@link
     * #MAX_IMAGE_PIXELS}, before anything of it is decoded.
     */
    static int[] imageSize(ResourceLocation at, byte[] head) {
        int[] size;
        try {
            size = TilingFrames.pngSize(head);
        } catch (RuntimeException e) {
            throw new BadFile(at + " is not a PNG image (" + e.getMessage() + ")");
        }
        if ((long) size[0] * size[1] > MAX_IMAGE_PIXELS) {
            throw new BadFile(at + " is " + size[0] + "x" + size[1] + ", more pixels than any gun's texture ("
                    + MAX_IMAGE_PIXELS + ")");
        }
        return size;
    }

    /** The file is no good, whenever it is read: said once, kept until the resources change. */
    static final class BadFile extends RuntimeException {
        BadFile(String message) {
            super(message);
        }
    }

    /**
     * New packs were being put in place as it was read, or the answer was worked out while they were: read again,
     * not counted as a try.
     */
    static final class Swapping extends RuntimeException {
        Swapping(String what) {
            super(what + ": the resources are being reloaded", null, false, false);
        }
    }
}
