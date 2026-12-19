package io.github.ryukadev.taczspray.region;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** A TaCZ release jar's default gun pack and TaCZ's own animations, read straight from the jar as the generator reads. */
final class JarPack {
    private static final String PACK = "assets/tacz/custom/tacz_default_gun/assets/tacz/";
    private static final String ANIMATIONS = "assets/tacz/animations/";

    private JarPack() {
    }

    /** Whether the release's default gun pack has the gun. */
    static boolean has(ZipFile zip, String gun) {
        return zip.getEntry(PACK + GunInputs.displayPath(gun)) != null;
    }

    /** Every gun the release's default gun pack has: each display file's name. */
    static java.util.Set<String> guns(ZipFile zip) {
        String dir = PACK + "display/guns/";
        java.util.Set<String> out = new java.util.TreeSet<>();
        zip.stream().map(ZipEntry::getName).filter(n -> n.startsWith(dir) && n.endsWith("_display.json")
                        && n.indexOf('/', dir.length()) < 0)
                .forEach(n -> out.add(n.substring(dir.length(), n.length() - "_display.json".length())));
        return out;
    }

    static GunInputs.Files files(ZipFile zip) {
        return new GunInputs.Files() {
            @Override
            public byte[] pack(String path, int maxBytes) {
                return read(PACK + path, maxBytes);
            }

            @Override
            public byte[] internalAnimation(String name, int maxBytes) {
                return read(ANIMATIONS + name, maxBytes);
            }

            private byte[] read(String name, int maxBytes) {
                ZipEntry e = zip.getEntry(name);
                if (e == null || e.isDirectory()) {
                    return null;
                }
                try (InputStream in = zip.getInputStream(e)) {
                    return GunInputs.Files.readAtMost(in, maxBytes, name);
                } catch (IOException x) {
                    throw new UncheckedIOException(x);
                }
            }
        };
    }
}
