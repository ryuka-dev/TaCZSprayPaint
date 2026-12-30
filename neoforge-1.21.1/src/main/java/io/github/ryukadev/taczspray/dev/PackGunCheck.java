package io.github.ryukadev.taczspray.dev;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.resource.GunDisplayInstance;
import io.github.ryukadev.taczspray.Checks;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.LookTable;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockStore;
import io.github.ryukadev.taczspray.client.ClientCatalog;
import io.github.ryukadev.taczspray.client.ClientUnlocks;
import io.github.ryukadev.taczspray.client.DrawnFaces;
import io.github.ryukadev.taczspray.client.FinishTextures;
import io.github.ryukadev.taczspray.client.GunKeyTable;
import io.github.ryukadev.taczspray.client.GunTextures;
import io.github.ryukadev.taczspray.client.Holder;
import io.github.ryukadev.taczspray.client.LookState;
import io.github.ryukadev.taczspray.client.PackGuns;
import io.github.ryukadev.taczspray.client.SkinTexels;
import io.github.ryukadev.taczspray.client.ui.Texts;
import io.github.ryukadev.taczspray.item.ModItems;
import io.github.ryukadev.taczspray.mixin.BedrockModelAccess;
import io.github.ryukadev.taczspray.region.GunSpec;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Development check, off unless the game is started with {@code -Dtaczspray.dev.thirdParty=...}: guns the mod has no
 * finishes of its own for, in a singleplayer world. {@code minipack}: the three guns of the check's own small gun pack
 * (its shell guessed, painted whole, not to be painted), against what each must come to; {@code all}: every such gun
 * there is; or gun ids with commas between. In an unlock-mode world each is given to the player with a finish that
 * paints the shell chosen for it, then with one that paints the whole gun ({@code -Dtaczspray.dev.thirdParty.looks=
 * <one>,<other>}), waited for until it is drawn so or known not to be painted, and photographed: in the hand with
 * each, then in third person (TaCZ's far model, unless its LOD distance is raised), as {@code
 * taczspray-thirdparty-<n>-<gun>-<shot>.png}. A gun TaCZ draws nothing of, its files being missing, is known not to be
 * painted all the same. {@code -Dtaczspray.dev.thirdParty.part=1/2} takes the first of every two guns, in their order,
 * for two games to share them ({@code minipack} is never shared: its guns are judged together); {@code
 * -Dtaczspray.dev.thirdParty.from=<gun>} starts at that one, to go on where a gun pack's own script ended the game.
 *
 * <p>Each region found is laid on the gun as TaCZ has loaded it ({@link DrawnFaces}): every pixel painted must be where
 * TaCZ draws it, near and far. At least {@code -Dtaczspray.dev.thirdParty.least=<n>} guns (1) must be painted at all.
 * The mini pack's guns have a colour of their own for each kind of part, which tells from the composed texture that the
 * parts that must change did, and that no other did.
 *
 * <p>With {@code -Dtaczspray.dev.thirdParty.wearHidden=true} the server must not show wear, and the two finishes are to
 * start at 0.2 and 0.3: each gun must be drawn at exactly that.
 *
 * <p>With {@code minipack} the pack's index is then changed as another server's would be (one gun drawn from another
 * display file, one new, one gone), the world left and joined again, and what is drawn must be the new index's. In a
 * spray-mode world nothing at all is done for these guns, and a can leaves them as they are.
 *
 * <p>Lines start {@code [thirdparty]}, verdicts {@code [check]}; then the game quits. Not part of the mod's behaviour.
 */
