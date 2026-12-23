package io.github.ryukadev.taczspray.client.compat;

import io.github.ryukadev.taczspray.TaczSpray;
import net.irisshaders.iris.api.v0.IrisApi;
import net.minecraftforge.fml.ModList;

/**
 * Whether a shader pack is drawing the game (through Oculus). A shader pack draws a held gun in a pass of its own
 * where blending is whatever that pack makes of it: most draw a gun's glass as without one, some opaque. The player
 * can have glass drawn as solid paint while one is on ({@code PlayerSettings}).
 *
 * <p>Only Oculus's public API is touched here, and only once Oculus is known to be there; what it does not say of the
 * guns' maps {@link OculusPbr} finds out.
 */
public final class Shaders {
    private static final String API = "net.irisshaders.iris.api.v0.IrisApi";
    /** Null until first asked. */
    private static Boolean there;
    /** Whether the shader mod asks this one for painted guns' maps: its loader is registered. */
    private static boolean asked;

    private Shaders() {
    }

    /** The loader that hands painted guns' maps to the shader mod was registered. Client setup. */
    static void loaderRegistered() {
        asked = true;
    }

    /**
     * Whether a painted gun's specular map is wanted now: a shader pack is in use that draws with them, and the shader
     * mod asks this one for painted guns'.
     */
    public static boolean wantMaps() {
        return asked && inUse() && used();
    }

    private static boolean used() {
        try {
            return OculusPbr.used();
        } catch (LinkageError | RuntimeException e) {
            asked = false;
            TaczSpray.LOG.warn("Could not ask Oculus whether the shader pack draws with specular maps; painted guns have "
                    + "none under one", e);
            return false;
        }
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
                    + "one, and the see_through_glass setting does nothing", e);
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
