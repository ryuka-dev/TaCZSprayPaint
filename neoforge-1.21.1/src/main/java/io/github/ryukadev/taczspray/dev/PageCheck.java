package io.github.ryukadev.taczspray.dev;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.NativeImage;
import io.github.ryukadev.taczspray.Checks;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.SharedPages;
import io.github.ryukadev.taczspray.client.compat.Shaders;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Development check, off unless the game is started with {@code -Dtaczspray.dev.pageCheck=true} ({@code selftest.sh
 * <version> pages}, with a shader pack that draws without specular maps): nothing is registered otherwise. The shared
 * pages painted guns' low-detail textures are copied to under a shader pack ({@link SharedPages}), with a crowd of
 * client-only players before the player, each with a painted gun of its own.
 *
 * <ul>
 * <li>The picture is the same whether the guns are drawn from the pages or each with its own texture. Some frames are
 * drawn one way, then some the other, over and over, so that what changes by itself (the light, the arms) is the same
 * in both; the frames of every second turn with their own textures make a third picture, and the one from the pages
 * may differ from those two no more than about as much as they differ from each other.
 * <li>While every player is handed one gun after another, so that copies come, go and make room for others, what the
 * graphics card holds of each is the gun's own texture; and once that is over the crowd is drawn from the pages.
 * <li>All pages are there from when the shader pack is in use, and none is made after that: not while guns come and go,
 * nor when a reload of the game's resources takes every copy out of them.
 * <li>With the shader pack switched off no page is left; on again, they come back; and guns are drawn from them after
 * the reload as before it.
 * </ul>
 * Lines start {@code [pages]}, verdicts {@code [check]}; then the game quits. Not part of the mod's behaviour.
 */
public final class PageCheck {
    public static final String PROPERTY = "taczspray.dev.pageCheck";
    private static final int PEOPLE = 24;
    private static final int ACROSS = 8;
    /** Regions and textures are worked out before the first picture. */
    private static final int FIRST = 440;
    /** How long the pictures are gathered for. */
    private static final int PICTURE = 500;
    /** How many frames one way of drawing has at a turn, and how many of them, the last, are of its picture. */
    private static final int TURN = 16;
    private static final int TAKEN = 6;
    private static final int CHURN = 600;
    /** How far apart two pictures' averages are at a pixel for it to be another colour, of 255 a channel. */
    private static final int APART = 14;

    private final Checks checks = new Checks(TaczSpray.LOG::info);
    private final List<RemotePlayer> crowd = new ArrayList<>();
    private final List<String> guns = new ArrayList<>();
    private final Random random = new Random(11);
    private final Average[] pictures = {new Average(), new Average(), new Average()};
    private final long[] fromPages = new long[3];
    private long[] before = new long[3];
    private long pagesBefore;
    private boolean gathering;
    private int frames;
    private int ticks = -1;
    private int looked;
    private long most;
    private String wrong;
    private int made;
    /** The fewest copies there were at once since the reload. */
    private long fewest;

    /** The mean of some frames, by channel. */
    private static final class Average {
        long[] sum;
        int width;
        int frames;

        void add(NativeImage frame) {
            if (sum == null) {
                width = frame.getWidth();
                sum = new long[width * frame.getHeight() * 3];
            }
            if (sum.length != frame.getWidth() * frame.getHeight() * 3) {
                return;
            }
            int[] argb = frame.getPixelsRGBA();
            for (int i = 0; i < argb.length; i++) {
                sum[i * 3] += argb[i] & 0xFF;
                sum[i * 3 + 1] += argb[i] >> 8 & 0xFF;
                sum[i * 3 + 2] += argb[i] >> 16 & 0xFF;
            }
            frames++;
        }

        void save(int k) {
            int height = sum.length / 3 / width;
            try (NativeImage image = new NativeImage(width, height, false)) {
                for (int i = 0; i < width * height; i++) {
                    image.setPixelRGBA(i % width, i / width, 0xFF000000 | (int) (sum[i * 3 + 2] / frames) << 16
                            | (int) (sum[i * 3 + 1] / frames) << 8 | (int) (sum[i * 3] / frames));
                }
                image.writeToFile(new java.io.File(Minecraft.getInstance().gameDirectory,
                        "screenshots/taczspray-pages-" + k + ".png"));
            } catch (java.io.IOException e) {
                TaczSpray.LOG.warn("[pages] a picture was not saved", e);
            }
        }