public final class PackGunCheck {
    public static final String PROPERTY = "taczspray.dev.thirdParty";
    private static final String MINIPACK = "minipack";
    private static final String GUESSED = "minipack:guessed";
    private static final String WHOLE = "minipack:whole";
    private static final String LEGACY = "minipack:legacy";
    private static final String OTHER = "minipack:other";
    /** The colours of the mini pack's parts: the shell, what it leaves bare, and a cartridge. */
    private static final int BODY = 0xffc85096;
    private static final int BARE = 0xff3c78c8;
    private static final int ROUND = 0xffe6c83c;
    /** The wears the two finishes of the run with wear not shown start at ({@code .looks}, by their owner's files). */
    private static final Set<Double> WORN = Set.of(0.2, 0.3);
    /** A part painted is so nearly all over: what a finish wears off shows the gun's own colour. */
    private static final double MOSTLY = 0.8;
    /** The far model has no names to go by: where it touches the shell, some of what is not of it is painted too. */
    private static final double TOUCHED = 0.12;
    private static final String[] LOOKS = System.getProperty(PROPERTY + ".looks", "tartan,hazard").split(",");
    /** Ticks in the world before anything, and at most until the client has the server's table. */
    private static final int SETTLE = 60;
    private static final int WAIT = 1200;
    /**
     * Ticks a gun may take to be drawn with its finish (or to be known not to be) with nothing under way for it; while
     * the mod is still making it, many more: the slowest guns measured take a fast processor 15 to 20 s for a region,
     * most of it their far models, and the most a region may take is some 100 s. Then ticks before it is photographed.
     */
    private static final int PATIENCE = 400;
    private static final int LONGEST = 2400;
    private static final int STEADY = 12;

    /** One gun held with one look: what came of it. */
    private record Step(String gun, String look, boolean full, String shot) {
        GunSpec.Cover cover() {
            return full ? GunSpec.Cover.FULL : GunSpec.Cover.SHELL;
        }
    }

    private enum End {
        PAINTED, UNSUPPORTED, NOT_IN_TIME
    }

    private final String which = System.getProperty(PROPERTY);
    private final Checks checks = new Checks(TaczSpray.LOG::info);
    private final List<Step> steps = new ArrayList<>();
    private final Map<String, End> ends = new HashMap<>();
    private final Map<String, Integer> painted = new HashMap<>();
    /** What is painted of each bone, and how much of each colour the finish changed. */
    private final Map<String, Map<String, DrawnFaces.Share>> bones = new HashMap<>();
    private final Map<String, Map<Integer, DrawnFaces.Share>> colours = new HashMap<>();
    private final List<String> misplaced = new ArrayList<>();
    /** The guns known to take no finish at all. */
    private final Set<String> bare = new TreeSet<>();
    /** Those whose lines, beside the mouse, say so. */
    private final Set<String> saying = new TreeSet<>();
    private final List<String> onNobody = new ArrayList<>();
    /** The guns drawn at another wear than their finish starts at, and the wears drawn. */
    private final List<String> worn = new ArrayList<>();
    private final Set<Double> wears = new TreeSet<>();
    private int ticks = -1;
    private int at = -1;
    /** Ticks into the step, and since its end was known. */
    private int in;
    private int after;
    @Nullable
    private End end;
    /** The second world: the index is another. */
    private boolean second;
    private String rejoin;
    /** A finish's name of the first world's. */
    private String old;
    /** What the first world's guns came to. */
    private Map<String, Integer> first = Map.of();
    private int fov = 70;
    private CompletableFuture<Boolean> asked;

    private PackGunCheck() {
    }

    public static boolean enabled() {
        return System.getProperty(PROPERTY) != null;
    }

    public static void start() {
        CleanHud.start();
        NeoForge.EVENT_BUS.addListener(new PackGunCheck()::tick);
    }

