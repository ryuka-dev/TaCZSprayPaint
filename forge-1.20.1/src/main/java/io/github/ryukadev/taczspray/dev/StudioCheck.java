package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.StudioFiles;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.Studio;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * A walk through the painting studio in a real game, for {@code -Dtaczspray.studiocheck=true}: holds a gun, starts a
 * painting, then changes the texture file as a model editor's save would and photographs the gun each time (painted,
 * worn, painted finer, closed), and last reloads the world's data so that the log shows the finish being read as a
 * server reads it. Screenshots are named {@code taczspray-studio-*}.
 */
public final class StudioCheck {
    public static final String PROPERTY = "taczspray.studiocheck";
    private static final String NAME = "selftest_paint";
    private static final int SETTLE = 60;

    private final String gun = System.getProperty("taczspray.studiocheck.gun", "tacz:ak47");
    private int ticks = -1;
    private int waited;

    private StudioCheck() {
    }

    public static boolean enabled() {
        return Boolean.getBoolean(PROPERTY);
    }

    public static void start() {
        MinecraftForge.EVENT_BUS.addListener(new StudioCheck()::tick);
    }

    private interface Step {
        Component run() throws Studio.Problem;
    }

    private void tick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.player == null || mc.level == null) {
            return;
        }
        // the gun put in the hand on the server has to have reached this side first, however busy the world is
        if (ticks - SETTLE == 19 && FinishTables.gunId(mc.player.getMainHandItem()) == null && ++waited < 600) {
            return;
        }
        switch (++ticks - SETTLE) {
            case 0 -> onServer(mc, player -> player.setItemInHand(InteractionHand.MAIN_HAND, DevGuns.make(gun)));
            case 20 -> say(() -> Studio.start(NAME, mc.player.getMainHandItem()));
            // a name that is taken, and a hand without a gun, are said and change nothing
            case 21 -> say(() -> Studio.start(NAME, mc.player.getMainHandItem()));
            // no gun in hand (whatever the test world left in the off hand)
            case 22 -> say(() -> Studio.start("selftest_other", net.minecraft.world.item.ItemStack.EMPTY));
            case 50 -> shot(mc, "1-started");
            case 51 -> save(1, (x, y, own) -> (x / 8 + y / 8) % 2 == 0 ? 0xFFE08020 : own);
            case 100 -> shot(mc, "2-painted");
            case 101 -> say(() -> Studio.wear(0.8));
            case 140 -> shot(mc, "3-worn");
            case 141 -> say(() -> Studio.wear(0));
            // the texture made twice as fine in the editor, with detail one of its pixels wide
            case 142 -> save(2, (x, y, own) -> own == 0xFFE08020 && (x + y) % 2 == 0 ? 0xFFFFFFFF : own);
            case 190 -> shot(mc, "4-finer");
            case 191 -> say(Studio::stop);
            case 192 -> say(Studio::stop);
            case 220 -> shot(mc, "5-stopped");
            case 221 -> say(() -> Studio.open(NAME));
            case 260 -> shot(mc, "6-opened-again");
            case 261 -> onServer(mc, player -> player.server.getCommands().performPrefixedCommand(
                    player.server.createCommandSourceStack(), "reload"));
            case 340 -> {
                TaczSpray.LOG.info("[studio] done");
                mc.stop();
            }
            default -> {
            }
        }
    }

    private interface Brush {
        int at(int x, int y, int own);
    }

    /** Saves the work folder's texture as an editor would: {@code times} as fine as it is, painted over by the brush. */
    private static void save(int times, Brush brush) {
        Path file = FinishTables.folder().resolve("studio").resolve(NAME).resolve(StudioFiles.TEXTURE);
        try {
            BufferedImage in = ImageIO.read(file.toFile());
            int w = in.getWidth() * times;
            int h = in.getHeight() * times;
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int own = in.getRGB(x / times, y / times);
                    out.setRGB(x, y, own >>> 24 == 255 ? brush.at(x, y, own) : own);
                }
            }
            ImageIO.write(out, "png", file.toFile());
            TaczSpray.LOG.info("[studio] saved the texture at {}x{}", w, h);
        } catch (IOException e) {
            TaczSpray.LOG.error("[studio] could not save the texture", e);
        }
    }

    private static void say(Step step) {
        try {
            TaczSpray.LOG.info("[studio] {}", step.run().getString());
        } catch (Studio.Problem e) {
            TaczSpray.LOG.info("[studio] refused: {}", e.told().getString());
        }
    }

    private static void onServer(Minecraft mc, Consumer<ServerPlayer> work) {
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) {
            TaczSpray.LOG.error("[studio] needs a singleplayer world");
            return;
        }
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player != null) {
                work.accept(player);
            }
        });
    }

    private static void shot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, "taczspray-studio-" + name + ".png", mc.getMainRenderTarget(), c -> {});
    }
}
