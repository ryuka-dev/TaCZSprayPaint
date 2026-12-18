package io.github.ryukadev.taczspray.client;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * The region texels that ship with the mod: {@code main.bin}, {@code lod.bin} and {@code mags.bin} in each region's
 * directory, read the first time a region is asked for and kept until {@link #forget}. Never pending.
 */
public final class ShippedRegions implements RegionSource {
    /** Opens a file of the mod's by its path ({@code root} and on), or gives null when there is no such file. */
    @FunctionalInterface
    public interface Files {
        @Nullable
        InputStream open(String path) throws IOException;
    }

    private final Files files;
    private final String root;
    private final Map<String, Models> read = new HashMap<>();

    /** @param root the directory the regions are in, ending in {@code /} (for example {@code finishes/}) */
    public ShippedRegions(Files files, String root) {
        this.files = files;
        this.root = root;
    }

    /**
     * A region's texels; read once, then kept. A file that is there but does not read fails the region (and is read
     * again next time); a file that is not there leaves its model null.
     */
    @Override
    public Result get(String region) {
        Models models = read.get(region);
        if (models == null) {
            try {
                models = models(region, true);
            } catch (IOException e) {
                return new Failed(e);
            }
            read.put(region, models);
        }
        return new Ready(models);
    }

    /**
     * The texels a finish keeps in its own directory (no shared region): its {@code main.bin} and {@code lod.bin},
     * read each time and not kept.
     */
    public Models own(String directory) throws IOException {
        return models(directory, false);
    }

    /** Lets go of every region read, to be read again: new resources. */
    public void forget() {
        read.clear();
    }

    private Models models(String name, boolean withMags) throws IOException {
        String dir = root + name + "/";
        SkinTexels main = texels(dir + "main.bin");
        if (!withMags) {
            return new Models(main, texels(dir + "lod.bin"), main, null);
        }
        SkinTexels mags = main == null ? null : texels(dir + "mags.bin");
        try {
            return new Models(main, texels(dir + "lod.bin"), mags == null ? main : main.with(mags), null);
        } catch (IllegalArgumentException e) {
            throw new IOException(dir + "mags.bin: " + e.getMessage());
        }
    }

    @Nullable
    private SkinTexels texels(String path) throws IOException {
        InputStream in = files.open(path);
        if (in == null) {
            return null;
        }
        try (in) {
            return SkinTexels.read(in);
        }
    }
}
