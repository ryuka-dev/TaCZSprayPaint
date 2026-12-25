package io.github.ryukadev.taczspray.client;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.ryukadev.taczspray.Tiling;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.region.ResourceUnavailable;
import net.minecraft.Util;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The textures of the game's that painted finishes' tiles take, read from the game's resources as they are now (a
 * resource pack's lava is the tile's too), each the first time a finish needs it. Kept twice over: as the texture has
 * them, by name, and laid on a tile's colours, by name and colours; of each, those used last, up to about
 * {@value #KEPT_BYTES} bytes. Composing's alone ({@link ComposeCaches}), on its one thread; the studio asks only how
 * many frames a texture has and how large they are, which {@link #sizeOf} works out from the file's first bytes.
 *
 * <p>Read as composing reads ({@link ComposeFiles}). A texture that could not be read just now ({@link
 * ResourceUnavailable}) is thrown on, nothing kept of it, and read again after a while ({@link Backoff}); after three
 * tries it is kept as one that does not read, until the resources change. One that is no good (its {@code .mcmeta},
 * its size, its pixels) is kept so at once, and shows as painted, said once.
 */
final class TilingTextures {
    /** A frame larger than this a side is not taken. */
    static final int MAX_FRAME_SIDE = 512;
    /** Nor a texture of more pixels than this. */
    static final long MAX_PIXELS = 4L << 20;
    /** About as many bytes of frames are kept of each kind. */
    static final long KEPT_BYTES = 16L << 20;
    /** At most this many textures are remembered, read or not. */
    static final int KEPT = 256;

    /** A texture laid on a tile's colours. */
    private record Key(String texture, String colours) {
    }

    private final Map<String, Optional<TilingFrames>> plain = new LinkedHashMap<>(16, 0.75f, true);
    private final Map<Key, TilingFrames> coloured = new LinkedHashMap<>(16, 0.75f, true);
    private long plainBytes;
    private long colouredBytes;
    private final Set<String> reported = new HashSet<>();
    /** Textures that could not be read just now, and when to read them again. */
    private final Backoff<String> putOff = new Backoff<>(true);

    /**
     * The frames a texture of the game's has, laid on these colours (null for its own); null when it cannot be read
     * (the tile then shows as painted).
     */
    @Nullable
    TilingFrames of(String texture, @Nullable int[] colours) {
        TilingFrames own = plain(texture);
        if (own == null || colours == null) {
            return own;
        }
        Key key = new Key(texture, Arrays.toString(colours));
        TilingFrames found = coloured.get(key);
        if (found == null) {
            found = own.recoloured(colours);
            coloured.put(key, found);
            colouredBytes += found.bytes();
            while (colouredBytes > KEPT_BYTES && coloured.size() > 1) {
                Map.Entry<Key, TilingFrames> eldest = coloured.entrySet().iterator().next();
                coloured.remove(eldest.getKey());
                colouredBytes -= eldest.getValue().bytes();
            }
        }
        return found;
    }

    @Nullable
    private TilingFrames plain(String texture) {
        Optional<TilingFrames> found = plain.get(texture);
        if (found == null) {
            long now = Util.getMillis();
            if (putOff.waiting(texture, now)) {
                throw new ResourceUnavailable(texture, new IllegalStateException("could not be read a while ago"));
            }
            try {
                found = Optional.of(load(texture));
                putOff.done(texture);
            } catch (ComposeFiles.Swapping e) {
                throw e;
            } catch (ResourceUnavailable e) {
                if (putOff.failed(texture, now) >= 0) {
                    throw e;
                }
                if (reported.add(texture)) {
                    TaczSpray.LOG.warn("A finish's tile shows as painted: the game's resources would not give the "
                            + "texture {} ({})", texture, e.toString());
                }
                found = Optional.empty();
            } catch (IOException | RuntimeException e) {
                if (reported.add(texture)) {
                    TaczSpray.LOG.warn("A finish's tile shows as painted: the texture {} did not read ({})", texture,
                            e.toString());
                }
                found = Optional.empty();
            }
            plain.put(texture, found);
            plainBytes += found.map(TilingFrames::bytes).orElse(0L);
            while ((plainBytes > KEPT_BYTES || plain.size() > KEPT) && plain.size() > 1) {
                Map.Entry<String, Optional<TilingFrames>> eldest = plain.entrySet().iterator().next();
                plain.remove(eldest.getKey());
                plainBytes -= eldest.getValue().map(TilingFrames::bytes).orElse(0L);
            }
        }
        return found.orElse(null);
    }

    /**
     * How many frames a texture of the game's has once a tile takes it, and how large each is made, {count, width,
     * height}, from the file's size and its {@code .mcmeta} alone.
     *
     * @throws IOException when a tile does not take it (too large, of frames that do not fill it, too many)
     */
    static int[] sizeOf(int[] size, AnimationMetadataSection animation) throws IOException {
        FrameSize frame = animation.calculateFrameSize(size[0], size[1]);
        if ((long) size[0] * size[1] > MAX_PIXELS || frame.width() > MAX_FRAME_SIDE
                || frame.height() > MAX_FRAME_SIDE) {
            throw new IOException(size[0] + "x" + size[1] + " in frames of " + frame.width() + "x"
                    + frame.height() + " is too large for a tile");
        }
        try {
            int[] game = TilingFrames.gameSize(size[0], size[1], frame.width(), frame.height());
            return new int[]{game[0], TilingFrames.GAME_WIDTH, game[1]};
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage());
        }
    }

    /** The resource a tile's texture names; null when it names none. */
    @Nullable
    static ResourceLocation resource(String texture) {
        return ResourceLocation.tryParse(Tiling.resource(texture));
    }

    /** New resources, or new finishes: every texture is read again. */
    void forget() {
        plain.clear();
        coloured.clear();
        plainBytes = 0;
        colouredBytes = 0;
        reported.clear();
        putOff.clear();
    }

    private TilingFrames load(String texture) throws IOException {
        ResourceLocation id = resource(texture);
        if (id == null) {
            throw new IOException("\"" + texture + "\" is not a texture's name");
        }
        // the size first, from the file's header: a texture too large, or of too many or too large frames once made
        // 16 wide, is refused before the rest of it is read, or any of it decoded
        int[][] checked = new int[1][];
        ComposeFiles.Read read = ComposeFiles.readAnimated(id, ComposeFiles.TILE_BYTES, (head, animation) -> {
            try {
                checked[0] = TilingFrames.pngSize(head);
                sizeOf(checked[0], animation);
            } catch (IOException | RuntimeException e) {
                throw new ComposeFiles.BadFile(String.valueOf(e.getMessage()));
            }
            return true;
        });
        if (read == null) {
            throw new IOException("there is no " + id);
        }
        AnimationMetadataSection animation = read.animation();
        int[] size = checked[0];
        FrameSize frame = animation.calculateFrameSize(size[0], size[1]);
        int[] argb;
        int width;
        try (InputStream in = new ByteArrayInputStream(read.bytes())) {
            try (NativeImage image = NativeImage.read(NativeImage.Format.RGBA, in)) {
                width = image.getWidth();
                int height = image.getHeight();
                if (width != size[0] || height != size[1]) {
                    throw new IOException("the file says " + size[0] + "x" + size[1] + " and is " + width + "x"
                            + height);
                }
                argb = new int[width * height];
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        int abgr = image.getPixelRGBA(x, y);
                        // ABGR to ARGB: the same swap both ways
                        argb[y * width + x] = (abgr & 0xFF00FF00) | ((abgr >> 16) & 0xFF) | ((abgr & 0xFF) << 16);
                    }
                }
            }
            List<int[]> steps = new ArrayList<>();
            animation.forEachFrame((index, time) -> {
                if (steps.size() <= Tiling.Strip.MAX_STEPS) {
                    steps.add(new int[]{index, time});
                }
            });
            if (steps.size() > Tiling.Strip.MAX_STEPS && reported.add(texture + " (steps)")) {
                TaczSpray.LOG.warn("The texture {} lists more than {} frames to play; a tile plays the first {}",
                        texture, Tiling.Strip.MAX_STEPS, Tiling.Strip.MAX_STEPS);
            }
            int count = Math.min(steps.size(), Tiling.Strip.MAX_STEPS);
            int[] order = new int[count];
            int[] ticks = new int[count];
            for (int i = 0; i < count; i++) {
                order[i] = steps.get(i)[0];
                ticks[i] = steps.get(i)[1];
            }
            return TilingFrames.game(argb, width, frame.width(), frame.height(), order, ticks,
                    animation.getDefaultFrameTime(), animation.isInterpolatedFrames());
        }
    }
}
