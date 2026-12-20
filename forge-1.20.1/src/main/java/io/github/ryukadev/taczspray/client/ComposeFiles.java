package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.client.region.ResourceEpoch;
import io.github.ryukadev.taczspray.client.region.ResourceUnavailable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.util.Optional;

/**
 * The game's resources as composing reads them, the way the region service's reader does ({@link GunFilesReader}):
 * each file opened, read whole and closed in one go, nothing of the game's kept. Whatever the game's resources throw,
 * and any read while new packs are being put in place, becomes {@link ResourceUnavailable}: the file could not be read
 * just now, which says nothing of the file, so it is never kept as a reason a finish is not drawn, and is read again
 * later. What the bytes read then say (a picture that does not decode, a {@code finish.json} that does not parse) is
 * the file's own, and its reader's to say.
 */
final class ComposeFiles {
    /** A file longer than this is not read: none of a finish's, nor a gun's texture, comes near it. */
    static final int MAX_BYTES = 64 << 20;

    private ComposeFiles() {
    }

    /** The resource epoch composing reads in. */
    static ResourceEpoch epoch() {
        return ClientRegions.EPOCH;
    }

    /** A file's bytes as the resources hold them now; null when there is no such file. */
    @Nullable
    static byte[] read(ResourceLocation at) {
        Read read = read(at, false);
        return read == null ? null : read.bytes();
    }

    /** A file's bytes and how its {@code .mcmeta} says it is animated (empty for not); null when there is no such file. */
    @Nullable
    static Read readAnimated(ResourceLocation at) {
        return read(at, true);
    }

    /**
     * @param animation what the file's {@code .mcmeta} says of its frames; {@link AnimationMetadataSection#EMPTY} for
     *                  nothing
     */
    record Read(byte[] bytes, AnimationMetadataSection animation) {
    }

    @Nullable
    private static Read read(ResourceLocation at, boolean animated) {
        // a stray interrupt on a thread of the mod's would close a zipped pack's channel for every reader until the
        // next reload: never carried into a read (the render thread's is the game's, and left alone)
        if (!Minecraft.getInstance().isSameThread()) {
            Thread.interrupted();
        }
        if (epoch().swapping()) {
            throw new ResourceUnavailable(at.toString(), new IllegalStateException("the resources are being reloaded"));
        }
        try {
            Optional<Resource> r = Minecraft.getInstance().getResourceManager().getResource(at);
            if (r.isEmpty()) {
                return null;
            }
            AnimationMetadataSection animation = animated
                    ? r.get().metadata().getSection(AnimationMetadataSection.SERIALIZER)
                    .orElse(AnimationMetadataSection.EMPTY)
                    : AnimationMetadataSection.EMPTY;
            byte[] bytes;
            try (InputStream in = r.get().open()) {
                bytes = in.readNBytes(MAX_BYTES + 1);
            }
            if (bytes.length > MAX_BYTES) {
                throw new TooLong(at + " is longer than " + MAX_BYTES + " bytes");
            }
            return new Read(bytes, animation);
        } catch (TooLong e) {
            throw e;
        } catch (Exception e) {
            throw new ResourceUnavailable(at.toString(), e);
        }
    }

    /** A file too long to read: the file's own, said as any other reason it is not drawn. */
    static final class TooLong extends RuntimeException {
        TooLong(String message) {
            super(message);
        }
    }
}
