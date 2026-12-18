package io.github.ryukadev.taczspray.region;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A gun read ahead of time, one file a gun: its name and the bytes of each of its files, as {@link GunInputs} holds
 * them, so that the census need not open other people's gun packs again. Written by {@link GunPackCorpusTest} with
 * {@code -PcorpusOut}, read by {@link RegionCensusTest} with {@code -PcensusCorpus}. The files hold third parties'
 * models and textures: they stay on this machine, never in the repository.
 */
final class GunBundle {
    private GunBundle() {
    }

    static void write(Path p, GunInputs in) throws IOException {
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(p)))) {
            o.writeUTF(in.gun());
            bytes(o, in.display());
            bytes(o, in.model());
            bytes(o, in.texture());
            bytes(o, in.farModel());
            bytes(o, in.farTexture());
            o.writeInt(in.animations().size());
            for (Map.Entry<String, byte[]> e : in.animations().entrySet()) {
                o.writeUTF(e.getKey());
                bytes(o, e.getValue());
            }
        }
    }

    static GunInputs read(Path p) throws IOException {
        try (DataInputStream i = new DataInputStream(new BufferedInputStream(Files.newInputStream(p)))) {
            String gun = i.readUTF();
            byte[] display = bytes(i);
            byte[] model = bytes(i);
            byte[] texture = bytes(i);
            byte[] farModel = bytes(i);
            byte[] farTexture = bytes(i);
            int n = i.readInt();
            Map<String, byte[]> animations = new LinkedHashMap<>();
            for (int k = 0; k < n; k++) {
                String key = i.readUTF();
                animations.put(key, bytes(i));
            }
            return new GunInputs(gun, display, model, texture, farModel, farTexture, animations);
        }
    }

    private static void bytes(DataOutputStream o, byte[] b) throws IOException {
        if (b == null) {
            o.writeInt(-1);
            return;
        }
        o.writeInt(b.length);
        o.write(b);
    }

    private static byte[] bytes(DataInputStream i) throws IOException {
        int n = i.readInt();
        if (n < 0) {
            return null;
        }
        byte[] b = new byte[n];
        i.readFully(b);
        return b;
    }
}
