package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.Picture;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.ClientCatalog;
import io.github.ryukadev.taczspray.client.PickScreen;
import io.github.ryukadev.taczspray.client.RevealScreen;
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
 * when the server says the check is done (or after five minutes). In the unlock check it also notes, from when the
 * server says to start, every finish each gun it draws on a player (or on the ground) is drawn with, and logs them when
 * asked. Not part of the mod's behaviour.
 */
public final class MultiplayerWatch {
    public static final String PROPERTY = "taczspray.mpwatch";
    private static final int SHOT_DELAY = 40;
    private static final int REVEAL_SHOT_DELAY = 140;
    private static final int GIVE_UP = 20 * 60 * 5;

    private final Map<String, String> held = new HashMap<>();
    private int ticks;
    private int pickAt = -1;
    private int shots;
    private int shootAt = -1;
    private String shotName;
    private boolean revealSeen;
    private int closeRevealAt = -1;
    private int quitAt = -1;
    /** Asked to choose in the unlock check: this is the player the server sends away, so quit once away. */
    private boolean unlockAsked;
    /** Every finish drawn on each player (by name, or the ground), by gun, since the server said to start. */
    private final Map<String, Map<String, java.util.Set<String>>> drew = new HashMap<>();
    private boolean recording;

    private MultiplayerWatch() {
    }

    public static boolean enabled() {
        return Boolean.getBoolean(PROPERTY);
    }

    public static void start() {
        MultiplayerWatch watch = new MultiplayerWatch();
        MinecraftForge.EVENT_BUS.addListener(watch::tick);
        MinecraftForge.EVENT_BUS.addListener(watch::chat);
        io.github.ryukadev.taczspray.client.GunTextures.watch(watch.new Drew());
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
            io.github.ryukadev.taczspray.client.ClientUnlocks.ask(new io.github.ryukadev.taczspray.UnlockWire.Choose(
                    io.github.ryukadev.taczspray.client.ClientUnlocks.nextNonce(),
                    io.github.ryukadev.taczspray.UnlockWire.Layer.DEFAULT, null,
                    new io.github.ryukadev.taczspray.UnlockRecord.Look(look)));
            TaczSpray.LOG.info("[mp] client: asked for {} for every gun", look);
            unlockAsked = true;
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
            io.github.ryukadev.taczspray.UnlockProjection p = io.github.ryukadev.taczspray.client.ClientUnlocks.projection();
            TaczSpray.LOG.info("[mp] client: digest {} {} of {} players, table of {} looks",
                    said.substring(MultiplayerUnlockCheck.DIGEST.length()).trim(), p.digest(), p.views().size(),
                    io.github.ryukadev.taczspray.client.ClientUnlocks.gunsOfLook().size());
            return;
        }
        if (quitAt < 0 && event.getMessage().getString().contains(MultiplayerCheck.DONE)) {
            TaczSpray.LOG.info("[mp] client: the server says done; series metal is called \"{}\", {} \"{}\"",
                    ClientCatalog.seriesName("metal"), MultiplayerCheck.LOOK,
                    ClientCatalog.lookName(MultiplayerCheck.LOOK).getString());
            // -Dtaczspray.mpwatch.look=<look>: a painted finish the server was given; say what picture of it arrived
            String painted = System.getProperty("taczspray.mpwatch.look", "");
            if (!painted.isEmpty()) {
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
                TaczSpray.LOG.info("[mp] client: sent away by the unlock check");
                quitAt = ticks + 20;
            }
            return;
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
                    schedule(SHOT_DELAY, me + "-sees-" + name + "-" + (finish == null ? "unpainted" : "painted"));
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
