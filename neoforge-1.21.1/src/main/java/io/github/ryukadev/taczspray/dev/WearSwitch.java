package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.Settings;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.ClientCatalog;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns {@code [wear] show} on or off as an owner does, for development checks in a singleplayer world: the line in the
 * settings file, {@code /reload} once the game has read the file again, then waits for the client to be told.
 */
final class WearSwitch {
    enum State { WAITING, DONE, FAILED }

    /** A reload reads the gun packs again. */
    private static final int PATIENCE = 1200;
    private static final Pattern LINE = Pattern.compile("(?m)^([ \\t]*show[ \\t]*=[ \\t]*)\\S.*$");
    private final boolean show;
    private boolean asked;
    private int waited;

    private WearSwitch(boolean show) {
        this.show = show;
    }

    static WearSwitch to(boolean show) {
        Path file = FinishTables.folder().resolve("settings.toml");
        WearSwitch s = new WearSwitch(show);
        try {
            String text = Files.readString(file);
            Matcher line = LINE.matcher(text);
            int section = text.indexOf("[wear]");
            if (section < 0 || !line.find(section)) {
                throw new IOException("no [wear] show in it");
            }
            byte[] edited = (text.substring(0, line.end(1)) + show + text.substring(line.end()))
                    .getBytes(StandardCharsets.UTF_8);
            // over the old text, then cut to length: the game, which reads it when it changes, never finds it empty
            try (FileChannel out = FileChannel.open(file, StandardOpenOption.WRITE)) {
                out.write(ByteBuffer.wrap(edited), 0);
                out.truncate(edited.length);
            }
        } catch (IOException e) {
            TaczSpray.LOG.error("[wear] could not edit {}", file, e);
            s.waited = PATIENCE;
        }
        return s;
    }

    /** Once a client tick, until it is no longer waiting. */
    State tick(Minecraft mc) {
        if (asked && ClientCatalog.wear().shown() == show) {
            return State.DONE;
        }
        MinecraftServer server = mc.getSingleplayerServer();
        if (++waited > PATIENCE || server == null) {
            return State.FAILED;
        }
        if (!asked && Settings.wearShown() == show) {
            asked = true;
            server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
                    "reload"));
        }
        return State.WAITING;
    }
}
