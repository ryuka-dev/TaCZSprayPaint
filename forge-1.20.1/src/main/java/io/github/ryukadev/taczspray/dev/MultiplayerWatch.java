package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.Picture;
import io.github.ryukadev.taczspray.RulesWire;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockPool;
import io.github.ryukadev.taczspray.UnlockPools;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.client.ClientCatalog;
import io.github.ryukadev.taczspray.client.ClientUnlocks;
import io.github.ryukadev.taczspray.client.PickScreen;
import io.github.ryukadev.taczspray.client.RevealScreen;
import io.github.ryukadev.taczspray.client.SprayRing;
import io.github.ryukadev.taczspray.client.UnlockResultScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;
import java.util.zip.CRC32;

/**
 * Development check for a client on a server running {@link MultiplayerCheck}, off unless the client is started with
 * {@code -Dtaczspray.mpwatch=true}. Logs every change it sees in what the players near it hold in the main hand (the
 * finish as this client reads it from the gun) and when the reveal opens, screenshots each a moment later, and quits
 * when the server says the check is done (or after eight minutes). In the unlock check it also notes, from when the
 * server says to start, every finish each gun it draws on a player (or on the ground) is drawn with, and logs them when
 * asked, notes what the server says a can gave, asks for draws as told, and comes back once when it is sent away. Not
 * part of the mod's behaviour.
 */
public final class MultiplayerWatch {
    public static final String PROPERTY = "taczspray.mpwatch";
    private static final int SHOT_DELAY = 40;
    private static final int REVEAL_SHOT_DELAY = 140;
    private static final int GIVE_UP = 20 * 60 * 8;

    private final Map<String, String> held = new HashMap<>();
    private int ticks;
    private int pickAt = -1;
    private int shots;
    private int shootAt = -1;
    private String shotName;
    private boolean revealSeen;
    private int closeRevealAt = -1;
    /** Ticks since what a can gave was told. */
    private int resultTicks;
    private int quitAt = -1;
    /** Asked to choose in the unlock check: this is the player the server sends away. They come back, once. */
    private boolean unlockAsked;
    @javax.annotation.Nullable
    private net.minecraft.client.multiplayer.ServerData server;
    private int returnAt = -1;
    private boolean returned;
    /** The draws the server asked for that are not answered yet: how each was to be made, by its number. */
    private final Map<Integer, String> spent = new java.util.TreeMap<>();
    /** Every finish drawn on each player (by name, or the ground), by gun, since the server said to start. */
    private final Map<String, Map<String, java.util.Set<String>>> drew = new HashMap<>();
    private boolean recording;

    /** Use held down as the server said, and what the ring round the crosshair did meanwhile. */
    private DevMouse mouse;
    private int holdTo = -1;
    private int ringTo;
    private int ringLast;
    private int inUse;

    private MultiplayerWatch() {
    }

    public static boolean enabled() {
        return Boolean.getBoolean(PROPERTY);
    }

    public static void start() {
        MultiplayerWatch watch = new MultiplayerWatch();
        MinecraftForge.EVENT_BUS.addListener(watch::tick);
        MinecraftForge.EVENT_BUS.addListener(watch::frame);
        MinecraftForge.EVENT_BUS.addListener(watch::chat);
        io.github.ryukadev.taczspray.client.GunTextures.watch(watch.new Drew());
        // the server says to one player's client alone what a can gave, after that player's own data has it
        ClientUnlocks.watchCans(result -> {
            UnlockWire.Mine mine = ClientUnlocks.projection().mine();
            TaczSpray.LOG.info("[mp] client: can {} known={}", result.pulls().stream()
                            .map(p -> p.look() + (p.fresh() ? " new" : " had"))
                            .collect(java.util.stream.Collectors.joining(";")),
                    mine != null && result.pulls().stream().allMatch(p -> mine.unlocked().contains(p.look())));
        });
    }

    /** Asks for a draw as the screen would, the way the server's line says. */
    private void spend(String how) {
        RulesWire.Rules rules = ClientUnlocks.rules();
        UnlockPools.Entry plain = rules == null ? null : rules.pools().plain();
        if (plain == null || plain.prices() == null) {
            TaczSpray.LOG.info("[mp] client: spend {}: no prices reached this client", how);
            return;
        }
        long price = plain.prices().price() + (how.equals(MultiplayerUnlockCheck.WRONG) ? 1 : 0);
        java.util.function.IntFunction<UnlockWire.Request> draw =
                n -> new UnlockWire.Draw(n, false, UnlockPool.PLAIN, price);
        // the lost one is waited for like any other and never leaves this client: no answer can come to it
        boolean asked = how.equals(MultiplayerUnlockCheck.LOST)
                ? ClientUnlocks.asking().ask(draw.apply(ClientUnlocks.nextNonce()), 0, bytes -> { })
                : ClientUnlocks.spend(draw);
        if (asked) {
            spent.put(ClientUnlocks.asking().waiting().nonce(), how);
        }
        server = Minecraft.getInstance().getCurrentServer();
        TaczSpray.LOG.info("[mp] client: spend {} at {}: asked={}", how, price, asked);
    }

