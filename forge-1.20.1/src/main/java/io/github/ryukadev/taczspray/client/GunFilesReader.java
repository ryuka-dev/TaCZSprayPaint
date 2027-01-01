package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.client.region.ResourceEpoch;
import io.github.ryukadev.taczspray.client.region.ResourceUnavailable;
import io.github.ryukadev.taczspray.region.BadModelException;
import io.github.ryukadev.taczspray.region.GunInputs;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

import java.io.InputStream;
import java.util.List;
import java.util.Optional;

/**
 * A gun's files, read through the game's resources on the region service's threads: each file opened, read and
 * closed in one go, nothing of the game's kept. Whatever the game throws becomes {@link ResourceUnavailable}, so that
 * no type of its goes further; a file that is too long is the gun's ({@link BadModelException}).
 */
final class GunFilesReader implements GunInputs.Files {
    private static final String DISPLAYS = "display/guns";
    private static final String JSON = ".json";

    private final ResourceEpoch epoch;

    GunFilesReader(ResourceEpoch epoch) {
        this.epoch = epoch;
    }

    @Override
    public byte[] pack(String path, int maxBytes) {
        return read(GunInputs.NAMESPACE, path, maxBytes);
    }

    @Override
    public byte[] pack(String namespace, String path, int maxBytes) {
        return read(namespace, path, maxBytes);
    }

    @Override
    public byte[] internalAnimation(String name, int maxBytes) {
        return read(GunInputs.NAMESPACE, "animations/" + name, maxBytes);
    }

    /**
     * The id of every gun's display file in the game's resources, as TaCZ gives them: every pack's, where there is no
     * world to have an index of guns. Takes a few hundred milliseconds with many of them: never the render thread's.
     */
    static List<String> displays() {
        Thread.interrupted();   // as in read
        try {
            return Minecraft.getInstance().getResourceManager().listResources(DISPLAYS, at -> at.getPath()
                    .endsWith(JSON)).keySet().stream().map(at -> at.getNamespace() + ":" + at.getPath()
                    .substring(DISPLAYS.length() + 1, at.getPath().length() - JSON.length())).toList();
        } catch (Exception e) {
            throw new ResourceUnavailable(DISPLAYS, e);
        }
    }

    private byte[] read(String namespace, String path, int maxBytes) {
        // the threads are never interrupted; should anything have, the flag goes before a zipped pack's channel sees
        // it (an interrupt closes the channel for every reader until the next reload)
        Thread.interrupted();
        if (epoch.swapping()) {
            throw new ResourceUnavailable(path, new IllegalStateException("the resources are being reloaded"));
        }
        ResourceLocation at = ResourceLocation.tryBuild(namespace, path);
        if (at == null) {
            throw new BadModelException("not a resource path: " + namespace + ":" + path);
        }
        try {
            Optional<Resource> r = Minecraft.getInstance().getResourceManager().getResource(at);
            if (r.isEmpty()) {
                return null;
            }
            try (InputStream in = r.get().open()) {
                return GunInputs.Files.readAtMost(in, maxBytes, at.toString());
            }
        } catch (BadModelException e) {
            throw e;
        } catch (Exception e) {
            throw new ResourceUnavailable(at.toString(), e);
        }
    }
}