        /** How many pixels are of another colour. */
        int apart(Average other) {
            int n = 0;
            for (int i = 0; i < sum.length; i += 3) {
                double most = 0;
                for (int c = 0; c < 3; c++) {
                    most = Math.max(most, Math.abs(sum[i + c] / (double) frames
                            - other.sum[i + c] / (double) other.frames));
                }
                n += most > APART ? 1 : 0;
            }
            return n;
        }
    }

    private PageCheck() {
    }

    public static boolean enabled() {
        return Boolean.getBoolean(PROPERTY);
    }

    public static void start() {
        PageCheck check = new PageCheck();
        CleanHud.start();
        NeoForge.EVENT_BUS.addListener(check::tick);
        NeoForge.EVENT_BUS.addListener(check::frame);
    }

    private void frame(RenderFrameEvent.Post event) {
        if (!gathering) {
            return;
        }
        // own, pages, own (the third picture), pages; the switch is for the next frame
        int turn = frames / TURN % 4;
        int k = turn % 2 == 1 ? 1 : turn;
        long now = SharedPages.counts()[1];
        fromPages[k] += now - pagesBefore;
        pagesBefore = now;
        if (frames % TURN >= TURN - TAKEN) {
            try (NativeImage frame = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
                pictures[k].add(frame);
            }
        }
        frames++;
        SharedPages.ownOnly(frames / TURN % 2 == 0);
    }