    private void answers() {
        spent.entrySet().removeIf(e -> {
            UnlockWire.Reply r = ClientUnlocks.replied(e.getKey());
            if (r != null) {
                TaczSpray.LOG.info("[mp] client: spent {}: {} {} waiting={}", e.getValue(), r.status(),
                        r.reason().isEmpty() ? "-" : r.reason(), ClientUnlocks.asking().waiting() != null);
            }
            return r != null;
        });
    }

    /** Sent away by the server: back on after a while, the first time. */
    private void away(Minecraft mc) {
        if (returnAt < 0 && !returned && server != null) {
            TaczSpray.LOG.info("[mp] client: sent away with {} unanswered, waiting={}", spent.values(),
                    ClientUnlocks.asking().waiting() != null);
            spent.clear();
            // the other client's views are asked about meanwhile
            returnAt = ticks + 160;
        } else if (ticks == returnAt) {
            returned = true;
            TaczSpray.LOG.info("[mp] client: going back to {}", server.ip);
            net.minecraft.client.gui.screens.ConnectScreen.startConnecting(
                    new net.minecraft.client.gui.screens.TitleScreen(), mc,
                    net.minecraft.client.multiplayer.resolver.ServerAddress.parseString(server.ip), server, false);
        }
    }

    /** Notes the finish each gun drawn on a player, or on the ground, was drawn with. */
    private final class Drew implements io.github.ryukadev.taczspray.client.GunTextures.Watch {
        @Override
        public void entered(net.minecraft.world.item.ItemStack gun, io.github.ryukadev.taczspray.client.Holder holder,
                            @javax.annotation.Nullable Finish finish, boolean firstPerson) {
            Minecraft mc = Minecraft.getInstance();
            String who = null;
            if (firstPerson) {
                who = mc.player == null ? null : mc.player.getGameProfile().getName();
            } else if (io.github.ryukadev.taczspray.client.HeldGuns.seatOn() instanceof Player p) {
                who = p.getGameProfile().getName();
            } else if (io.github.ryukadev.taczspray.client.HeldGuns.seatOn() == null
                    && io.github.ryukadev.taczspray.client.HeldGuns.seatContext()
                    == net.minecraft.world.item.ItemDisplayContext.GROUND) {
                who = MultiplayerUnlockCheck.GROUND;
            }
            String id = who == null || !recording ? null : io.github.ryukadev.taczspray.FinishTables.gunId(gun);
            if (id != null) {
                drew.computeIfAbsent(who, k -> new java.util.TreeMap<>())
                        .computeIfAbsent(id, k -> new java.util.TreeSet<>()).add(finish == null ? "none" : finish.id());
            }
        }

        @Override
        public void exited(boolean finish, boolean beyondLimit, io.github.ryukadev.taczspray.client.GunTextures.Mesh mesh,
                           int ours, int own) {
        }
    }

