package io.github.ryukadev.taczspray;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.electronwill.nightconfig.core.file.FileNotFoundAction;
import com.electronwill.nightconfig.toml.TomlFormat;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.config.ConfigFileTypeHandler;
import net.minecraftforge.fml.config.ConfigTracker;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A settings file as it is on disk now, and written in one go. The watcher Forge reads changed files by passes over a
 * change that reaches it as several at once, as one saving in an editor may (night-config 3.6 leaves out an event counted
 * more than once), and what was changed is then not known before the file changes again. It also reads a file with a
 * mistake into what is loaded, up to the mistake. NeoForge's gathers the changes, and reads into a copy.
 */
final class SettingsFile {
    /** A file the game has loaded by its name, or null; the tests have their own. */
    static Function<String, CommentedFileConfig> loaded = name -> {
        var config = ConfigTracker.INSTANCE.fileMap().get(name);
        return config != null && config.getConfigData() instanceof CommentedFileConfig file ? file : null;
    };

    private SettingsFile() {
    }

    /**
     * Has the settings be what the file says, on any thread; one that is not loaded yet, or not there, is left to the
     * game.
     *
     * @return false when it could not be read (logged): what was in effect stays, and nothing may be written over it
     */
    static boolean readAgain(String name, ForgeConfigSpec spec) {
        CommentedFileConfig file = loaded.apply(name);
        if (file == null) {
            return true;
        }
        try {
            for (int tries = 0; tries < 3; tries++) {
                if (Files.notExists(file.getNioPath())) {
                    return true;
                }
                // on its own first: a file with a mistake would leave half of it in what is loaded
                CommentedConfig now = TomlFormat.instance().createParser().parse(file.getNioPath(),
                        FileNotFoundAction.THROW_ERROR);
                if (now.isEmpty()) {
                    // an editor may be about to write it; every setting would be put back to its default
                    TaczSpray.LOG.error("{} is empty: the settings before it stay in effect", name);
                    return false;
                }
                if (same(now, file)) {
                    if (!spec.isCorrect(now)) {
                        if (!writable(name, file)) {
                            return false;
                        }
                        TaczSpray.LOG.warn("{} has entries that are missing or not known; it is put right, and what it "
                                + "was is kept beside it", name);
                        ConfigFileTypeHandler.backUpConfig(file);
                        spec.correct(file);
                        file.save();
                    }
                    takeUp(spec);
                    return true;
                }
                file.load();
            }
            TaczSpray.LOG.error("{} could not be read: it keeps changing, or could not be written before", name);
        } catch (RuntimeException e) {
            TaczSpray.LOG.error("{} could not be read: the settings before it stay in effect", name, e);
        }
        return false;
    }

    private static boolean same(UnmodifiableConfig now, UnmodifiableConfig before) {
        try {
            return now.valueMap().equals(before.valueMap());
        } catch (RuntimeException e) {
            // the game is reading it at this moment
            return false;
        }
    }

    /**
     * Whether it can be written now, asked before anything is changed: once a writing has failed, night-config does not
     * read the file any more until one succeeds.
     */
    private static boolean writable(String name, CommentedFileConfig file) {
        if (Files.notExists(file.getNioPath())) {
            return true;
        }
        try (FileChannel open = FileChannel.open(file.getNioPath(), StandardOpenOption.WRITE)) {
            return open.isOpen();
        } catch (IOException e) {
            TaczSpray.LOG.error("{} cannot be written", name, e);
            return false;
        }
    }

    private static void takeUp(ForgeConfigSpec spec) {
        spec.afterReload();
        keep(spec);
    }

    /**
     * Asks for every setting once, after the file was read: what was asked for is what stays in effect when the game reads
     * a file with a mistake next, and the rest would be its default.
     */
    static void keep(ForgeConfigSpec spec) {
        keep(spec.getValues());
    }

    private static void keep(UnmodifiableConfig values) {
        for (Object value : values.valueMap().values()) {
            if (value instanceof ForgeConfigSpec.ConfigValue<?> setting) {
                setting.get();
            } else if (value instanceof UnmodifiableConfig section) {
                keep(section);
            }
        }
    }

    /**
     * Writes these settings and leaves the rest of the file as it is, an edit by hand the game has not taken up too. All in
     * one go: were the file written for each, the game would read it in between, over what is set after that.
     *
     * @return false when it could not be written (logged)
     */
    static boolean write(String name, ForgeConfigSpec spec, Map<ForgeConfigSpec.ConfigValue<?>, Object> settings) {
        if (settings.isEmpty()) {
            return true;
        }
        @Nullable CommentedFileConfig file = loaded.apply(name);
        if (file == null) {
            TaczSpray.LOG.error("{} is not loaded, nothing was written", name);
            return false;
        }
        if (!readAgain(name, spec) || !writable(name, file)) {
            return false;
        }
        try {
            settings.forEach((setting, value) -> {
                List<String> path = setting.getPath();
                int last = path.size() - 1;
                // the section's own: setting it by the file writes the file each time
                file.<Config>get(path.subList(0, last)).set(List.of(path.get(last)), value);
            });
            file.save();
            takeUp(spec);
            return true;
        } catch (RuntimeException e) {
            TaczSpray.LOG.error("Could not write {}", name, e);
            return false;
        }
    }
}
