package io.github.ryukadev.taczspray.dev;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.resource.GunDisplayInstance;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.PlayerSettings;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.ClientCatalog;
import io.github.ryukadev.taczspray.client.ClientRegions;
import io.github.ryukadev.taczspray.client.FinishTexture;
import io.github.ryukadev.taczspray.client.FinishTextures;
import io.github.ryukadev.taczspray.client.Holder;
import io.github.ryukadev.taczspray.client.NativeImages;
import io.github.ryukadev.taczspray.client.compat.Shaders;
import io.github.ryukadev.taczspray.net.CustomLookMessage;
import net.irisshaders.iris.api.v0.IrisApi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Whether composing survives what is done under it, off unless the game is started with
 * {@code -Dtaczspray.composelife=true}: a set of painted guns (patterns, moving ones, glass, painted by hand, a server
 * owner's; several on one gun) is asked for every tick while, one step at a time, everything or one finish or one
 * region is forgotten, the resources are reloaded, a pack that changes some of the finishes' files is switched on and
 * off, the gun packs and the server's data are reloaded, the shader pack is switched, the world is left and joined
 * again, and at last the game is closed. Each step is taken only while a texture is at the stage it is to interrupt.
 *
 * <p>What each gun looks like is written down once, when all have come back and nothing is under way, and never again.
 * Every texture made after that is compared with it when it is first seen, and all again when the step has settled.
 * What a step changes the files of must come back changed, and as before once they are changed back. When nothing is
 * under way every image open is of a texture kept; when nothing is asked for none is. Not part of the mod's
 * behaviour.
 */
public final class ComposeLife {
    private static final boolean ENABLED = Boolean.getBoolean("taczspray.composelife");
    private static final String WORLD = System.getProperty("taczspray.composelife.world", "flat");
    /** Textures are made a band of rows a frame, so that one can be interrupted half uploaded. */
    private static final boolean BANDS = Long.getLong("taczspray.dev.bandFrom", Long.MAX_VALUE) <= 1;
    /** Only the steps whose names have this in them; all when not given. */
    private static final Pattern ONLY = Pattern.compile(System.getProperty("taczspray.composelife.only", ""));
    private static final String PACK = "taczspray-composelife.zip";
    private static final String PACKED = " packed";
    private static final int PACK_FORMAT = 15;
    private static final String KEPT = "custom_selftest_kept";
    /** Gun and pattern; those of a gun are told apart by their pixels, near and far. */
    private static final String[] GUNS = {
            "tacz:ak47=sakura", "tacz:ak47=gold", "tacz:ak47=rust", "tacz:ak47=amethyst",
            "tacz:ak47=custom_selftest_stripes", "tacz:ak47=" + KEPT, "tacz:deagle=" + KEPT, "tacz:deagle=chrome",
            "tacz:deagle=gilded", "tacz:aug=sakura", "tacz:rpg7=ancient_debris", "tacz:p90=lapis_lazuli",
            "tacz:vector45=redstone"};
    /** The files the check's resource pack has with their colours inverted. */
    private static final String[] CHANGED = {"taczspray:finishes/ak47_sakura/pattern.png",
            "taczspray:finishes/aug_sakura/pattern.png", "minecraft:textures/block/ancient_debris_side.png"};
    /** With a shader pack on, its colours inverted too: a gun's own specular map, and the finishes on that gun. */
    private static final String CHANGED_MAP = "tacz:textures/gun/uv/deagle_s.png";
    private static final String CHANGED_MAP_OF = "tacz:deagle";
    /** Those of them seen on the low-detail model too, and the one that is not (it has a picture of its own there). */
    private static final Set<String> CHANGED_FINISHES = Set.of("ak47_sakura", "aug_sakura");
    private static final String CHANGED_NEAR = "rpg7_ancient_debris";
    /** Ticks the guns may take to all come back before those that did not are counted as never composed. */
    private static final int PATIENCE = 2400;
    /** Times a step is set up again when nothing was at the stage it is to interrupt. */
    private static final int TRIES = 40;
    /** How long each file is held while a finish being read is waited for ({@link Stage#READ}). */
    private static final int HELD_MS = 60;
    /**
     * How long each part of composing is held while a texture being composed is waited for: more than a frame. Small
     * textures are done within one otherwise, and whether one is ever seen under way hangs on how the frames fall.
     */
    private static final int COMPOSING_HELD_MS = 25;
    /** The same where one is waited for until it is done ({@link #comesTo}): all its parts in well under that wait. */
    private static final int COMPOSED_HELD_MS = 10;
    /** All of it takes three minutes, with a shader pack somewhat more. */
    private static final long LIMIT_NANOS = 480_000_000_000L;
    private static final long AT = 1_234;
    /** How many more textures the game may have at the end for its own reasons (fonts read again, a screen shown). */
    private static final int SPARE_NUMBERS = 8;

    /** How many textures are dropped half made, the stages in turn: at least four at each. */
    private static final int CYCLES = 16;
    /** The same after those: fewer than one stage's losing one each time would come to. */
    private static final int SPARE_CYCLED = 2;

    /** What the textures dropped half made are at, in turn. */
    private Stage[] cycled = {Stage.UPLOAD, Stage.GLASS, Stage.SHAPES};
    /** One with glass, and one with shapes added to the gun. */
    private static final String GLASS = "ak47_amethyst";
    private static final String SHAPED = "p90_lapis_lazuli";

    /** A texture's way: its finish being read, itself composed, uploaded. */
    private enum Stage {
        /**
         * Its finish being read: for most here the head of it alone, which no pack changes, so that this shows a
         * reading broken off and no more. What a pack does change is read as it is composed.
         */
        READ("read"),
        /** On the thread now: neither waiting for it nor done. */
        COMPOSE("compose"),
        /** Some of its rows uploaded; where textures are uploaded whole, composed and not uploaded. */
        UPLOAD(BANDS ? "upload" : "wait"),
        /** Its solid texture uploaded, and of its glass some rows; or none, uploaded whole. */
        GLASS(BANDS ? "glass" : "glass-due"),
        /** Its glass uploaded too, and of its specular map some rows; or none, uploaded whole. With a shader pack only. */
        SPECULAR(BANDS ? "specular" : "specular-due"),
        /** All but its shapes made. */
        SHAPES("shapes-due");

        /** As {@link FinishTextures#underWay} says it. */
        final String said;

        Stage(String said) {
            this.said = said;
        }
    }

    private static final class Job {
        final String finish;
        final String gun;
        final String look;
        final boolean far;
        final String name;
        final ItemStack stack;
        /** The texture it was last seen drawn with; null while it is drawn as it is. */
        @Nullable
        ResourceLocation id;

        Job(FinishTable.Entry f, double wear, boolean far) {
            this.finish = f.id();
            this.gun = f.gun();
            this.look = f.look();
            this.far = far;
            this.name = f.id() + "@" + Math.round(wear * 100) + (far ? "-far" : "");
            this.stack = DevGuns.make(f.gun());
            FinishTag.write(new Finish(f.id(), f.look(), f.grade(), 1, wear, 1, 1), stack);
        }
    }

    /** A texture as it was first seen after the step began. */
    private record Seen(Job job, String variant, int hash) {
    }

    /**
     * @param of     whose texture is to be at {@code stage} when the step is taken
     * @param again  sets it up: what makes those textures be composed again
     * @param scope  whose textures the step may make again; the others must keep theirs
     * @param reload the resources are reloaded by it: waited for
     */
    private record Step(String name, Stage stage, Predicate<Job> of, Runnable again, Runnable act, Predicate<Job> scope,
                        boolean reload) {
    }

    private enum Phase {
        IDLE, CYCLES, EMPTY, BASELINE, SET_UP, SETTLE, LAST_EMPTY, CLOSE, OVER
    }

    private final FinishTextures textures = FinishTextures.instance();
    private final List<Job> jobs = new ArrayList<>();
    private final Map<String, Integer> written = new HashMap<>();
    private final List<Seen> seen = new ArrayList<>();
    private final Map<Job, ResourceLocation> before = new HashMap<>();
    /** What each was drawn with as the step was taken. */
    private final Map<Job, ResourceLocation> atAct = new HashMap<>();
    /** The region each finish paints, once all are composed. */
    private final Map<String, String> regions = new HashMap<>();
    private List<Step> steps = List.of();
    private Phase phase = Phase.IDLE;
    private int step;
    private int ticks;
    private int inPhase;
    private int quiet;
    private int tries;
    private boolean hooked;
    private int cycles;
    private int bad;
    private boolean asking;
    private boolean packOn;
    private int keptAs;
    private long live;
    private int numbers;
    private BitSet had = new BitSet();
    private int notAsUploaded;
    /** Textures seen anew whose specular map the shader mod has. */
    private int maps;
    private long resources;
    private boolean reloadSeen;
    /** Run this many ticks from now. */
    @Nullable
    private Runnable later;
    private int laterIn;
    private int sentBy;
    /** Frames begun, and how many had been when it was last not quiet: a slow frame is caught up by many ticks. */
    private long frames;
    private long busyAt;
    private final long started = System.nanoTime();
    private String rejoin;

    private ComposeLife() {
    }

    public static boolean enabled() {
        return ENABLED;
    }

    public static void start() {
        ComposeLife c = new ComposeLife();
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END) {
                c.tick();
            }
        });
        // after what is done at the start of a frame, so that a texture is found between two of its bands
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, (TickEvent.RenderTickEvent event) -> {
            if (event.phase == TickEvent.Phase.START) {
                c.frame();
            }
        });
    }

    private static void log(String message, Object... args) {
        TaczSpray.LOG.info("[composelife] " + message, args);
    }

    private void bad(String message, Object... args) {
        bad++;
        log(message + " NOT AS EXPECTED", args);
    }

    private void phase(Phase to) {
        phase = to;
        inPhase = 0;
        quiet = 0;
    }

    private void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (rejoin != null && mc.level == null) {
            String world = rejoin;
            rejoin = null;
            mc.createWorldOpenFlows().loadLevel(new TitleScreen(), world);
            return;
        }
        if (mc.player == null || mc.level == null || ++ticks < 200) {
            return;
        }
        if (later != null && --laterIn <= 0) {
            Runnable run = later;
            later = null;
            run.run();
        }
        inPhase++;
        if (asking) {
            look();
        }
        boolean still = textures.underWay().isEmpty() && textures.settled() && !reloading(mc) && later == null
                && rejoin == null;
        if (!still) {
            busyAt = frames;
        }
        quiet = still && frames > busyAt + 2 ? quiet + 1 : 0;
        switch (phase) {
            case IDLE -> {
                plan();
                textures.forget();
                phase(Phase.CYCLES);
            }
            case CYCLES -> {
                // with nothing asked for: what is open and how many textures the game has, then textures dropped
                // half made (the frame's part), then the same again
                if (cycles == 0 && !asking && quiet >= 5) {
                    live = NativeImages.live();
                    had = inUse();
                    numbers = had.cardinality();
                    log("nothing asked for: {} images open, {} textures of the game's", live, numbers);
                    asking = true;
                } else if (cycles >= CYCLES) {
                    asking = false;
                    textures.forget();
                    phase(Phase.EMPTY);
                } else if (inPhase > PATIENCE) {
                    bad("only {} textures caught half made", cycles);
                    asking = false;
                    textures.forget();
                    phase(Phase.EMPTY);
                } else if (asking && back() && quiet >= 2) {
                    textures.forget();   // all done before one was caught at the stage: again
                    quiet = 0;
                }
            }
            case EMPTY -> {
                if (quiet >= 5) {
                    int now = inUse().cardinality();
                    log("{} textures dropped half made: {} images open (expect {}), {} textures of the game's (expect "
                            + "at most {})", cycles, NativeImages.live(), live, now, numbers + SPARE_CYCLED);
                    if (NativeImages.live() != live || now > numbers + SPARE_CYCLED) {
                        bad("images or textures lost");
                    }
                    asking = true;
                    jobs.forEach(j -> j.id = null);
                    phase(Phase.BASELINE);
                }
            }
            case BASELINE -> {
                if (back() && quiet >= 5 || inPhase > PATIENCE) {
                    inTime("the first time");
                    settle("the first time");
                    jobs.forEach(j -> regions.put(j.finish, String.valueOf(textures.regionOf(j.finish))));
                    alike();
                    begin();
                }
            }
            case SET_UP -> {
                if (step < steps.size() && steps.get(step).name().startsWith("left") && atStage(steps.get(step))) {
                    look();
                    if (atStage(steps.get(step))) {
                        act();   // leaving the world is not done between two frames
                    }
                } else if (back() && quiet >= 2) {
                    if (++tries > TRIES) {
                        bad("{}: never found at the stage it is to interrupt", steps.get(step).name());
                        act();
                    } else {
                        steps.get(step).again().run();
                        quiet = 0;
                    }
                } else if (inPhase > PATIENCE) {
                    bad("{}: not set up", steps.get(step).name());
                    act();
                }
            }
            case SETTLE -> {
                Step s = steps.get(step);
                if (s.reload() && !reloadSeen) {
                    if (ClientRegions.resources() > resources) {
                        reloadSeen = true;
                    } else if (inPhase > 400) {
                        bad("{}: the resources were not reloaded", s.name());
                        reloadSeen = true;
                    }
                    quiet = 0;
                } else if (back() && quiet >= 5 && inPhase >= 20 || inPhase > PATIENCE) {
                    inTime(s.name());
                    settle(s.name());
                    step++;
                    begin();
                }
            }
            case LAST_EMPTY -> {
                if (quiet >= 5) {
                    int now = inUse().cardinality();
                    log("nothing asked for again: {} images open (expect {}), {} textures of the game's (expect at most "
                            + "{})", NativeImages.live(), live, now, numbers + SPARE_NUMBERS);
                    if (NativeImages.live() != live) {
                        bad("images lost");
                    }
                    // under a shader pack its own come and go
                    if (!Shaders.inUse() && now > numbers + SPARE_NUMBERS) {
                        bad("textures of the game's lost");
                        log("those not there before, by size: {}", sizes());
                    }
                    asking = true;
                    tries = 0;
                    jobs.forEach(j -> j.id = null);
                    phase(Phase.CLOSE);
                }
            }
            case CLOSE -> {
                if (back() && quiet >= 2) {
                    if (++tries > TRIES) {
                        bad("never found with one composed and one half uploaded as the game closes");
                        close(Minecraft.getInstance(), true);
                        return;
                    }
                    textures.forget();   // all done before one was caught at each stage: again
                    quiet = 0;
                }
            }
            default -> {
            }
        }
    }

    /** Between two frames: the step is taken the moment a texture is at the stage it is to interrupt. */
    private void frame() {
        Minecraft mc = Minecraft.getInstance();
        frames++;
        if (phase != Phase.OVER && System.nanoTime() - started > LIMIT_NANOS) {
            // wherever it is, out of the world too: left for good rather than waiting for someone to close it
            bad("not over in time, at {}, step {}, {} under way", phase, step, textures.underWay());
            phase(Phase.OVER);
            log("done: {} not as expected in {} steps", bad, step);
            mc.stop();
            return;
        }
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (phase == Phase.CYCLES && asking && cycles < CYCLES && comesTo(cycled[cycles % cycled.length], j -> true)) {
            log("dropped with {} under way", brief(textures.underWay()));
            cycles++;
            textures.forget();
        } else if (phase == Phase.SET_UP && !steps.get(step).name().startsWith("left") && atStage(steps.get(step))) {
            // what is there already is of before the step. Looking takes long enough for the thread to be done with
            // what it was at, so that the stage is looked at once more, right before the step
            look();
            if (atStage(steps.get(step))) {
                act();
            }
        } else if (phase == Phase.CLOSE) {
            close(mc, false);
        }
    }

    private boolean atStage(Step s) {
        return comesTo(s.stage(), s.of());
    }

    /**
     * {@link #at}; and where textures are uploaded whole, one on the thread is waited for here until it is done: it is
     * uploaded in the very frame it is taken back, so that between two frames it is hardly ever seen done otherwise.
     */
    private boolean comesTo(Stage stage, Predicate<Job> of) {
        if (stage == Stage.UPLOAD && !BANDS && at(Stage.COMPOSE, of)) {
            long until = System.nanoTime() + 200_000_000L;
            while (!at(stage, of) && at(Stage.COMPOSE, of) && System.nanoTime() < until) {
                LockSupport.parkNanos(100_000);
            }
        }
        return at(stage, of);
    }

    /** Whether a texture of these is at that stage: {@link FinishTextures#underWay} says "stage finish". */
    private boolean at(Stage stage, Predicate<Job> of) {
        for (String w : textures.underWay()) {
            // done on the thread and not taken back yet is as good as taken back and waiting
            if (w.startsWith("composed ")) {
                w = "wait " + w.substring("composed ".length());
            }
            if (w.startsWith(stage.said + " ") && isOf(w, of)) {
                return true;
            }
        }
        return false;
    }

    /** Whether this under way ("stage finish", and "near" or "far" where that is known) is of one of these. */
    private boolean isOf(String w, Predicate<Job> of) {
        String[] p = w.split(" ");
        return jobs.stream().anyMatch(j -> j.finish.equals(p[1]) && (p.length < 3 || j.far == p[2].equals("far"))
                && of.test(j));
    }

    private void plan() {
        if (textures.composesInLine()) {
            bad("composing is done in line: there is no thread to check");
        }
        if (!textures.readsBack()) {
            bad("without -Dtaczspray.dev.readBack=true what the graphics card holds is not looked at");
        }
        int wanted = 0;
        for (String pair : GUNS) {
            String[] p = pair.split("=");
            if (!DevGuns.exists(p[0])) {
                log("{} is not in this TaCZ: left out", p[0]);
                continue;
            }
            wanted++;
            for (FinishTable.Entry f : FinishTables.current().entries()) {
                if (!f.gun().equals(p[0]) || !f.look().equals(p[1])) {
                    continue;
                }
                double middle = (f.wearMin() + f.wearMax()) / 2;
                // two of one finish, by their wear alone
                double[] wears = f.id().equals("ak47_sakura") ? new double[]{middle, f.wearMin()}
                        : new double[]{middle};
                for (double wear : wears) {
                    jobs.add(new Job(f, wear, false));
                    Job far = new Job(f, wear, true);
                    if (original(far) != null) {
                        jobs.add(far);
                    }
                }
                wanted--;
                break;
            }
        }
        log("{} textures asked for; {} finishes not in the table; in bands {}", jobs.size(), wanted, BANDS);
        if (jobs.size() < 16) {
            bad("too few textures to check");
        }
        Predicate<Job> all = j -> true;
        Predicate<Job> changed = ComposeLife::changed;
        Runnable forget = textures::forget;
        Minecraft mc = Minecraft.getInstance();
        List<Step> s = new ArrayList<>();
        if (Shaders.wantMaps()) {
            cycled = new Stage[]{Stage.UPLOAD, Stage.GLASS, Stage.SPECULAR, Stage.SHAPES};
        } else if (Shaders.inUse()) {
            bad("a shader pack is on and does not draw with specular maps: have it do so");
        }
        for (Stage stage : Stage.values()) {
            if (stage != Stage.SPECULAR || Shaders.wantMaps()) {
                s.add(new Step("everything forgotten at " + stage, stage, all, forget, forget, all, false));
            }
        }
        for (Stage stage : new Stage[]{Stage.GLASS, Stage.SHAPES}) {
            Predicate<Job> of = stage == Stage.GLASS ? j -> GLASS.equals(j.finish) : j -> SHAPED.equals(j.finish);
            s.add(new Step("everything forgotten at " + stage, stage, of, forget, forget, all, false));
            String look = stage == Stage.GLASS ? "amethyst" : "lapis_lazuli";
            Predicate<Job> one = j -> j.look.equals(look);
            Runnable it = () -> textures.forget(look);
            s.add(new Step("one finish forgotten at " + stage, stage, one, it, it, one, false));
        }
        s.add(new Step("F3+T", Stage.COMPOSE, all, forget, mc::reloadResourcePacks, all, true));
        for (Stage stage : new Stage[]{Stage.UPLOAD, Stage.COMPOSE, Stage.READ}) {
            s.add(new Step("a pack on at " + stage, stage, changed, () -> {
                writePack();
                forget.run();
            }, () -> selectPack(true), all, true));
            s.add(new Step("the pack off at " + stage, stage, changed, forget, () -> selectPack(false), all, true));
        }
        s.add(new Step("/tacz reload", Stage.UPLOAD, all, forget, () -> command("tacz reload"), all, true));
        s.add(new Step("a reload on the server's thread and F3+T at once", Stage.UPLOAD, all, forget, () -> {
            CountDownLatch both = new CountDownLatch(2);
            mc.getSingleplayerServer().execute(() -> {
                meet(both);
                mc.reloadResourcePacks();
            });
            if (!meet(both)) {
                bad("the two threads did not meet");
            }
            mc.reloadResourcePacks();
        }, all, true));
        s.add(new Step("a swap that throws, then F3+T", Stage.UPLOAD, all, forget, () -> {
            EpochCheck.failNextSwap();
            try {
                mc.reloadResourcePacks();
                bad("the swap did not throw");
            } catch (RuntimeException e) {
                log("the swap threw as made to: {}", e.getMessage());
            }
            // the game's packs were closed under it: F3+T puts new ones in place
            later = mc::reloadResourcePacks;
            laterIn = 20;
        }, all, true));
        // as saving a painting in the studio, or the server sending one of its own, does
        for (Stage stage : new Stage[]{Stage.COMPOSE, Stage.UPLOAD}) {
            Runnable saved = () -> textures.forget(KEPT);
            s.add(new Step("one finish saved at " + stage, stage, j -> j.look.equals(KEPT), saved, saved,
                    j -> j.look.equals(KEPT), false));
        }
        // as when what the server sends of one of its own is not what it was; sent twice, it is as it was again
        for (Stage stage : new Stage[]{Stage.COMPOSE, Stage.UPLOAD}) {
            s.add(new Step("one finish sent changed at " + stage, stage, j -> j.look.equals(KEPT),
                    () -> textures.forget(KEPT), () -> {
                        int was = keptAs();
                        sendKept();
                        if (keptAs() == was) {
                            bad("the finish sent changed was not taken");
                        }
                    }, j -> j.look.equals(KEPT), false));
        }
        // all of the owner's finishes are sent again, and those that are as they were stay
        s.add(new Step("one finish changed by the server, /reload", Stage.UPLOAD, j -> j.look.equals(KEPT),
                () -> textures.forget(KEPT), () -> {
                    changeKept();
                    command("reload");
                    sentBy = ticks + 600;
                    later = this::whenSent;
                    laterIn = 5;
                }, j -> j.look.equals(KEPT), false));
        // known once every gun has been composed the first time
        Runnable region = () -> textures.forgetRegion(regions.get("ak47_sakura"));
        Predicate<Job> ofRegion = j -> regions.get("ak47_sakura").equals(regions.get(j.finish));
        for (Stage stage : new Stage[]{Stage.COMPOSE, Stage.UPLOAD}) {
            s.add(new Step("one region changed at " + stage, stage, ofRegion, region, region, ofRegion,
                    false));
        }
        if (Shaders.inUse()) {
            // by the last stage others are done, which are to be made again; off, no texture is at its specular map
            for (Stage stage : new Stage[]{Stage.SPECULAR, Stage.SHAPES}) {
                for (boolean on : new boolean[]{false, true}) {
                    Stage at = on ? Stage.SHAPES : stage;
                    s.add(new Step("the shader pack " + (on ? "on" : "off") + " at " + at, at, at == Stage.SHAPES
                            ? j -> SHAPED.equals(j.finish) : all, forget, () -> {
                        Iris.shaders(on);
                        if (at == Stage.SHAPES && atAct.values().stream().allMatch(Objects::isNull)) {
                            bad("no texture was done when the shader pack was switched");
                        }
                        later = () -> {
                            if (Shaders.inUse() != on || Shaders.wantMaps() != on) {
                                bad("the shader pack was not switched, or specular maps are asked for without it");
                            }
                        };
                        laterIn = 20;
                    }, all, false));
                }
            }
        }
        s.add(new Step("left the world and joined again", Stage.COMPOSE, all, forget, () -> {
            rejoin = WORLD;
            mc.level.disconnect();
            mc.clearLevel(new GenericDirtMessageScreen(Component.translatable("menu.savingLevel")));
        }, all, false));
        s.removeIf(one -> !ONLY.matcher(one.name()).find());
        if (s.isEmpty()) {
            bad("no step to take");
        }
        steps = s;
        keptAs = keptAs();
    }

    /** Waits for the server to have sent the finish changed. */
    private void whenSent() {
        if (keptAs() != keptAs) {
            return;
        }
        if (ticks >= sentBy) {
            bad("the server did not send the finish changed");
            return;
        }
        later = this::whenSent;
        laterIn = 5;
    }

    /** The next step, or the end when there is none. */
    private void begin() {
        tries = 0;
        seen.clear();
        before.clear();
        for (Job j : jobs) {
            before.put(j, j.id);
        }
        if (step == steps.size()) {
            asking = false;
            textures.forget();
            phase(Phase.LAST_EMPTY);
            return;
        }
        phase(Phase.SET_UP);
        // a finish is read, and a small texture composed, in less time than looking for it takes
        Stage stage = steps.get(step).stage();
        textures.holdReads(stage == Stage.READ ? HELD_MS : 0);
        textures.holdComposing(stage == Stage.COMPOSE ? COMPOSING_HELD_MS
                : stage == Stage.UPLOAD && !BANDS ? COMPOSED_HELD_MS : 0);
        steps.get(step).again().run();
    }

    private void act() {
        Step s = steps.get(step);
        List<String> under = textures.underWay();
        resources = ClientRegions.resources();
        reloadSeen = false;
        atAct.clear();
        for (Job j : jobs) {
            atAct.put(j, j.id);
        }
        phase(Phase.SETTLE);
        s.act().run();
        textures.holdReads(0);
        textures.holdComposing(0);
        log("{}: taken with {} under way", s.name(), brief(under));
        if (!s.reload() && later == null) {
            // what it is of is given up there and then: had it gone on as it was, nothing seen later need tell
            List<String> on = textures.underWay();
            // (what is read of a finish before its region is known is of no region, and goes on when one changes)
            on.removeIf(w -> w.startsWith("ask ") || w.startsWith("given-up ") || !isOf(w, s.scope())
                    || w.startsWith("read") && textures.regionOf(w.split(" ")[1]) == null);
            if (!on.isEmpty()) {
                bad("{}: {} went on", s.name(), on);
            }
        }
    }

    /** What is under way, those only asked for as a number. */
    private static String brief(List<String> under) {
        List<String> out = new ArrayList<>(under);
        out.removeIf(w -> w.startsWith("ask "));
        return String.join(", ", out) + " (" + (under.size() - out.size()) + " more asked for)";
    }

    private static boolean changed(Job j) {
        return CHANGED_FINISHES.contains(j.finish) || !j.far && j.finish.equals(CHANGED_NEAR)
                || changedMap(j);
    }

    private static boolean changedMap(Job j) {
        return Shaders.wantMaps() && !j.far && j.gun.equals(CHANGED_MAP_OF);
    }

    private static boolean reloading(Minecraft mc) {
        return ClientRegions.EPOCH.reloading() || ClientRegions.EPOCH.swapping() || mc.getOverlay() != null;
    }

    private boolean back() {
        return jobs.stream().allMatch(j -> j.id != null);
    }

    /** Asks for every gun, as drawing it would; a texture not seen before is looked at. */
    private void look() {
        for (Job j : jobs) {
            ResourceLocation original = original(j);
            ResourceLocation now = original == null ? null
                    : textures.texture(j.stack, Holder.NONE, original, j.far);
            if (now != null && !now.equals(j.id)) {
                seen.add(new Seen(j, variant(j), hash(j, original)));
                handedOver(j, now);
            }
            j.id = now;
        }
    }

    /**
     * With a shader pack, that the shader mod draws the texture with the map composed for it, and with its own stand-in
     * where there is none (no gun's low-detail texture has one). Asked for each, so that the shader mod owns the maps
     * from here on, and closes them before this mod does.
     */
    private void handedOver(Job j, ResourceLocation id) {
        if (!Shaders.wantMaps()) {
            return;
        }
        try {
            Object map = Minecraft.getInstance().getTextureManager().getTexture(id) instanceof FinishTexture f
                    ? f.specular() : null;
            Object given = PbrProbe.given(id);
            maps += map == null ? 0 : 1;
            if (given != (map != null ? map : PbrProbe.standIn())) {
                bad("{} is drawn with {} for a specular map, not with {}", j.name, given, map);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            bad("{}: the shader mod does not say which specular map it is drawn with: {}", j.name, e.toString());
        }
    }

    @Nullable
    private static ResourceLocation original(Job j) {
        GunDisplayInstance display = TimelessAPI.getGunDisplay(j.stack).orElse(null);
        if (display == null) {
            return null;
        }
        if (j.far) {
            var lod = display.getLodModel();
            return lod == null ? null : lod.getRight();
        }
        return display.getModelTexture();
    }

    private int hash(Job j, ResourceLocation original) {
        int[][] pixels = textures.snapshot(j.stack, Holder.NONE, original, j.far, AT);
        if (pixels == null || pixels[0] == null) {
            bad("{} has no pixels to look at", j.name);
            return 0;
        }
        return Arrays.deepHashCode(pixels);
    }

    /** What it is to look like depends on: the pack and the server's file it is made of, how glass is drawn. */
    private String variant(Job j) {
        return j.name + (packOn && changed(j) ? PACKED : "")
                + (j.look.equals(KEPT) ? " " + keptAs() : "")
                + (Shaders.inUse() && !PlayerSettings.seeThroughGlass() ? " solid" : "")
                + (Shaders.wantMaps() ? " maps" : "");
    }

    /** The server owner's finish by its first pixels. */
    private static int keptAs() {
        CustomLook look = ClientCatalog.custom(KEPT);
        return look == null ? 0 : look.at(0, 0) & 0xFFFFFF;
    }

    /** Said when it is over for want of time, not because all is done. */
    private void inTime(String name) {
        if (!(back() && quiet >= 5)) {
            bad("{}: never settled, {} under way", name, textures.underWay());
        }
    }

    /** All came back and nothing is under way: written down the first time each is so, compared ever after. */
    private void settle(String name) {
        int differ = 0;
        List<String> missing = new ArrayList<>();
        for (Job j : jobs) {
            ResourceLocation original = original(j);
            if (j.id == null || original == null) {
                missing.add(j.name);
                continue;
            }
            int hash = hash(j, original);
            String v = variant(j);
            Integer was = written.putIfAbsent(v, hash);
            if (was != null && was != hash) {
                differ++;
                log("{} is not as it was written down", v);
            }
            if (v.contains(PACKED) && Integer.valueOf(hash).equals(written.get(v.replace(PACKED, "")))) {
                differ++;
                log("{} is as without the pack", j.name);
            }
            // (another of its variants may be alike where they differ in the maps alone, on a gun without)
            if (j.look.equals(KEPT) && written.entrySet().stream().anyMatch(e -> !e.getKey().equals(v)
                    && e.getKey().startsWith(j.name + " ") && !e.getKey().contains(" " + keptAs())
                    && e.getValue() == hash)) {
                differ++;
                log("{} is as before the server changed it", v);
            }
        }
        int wrong = 0;
        for (Seen s : seen) {
            Integer was = written.get(s.variant());
            if (was == null || was != s.hash()) {
                wrong++;
                log("{} was made other than it is to be", s.variant());
            }
        }
        int made = 0;
        int kept = 0;
        if (phase == Phase.SETTLE) {
            for (Job j : jobs) {
                if (!steps.get(step).scope().test(j) && before.get(j) != null && !before.get(j).equals(j.id)) {
                    made++;
                    log("{} was made again, and the step was not of it", j.name);
                }
                if (steps.get(step).scope().test(j) && atAct.get(j) != null && atAct.get(j).equals(j.id)) {
                    kept++;
                    log("{} was not made again, and the step was of it", j.name);
                }
            }
        }
        int uploaded = textures.notAsUploaded() - notAsUploaded;
        notAsUploaded += uploaded;
        String leaks = textures.leaks();
        log("{}: {} seen anew, {} of them wrong; {} not back {}; {} differ at the end; {} made again for nothing, {} "
                        + "not made again; {} not as uploaded; {} images open; adds up: {}", name, seen.size(), wrong,
                missing.size(), missing, differ, made, kept, uploaded, NativeImages.live(),
                leaks == null ? "yes" : leaks);
        if (wrong > 0 || differ > 0 || made > 0 || kept > 0 || uploaded > 0 || !missing.isEmpty() || leaks != null || seen.isEmpty()) {
            bad("{}", name);
        }
        if (Shaders.wantMaps() && maps == 0 && seen.size() > 1) {
            bad("{}: no specular map was handed over", name);
        }
        maps = 0;
        seen.clear();
    }

    /** Two textures of one model that look alike could be taken for each other and not be found out. */
    private void alike() {
        for (int a = 0; a < jobs.size(); a++) {
            for (int b = a + 1; b < jobs.size(); b++) {
                Job x = jobs.get(a);
                Job y = jobs.get(b);
                if (x.gun.equals(y.gun) && x.far == y.far
                        && java.util.Objects.equals(written.get(variant(x)), written.get(variant(y)))) {
                    bad("{} and {} look alike", x.name, y.name);
                }
            }
        }
        log("kept: {}", textures.textures());
    }

    /** The texture numbers the graphics card has in use. */
    private static BitSet inUse() {
        BitSet use = new BitSet();
        for (int id = 1; id < 1 << 16; id++) {
            use.set(id, GL11.glIsTexture(id));
        }
        return use;
    }

    /** How large the textures are that the game has now and had not at the start: whose they are can be told by it. */
    private Map<String, Integer> sizes() {
        Map<String, Integer> sizes = new TreeMap<>();
        BitSet now = inUse();
        now.andNot(had);
        int bound = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        now.stream().forEach(id -> {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
            sizes.merge(GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH) + "x"
                    + GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT), 1, Integer::sum);
        });
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, bound);
        return sizes;
    }

    /** Closes the game once textures are under way, or whatever is under way; what is open at the very end is written down by the JVM's last act. */
    private void close(Minecraft mc, boolean whatever) {
        if (!hooked) {
            hooked = true;
            Path out = mc.gameDirectory.toPath().resolve("composelife.txt");
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    Files.writeString(out, "images open as the JVM ends: " + NativeImages.live() + "\n");
                } catch (IOException ignored) {
                    // the check's own note: the script finds it missing
                }
            }, "taczspray-composelife-close"));
        }
        // the thread is stopped within: whatever is written before it is time for it to be done
        List<String> under = textures.underWay();
        // a texture on the thread (in bands, where one half uploaded is wanted beside it, its finish being read will do:
        // the two at once are too rare otherwise)
        boolean busy = under.stream().anyMatch(w -> w.startsWith("compose ") || BANDS && w.startsWith("read "));
        if (!whatever && !(busy && (!BANDS || under.stream().anyMatch(w -> w.startsWith("upload "))))) {
            return;
        }
        phase(Phase.OVER);
        mc.stop();
        log("closing the game with {} under way", brief(under));
        log("done: {} not as expected in {} steps", bad, steps.size());
    }

    /** Goes on once both threads are here (or one of them did not come). */
    private static boolean meet(CountDownLatch both) {
        both.countDown();
        try {
            return both.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static void command(String command) {
        Minecraft.getInstance().player.connection.sendCommand(command);
    }

    private static byte[] inverted(InputStream png) throws IOException {
        BufferedImage in = ImageIO.read(png);
        BufferedImage out = new BufferedImage(in.getWidth(), in.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < in.getHeight(); y++) {
            for (int x = 0; x < in.getWidth(); x++) {
                out.setRGB(x, y, in.getRGB(x, y) ^ 0xFFFFFF);
            }
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(out, "png", bytes);
        return bytes.toByteArray();
    }

    /** The server owner's finish as the server would send it, its colours inverted. */
    private static void sendKept() {
        CustomLook k = ClientCatalog.custom(KEPT);
        int[] rgb = k.rgb().clone();
        for (int i = 0; i < rgb.length; i++) {
            rgb[i] ^= 0xFFFFFF;
        }
        ClientCatalog.accept(CustomLookMessage.of(new CustomLook(k.look(), k.names(), k.full(), k.side(), k.pixel(),
                k.anim(), k.material(), k.size(), rgb, k.picture(), k.far(), k.inside(), k.glass(), k.reactions(),
                k.icon(), k.tilings(), k.shapes())));
    }

    /** The server owner's file, its colours inverted: read again by the server at {@code /reload}. */
    private static void changeKept() {
        Path file = FinishTables.folder().resolve("finishes")
                .resolve(KEPT.substring(CustomLook.PREFIX.length())).resolve("pattern.png");
        try {
            byte[] changed;
            try (InputStream in = Files.newInputStream(file)) {
                changed = inverted(in);
            }
            Files.write(file, changed);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The pack put among those that may be chosen: ahead, as finding it takes longer than composing a texture. */
    private static void writePack() {
        Minecraft mc = Minecraft.getInstance();
        Path file = mc.gameDirectory.toPath().resolve("resourcepacks").resolve(PACK);
        try {
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                try (OutputStream o = Files.newOutputStream(file); ZipOutputStream z = new ZipOutputStream(o)) {
                    z.putNextEntry(new ZipEntry("pack.mcmeta"));
                    z.write(("{\"pack\":{\"pack_format\":" + PACK_FORMAT + ",\"description\":\"compose check\"}}")
                            .getBytes(StandardCharsets.UTF_8));
                    z.closeEntry();
                    List<String> all = new ArrayList<>(List.of(CHANGED));
                    if (Shaders.wantMaps()) {
                        all.add(CHANGED_MAP);
                    }
                    for (String changed : all) {
                        ResourceLocation id = ResourceLocation.tryParse(changed);
                        z.putNextEntry(new ZipEntry("assets/" + id.getNamespace() + "/" + id.getPath()));
                        try (InputStream in = mc.getResourceManager().getResourceOrThrow(id).open()) {
                            z.write(inverted(in));
                        }
                        z.closeEntry();
                    }
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        mc.getResourcePackRepository().reload();
    }

    /** As the resource pack screen does: the selection changed, then the options take it (and reload). */
    private void selectPack(boolean on) {
        Minecraft mc = Minecraft.getInstance();
        var repo = mc.getResourcePackRepository();
        String id = "file/" + PACK;
        Set<String> ids = new LinkedHashSet<>(repo.getSelectedIds());
        if (on) {
            if (!repo.getAvailableIds().contains(id)) {
                throw new IllegalStateException("the check's resource pack is not available: " + repo.getAvailableIds());
            }
            ids.add(id);
        } else {
            ids.remove(id);
        }
        repo.setSelected(ids);
        packOn = on;
        mc.options.updateResourcePacks(repo);
    }

    /** Separate, so that nothing of the shader mod is resolved without it. */
    static final class Iris {
        static void shaders(boolean on) {
            IrisApi.getInstance().getConfig().setShadersEnabledAndApply(on);
        }
    }
}
