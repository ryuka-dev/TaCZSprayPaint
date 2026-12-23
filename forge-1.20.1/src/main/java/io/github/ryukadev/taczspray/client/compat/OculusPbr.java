package io.github.ryukadev.taczspray.client.compat;

import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.FinishTexture;
import io.github.ryukadev.taczspray.client.perf.Meter;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.texture.pbr.loader.PBRTextureLoader;
import net.irisshaders.iris.texture.pbr.loader.PBRTextureLoaderRegistry;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraftforge.fml.ModList;

import javax.annotation.Nullable;
import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.HashSet;
import java.util.Set;

/**
 * Gives painted guns the gun pack's LabPBR maps under an Oculus shader pack, as Oculus gives the guns' own textures:
 * Oculus finds {@code _s} and {@code _n} maps only for textures read from a file, and a painted gun's texture is
 * composed in memory. The specular map comes with the texture, composed and uploaded with it ({@link
 * FinishTexture#specular}). The only class that touches Oculus; loaded only when an Oculus with this loader API is
 * present. Oculus owns the maps it is handed and closes them with the painted texture.
 */
public final class OculusPbr {
    private static final String REGISTRY = "net.irisshaders.iris.texture.pbr.loader.PBRTextureLoaderRegistry";
    private static final Set<String> reported = new HashSet<>();

    private OculusPbr() {
    }

    /** Registers the loader when Oculus and its loader API are there; otherwise does nothing. Client setup only. */
    public static void registerIfPresent() {
        if (!ModList.get().isLoaded("oculus")) {
            return;
        }
        try {
            Class.forName(REGISTRY, false, OculusPbr.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            TaczSpray.LOG.info("This Oculus has no texture loader API; painted guns get no LabPBR maps under shaders");
            return;
        }
        try {
            Loader.register();
            Shaders.loaderRegistered();
            TaczSpray.LOG.info("Painted guns get the gun pack's LabPBR maps under Oculus shader packs");
        } catch (LinkageError e) {
            TaczSpray.LOG.warn("Could not hook into Oculus; painted guns get no LabPBR maps under shaders", e);
        }
    }

    /**
     * Whether the shader pack in use draws with such maps, as far as can be told: most do only once the player has
     * them do so in the pack's settings, and until then Oculus asks for none. Only once the loader is registered.
     */
    static boolean used() {
        return Pipeline.used();
    }

    /** Separate, as {@link Loader}. */
    private static final class Pipeline {
        /** Oculus keeps to itself whether it hands textures' maps to the pack; null where this one says it otherwise. */
        @Nullable
        private static final VarHandle BINDS_MAPS = find();

        static boolean used() {
            if (BINDS_MAPS == null) {
                return true;   // made, and handed over where asked for: for nothing at worst
            }
            return Iris.getPipelineManager().getPipelineNullable() instanceof IrisRenderingPipeline p
                    && (boolean) BINDS_MAPS.get(p);
        }

        @Nullable
        private static VarHandle find() {
            try {
                return MethodHandles.privateLookupIn(IrisRenderingPipeline.class, MethodHandles.lookup())
                        .findVarHandle(IrisRenderingPipeline.class, "shouldBindPBR", boolean.class);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                TaczSpray.LOG.info("This Oculus does not say whether a shader pack draws with specular maps: painted "
                        + "guns' are made under every pack ({})", e.toString());
                return null;
            }
        }
    }

    /** Separate, so that nothing of Oculus is resolved before the checks above. */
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
