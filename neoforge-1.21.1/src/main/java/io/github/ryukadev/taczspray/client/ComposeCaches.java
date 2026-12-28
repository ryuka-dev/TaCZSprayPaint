package io.github.ryukadev.taczspray.client;

import com.google.gson.JsonObject;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Layouts;
import io.github.ryukadev.taczspray.Picture;
import io.github.ryukadev.taczspray.TaczRelease;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * What {@link Composer} keeps between textures of what it read and worked out, each under everything it depends on,
 * so that nothing kept is used for what it was not made of and nobody else has to drop any of it:
 *
 * <ul>
 * <li>the game's resources as they were (the guns' own textures and specular maps, the mod's {@code
 * finishes/regions.json}, the textures tiles take, the finishes read): dropped when they are read in another resource epoch ({@link #readIn}), and
 * everything is when a job of a later generation comes ({@link #at});</li>
 * <li>a finish read: under its look, that look's generation and the look's content itself;</li>
 * <li>a picture unpacked: under the picture itself; what it carries to the low-detail model under the region's
 * texels it was carried between, the finish read, and the fineness;</li>
 * <li>the mod's list of layouts: it comes with the mod and does not change while the game runs.</li>
 * </ul>
 *
 * Whoever composes owns it whole, and no other ({@link ComposeWorker}): one thread at a time, and the same one
 * throughout.
 */
final class ComposeCaches {
    /** How many of the guns' own textures are kept. */
    static final int BASES = 8;
    /** How many of the guns' own specular maps are kept, under a shader pack. */
    static final int SPECULARS = 8;
    /** One of more pixels than this is read again each time: nothing else bounds how large a gun pack makes them. */
    static final int SPECULAR_PIXELS = 2048 * 2048;
    /**
     * How many painted pictures are kept unpacked: one is up to about 12 MB, 16 with a second layer, and a
     * server may have 64 of them.
     */
    static final int UNPACKED = 2;

    /** The generation of what is kept. */
    private long generation;
    /** The resource epoch what is kept of the resources was read in; -1 for none. */
    private long epoch = -1;
    /** The guns' own textures, by where they are, used last kept. */
    final Map<ResourceLocation, Optional<int[][]>> bases = new LinkedHashMap<>(16, 0.75f, true);
    /** The guns' own specular maps, as {@link #bases}; empty for a gun without. */
    final Map<ResourceLocation, Optional<int[][]>> speculars = new LinkedHashMap<>(16, 0.75f, true);
    /**
     * The guns' own images the resources would not give just now, and when to read them again: shared by every key
     * that asks for one, so that one bad file is read once a while, not once a key.
     */
    final Backoff<ResourceLocation> ownPutOff = new Backoff<>(true);
    /** {@code finishes/regions.json}: each gun's shell and full regions, read when a look first needs it. */
    @Nullable
    JsonObject regions;
    /** The textures of the game's that painted finishes' tiles take. */
    final TilingTextures tilingTextures = new TilingTextures();
    /**
     * The arrays a composition works in and drops, kept for the next: as large as the largest composed yet, up to
     * {@link SkinAlgo.Work#KEPT} samples. Nothing in them outlives a composition; a new generation lets them go all
     * the same, so that new resources or another world give back what a large gun took.
     */
    final SkinAlgo.Work work = new SkinAlgo.Work();
    /** Each finish read, by finish. */
    private final Map<String, Read> reads = new HashMap<>();
    /** The pictures composed with last, unpacked, by finish: only needed while a texture is made. */
    private final Map<String, Unpacked> unpacked = new LinkedHashMap<>(4, 0.75f, true);
    @Nullable
    private Layouts layouts;

    /**
     * Before anything of a job of this generation: whatever was kept of an earlier one is dropped (the resources it
     * was read from may be others now). Generations only go on: a job of an earlier generation than what is kept is
     * of what was forgotten since, and nothing of it is done.
     *
     * @return whether a job of this generation may be done: false for one of an earlier generation
     */
    boolean at(long generation) {
        if (generation < this.generation) {
            return false;
        }
        if (generation == this.generation) {
            return true;
        }
        this.generation = generation;
        dropResources();
        unpacked.clear();
        work.clear();
        return true;
    }

    /**
     * Before reading the resources in this epoch ({@link io.github.ryukadev.taczspray.client.region.ResourceEpoch}):
     * what was read of them in another is dropped, the packs it came from may have been swapped since.
     */
    void readIn(long epoch) {
        if (epoch != this.epoch) {
            this.epoch = epoch;
            dropResources();
        }
    }

    /** Drops what was read of the resources, and the finishes read (some of them from the resources). */
    private void dropResources() {
        bases.clear();
        speculars.clear();
        ownPutOff.clear();
        regions = null;
        tilingTextures.forget();
        reads.clear();
    }

    /** A finish as it was read so far ({@link Composer#head}, {@link Composer#describe}). */
    static final class Read {
        final String look;
        final long lookGeneration;
        @Nullable
        final CustomLook content;
        /** Null until read. */
        @Nullable
        Optional<Composer.Head> head;
        /** Null until read. */
        @Nullable
        Optional<Composer.Description> description;

        Read(Composer.Source source) {
            this.look = source.look();
            this.lookGeneration = source.lookGeneration();
            this.content = source.content();
        }

        boolean of(Composer.Source source) {
            return look.equals(source.look()) && lookGeneration == source.lookGeneration()
                    && content == source.content();
        }
    }

    /** What was read of this source's finish so far; nothing when it was read from another look, or another content. */
    Read read(Composer.Source source) {
        Read read = reads.get(source.finish());
        if (read == null || !read.of(source)) {
            read = new Read(source);
            reads.put(source.finish(), read);
        }
        return read;
    }

    /**
     * A picture unpacked to compose with, and what the low-detail model takes of it, as it was last worked out.
     */
    static final class Unpacked {
        final Picture picture;
        final Picture.Pixels near;
        /** The picture painted for the low-detail model, unpacked; null until first needed. */
        @Nullable
        private Picture farOwnOf;
        @Nullable
        private Picture.Pixels farOwn;
        /** The near picture carried to the low-detail model's texture; null until first needed. */
        @Nullable
        private SkinAlgo.Carried far;
        /** It cannot be, for the gun's texels: said each time without looking again. */
        @Nullable
        private SkinAlgo.TooThick tooThick;
        /** What {@link #far} was carried between, for which finish read, how finely; or was not. */
        @Nullable
        private SkinTexels carriedFrom;
        @Nullable
        private SkinTexels carriedTo;
        @Nullable
        private Composer.Description carriedFor;
        private int carriedTimes;

        Unpacked(Picture picture) {
            this.picture = picture;
            this.near = picture.pixels();
        }

        /** The picture painted for the low-detail model, unpacked the first time. */
        Picture.Pixels farOwn(Picture of) {
            if (farOwn == null || farOwnOf != of) {
                farOwn = of.pixels();
                farOwnOf = of;
            }
            return farOwn;
        }

        /**
         * The near picture carried from {@code from} to {@code to} drawn up {@code times} times for that finish read,
         * as it was worked out last; null when it was not.
         *
         * @throws SkinAlgo.TooThick when it was found then that it cannot be
         */
        @Nullable
        SkinAlgo.Carried carried(@Nullable SkinTexels from, SkinTexels to, Composer.Description d, int times) {
            if (carriedFrom != from || carriedTo != to || carriedFor != d || carriedTimes != times) {
                return null;
            }
            if (tooThick != null) {
                throw tooThick;
            }
            return far;
        }

        /** Keeps what came of carrying it: the picture carried, or that it cannot be. */
        void carry(SkinTexels from, SkinTexels to, Composer.Description d, int times, @Nullable SkinAlgo.Carried far,
                   @Nullable SkinAlgo.TooThick tooThick) {
            this.far = far;
            this.tooThick = tooThick;
            this.carriedFrom = from;
            this.carriedTo = to;
            this.carriedFor = d;
            this.carriedTimes = times;
        }
    }

    /** This finish's picture unpacked: the one kept when it is of this very picture, else unpacked now. */
    Unpacked unpacked(String finish, Picture picture) {
        Unpacked found = unpacked.get(finish);
        if (found == null || found.picture != picture) {
            found = new Unpacked(picture);
            unpacked.put(finish, found);
            while (unpacked.size() > UNPACKED) {
                unpacked.remove(unpacked.keySet().iterator().next());
            }
        }
        return found;
    }

    Layouts layouts() throws IOException {
        if (layouts == null) {
            layouts = Layouts.load(TaczRelease.version());
        }
        return layouts;
    }
}