    private void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (rejoin != null && mc.level == null) {
            String world = rejoin;
            rejoin = null;
            log("joining {} again", world);
            mc.createWorldOpenFlows().openWorld(world, () -> mc.setScreen(new TitleScreen()));
            return;
        }
        if (mc.level == null && mc.screen instanceof ConfirmScreen asks && asks.children().get(0) instanceof Button yes) {
            // a world is asked about before it opens when a pack brings what counts as experimental; it is a copy
            log("the world asks before it opens: {}", asks.getTitle().getString());
            yes.onPress();
            return;
        }
        if (mc.player == null || mc.level == null || rejoin != null) {
            return;
        }
        ticks++;
        try {
            step(mc);
        } catch (RuntimeException | IOException e) {
            TaczSpray.LOG.error("[thirdparty] the check threw", e);
            checks.check("the check ran through", false, e);
            finish(mc);
        }
    }

    private void step(Minecraft mc) throws IOException {
        if (ticks < SETTLE) {
            return;
        }
        if (at < 0) {
            begin(mc);
            return;
        }
        if (at < steps.size()) {
            one(mc, steps.get(at));
            return;
        }
        if (ClientCatalog.mode() == Mode.SPRAY) {
            spray(mc);
        } else if (!second && MINIPACK.equals(which)) {
            judge();
            anotherServer(mc);
        } else {
            if (second) {
                judgeSecond();
            } else {
                judgeAny();
            }
            finish(mc);
        }
    }

    private void begin(Minecraft mc) {
        LookTable table = ClientUnlocks.projection().table();
        boolean unlock = ClientCatalog.mode() == Mode.UNLOCK;
        if (unlock && table.packGuns().isEmpty() && ticks < WAIT) {
            return;   // the server's table is on its way
        }
        CleanHud.hide(true);
        if (!unlock) {
            if (ClientCatalog.mode() == null && ticks < WAIT) {
                return;
            }
            at = 0;
            return;
        }
        Set<String> guns = new TreeSet<>(MINIPACK.equals(which) ? Set.of(GUESSED, WHOLE, second ? OTHER : LEGACY)
                : "all".equals(which) ? table.packGuns() : Set.of(which.split(",")));
        log("{} guns of other gun packs on the server's table, {} looks go on them", table.packGuns().size(),
                table.packLooks().size());
        if (MINIPACK.equals(which)) {
            Set<String> mine = new TreeSet<>(table.packGuns());
            mine.removeIf(g -> !g.startsWith(MINIPACK + ":"));
            checks.check(name("the table has the pack's guns"), mine.equals(guns), mine);
        }
        boolean ours = table.packGuns().stream().anyMatch(FinishTables.current()::paints);
        checks.check(name("no gun of the finish table's is among them"), !ours, table.packGuns().size() + " guns");
        List<String> all = List.copyOf(guns);
        String part = MINIPACK.equals(which) ? null : System.getProperty(PROPERTY + ".part");
        List<String> taken = Checks.part(all, part);
        if (part != null) {
            log("part {}: {} of {} guns", part, taken.size(), all.size());
        }
        String from = System.getProperty(PROPERTY + ".from", "");
        for (String gun : taken) {
            if (!MINIPACK.equals(which) && gun.compareTo(from) < 0) {
                continue;
            }
            if (!DevGuns.exists(gun)) {
                checks.check(name(gun + " is a gun here"), false, "not in TaCZ's index");
                continue;
            }
            // numbered as in the whole list, so that the parts' shots go together
            String shot = (second ? "second-" : "") + String.format("%03d-", all.indexOf(gun) + 1)
                    + gun.replace(':', '-').replace('/', '-');
            steps.add(new Step(gun, LOOKS[0], false, shot + "-shell"));
            steps.add(new Step(gun, LOOKS[1], true, shot + "-full"));
        }
        at = 0;
        in = 0;
    }

    private void one(Minecraft mc, Step s) {
        if (in == 0) {
            end = null;
            after = 0;
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            asked = onServer(mc, player -> {
                UnlockStore.change(player.getUUID(), r -> r.unlock(s.look()).withGun(s.gun(),
                        new UnlockRecord.Look(s.look())));
                player.setItemInHand(InteractionHand.MAIN_HAND, DevGuns.make(s.gun()));
                // as drawing it would: what the gun before left for its script breaks some packs' scripts
                IGunOperator.fromLivingEntity(player).initialData();
            });
        }
        in++;
        if (!asked.isDone()) {
            return;
        }
        ItemStack held = mc.player.getMainHandItem();
        if (in == 5) {
            GunTextures.note(true);   // what was drawn before the change does not count
        }
        if (end == null) {
            if (in < 8) {
                return;
            }
            Holder own = Holder.own(mc.player.getUUID());
            GunTextures.Seen seen = GunTextures.seen();
            boolean drawn = seen != null && of(s, held, seen.finish());
            // a gun its files are missing of is not drawn at all: what it is to be drawn with is asked of the mod
            Finish now = FinishTextures.finishOf(held, own);
            boolean chosen = now != null && of(s, held, now.id());
            LookState said = FinishTextures.instance().state(held, own);
            if (drawn && seen.drawn()) {
                end = End.PAINTED;
                old = second ? old : seen.finish();
                double least = ClientUnlocks.projection().table().wearMin(s.look(), s.gun());
                wears.add(now.wear());
                // the least it can come out with, by the server's table and, where wear is not shown, by its word on that
                if (now.wear() != least || ClientCatalog.wear().wear(now.id(), now.look(), least) != least) {
                    worn.add(key(s) + " at " + now.wear() + ", starts at " + least);
                }
            } else if (chosen && PackGuns.refused(held, s.cover())) {
                end = End.UNSUPPORTED;
            } else if (in >= (chosen && said == LookState.PREPARING ? LONGEST : PATIENCE)) {
                end = End.NOT_IN_TIME;
            } else {
                return;
            }
            if (PackGuns.unsupported(held)) {
                bare.add(s.gun());
            }
            String none = Component.translatable(Texts.TIP_NONE).getString();
            if (held.getTooltipLines(Item.TooltipContext.of(mc.level), mc.player, TooltipFlag.NORMAL).stream()
                    .anyMatch(line -> line.getString().equals(none))) {
                saying.add(s.gun());
            }
            if (GunTextures.paints(held, Holder.NONE)) {
                onNobody.add(key(s));
            }
            int near = laid(s, held, false);
            int far = laid(s, held, true);
            ends.put(key(s), end);
            painted.put(key(s), near);
            painted.put(key(s) + " far", far);
            log("{} with {} ({}): {} after {} ticks, {} pixels painted, {} of the far model's{}", s.gun(), s.look(),
                    s.cover().key(), end, in, near, far, end == End.NOT_IN_TIME ? "; the mod says " + said + (chosen ? ""
                            : ", its finish is not the one given") : drawn ? "" : seen == null ? "; TaCZ did not draw it"
                                    : "; drawn, but not with the finish");
            return;
        }
        after++;
        // the shot in the hand, and after the whole gun's one in third person: the camera facing the player
        if (after == STEADY) {
            shot(mc, s.shot());
            if (!s.full()) {
                next();
            } else {
                fov = mc.options.fov().get();
                mc.options.fov().set(30);
                mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            }
        } else if (after == 2 * STEADY) {
            shot(mc, s.shot() + "-third");
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.fov().set(fov);
            next();
        }
    }

    /** Whether a finish's name is that of the step's look on the step's gun, and that gun is held. */
    private static boolean of(Step s, ItemStack held, @Nullable String finish) {
        GunKeyTable.Named named = finish == null ? null : PackGuns.named(finish);
        return named != null && named.gun().gun().equals(s.gun()) && named.look().equals(s.look())
                && s.gun().equals(FinishTables.gunId(held));
    }

    /**
     * Lays what the finish paints of this gun, or of its far model, on the model TaCZ draws.
     *
     * @return how many pixels are painted; -1 for none
     */
    private int laid(Step s, ItemStack held, boolean far) {
        SkinTexels region = PackGuns.region(held, s.cover(), far);
        GunDisplayInstance display = TimelessAPI.getGunDisplay(held).orElse(null);
        if (region == null || display == null) {
            return -1;
        }
        BedrockModel model = far ? display.getLodModel() == null ? null : display.getLodModel().getLeft()
                : display.getGunModel();
        String what = key(s) + (far ? " far" : "");
        if (model == null) {
            misplaced.add(what + " has no model here");
            return region.count;
        }
        DrawnFaces.Found found = DrawnFaces.compare(region,
                GunFaces.of(((BedrockModelAccess) model).taczspray$modelMap()));
        if (found.astray() > 0) {
            misplaced.add(what + ": " + found.astray() + " of " + region.count + ", " + found.first());
        }
        bones.put(what, found.bones());
        if (!far && end == End.PAINTED) {
            Map<Integer, DrawnFaces.Share> changed = changed(held, display.getModelTexture());
            if (changed != null) {
                colours.put(what, changed);
            }
        }
        return region.count;
    }

    /** How much of each colour of the gun's texture the one it is drawn with changed; null when either does not read. */
    @Nullable
    private static Map<Integer, DrawnFaces.Share> changed(ItemStack held, ResourceLocation original) {
        Minecraft mc = Minecraft.getInstance();
        int[][] drawn = FinishTextures.instance().snapshot(held, Holder.own(mc.player.getUUID()), original, false, 0);
        if (drawn == null) {
            return null;
        }
        try (InputStream in = mc.getResourceManager().open(original)) {
            BufferedImage image = ImageIO.read(in);
            int w = image.getWidth();
            int h = image.getHeight();
            int[] before = new int[2 + w * h];
            before[0] = w;
            before[1] = h;
            image.getRGB(0, 0, w, h, before, 2, w);
            return DrawnFaces.changed(before, drawn[0]);
        } catch (IOException | IllegalArgumentException e) {
            TaczSpray.LOG.error("[thirdparty] {}", original, e);
            return null;
        }
    }

    private void next() {
        GunTextures.note(false);
        at++;
        in = 0;
    }

    private String key(Step s) {
        return s.gun() + (s.full() ? " full" : " shell");
    }

    private String name(String check) {
        return (second ? "[second world] " : "") + check;
    }

    /** The mini pack's guns, each come to what it must. */
    private void judge() {
        judgeAny();
        boolean override = overridden();
        int shell = painted.getOrDefault(GUESSED + " shell", 0);
        int full = painted.getOrDefault(GUESSED + " full", 0);
        checks.check("a gun whose bones are named as parts has its shell painted, less than the whole of it",
                shell > 0 && shell < full, shell + " of " + full);
        checks.check("its far model is painted", painted.getOrDefault(GUESSED + " full far", 0) > 0,
                painted.get(GUESSED + " full far"));
        int one = painted.getOrDefault(WHOLE + " shell", 0);
        int all = painted.getOrDefault(WHOLE + " full", 0);
        checks.check(override ? "a gun an override file gives a shell has that painted"
                : "a gun whose bones tell nothing is painted whole", all > 0 && (override ? one > 0 && one < all
                : one == all), one + " of " + all);
        checks.check("a gun whose model cannot be read is known not to be painted",
                ends.get(LEGACY + " shell") == End.UNSUPPORTED && ends.get(LEGACY + " full") == End.UNSUPPORTED,
                ends.get(LEGACY + " shell") + ", " + ends.get(LEGACY + " full"));
        checks.check("and it alone to take no finish at all", bare.equals(Set.of(LEGACY)), bare);
        checks.check("and to say so in its lines", saying.equals(bare), saying + ", not " + bare);
        parts(GUESSED + " shell", 0, Set.of("body", "handguard", "stock", "grip"), Set.of("barrel", "magazine",
                "iron_sight", "trigger", "ammo1"));
        parts(GUESSED + " full", 0, Set.of("body", "handguard", "stock", "grip", "barrel", "magazine", "iron_sight",
                "trigger"), Set.of("ammo1"));
        parts(GUESSED + " shell far", TOUCHED, Set.of("body"), Set.of("part2", "part3"));
        parts(GUESSED + " full far", 0, Set.of("body", "part2", "part3"), Set.of());
        parts(WHOLE + " shell", 0, override ? Set.of("bone1") : Set.of("bone1", "bone2", "bone3"),
                override ? Set.of("bone2", "bone3") : Set.of());
        parts(WHOLE + " full", 0, Set.of("bone1", "bone2", "bone3"), Set.of());
        colours(GUESSED + " shell", Set.of(BODY), Set.of(BARE, ROUND));
        colours(GUESSED + " full", Set.of(BODY, BARE), Set.of(ROUND));
        colours(WHOLE + " shell", override ? Set.of(BODY) : Set.of(BODY, BARE), override ? Set.of(BARE) : Set.of());
        colours(WHOLE + " full", Set.of(BODY, BARE), Set.of());
    }

    /** The bones painted, by the model TaCZ draws: these all over, of those no more than so much. */
    private void parts(String what, double most, Set<String> all, Set<String> none) {
        Map<String, DrawnFaces.Share> found = bones.getOrDefault(what, Map.of());
        checks.check(what + ": the parts painted are " + new TreeSet<>(all), told(found, all, none, most), found);
    }

    /** The colours the finish changed on the texture the gun is drawn with: these nearly all over, those not at all. */
    private void colours(String what, Set<Integer> all, Set<Integer> none) {
        Map<Integer, DrawnFaces.Share> found = colours.getOrDefault(what, Map.of());
        Map<String, DrawnFaces.Share> shown = new TreeMap<>();
        found.forEach((c, share) -> shown.put(Integer.toHexString(c), share));
        checks.check(what + ": of the texture's colours those of the painted parts changed", told(found, all, none,
                0), shown);
    }

    private static <K> boolean told(Map<K, DrawnFaces.Share> found, Set<K> all, Set<K> none, double most) {
        return all.stream().allMatch(k -> found.containsKey(k) && found.get(k).part() >= MOSTLY)
                && none.stream().allMatch(k -> found.containsKey(k) && found.get(k).part() <= most);
    }

    private void judgeAny() {
        List<String> late = new ArrayList<>();
        List<String> none = new ArrayList<>();
        ends.forEach((k, e) -> {
            if (e == End.NOT_IN_TIME) {
                late.add(k);
            } else if (e == End.UNSUPPORTED) {
                none.add(k);
            }
        });
        checks.check(name("every gun is drawn with its finish or known not to be"), late.isEmpty() && !ends.isEmpty(),
                late.isEmpty() ? (ends.size() - none.size()) + " painted, not to be painted: " + new TreeSet<>(none)
                        : "neither: " + new TreeSet<>(late));
        Set<String> some = new TreeSet<>();
        steps.stream().filter(s -> ends.get(key(s)) == End.PAINTED).forEach(s -> some.add(s.gun()));
        int least = Integer.getInteger(PROPERTY + ".least", 1);
        checks.check(name("at least " + least + " guns are painted"), some.size() >= least, some.size() + " of "
                + steps.size() / 2);
        checks.check(name("what is painted is where TaCZ draws it"), misplaced.isEmpty() && !bones.isEmpty(),
                misplaced.isEmpty() ? bones.size() + " regions" : misplaced);
        checks.check(name("each is drawn at the least wear of its finish, wear "
                + (ClientCatalog.wear().shown() ? "shown" : "not shown")), worn.isEmpty() && !wears.isEmpty(),
                worn.isEmpty() ? wears : worn);
        boolean hidden = Boolean.getBoolean(PROPERTY + ".wearHidden");
        checks.check(name("wear shows as the settings have it"), ClientCatalog.wear().shown() == !hidden,
                ClientCatalog.wear());
        if (hidden) {
            Set<Double> drawn = new TreeSet<>();
            wears.forEach(w -> drawn.add(Math.round(w * 1000) / 1000.0));
            checks.check(name("they are drawn at the wears their owner's files start them at"), drawn.equals(WORN),
                    wears);
        }
        checks.check(name("with nobody holding it a gun is as it is"), onNobody.isEmpty(), onNobody);
        ItemStack held = Minecraft.getInstance().player.getMainHandItem();
        checks.check(name("nothing is written on the gun"), FinishTag.of(held) == null, FinishTag.of(held));
    }

    /** What a server with another version of the pack would send: the index is what a client is sent. */
    private void anotherServer(Minecraft mc) throws IOException {
        Path index = mc.gameDirectory.toPath().resolve("tacz").resolve(MINIPACK).resolve("data").resolve(MINIPACK)
                .resolve("index").resolve("guns");
        if (!Files.isDirectory(index)) {
            checks.check("the pack is a folder to change", false, index);
            finish(mc);
            return;
        }
        JsonObject guessed = JsonParser.parseString(Files.readString(index.resolve("guessed.json"),
                StandardCharsets.UTF_8)).getAsJsonObject();
        Files.writeString(index.resolve("other.json"), guessed.toString(), StandardCharsets.UTF_8);
        guessed.addProperty("display", "minipack:whole_display");
        Files.writeString(index.resolve("guessed.json"), guessed.toString(), StandardCharsets.UTF_8);
        Files.delete(index.resolve("legacy.json"));
        log("the pack's index changed: {} drawn from {}'s display, {} new, {} gone", GUESSED, WHOLE, OTHER, LEGACY);
        painted.forEach((k, n) -> log("in the first world {}: {}", k, n));
        first = Map.copyOf(painted);
        painted.clear();
        bones.clear();
        colours.clear();
        bare.clear();
        saying.clear();
        ends.clear();
        worn.clear();
        wears.clear();
        steps.clear();
        at = -1;
        ticks = -1;
        second = true;
        rejoin = System.getProperty(PROPERTY + ".world", "unlock");
        mc.level.disconnect();
        mc.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel")));
        checks.check("a finish's name of the server left is forgotten", old != null && PackGuns.named(old) == null, old);
    }

    private void judgeSecond() {
        judgeAny();
        same("the gun drawn from another display has that one's region", GUESSED + " full", WHOLE + " full");
        // an override file names a gun, not its display: the one it gives a shell leaves the other as its bones tell
        same("so has its shell", GUESSED + " shell", WHOLE + (overridden() ? " full" : " shell"));
        same("the new gun has the region of the display it is drawn from", OTHER + " full", GUESSED + " full");
        same("so has its shell", OTHER + " shell", GUESSED + " shell");
        checks.check(name("no name is given twice"), old != null && PackGuns.named(old) == null, old);
    }

    /** Whether an override file gives the whole one a shell (selftest.sh thirdparty with OVERRIDE=1). */
    private static boolean overridden() {
        return Files.isRegularFile(FinishTables.folder().resolve("guns").resolve("minipack.json"));
    }

    private void same(String check, String now, String then) {
        int a = painted.getOrDefault(now, -1);
        int b = first.getOrDefault(then, -2);
        checks.check(name(check), a == b && a > 0, now + " " + a + ", " + then + " was " + b);
    }

    /** A spray-mode world: these guns are as they always were. */
    private void spray(Minecraft mc) {
        if (in == 0) {
            asked = onServer(mc, player -> {
                String gun = MINIPACK.equals(which) ? GUESSED : which.split(",")[0];
                checks.check("spray mode: the finish table has nothing for the gun", !FinishTables.current().paints(gun)
                        && FinishTables.current().roll(gun, player.getRandom()::nextDouble).isEmpty(), gun);
                ItemStack can = new ItemStack(ModItems.SPRAY_CAN.get());
                player.setItemInHand(InteractionHand.MAIN_HAND, can);
                player.setItemInHand(InteractionHand.OFF_HAND, DevGuns.make(gun));
                can.getItem().finishUsingItem(can, player.level(), player);
                ItemStack left = player.getOffhandItem();
                checks.check("spray mode: a can is not used up on it, and leaves it as it is",
                        player.getMainHandItem().getCount() == 1 && FinishTag.of(left) == null,
                        player.getMainHandItem() + ", " + FinishTag.of(left));
                player.setItemInHand(InteractionHand.MAIN_HAND, left.copy());
                player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            });
            GunTextures.note(true);
        }
        if (++in < 100) {
            return;
        }
        GunTextures.Seen seen = GunTextures.seen();
        checks.check("spray mode: it is drawn as it is", seen != null && seen.finish() == null && !seen.drawn(), seen);
        ItemStack held = mc.player.getMainHandItem();
        checks.check("spray mode: nothing is worked out for it", !PackGuns.unsupported(held)
                && PackGuns.region(held, GunSpec.Cover.SHELL, false) == null
                && PackGuns.region(held, GunSpec.Cover.FULL, false) == null, FinishTables.gunId(held));
        shot(mc, "spray");
        finish(mc);
    }

    private void finish(Minecraft mc) {
        at = Integer.MAX_VALUE;
        ticks = Integer.MIN_VALUE;
        checks.summary();
        mc.stop();
    }

    private static void log(String line, Object... args) {
        TaczSpray.LOG.info("[thirdparty] " + line, args);
    }

    private static CompletableFuture<Boolean> onServer(Minecraft mc, Consumer<ServerPlayer> work) {
        CompletableFuture<Boolean> done = new CompletableFuture<>();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) {
            throw new IllegalStateException("needs a singleplayer world");
        }
        UUID uuid = mc.player.getUUID();
        server.execute(() -> {
            try {
                work.accept(server.getPlayerList().getPlayer(uuid));
                done.complete(true);
            } catch (RuntimeException e) {
                TaczSpray.LOG.error("[thirdparty] on the server", e);
                done.complete(false);
            }
        });
        return done;
    }

    private static void shot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, "taczspray-thirdparty-" + name + ".png", mc.getMainRenderTarget(), c -> {
        });
    }
}