    private void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        ticks++;
        if (ticks == 40) {
            CleanHud.hide(true);
            UUID me = mc.player.getUUID();
            MinecraftServer server = mc.getSingleplayerServer();
            server.execute(() -> {
                server.overworld().setDayTime(6000);
                server.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
                ServerPlayer player = server.getPlayerList().getPlayer(me);
                player.getInventory().clearContent();
                // away from what earlier checks left lying and standing about
                player.connection.teleport(player.getX() + 400, player.getY(), player.getZ() + 400, 0f, 4f);
            });
        }
        if (ticks == 140) {
            made = SharedPages.held()[1];
            checks.check("the pages are there before a gun wants one", SharedPages.held()[0] == SharedPages.PAGES,
                    SharedPages.held()[0] + ", " + SharedPages.counts()[1] + " drawings from them so far");
            gather(mc);
        }
        int at = ticks - FIRST;
        if (at < 0) {
            return;
        }
        if (at == 0) {
            pagesBefore = SharedPages.counts()[1];
            SharedPages.ownOnly(true);
            gathering = true;
        }
        if (at < PICTURE) {
            // their arms sway by their age: held at one, so that only what the guns are drawn from differs
            crowd.forEach(one -> one.tickCount = 100);
            return;
        }
        at -= PICTURE;
        if (at == 0) {
            gathering = false;
            SharedPages.ownOnly(false);
            look("the pictures");
            judgePictures();
        }
        if (at < CHURN) {
            // one of them is handed another gun each tick, painted anew
            RemotePlayer one = crowd.get(at % PEOPLE);
            one.getInventory().setItem(0, painted(guns.get(random.nextInt(guns.size()))));
            most = Math.max(most, SharedPages.counts()[0]);
            if (at % 20 == 19) {
                look("guns handed out for " + at + " ticks");
            }
            return;
        }
        at -= CHURN;
        switch (at) {
            case 0 -> {
                checks.check("each copy is as the gun's own texture while guns come and go", wrong == null && looked > 20,
                        wrong == null ? looked + " looks, at most " + most + " copies at once" : wrong);
                long out = SharedPages.counts()[3];
                checks.check("copies no longer drawn made room for others", out > 0, out + " copies");
                checks.check("no page was made while guns came and went", made == SharedPages.held()[1], made
                        + " made before, " + SharedPages.held()[1] + " now");
                wrong = null;
            }
            case 200 -> before = SharedPages.counts();
            case 220 -> drawnFromPages("once they keep their guns");
            case 221 -> ComposeLife.Iris.shaders(false);
            case 260 -> {
                look("the shader pack off");
                checks.check("no page is left with the shader pack off", !Shaders.inUse() && wrong == null
                        && SharedPages.counts()[0] == 0 && SharedPages.held()[0] == 0, SharedPages.held()[0]
                        + " pages, " + SharedPages.counts()[0] + " copies; " + wrong);
                ComposeLife.Iris.shaders(true);
            }
            case 400 -> before = SharedPages.counts();
            case 420 -> {
                drawnFromPages("with the shader pack on again");
                made = SharedPages.held()[1];
                fewest = SharedPages.counts()[0];
                mc.reloadResourcePacks();
            }
            case 700 -> before = SharedPages.counts();
            case 720 -> {
                drawnFromPages("after the resources were reloaded");
                checks.check("every copy went with the reload, and no page was made for it", fewest == 0
                        && made == SharedPages.held()[1], "at the fewest " + fewest + " copies; " + made
                        + " made before, " + SharedPages.held()[1] + " now");
                checks.summary();
                mc.stop();
            }
            default -> {
                if (at > 420) {
                    fewest = Math.min(fewest, SharedPages.counts()[0]);
                }
            }
        }
    }

    private void look(String when) {
        looked++;
        String now = SharedPages.wrong();
        if (now != null && wrong == null) {
            wrong = when + ": " + now;
        }
    }

    private void drawnFromPages(String when) {
        look(when);
        long[] now = SharedPages.counts();
        long pages = now[1] - before[1];
        long own = now[2] - before[2];
        // a few are too large for a page
        checks.check("the crowd is drawn from the pages " + when, wrong == null && pages > 0 && own < pages / 4,
                pages + " drawings from pages, " + own + " with their own textures, " + now[0] + " copies; " + wrong);
        wrong = null;
    }

    private void judgePictures() {
        for (int k = 0; k < 3; k++) {
            pictures[k].save(k);
        }
        for (int k = 0; k < 3; k++) {
            if (pictures[k].frames < 10) {
                checks.check("pictures were taken", false, k + ": " + pictures[k].frames);
                return;
            }
        }
        checks.check("the second picture alone is of guns drawn from pages", fromPages[0] == 0 && fromPages[1] > 0
                && fromPages[2] == 0, fromPages[0] + ", " + fromPages[1] + ", " + fromPages[2] + " drawings");
        int same = pictures[0].apart(pictures[2]);
        int pages = Math.max(pictures[1].apart(pictures[0]), pictures[1].apart(pictures[2]));
        int all = pictures[0].sum.length / 3;
        // two pictures of one scene that are this far apart show nothing of what is looked for
        checks.check("guns look the same drawn from pages", wrong == null && same < all / 400
                        && pages <= same * 1.5 + all / 20_000,
                pages + " of " + all + " pixels are of another colour, " + same + " between two pictures without pages; "
                        + wrong);
        wrong = null;
    }

    private ItemStack painted(String id) {
        ItemStack stack = DevGuns.make(id);
        FinishTables.current().roll(id, random::nextDouble).ifPresent(f -> FinishTag.write(f, stack));
        return stack;
    }

    /** Players only this client knows, in rows before the player and facing it. */
    private void gather(Minecraft mc) {
        FinishTables.current().guns().stream().sorted().filter(DevGuns::exists).forEach(guns::add);
        BlockPos at = mc.player.blockPosition();
        for (int k = 0; k < PEOPLE; k++) {
            RemotePlayer one = new RemotePlayer(mc.level, new GameProfile(
                    UUID.nameUUIDFromBytes(("pages" + k).getBytes()), "Pages" + k));
            one.moveTo(at.getX() + 0.5 + (k % ACROSS - (ACROSS - 1) / 2.0) * 1.3, at.getY(),
                    at.getZ() + 5.5 + k / ACROSS * 2, 180f, 0f);
            one.setYHeadRot(180f);
            one.setYBodyRot(180f);
            one.getInventory().setItem(0, painted(guns.get(k * guns.size() / PEOPLE)));
            one.getInventory().selected = 0;
            one.setId(-4242 - k);
            mc.level.addEntity(one);
            crowd.add(one);
        }
        TaczSpray.LOG.info("[pages] {} client-only players, {} guns to hand out", crowd.size(), guns.size());
    }
}
