package io.github.ryukadev.taczspray;

import io.github.ryukadev.taczspray.client.region.AheadGate.Prewarm;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.Arrays;

/**
 * The player's own switches, {@code config/taczspray/client.toml}: only a game with a screen has the file (NeoForge
 * writes it, with these comments, on the first start), and only that game reads it. A server's owner has nothing to
 * set here. Read each time it is asked: an edit to the file applies once NeoForge has reloaded it.
 */
public final class PlayerSettings {
    public static final String FILE = TaczSpray.MOD_ID + "/client.toml";
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue SEE_THROUGH_GLASS;
    private static final ModConfigSpec.IntValue PAINTED_DISPLAY_GUNS;
    private static final ModConfigSpec.IntValue PAINTED_HELD_GUNS;
    private static final ModConfigSpec.BooleanValue CLOSE_WHEN_HURT;
    private static final ModConfigSpec.ConfigValue<String> PREWARM;
    private static final ModConfigSpec.IntValue TITLE_THREADS;
    private static final ModConfigSpec.BooleanValue GENERATE_REGIONS;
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
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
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
        b.push("screen");
        CLOSE_WHEN_HURT = b.comment("Whether the My Finishes screen, and a draw opened from it, closes when the player takes",
                "damage. Death closes it either way.")
                .define("close_when_hurt", true);
        b.pop();
        b.push("regions");
        PREWARM = b.comment("Which part of a gun a finish covers is worked out from the gun pack's files, once for each",
                "gun: a fraction of a second to some seconds on one processor core, then kept on disk. Until then",
                "the gun shows without its finish. This setting is when it is worked out before a gun is seen:",
                "default_guns: on the title screen for TaCZ's own guns, and in a world, while a screen such as the",
                "inventory or the pause menu is open, for the guns that can have a finish there.",
                "all_guns: as default_guns, and on the title screen for the guns of every installed gun pack.",
                "in_game: in a world only, while a screen is open.",
                "off: not before a gun is seen with a finish.",
                "On a computer with one or two processors it is never done in a world.",
                "It stops at once when the screen is closed or a world is opened.")
                .defineInList("prewarm", Prewarm.DEFAULT_GUNS.key(), Arrays.stream(Prewarm.values()).map(Prewarm::key)
                        .toList());
        TITLE_THREADS = b.comment("How many guns are worked out at once on the title screen with prewarm = \"all_guns\": more",
                "take less time and use more of the processor and of the memory; with little memory left there are",
                "fewer. With the other values, and in a world, it is one.")
                .defineInRange("title_threads", 1, 1, 4);
        GENERATE_REGIONS = b.comment("Whether guns are worked out on this computer at all. false: only what is on disk already,",
                "or came with a modpack, is used, and other guns show without their finishes. A gun already found to",
                "have none is looked for again once the game is restarted or its resources are reloaded.")
                .define("generate_regions", true);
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

    public static SettingsForm.Field<Boolean> pageCloseWhenHurt() {
        return SettingsForm.flag(closeWhenHurt(), true);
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
            form.closeWhenHurt().toWrite().ifPresent(CLOSE_WHEN_HURT::set);
            if (form.glass().toWrite().isPresent() || form.displayGuns().toWrite().isPresent()
                    || form.heldGuns().toWrite().isPresent() || form.closeWhenHurt().toWrite().isPresent()) {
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

    /** Whether taking damage closes the My Finishes screen; the default until the file has been read. */
    public static boolean closeWhenHurt() {
        try {
            return !SPEC.isLoaded() || Settings.on(CLOSE_WHEN_HURT);
        } catch (RuntimeException e) {
            return true;
        }
    }

    /**
     * When regions are worked out before a gun is seen: not until the file has been read, so that a player who turned
     * it off never has any.
     */
    public static Prewarm prewarm() {
        try {
            return SPEC.isLoaded() ? Prewarm.of(PREWARM.get(), Prewarm.DEFAULT_GUNS) : Prewarm.OFF;
        } catch (RuntimeException e) {
            return Prewarm.OFF;
        }
    }

    /** How many regions are worked out at once on the title screen, where every pack's are. */
    public static int titleThreads() {
        try {
            return SPEC.isLoaded() ? TITLE_THREADS.get() : 1;
        } catch (RuntimeException e) {
            return 1;
        }
    }

    /** Whether regions are worked out on this computer; until the file has been read, they are. Asked on any thread. */
    public static boolean generateRegions() {
        try {
            return !SPEC.isLoaded() || Settings.on(GENERATE_REGIONS);
        } catch (RuntimeException e) {
            return true;
        }
    }

    /**
     * Whether glass is drawn see-through under a shader pack; the default until the file has been read, and while it is
     * being read again (asked for each gun drawn, this is never to throw into the game's drawing).
     */
    public static boolean seeThroughGlass() {
        try {
            return !SPEC.isLoaded() || Settings.on(SEE_THROUGH_GLASS);
        } catch (RuntimeException e) {
            return true;
        }
    }
}
