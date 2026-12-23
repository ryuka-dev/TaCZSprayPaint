package io.github.ryukadev.taczspray.dev;

import com.mojang.blaze3d.platform.NativeImage;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.resource.GunDisplayInstance;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.ClientCatalog;
import io.github.ryukadev.taczspray.client.FinishTexture;
import io.github.ryukadev.taczspray.client.FinishTextures;
import io.github.ryukadev.taczspray.client.Holder;
import io.github.ryukadev.taczspray.client.NativeImages;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Development check, off unless the game is started with {@code -Dtaczspray.texdump=<directory>}: in a singleplayer
 * world, with no input, composes the texture of every finish in the finish table the game runs with (the mod's own,
 * the shipped paintings and the server owner's folder) on the installed TaCZ, close-up and far model, at two wears
 * each, and writes the SHA-256 of each one's pixels to {@code <directory>/dump.tsv}, and of the specular map made from
 * it under a shader pack, where the gun pack has one, on a line of its own ({@code <name>-specular})
 * ({@code [texdump]} in the log; then it quits). Two runs, or a run before and after a change, are then compared with
 * {@code private/tools/dumpcmp.py}: a change that should leave the pixels alone must leave every line alone. Moving
 * finishes are taken at {@link #AT} ms on their clock. {@code -Dtaczspray.texdump.png=true} also writes each texture
 * as a PNG, to look at what differs (they hold the gun pack's texture: they stay on this machine).
 *
 * <p>{@code -Dtaczspray.texdump.only=<regex>} takes only the finishes whose id it finds. {@code
 * -Dtaczspray.texdump.wear=true} takes them all three times, with wear shown, then turned off as an owner does ({@link
 * WearSwitch}; {@code dump-hidden.tsv}), then on again ({@code dump-again.tsv}), and says whether, with wear off, each
 * gun had the texture its finish has at its least wear, whatever is stored on it, and at the end the one it had at
 * first. Not part of the mod's behaviour.
 */
public final class TextureDump {
    public static final String PROPERTY = "taczspray.texdump";
    /** The moment moving finishes are taken at: not 0, so that sweeps and frames are part way through. */
    static final long AT = 1_234;
    private static final int SETTLE = 60;
    /** Ticks to wait for one texture before it counts as not composed. */
    private static final int PATIENCE = 200;

    private record Job(String finish, String gun, String look, int grade, double wear, double least, boolean far) {
        String name() {
            return name(wear);
        }

        String name(double at) {
            return finish + (far ? "-far" : "") + String.format("-w%.3f", at);
        }
    }

    private final Path out;
    private final boolean png = Boolean.getBoolean(PROPERTY + ".png");
    private final List<Job> jobs = new ArrayList<>();
    private List<String> lines = new ArrayList<>();
    private final Pattern only = Pattern.compile(System.getProperty(PROPERTY + ".only", ""));
    private final boolean threePasses = Boolean.getBoolean(PROPERTY + ".wear");
    /** With {@link #threePasses}: the lines of the passes done, and the setting on its way for the next. */
    private final List<List<String>> passes = new ArrayList<>();
    private WearSwitch wearSwitch;
    private int ticks;
    private int next;
    private int waited;
    private int failed;

    private TextureDump(Path out) {
        this.out = out;
    }

    public static boolean enabled() {
        return System.getProperty(PROPERTY) != null;
    }

    public static void start() {
        MinecraftForge.EVENT_BUS.addListener(new TextureDump(Path.of(System.getProperty(PROPERTY)))::tick);
    }

    private void tick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.player == null || mc.level == null) {
            return;
        }
        ticks++;
        if (ticks < SETTLE) {
            return;
        }
        if (ticks == SETTLE) {
            plan();
            return;
        }
        if (wearSwitch != null) {
            WearSwitch.State state = wearSwitch.tick(mc);
            if (state == WearSwitch.State.FAILED) {
                TaczSpray.LOG.error("[texdump] wear: the setting was not taken up");
                mc.stop();
            } else if (state == WearSwitch.State.DONE) {
                TaczSpray.LOG.info("[texdump] wear: {}", ClientCatalog.wear());
                wearSwitch = null;
            }
            return;
        }
        // as many as compose this tick: the compositor makes one new texture every few milliseconds at most
        long until = System.nanoTime() + 40_000_000L;
        while (next < jobs.size() && System.nanoTime() < until) {
            if (!take(jobs.get(next))) {
                if (++waited > PATIENCE) {
                    lines.add(jobs.get(next).name() + "\tnot composed");
                    failed++;
                    next++;
                    waited = 0;
                }
                return;
            }
            next++;
            waited = 0;
        }
        if (next == jobs.size()) {
            if (threePasses) {
                passes.add(lines);
                if (passes.size() < 3) {
                    lines = new ArrayList<>();
                    next = 0;
                    wearSwitch = WearSwitch.to(passes.size() == 2);
                    return;
                }
                lines = passes.get(0);
                judge();
            }
            finish(mc);
        }
    }

    /** What each pass with wear turned off, and on again, should have been, against what it was. */
    private void judge() {
        Map<String, String> shown = byName(passes.get(0));
        Map<String, String> hidden = byName(passes.get(1));
        Map<String, String> again = byName(passes.get(2));
        int notLeast = 0;
        int notAgain = again.size() == shown.size() ? 0 : 1;
        int worn = 0;
        for (Job job : jobs) {
            for (String part : new String[]{"", "-specular"}) {
                String least = shown.get(job.name(job.least()) + part);
                if (!Objects.equals(hidden.get(job.name() + part), least)) {
                    TaczSpray.LOG.warn("[texdump] wear: {}{} with wear off is not as at its least wear", job.name(), part);
                    notLeast++;
                }
                if (!Objects.equals(again.get(job.name() + part), shown.get(job.name() + part))) {
                    TaczSpray.LOG.warn("[texdump] wear: {}{} with wear on again is not as before", job.name(), part);
                    notAgain++;
                }
                if (!Objects.equals(shown.get(job.name() + part), least)) {
                    worn++;
                }
            }
        }
        // how many could show a difference at all: none would make the first count say nothing
        TaczSpray.LOG.info("[texdump] wear: {} textures look worn with wear on; with it off {} are not as at the least "
                + "wear; on again {} are not as before", worn, notLeast, notAgain);
        try {
            Files.write(out.resolve("dump-hidden.tsv"), passes.get(1), StandardCharsets.UTF_8);
            Files.write(out.resolve("dump-again.tsv"), passes.get(2), StandardCharsets.UTF_8);
        } catch (IOException e) {
            TaczSpray.LOG.error("[texdump] could not write the dump", e);
        }
    }

    private static Map<String, String> byName(List<String> lines) {
        Map<String, String> out = new HashMap<>();
        for (String line : lines) {
            int tab = line.indexOf('\t');
            out.put(line.substring(0, tab), line.substring(tab));
        }
        return out;
    }

    /**
     * Every finish of the table the game runs with on a gun the installed TaCZ has, close-up and far, at its least wear
     * and half way. The mod's own finishes give the same lines as when the jar's table alone was read.
     */
    private void plan() {
        try {
            for (FinishTable.Entry f : FinishTables.current().entries()) {
                if (!DevGuns.exists(f.gun()) || !only.matcher(f.id()).find()) {
                    continue;
                }
                for (double wear : new double[]{f.wearMin(), (f.wearMin() + f.wearMax()) / 2}) {
                    for (boolean far : new boolean[]{false, true}) {
                        jobs.add(new Job(f.id(), f.gun(), f.look(), f.grade(), wear, f.wearMin(), far));
                    }
                }
            }
            Files.createDirectories(out);
        } catch (IOException | RuntimeException e) {
            TaczSpray.LOG.error("[texdump] could not start", e);
            Minecraft.getInstance().stop();
            return;
        }
        TaczSpray.LOG.info("[texdump] {} textures to compose", jobs.size());
    }

    /** False while its texture is not composed yet. */
    private boolean take(Job job) {
        ItemStack gun = DevGuns.make(job.gun());
        FinishTag.write(new Finish(job.finish(), job.look(), job.grade(), 1, job.wear(), 1, 1), gun);
        GunDisplayInstance display = TimelessAPI.getGunDisplay(gun).orElse(null);
        if (display == null) {
            lines.add(job.name() + "\tno display");
            failed++;
            return true;
        }
        ResourceLocation original;
        if (job.far()) {
            var lod = display.getLodModel();
            if (lod == null) {
                lines.add(job.name() + "\tno far model");
                return true;
            }
            original = lod.getRight();
        } else {
            original = display.getModelTexture();
        }
        // the finish on the gun, for nobody: the texture as composed, through no renderer hook
        int[][] pixels = FinishTextures.instance().snapshot(gun, Holder.NONE, original, job.far(), AT);
        if (pixels == null) {
            return false;
        }
        lines.add(job.name() + "\t" + describe(pixels[0]) + "\t" + describe(pixels[1]));
        int[] specular = specular(gun, original, job.far());
        if (specular != null) {
            lines.add(job.name() + "-specular\t" + describe(specular));
        }
        if (png && passes.isEmpty()) {
            write(job.name(), pixels[0]);
            if (pixels[1] != null) {
                write(job.name() + "-glass", pixels[1]);
            }
        }
        return true;
    }

    /**
     * The specular map a shader pack would be given for this texture ({@link FinishTexture#specular}), as {@link
     * FinishTextures#snapshot} gives pixels; null when the gun pack has none for the gun.
     */
    private static int[] specular(ItemStack gun, ResourceLocation original, boolean far) {
        ResourceLocation id = FinishTextures.instance().texture(gun, Holder.NONE, original, far);
        Minecraft mc = Minecraft.getInstance();
        if (id == null || !(mc.getTextureManager().getTexture(id) instanceof FinishTexture texture)) {
            return null;
        }
        try (NativeImage image = texture.specular(mc.getResourceManager())) {
            if (image == null) {
                return null;
            }
            int[] out = new int[image.getWidth() * image.getHeight() + 2];
            out[0] = image.getWidth();
            out[1] = image.getHeight();
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    out[2 + y * image.getWidth() + x] = image.getPixelRGBA(x, y);
                }
            }
            return out;
        } catch (IOException e) {
            TaczSpray.LOG.warn("[texdump] specular of {}: {}", id, e.toString());
            return null;
        }
    }

    /** Width, height and the SHA-256 of the pixels; "-" for none. */
    private static String describe(int[] pixels) {
        if (pixels == null) {
            return "-";
        }
        ByteBuffer bytes = ByteBuffer.allocate(pixels.length * 4);
        bytes.asIntBuffer().put(pixels);
        try {
            byte[] sha = MessageDigest.getInstance("SHA-256").digest(bytes.array());
            return pixels[0] + "x" + pixels[1] + " " + HexFormat.of().formatHex(sha);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void write(String name, int[] pixels) {
        int w = pixels[0];
        int h = pixels[1];
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, w, h, pixels, 2, w);
        try {
            ImageIO.write(image, "png", out.resolve(name + ".png").toFile());
        } catch (IOException e) {
            TaczSpray.LOG.warn("[texdump] {}: {}", name, e.toString());
        }
    }

    private void finish(Minecraft mc) {
        try {
            Files.write(out.resolve("dump.tsv"), lines, StandardCharsets.UTF_8);
            TaczSpray.LOG.info("[texdump] done: {} textures, {} not composed, written to {}", lines.size(), failed,
                    out.resolve("dump.tsv"));
            // where TaCZ draws each gun from, against where its region's files name it (composing ahead of drawing
            // could take it from the region only where they are the same), and the images open
            long[] places = FinishTextures.instance().places();
            TaczSpray.LOG.info("[texdump] texture places: {} composed, {} drawn from elsewhere than the region names; "
                    + "{} images open", places[0], places[1], NativeImages.live());
        } catch (IOException e) {
            TaczSpray.LOG.error("[texdump] could not write the dump", e);
        }
        mc.stop();
    }
}
