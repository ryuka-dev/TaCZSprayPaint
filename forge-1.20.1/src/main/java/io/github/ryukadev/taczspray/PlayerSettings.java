package io.github.ryukadev.taczspray;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * The player's own switches, {@code config/taczspray/client.toml}: only a game with a screen has the file (Forge
 * writes it, with these comments, on the first start), and only that game reads it. A server's owner has nothing to
 * set here. Read each time it is asked: an edit to the file applies once Forge has reloaded it.
 */
public final class PlayerSettings {
    public static final String FILE = TaczSpray.MOD_ID + "/client.toml";
    public static final ForgeConfigSpec SPEC;
    private static final ForgeConfigSpec.BooleanValue SEE_THROUGH_GLASS;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("TaCZ Spray Paint: your own settings, for this game only. They change nothing on a server",
                "and nothing other players see.").push("shaders");
        SEE_THROUGH_GLASS = b.comment("Glass on painted guns, while a shader pack is on: true draws it see-through, as",
                "without one; false draws it as solid paint. If the glass on a gun shows as a hole, comes out",
                "black, or flickers with your shader pack, set this to false. Without a shader pack it does nothing.")
                .define("see_through_glass", true);
        b.pop();
        SPEC = b.build();
    }

    private PlayerSettings() {
    }

    /**
     * Whether glass is drawn see-through under a shader pack; the default until the file has been read, and while it is
     * being read again (asked for each gun drawn, this is never to throw into the game's drawing).
     */
    public static boolean seeThroughGlass() {
        try {
            return !SPEC.isLoaded() || SEE_THROUGH_GLASS.get();
        } catch (RuntimeException e) {
            return true;
        }
    }
}
