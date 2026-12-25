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
    private static final ForgeConfigSpec.IntValue PAINTED_HELD_GUNS;
    /** How many painted guns on display blocks are drawn with their paint, until the file has been read. */
    public static final int PAINTED_DISPLAY_GUNS_DEFAULT = 32;
    /**
     * How many painted guns on others are drawn with their paint, until the file has been read. So many, and the
     * quarter more that keep their paint while guns come and go, take no more than 3 ms a frame at the median and 6 ms
     * at the 99th percentile longer to draw than plain ones (composing their textures left out), measured with TaCZ
     * 1.2.0's low-detail models on a mid-range laptop.
     */
    public static final int PAINTED_HELD_GUNS_DEFAULT = 38;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("TaCZ Spray Paint: the player's settings, for this game only. They change nothing on a server",
                "and nothing other players see.").push("shaders");
        SEE_THROUGH_GLASS = b.comment("Glass on painted guns, while a shader pack is on: true draws it see-through, as",
                "without one; false draws it as solid paint. If the glass on a gun shows as a hole, comes out",
                "black, or flickers with the shader pack in use, set this to false. Without a shader pack it",
                "does nothing.")
                .define("see_through_glass", true);
        b.pop();
        b.push("displays");
        PAINTED_DISPLAY_GUNS = b.comment("Painted guns on TaCZ's gun pegboards and display cases: how many of the nearest are",
                "drawn with their paint. One drawn with its paint costs the game more than a plain one, so the rest",
                "are drawn plain. Lower it if a wall of painted guns makes the game stutter, or raise it on a fast",
                "computer; 0 draws them all plain.",
                "Guns in item frames and in hands are not counted.")
                .defineInRange("painted_display_guns", PAINTED_DISPLAY_GUNS_DEFAULT, 0, SettingsForm.MOST_GUNS);
        b.pop();
        b.push("others");
        PAINTED_HELD_GUNS = b.comment("Guns with a finish on other players and on mobs and armor stands (in either hand, or on",
                "their back): how many of the nearest are drawn with their finish. One drawn with its finish costs the",
                "game more than a plain one, so the rest are drawn plain. Counted gun by gun, in spray mode and in",
                "unlock mode alike. The player's own guns are never counted and always show their finish.",
                "Lower it if a crowd with painted guns makes the game stutter, or raise it on a fast computer; 0 draws them all plain.",
                "Guns on the ground, in item frames and on display blocks are not counted.")
                .defineInRange("painted_held_guns", PAINTED_HELD_GUNS_DEFAULT, 0, SettingsForm.MOST_GUNS);
        b.pop();
        SPEC = b.build();
    }

    private PlayerSettings() {
    }

    /** The settings as the page shows them; the loader has put right what was wrong in the file by then. */
    public static SettingsForm.Field<Boolean> pageGlass() {
        return SettingsForm.flag(seeThroughGlass(), true);
    }

    public static SettingsForm.Field<Integer> pageDisplayGuns() {
        return SettingsForm.guns(paintedDisplayGuns(), PAINTED_DISPLAY_GUNS_DEFAULT);
    }

    public static SettingsForm.Field<Integer> pageHeldGuns() {
        return SettingsForm.guns(paintedHeldGuns(), PAINTED_HELD_GUNS_DEFAULT);
    }

    /**
     * Writes what the settings page changed of these, and nothing else. They apply at once.
     *
     * @return false when it could not be written (logged)
     */
    public static boolean write(SettingsForm form) {
        try {
            form.glass().toWrite().ifPresent(SEE_THROUGH_GLASS::set);
            form.displayGuns().toWrite().ifPresent(PAINTED_DISPLAY_GUNS::set);
            form.heldGuns().toWrite().ifPresent(PAINTED_HELD_GUNS::set);
            if (form.glass().toWrite().isPresent() || form.displayGuns().toWrite().isPresent()
                    || form.heldGuns().toWrite().isPresent()) {
                SPEC.save();
            }
            return true;
        } catch (RuntimeException e) {
            TaczSpray.LOG.error("Could not write {}", FILE, e);
            return false;
        }
    }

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

    /**
     * How many of the nearest painted guns on others are drawn with their paint; the default until the file has been
     * read, and while it is being read again (asked each frame).
     */
    public static int paintedHeldGuns() {
        try {
            return SPEC.isLoaded() ? PAINTED_HELD_GUNS.get() : PAINTED_HELD_GUNS_DEFAULT;
        } catch (RuntimeException e) {
            return PAINTED_HELD_GUNS_DEFAULT;
        }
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
