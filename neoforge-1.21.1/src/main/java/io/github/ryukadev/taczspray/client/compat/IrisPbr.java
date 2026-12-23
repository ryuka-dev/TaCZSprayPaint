package io.github.ryukadev.taczspray.client.compat;

import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.FinishTexture;
import io.github.ryukadev.taczspray.client.perf.Meter;
import net.irisshaders.iris.pbr.loader.PBRTextureLoader;
import net.irisshaders.iris.pbr.loader.PBRTextureLoaderRegistry;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.fml.ModList;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

/**
 * Gives painted guns the gun pack's LabPBR maps under an Iris shader pack, as Iris gives the guns' own textures: Iris
 * finds {@code _s} and {@code _n} maps only for textures read from a file, and a painted gun's texture is composed in
 * memory. The specular map comes with the texture, composed and uploaded with it ({@link FinishTexture#specular}).
 * The only class that touches Iris; loaded only when an Iris with this loader API is present. Iris owns the
 * maps it is handed and closes them with the painted texture.
 */
public final class IrisPbr {
    private static final String REGISTRY = "net.irisshaders.iris.pbr.loader.PBRTextureLoaderRegistry";
    private static final Set<String> reported = new HashSet<>();

    private IrisPbr() {
    }

    /** Registers the loader when Iris and its loader API are there; otherwise does nothing. Client setup only. */
    public static void registerIfPresent() {
        if (!ModList.get().isLoaded("iris")) {
            return;
        }
        try {
            Class.forName(REGISTRY, false, IrisPbr.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            TaczSpray.LOG.info("This Iris has no texture loader API; painted guns get no LabPBR maps under shaders");
            return;
        }
        try {
            Loader.register();
            Shaders.loaderRegistered();
            TaczSpray.LOG.info("Painted guns get the gun pack's LabPBR maps under Iris shader packs");
        } catch (LinkageError e) {
            TaczSpray.LOG.warn("Could not hook into Iris; painted guns get no LabPBR maps under shaders", e);
        }
    }

    /** Separate, so that nothing of Iris is resolved before the checks above. */
    private static final class Loader implements PBRTextureLoader<FinishTexture> {
        static void register() {
            PBRTextureLoaderRegistry.INSTANCE.register(FinishTexture.class, new Loader());
        }

        @Override
        public void load(FinishTexture texture, ResourceManager rm, PBRTextureConsumer consumer) {
            long started = System.nanoTime();
            try {
                DynamicTexture specular = texture.specular();
                if (specular != null) {
                    consumer.acceptSpecularTexture(specular);
                }
                ResourceLocation normal = texture.normal(rm);
                if (normal != null) {
                    long reading = System.nanoTime();
                    SimpleTexture n = new SimpleTexture(normal);
                    n.load(rm);
                    consumer.acceptNormalTexture(n);
                    Meter.RENDER.lap(Meter.Seg.NORMAL, reading);
                }
            } catch (IOException | RuntimeException e) {
                if (reported.add(e.toString())) {
                    TaczSpray.LOG.warn("Could not make the LabPBR maps for a painted gun", e);
                }
            }
            Meter.RENDER.lap(Meter.Seg.PBR, started);
        }
    }
}
