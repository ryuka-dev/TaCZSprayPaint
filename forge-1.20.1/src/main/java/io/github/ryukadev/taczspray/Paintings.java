package io.github.ryukadev.taczspray;

import net.minecraftforge.fml.ModList;

import java.io.IOException;
import java.nio.file.Path;

/**
 * The finishes painted by hand that come in this mod's own files ({@link ShippedPaintings}), read the first time they
 * are asked for and kept: neither the files nor the installed TaCZ change while the game runs. The server's table
 * and the client's textures both ask here.
 */
public final class Paintings {
    private static volatile ShippedPaintings shipped;

    private Paintings() {
    }

    public static ShippedPaintings shipped() {
        ShippedPaintings found = shipped;
        if (found == null) {
            synchronized (Paintings.class) {
                found = shipped;
                if (found == null) {
                    found = read();
                    shipped = found;
                }
            }
        }
        return found;
    }

    private static ShippedPaintings read() {
        try {
            Path root = ModList.get().getModFileById(TaczSpray.MOD_ID).getFile()
                    .findResource("assets", TaczSpray.MOD_ID, "painted");
            ShippedPaintings read = ShippedPaintings.read(root, Layouts.load(TaczRelease.version()));
            // before the TaCZ they are for, the reading has said so itself
            if (ReleaseFamily.compare(TaczRelease.version(), ShippedPaintings.SINCE) >= 0) {
                TaczSpray.LOG.info("{} painted finishes of the mod's own on TaCZ {}", read.entries().size(),
                        TaczRelease.version());
            }
            return read;
        } catch (IOException | RuntimeException e) {
            TaczSpray.LOG.error("The mod's own painted finishes are left out: {}", e.toString());
            return ShippedPaintings.NONE;
        }
    }
}
