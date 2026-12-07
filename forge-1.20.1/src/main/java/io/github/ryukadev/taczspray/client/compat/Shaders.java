package io.github.ryukadev.taczspray.client.compat;

import io.github.ryukadev.taczspray.TaczSpray;
import net.irisshaders.iris.api.v0.IrisApi;
import net.minecraftforge.fml.ModList;

/**
 * Whether a shader pack is drawing the game (through Oculus). A shader pack draws a held gun in a pass of its own
 * where blending is whatever that pack makes of it, so glass on a gun is drawn as solid paint while one is on.
 *
 * <p>Only Oculus's public API is touched, and only once Oculus is known to be there.
 */
public final class Shaders {
    private static final String API = "net.irisshaders.iris.api.v0.IrisApi";
    /** Null until first asked. */
    private static Boolean there;

    private Shaders() {
    }

    /** Whether a shader pack is in use now. */
    public static boolean inUse() {
        if (there == null) {
            there = ModList.get().isLoaded("oculus") && present();
        }
        if (!there) {
            return false;
        }
        try {
            return Api.inUse();
        } catch (LinkageError | RuntimeException e) {
            there = false;
            TaczSpray.LOG.warn("Could not ask Oculus whether a shader pack is on; glass on guns is drawn as without "
                    + "one", e);
            return false;
        }
    }

    private static boolean present() {
        try {
            Class.forName(API, false, Shaders.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /** Separate, so that nothing of Oculus is resolved before the checks above. */
    private static final class Api {
        static boolean inUse() {
            return IrisApi.getInstance().isShaderPackInUse();
        }
    }
}