    private void chat(ClientChatReceivedEvent event) {
        String said = event.getMessage().getString();
        if (said.startsWith(MultiplayerUnlockCheck.ASK)) {
            // unlock mode: the server asks this player to choose a look for every gun, as the screen would
            String look = said.substring(MultiplayerUnlockCheck.ASK.length()).trim();
            ClientUnlocks.wishes().choose(UnlockWire.Layer.DEFAULT, null,
                    new io.github.ryukadev.taczspray.UnlockRecord.Look(look));
            TaczSpray.LOG.info("[mp] client: asked for {} for every gun", look);
            unlockAsked = true;
            return;
        }
        if (said.startsWith(MultiplayerCheck.HOLD)) {
            if (mouse == null) {
                mouse = new DevMouse();
                mouse.take();
            }
            holdTo = ticks + Integer.parseInt(said.substring(MultiplayerCheck.HOLD.length()));
            ringTo = 0;
            inUse = 0;
            ringLast = ticks;
            mouse.down(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
            return;
        }
        if (said.startsWith(MultiplayerUnlockCheck.SPEND)) {
            spend(said.substring(MultiplayerUnlockCheck.SPEND.length()).trim());
            return;
        }
        if (said.equals(MultiplayerUnlockCheck.RECORD)) {
            drew.clear();
            recording = true;
            return;
        }
        if (said.startsWith(MultiplayerUnlockCheck.HOLDERS)) {
            // every finish this client drew each gun on that player (or the ground) with since it was told to start
            String[] asked = said.substring(MultiplayerUnlockCheck.HOLDERS.length()).trim().split(" ");
            Map<String, java.util.Set<String>> seen = drew.getOrDefault(asked[1], Map.of());
            TaczSpray.LOG.info("[mp] client: holders {} {} {}", asked[0], asked[1], seen.isEmpty() ? "-"
                    : seen.entrySet().stream().map(e -> e.getKey() + "=" + String.join("|", e.getValue()))
                    .collect(java.util.stream.Collectors.joining(";")));
            drew.clear();
            recording = false;
            return;
        }
        if (said.startsWith(MultiplayerUnlockCheck.DIGEST)) {
            io.github.ryukadev.taczspray.UnlockProjection p = ClientUnlocks.projection();
            TaczSpray.LOG.info("[mp] client: digest {} {} of {} players, table of {} looks",
                    said.substring(MultiplayerUnlockCheck.DIGEST.length()).trim(), p.digest(), p.views().size(),
                    ClientUnlocks.gunsOfLook().size());
            return;
        }
        if (quitAt < 0 && event.getMessage().getString().contains(MultiplayerCheck.DONE)) {
            TaczSpray.LOG.info("[mp] client: the server says done; series metal is called \"{}\", {} \"{}\"",
                    ClientCatalog.seriesName("metal"), MultiplayerCheck.LOOK,
                    ClientCatalog.lookName(MultiplayerCheck.LOOK).getString());
            // -Dtaczspray.mpwatch.look=<look>: a painted finish the server was given; say what picture of it arrived
            String painted = System.getProperty("taczspray.mpwatch.look", "");
            for (String one : painted.split(",")) {
                CustomLook look = ClientCatalog.custom(one);
                if (look != null && look.picture() != null) {
                    // mp_under.py works the same out from the files
                    TaczSpray.LOG.info("[mp] client: {} second layer {} far {}", one, second(look.picture()),
                            second(look.far()));
                }
            }
            if (!painted.isEmpty() && !painted.contains(",")) {
                CustomLook look = ClientCatalog.custom(painted);
                Picture picture = look == null ? null : look.picture();
                if (look != null) {
                    io.github.ryukadev.taczspray.Reactions does = look.reactions();
                    TaczSpray.LOG.info("[mp] client: {} is lit {} at rest and has {} pixels of a lit picture",
                            painted, does.lit(), picture == null || picture.pixels().lit() == null ? 0
                                    : java.util.Arrays.stream(picture.pixels().lit()).filter(c -> c != 0).count());
                    io.github.ryukadev.taczspray.Timeline inspected =
                            does.on(io.github.ryukadev.taczspray.Moment.INSPECT);
                    TaczSpray.LOG.info("[mp] client: {} when inspected: {} frames over {} s; its icon: {}", painted,
                            inspected.frames().size(), inspected.seconds(), look.icon() == null
                                    ? "none" : look.icon().frames().size() + " frames of " + look.icon().size()
                                    + " px, " + java.util.Arrays.hashCode(look.icon().frames().get(0)));
                }
                if (picture == null) {
                    TaczSpray.LOG.info("[mp] client: {} has {}", painted, look == null ? "not arrived" : "no picture");
                } else {
                    CRC32 crc = new CRC32();
                    for (int c : picture.argb()) {
                        crc.update(c >>> 24);
                        crc.update(c >>> 16);
                        crc.update(c >>> 8);
                        crc.update(c);
                    }
                    TaczSpray.LOG.info("[mp] client: {} arrived as {}x{} for {}, {} bytes packed, crc {}", painted,
                            picture.width(), picture.height(), picture.layout(), picture.packed().length,
                            Long.toHexString(crc.getValue()));
                    byte[] see = picture.pixels().see();
                    int marked = 0;
                    for (int i = 0; see != null && i < see.length; i++) {
                        marked += see[i] != 0 ? 1 : 0;
                    }
                    Picture far = look.far();
                    TaczSpray.LOG.info("[mp] client: {} has {} pixels glass or not drawn, far picture {}, inside {}",
                            painted, marked, far == null ? "none" : far.width() + "x" + far.height() + " "
                                    + far.packed().length + " bytes", look.inside());
                    byte[] tiling = picture.pixels().tiling();
                    int[] tiled = new int[look.tilings().size()];
                    for (int i = 0; tiling != null && i < tiling.length; i++) {
                        int t = (tiling[i] & 0xFF) - 1;
                        if (t >= 0 && t < tiled.length) {
                            tiled[t]++;
                        }
                    }
                    TaczSpray.LOG.info("[mp] client: {} has tiles {} on {} pixels", painted, look.tilings(),
                            java.util.Arrays.toString(tiled));
                    TaczSpray.LOG.info("[mp] client: {} has shapes {}", painted, look.shapes());
                }
            }
            quitAt = ticks + 20;
        }
    }

    /** How many pixels of a picture have a second layer, and a checksum of all of it, by row; "none" for none. */
    private static String second(@javax.annotation.Nullable Picture picture) {
        int[] under = picture == null ? null : picture.pixels().under();
        if (under == null) {
            return "none";
        }
        CRC32 crc = new CRC32();
        int n = 0;
        for (int c : under) {
            n += c != 0 ? 1 : 0;
            crc.update(c >>> 24);
            crc.update(c >>> 16);
            crc.update(c >>> 8);
            crc.update(c);
        }
        return n + " crc " + Long.toHexString(crc.getValue());
    }

    /** Every frame, once it is drawn. */
    private void frame(TickEvent.RenderTickEvent event) {
        SprayRing.Drawn ring = SprayRing.drawn();
        if (event.phase == TickEvent.Phase.END && ticks <= holdTo && ring != null) {
            ringTo = Math.max(ringTo, ring.cell());
            ringLast = ticks;
        }
    }

    private void tick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        ticks++;
        if (ticks == quitAt || ticks == GIVE_UP) {
            TaczSpray.LOG.info("[mp] client: quitting{}", ticks == GIVE_UP ? " (gave up waiting)" : "");
            mc.stop();
            return;
        }
        if (mc.player == null || mc.level == null) {
            if (unlockAsked && quitAt < 0) {
                away(mc);
            }
            return;
        }
        answers();
        if (ticks <= holdTo && mc.player.isUsingItem()) {
            inUse++;
        }
        if (ticks == holdTo) {
            mouse.up(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
            // mp_verdict.py reads it
            TaczSpray.LOG.info("[mp] client: held use: ring to {}, gone {} ticks before the end, in use {}",
                    ringTo, holdTo - ringLast, inUse);
        }
        String me = mc.player.getGameProfile().getName();
        if (!revealSeen && mc.screen instanceof RevealScreen) {
            revealSeen = true;
            TaczSpray.LOG.info("[mp] client {}: reveal opened", me);
            schedule(REVEAL_SHOT_DELAY, me + "-reveal");
            closeRevealAt = ticks + REVEAL_SHOT_DELAY + 5;
        }
        if (ticks == closeRevealAt && mc.screen instanceof RevealScreen) {
            mc.setScreen(null);
        }
        // in unlock mode a can has another screen; it would lie over all that is photographed later
        if (mc.screen instanceof UnlockResultScreen given && given.state() != null && ++resultTicks > REVEAL_SHOT_DELAY) {
            resultTicks = 0;
            mc.setScreen(null);
            TaczSpray.LOG.info("[mp] client {}: what was given closed", me);
        }
        // a ten-pull: turn the ten over, keep the second
        if (pickAt < 0 && mc.screen instanceof PickScreen) {
            pickAt = ticks + 30;
            TaczSpray.LOG.info("[mp] client {}: ten-pull screen opened", me);
        }
        if (ticks == pickAt && mc.screen instanceof PickScreen pick) {
            pick.keyPressed(GLFW.GLFW_KEY_SPACE, 0, 0);
            pick.pick(1);
            pick.keep();
            TaczSpray.LOG.info("[mp] client {}: kept the second", me);
        }
        for (Player p : mc.level.players()) {
            String name = p.getGameProfile().getName();
            Finish finish = FinishTag.of(p.getMainHandItem());
            String now = p.getMainHandItem().isEmpty() ? "nothing"
                    : p.getMainHandItem().getItem().toString() + " " + (finish == null ? "unpainted"
                    : finish + " named \"" + ClientCatalog.lookName(finish.look()).getString() + "\"");
            if (!now.equals(held.put(name, now))) {
                TaczSpray.LOG.info("[mp] client {}: {} holds {}", me, name, now);
                if (!name.equals(me) && !p.getMainHandItem().isEmpty()) {
                    schedule(SHOT_DELAY, me + "-sees-" + name + "-" + (finish == null ? "unpainted"
                            : finish.wear() > 0.8 && finish.look().startsWith(CustomLook.PREFIX) ? finish.look()
                            : "painted"));
                }
            }
        }
        if (ticks == shootAt && shotName != null) {
            shots++;
            Screenshot.grab(mc.gameDirectory, String.format("taczspray-mp-%d-%s.png", shots, shotName),
                    mc.getMainRenderTarget(), c -> {});
            shotName = null;
        }
    }

    private void schedule(int delay, String name) {
        shootAt = ticks + delay;
        shotName = name;
    }
}
