package io.github.ryukadev.taczspray;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * The running world's mode: read from {@code <world>/taczspray/mode.toml} as the server starts (written there first,
 * from the owner's {@code default_mode}, when the world has none) and the same until it stops. The one owner of the
 * mode; everything else asks here. A file that cannot be read is logged and gives spray mode for this run, and is left
 * as it is.
 */
@EventBusSubscriber(modid = TaczSpray.MOD_ID)
public final class WorldMode {
    private static volatile Mode current;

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

    @SubscribeEvent
    public static void aboutToStart(ServerAboutToStartEvent event) {
        MinecraftServer server = event.getServer();
        Path file = server.getWorldPath(LevelResource.ROOT).resolve(TaczSpray.MOD_ID).resolve(ModeFile.NAME).normalize();
        Mode mode = read(file);
        current = mode;
        TaczSpray.LOG.info("This world is in {} mode ({})", mode.key(), file);
        dropUncraftable(server.getRecipeManager(), mode);
        if (mode == Mode.UNLOCK) {
            FinishTables.tellPoolProblems();
        }
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        current = null;
    }

    private static Mode read(Path file) {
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
            TaczSpray.LOG.error("Could not read {}: {}. The world starts in spray mode this time; the file is left as it "
                    + "is: write mode = \"spray\" or mode = \"unlock\" in it and restart", file, e.getMessage());
            return Mode.SPRAY;
        }
    }

    /**
     * The recipes first loaded before the mode was known, with every can recipe either mode allows: those this world's
     * mode does not allow are taken out before anyone joins (a {@code /reload} later knows the mode and leaves them out
     * itself).
     */
    private static void dropUncraftable(RecipeManager recipes, Mode mode) {
        List<RecipeHolder<?>> kept = new ArrayList<>();
        List<ResourceLocation> dropped = new ArrayList<>();
        for (RecipeHolder<?> recipe : recipes.getRecipes()) {
            ResourceLocation id = recipe.id();
            if (id.getNamespace().equals(TaczSpray.MOD_ID) && !Settings.craftable(id.getPath(), mode)) {
                dropped.add(id);
            } else {
                kept.add(recipe);
            }
        }
        if (!dropped.isEmpty()) {
            recipes.replaceRecipes(kept);
            TaczSpray.LOG.info("Not craftable in {} mode: {}", mode.key(), dropped);
        }
    }
}
