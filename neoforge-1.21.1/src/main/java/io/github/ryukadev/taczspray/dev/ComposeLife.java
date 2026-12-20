package io.github.ryukadev.taczspray.dev;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.resource.GunDisplayInstance;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.FinishTextures;
import io.github.ryukadev.taczspray.client.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The epoch check's composing part, on with {@code -Dtaczspray.epochcheck.compose=true}: painted guns, near and far,
 * are asked for every tick through every step, so that composing is under way as the resources are reloaded, the
 * gun packs reloaded and the world left and joined again. At the end each must come back as it was composed before
 * the first step, and every image made must be one kept or one let go of ({@link FinishTextures#leaks}). Not part
 * of the mod's behaviour.
 */
final class ComposeLife {
    /** How many finishes, each near and far. */
    private static final int FINISHES = 24;
    /** Ticks after the last step a gun may take to come back before it is counted as never composed. */
    static final int PATIENCE = 1200;
    private static final long AT = 1_234;

    private record Job(String finish, String gun, String look, int grade, double wear, boolean far) {
        String name() {
            return finish + (far ? "-far" : "");
        }
    }

    private final List<Job> jobs = new ArrayList<>();
    private final Map<String, Integer> before = new HashMap<>();
    private final Map<String, Integer> now = new HashMap<>();
    private boolean baseline = true;
    private int next;
    private int bad;

    static boolean enabled() {
        return Boolean.getBoolean("taczspray.epochcheck.compose");
    }

    ComposeLife() {
        for (FinishTable.Entry f : FinishTables.current().entries()) {
            if (jobs.size() >= 2 * FINISHES) {
                break;
            }
            if (!DevGuns.exists(f.gun())) {
                continue;
            }
            double wear = (f.wearMin() + f.wearMax()) / 2;
            jobs.add(new Job(f.id(), f.gun(), f.look(), f.grade(), wear, false));
            jobs.add(new Job(f.id(), f.gun(), f.look(), f.grade(), wear, true));
        }
    }

    /** Asks for a few of the guns: each comes back once composed. */
    void tick() {
        for (int k = 0; k < 4 && !jobs.isEmpty(); k++) {
            Job job = jobs.get(next++ % jobs.size());
            Integer hash = take(job);
            if (hash != null) {
                (baseline ? before : now).put(job.name(), hash);
            }
        }
    }

    /** Every gun came back before the first step. */
    boolean ready() {
        return before.size() == jobs.size();
    }

    /** From here on, what comes back is compared to what came back before the first step. */
    void startOver() {
        baseline = false;
        now.clear();
    }

    boolean allBack() {
        return now.size() == jobs.size();
    }

    /** Logs the result; the number of things not as expected. */
    int report(boolean timedOut) {
        log("{} guns asked for through every step, {} came back after the last (expect {})", jobs.size(),
                now.size(), jobs.size());
        if (timedOut || now.size() != jobs.size()) {
            bad++;
        }
        int differ = 0;
        for (Map.Entry<String, Integer> e : now.entrySet()) {
            if (!e.getValue().equals(before.get(e.getKey()))) {
                differ++;
                log("{} came back other than it was composed before NOT AS EXPECTED", e.getKey());
            }
        }
        if (differ > 0) {
            bad++;
        }
        String leaks = FinishTextures.instance().leaks();
        log("composed textures add up: {} (expect null)", leaks);
        if (leaks != null) {
            bad++;
        }
        return bad;
    }

    @Nullable
    private static Integer take(Job job) {
        ItemStack gun = DevGuns.make(job.gun());
        FinishTag.write(new Finish(job.finish(), job.look(), job.grade(), 1, job.wear(), 1, 1), gun);
        GunDisplayInstance display = TimelessAPI.getGunDisplay(gun).orElse(null);
        if (display == null) {
            return null;
        }
        ResourceLocation original;
        if (job.far()) {
            var lod = display.getLodModel();
            if (lod == null) {
                return 0;
            }
            original = lod.getRight();
        } else {
            original = display.getModelTexture();
        }
        int[][] pixels = FinishTextures.instance().snapshot(gun, Holder.NONE, original, job.far(), AT);
        if (pixels == null) {
            return null;
        }
        return 31 * Arrays.hashCode(pixels[0]) + Arrays.hashCode(pixels[1]);
    }

    private static void log(String message, Object... args) {
        TaczSpray.LOG.info("[composelife] " + message, args);
    }
}
