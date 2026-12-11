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
    private static final ForgeConfigSpec.IntValue PAINTED_DISPLAY_GUNS;
    /** How many painted guns on display blocks are drawn with their paint, until the file has been read. */
    public static final int PAINTED_DISPLAY_GUNS_DEFAULT = 32;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("TaCZ Spray Paint: your own settings, for this game only. They change nothing on a server",
                "and nothing other players see.").push("shaders");
        SEE_THROUGH_GLASS = b.comment("Glass on painted guns, while a shader pack is on: true draws it see-through, as",
                "without one; false draws it as solid paint. If the glass on a gun shows as a hole, comes out",
                "black, or flickers with your shader pack, set this to false. Without a shader pack it does nothing.")
                .define("see_through_glass", true);
        b.pop();
        b.push("displays");
        PAINTED_DISPLAY_GUNS = b.comment("Painted guns on TaCZ's gun pegboards and display cases: how many of the nearest are",
                "drawn with their paint. One drawn with its paint costs the game more than a plain one, so the rest",
                "are drawn plain. Lower it if a wall of painted guns makes the game stutter, or raise it on a fast",
                "computer; 0 draws them all plain.",
                "Guns in item frames and in hands are not counted.")
                .defineInRange("painted_display_guns", PAINTED_DISPLAY_GUNS_DEFAULT, 0, 4096);
        b.pop();
        SPEC = b.build();
    }

    private PlayerSettings() {
    }

    /**
     * Whether glass is drawn see-through under a shader pack; the default until the file has been read, and while it is
     * being read again (asked for each gun drawn, this is never to throw into the game's drawing).
     */
    /**
     * How many of the nearest painted guns on display blocks are drawn with their paint; the default until the file
     * has been read, and while it is being read again (asked each frame).
     */
    public static int paintedDisplayGuns() {
        try {
            return SPEC.isLoaded() ? PAINTED_DISPLAY_GUNS.get() : PAINTED_DISPLAY_GUNS_DEFAULT;
        } catch (RuntimeException e) {
            return PAINTED_DISPLAY_GUNS_DEFAULT;
        }
    }

    public static boolean seeThroughGlass() {
        try {
            return !SPEC.isLoaded() || SEE_THROUGH_GLASS.get();
        } catch (RuntimeException e) {
            return true;
        }
    }
}
