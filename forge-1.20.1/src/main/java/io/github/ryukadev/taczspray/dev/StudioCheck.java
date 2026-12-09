package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.ShapeModel;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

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
    /**
     * {@code -Dtaczspray.studiocheck.files=<folder>}: files put into the finish's folder one after another once the
     * painting is open again, each with a screenshot of what the game says to it. {@code 1-name.json} goes in as
     * finish.json, {@code 2-name.lit.png} as lit.png, by the order of their names. {@code 3-name.shape.json} holds
     * groups, as Blockbench saves them, that are added to the work folder's model as it was first written, the way
     * an editor's save of the model would.
     */
    private final List<Path> files = files();
    private static final int EACH = 60;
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
        int at = ++ticks - SETTLE;
        if (at > 260 && at <= 260 + files.size() * EACH) {
            put(mc, files.get((at - 261) / EACH), (at - 261) % EACH);
            return;
        }
        switch (at <= 260 ? at : at - files.size() * EACH) {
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
            case 219 -> placeShapes();
            case 220 -> shot(mc, "5-stopped");
            case 221 -> say(() -> Studio.open(NAME));
            case 259 -> TaczSpray.LOG.info("[studio] shapes.geo.json after opening again: {}", Files.exists(
                    FinishTables.folder().resolve("finishes").resolve(NAME).resolve(ShapeModel.FILE)));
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

    private static List<Path> files() {
        String folder = System.getProperty("taczspray.studiocheck.files");
        if (folder == null) {
            return List.of();
        }
        try (Stream<Path> all = Files.list(Path.of(folder))) {
            return all.filter(Files::isRegularFile).sorted().toList();
        } catch (IOException e) {
            TaczSpray.LOG.error("[studio] could not list {}", folder, e);
            return List.of();
        }
    }

    /**
     * {@code -Dtaczspray.studiocheck.placed=<file>}: put into the finish's folder as shapes.geo.json while the painting
     * is closed, the way a painter copies one back from elsewhere; opening the painting again has to leave it there.
     */
    private static void placeShapes() {
        String placed = System.getProperty("taczspray.studiocheck.placed");
        if (placed == null) {
            return;
        }
        try {
            Files.copy(Path.of(placed), FinishTables.folder().resolve("finishes").resolve(NAME)
                    .resolve(ShapeModel.FILE), StandardCopyOption.REPLACE_EXISTING);
            TaczSpray.LOG.info("[studio] placed {} as shapes.geo.json", placed);
        } catch (IOException e) {
            TaczSpray.LOG.error("[studio] could not place {}", placed, e);
        }
    }

    private static String firstModel;

    private static void put(Minecraft mc, Path file, int tick) {
        String name = file.getFileName().toString();
        if (tick == 0 && name.endsWith(".shape.json")) {
            mc.gui.getChat().clearMessages(false);
            try {
                Path model = FinishTables.folder().resolve("studio").resolve(NAME).resolve(StudioFiles.MODEL);
                if (firstModel == null) {
                    firstModel = Files.readString(model);
                }
                com.google.gson.JsonObject whole = com.google.gson.JsonParser.parseString(firstModel).getAsJsonObject();
                whole.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonArray("bones")
                        .addAll(com.google.gson.JsonParser.parseString(Files.readString(file)).getAsJsonArray());
                Files.writeString(model, whole.toString());
                TaczSpray.LOG.info("[studio] put {} into the model", name);
            } catch (IOException | RuntimeException e) {
                TaczSpray.LOG.error("[studio] could not put {}", name, e);
            }
        } else if (tick == 0) {
            mc.gui.getChat().clearMessages(false);
            String as = name.endsWith(".lit.png") ? "lit.png" : name.endsWith(".icon.png") ? "icon.png"
                    : "finish.json";
            try {
                Files.copy(file, FinishTables.folder().resolve("finishes").resolve(NAME).resolve(as),
                        StandardCopyOption.REPLACE_EXISTING);
                TaczSpray.LOG.info("[studio] put {} as {}", name, as);
            } catch (IOException e) {
                TaczSpray.LOG.error("[studio] could not put {}", name, e);
            }
        } else if (tick == EACH - 8) {
            shot(mc, "7-" + name.substring(0, name.indexOf('.')));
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
