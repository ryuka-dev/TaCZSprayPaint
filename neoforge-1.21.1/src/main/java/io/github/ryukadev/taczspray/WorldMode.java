package io.github.ryukadev.taczspray;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * The running world's mode: read from {@code <world>/taczspray/mode.toml} as the server starts (written there first,
 * from the owner's {@code default_mode}, when the world has none) and the same until it stops. The one owner of the
 * mode; everything else asks here. A file that is there but cannot be read stops the world from starting (in single
 * player the game ends with a crash report): an unlock-mode world started in spray mode would let anyone craft cans
 * and paint guns. The file is left as it is, and the report says what to write in it. It is thrown as the server
 * starts, not before: a single-player game waits for the world to load before it looks for a crash, and hangs on the
 * loading screen when the server fails earlier. No player is on before then.
 */
@EventBusSubscriber(modid = TaczSpray.MOD_ID)
public final class WorldMode {
    private static volatile Mode current;
    /** Why this world's mode could not be read, thrown as the server starts; null when it was. */
    @Nullable
    private static volatile String unreadable;

    private WorldMode() {
    }

    /** The running world's mode; spray mode when no world is running. */
    public static Mode current() {
        Mode m = current;
        return m == null ? Mode.SPRAY : m;
    }

    /** The running world's mode, or null before it is read (the recipes' first load) and after the world stops. */
    @Nullable
    public static Mode known() {
        return current;
    }

    private static Path file(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve(TaczSpray.MOD_ID).resolve(ModeFile.NAME).normalize();
    }

    /**
     * Where the running world's mode is changed, for someone who may change it: the whole path in single player, from
     * the world's folder on otherwise (where a server keeps its files is its own business).
     */
    public static String fileToTell(MinecraftServer server) {
        Path file = file(server);
        if (server.isSingleplayer()) {
            return file.toString();
        }
        Path world = file.getParent().getParent();
        return (world.getParent() == null ? file : world.getParent().relativize(file)).toString().replace('\\', '/');
    }

    @SubscribeEvent
    public static void aboutToStart(ServerAboutToStartEvent event) {
        MinecraftServer server = event.getServer();
        Path file = file(server);
        Mode mode;
        try {
            mode = read(file);
        } catch (Unreadable e) {
            unreadable = e.getMessage();
            return;
        }
        current = mode;
        TaczSpray.LOG.info("This world is in {} mode ({})", mode.key(), file);
        ModeFile.defaultNotApplied(mode, Settings.defaultMode(), file.toString()).ifPresent(TaczSpray.LOG::warn);
        // the recipes loaded before the mode was known, with every one either mode allows
        CraftingRecipes.dropUncraftable(server.getRecipeManager(), mode);
        if (mode == Mode.UNLOCK) {
            FinishTables.tellPoolProblems();
        }
    }

    @SubscribeEvent
    public static void starting(ServerStartingEvent event) {
        String why = unreadable;
        if (why != null) {
            unreadable = null;
            throw new IllegalStateException(why);
        }
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        current = null;
        unreadable = null;
    }

    private static final class Unreadable extends Exception {
        Unreadable(String why) {
            super(why, null, false, false);
        }
    }

    private static Mode read(Path file) throws Unreadable {
        // only a file known not to be there is written: one that cannot be looked at now is not overwritten
        if (Files.notExists(file)) {
            Mode mode = Settings.defaultMode();
            try {
                Files.createDirectories(file.getParent());
                Path temp = file.resolveSibling(ModeFile.NAME + ".tmp");
                Files.writeString(temp, ModeFile.text(mode), StandardCharsets.UTF_8);
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                TaczSpray.LOG.error("Could not write {} (the world starts in {} mode this time): {}", file, mode.key(),
                        e.toString());
            }
            return mode;
        }
        try {
            if (Files.size(file) > ModeFile.MAX_BYTES) {
                throw new IllegalArgumentException("longer than a mode file can be");
            }
            return ModeFile.read(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | IllegalArgumentException e) {
            String why = "TaCZ Spray Paint could not read " + file + " (" + e.getMessage() + "). It says whether this "
                    + "world is in spray or unlock mode, so the world does not start: write mode = \"spray\" or "
                    + "mode = \"unlock\" in it (or delete it, to start in settings.toml's default_mode) and start again";
            TaczSpray.LOG.error(why);
            throw new Unreadable(why);
        }
    }
}
