package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.Checks;
import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.TenPull;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.item.CanLabel;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.item.ModItems;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.stream.Stream;

/**
 * Development check for a dedicated server, off unless it is started with {@code -Dtaczspray.mpcheck=true}. Once two
 * players are on: puts the example finish {@value #LOOK} (which the first start wrote into {@code examples/}) in the
 * owner's folder and runs {@code /reload}, so that the clients learn of it while connected; then the first player
 * sprays the gun in their off hand for real with a can of that finish (their client told to hold use down, the
 * server's roll, the reveal sent to them), then holds it, facing the second; later takes the paint off with the
 * remover, and tries a can that gives nothing. Then it says {@link #DONE} to
 * everyone (clients running {@link MultiplayerWatch} quit on it) and stops the server. With {@code
 * -Dtaczspray.mpcheck.worn=<look>,...} the first player last holds a gun with each of those finishes, {@value #WORN}
 * worn, for the other to photograph. Not part of the mod's behaviour.
 */
public final class MultiplayerCheck {
    public static final String PROPERTY = "taczspray.mpcheck";
    public static final String DONE = "[taczspray] multiplayer check done";
    /** Said to a player's client: hold use down for so many ticks. */
    static final String HOLD = "[taczspray] hold use for ";
    private static final int SETTLE = 200;
    private static final double WORN = 0.9;
    /** How long each of the worn guns is held: until it is composed and photographed ({@link MultiplayerWatch}). */
    private static final int WORN_FOR = 100;
    static final String LOOK = "custom_example_copper";

    private int ticks = -1;

    private MultiplayerCheck() {
    }

    public static boolean enabled() {
        return Boolean.getBoolean(PROPERTY);
    }

    public static void start() {
        MinecraftForge.EVENT_BUS.addListener(new MultiplayerCheck()::tick);
    }

    private void tick(TickEvent.ServerTickEvent event) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (event.phase != TickEvent.Phase.END || server == null) {
            return;
        }
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (ticks < 0 && players.size() < 2) {
            return;
        }
        ticks++;
        if (players.size() < 2) {
            TaczSpray.LOG.error("[mp] a player left during the check");
            checks.check("both players stay", false, "a player left at tick " + ticks);
            finish(server);
            return;
        }
        ServerPlayer a = players.get(0);
        ServerPlayer b = players.get(1);
        switch (ticks) {
            case SETTLE - 100 -> addExample(server);
            case SETTLE -> setUp(a, b);
            case SETTLE + 20 -> {
                hold(a, 60);
            }
            case SETTLE + 100 -> {
                sprayed = FinishTag.of(a.getOffhandItem());
                TaczSpray.LOG.info("[mp] server: {} sprayed: {}", name(a), sprayed);
                checks.check("a spray", sprayed != null, sprayed);
            }
            case SETTLE + 200 -> {
                // the reveal has played on the sprayer's client; now hold the gun up for the other player to see
                ItemStack gun = a.getOffhandItem().copy();
                a.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                a.setItemInHand(InteractionHand.MAIN_HAND, gun);
                face(a, b);
                TaczSpray.LOG.info("[mp] server: {} holds {}", name(a), FinishTag.of(a.getMainHandItem()));
                checks.check("holds the sprayed gun", sprayed != null && sprayed.equals(FinishTag.of(a.getMainHandItem())),
                        FinishTag.of(a.getMainHandItem()));
            }
            case SETTLE + 400 -> {
                ItemStack gun = a.getMainHandItem().copy();
                a.setItemInHand(InteractionHand.OFF_HAND, gun);
                ItemStack remover = new ItemStack(ModItems.PAINT_REMOVER.get());
                a.setItemInHand(InteractionHand.MAIN_HAND, remover);
                hold(a, 60);
            }
            case SETTLE + 500 -> {
                ItemStack bare = a.getOffhandItem().copy();
                a.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                a.setItemInHand(InteractionHand.MAIN_HAND, bare);
                face(a, b);
                TaczSpray.LOG.info("[mp] server: after the remover {} holds {}", name(a), FinishTag.of(bare));
                checks.check("the remover", FinishTag.of(bare) == null, FinishTag.of(bare));
            }
            case SETTLE + 540 -> {
                // what only the server knows: the client begins
                ItemStack gun = a.getMainHandItem().copy();
                a.setItemInHand(InteractionHand.OFF_HAND, gun);
                ItemStack can = new ItemStack(ModItems.SPRAY_CAN.get());
                CanLabel.ofLook("no_such_look").writeTo(can);
                a.setItemInHand(InteractionHand.MAIN_HAND, can);
                hold(a, 50);
            }
            case SETTLE + 630 -> {
                checks.check("a can that gives nothing", FinishTag.of(a.getOffhandItem()) == null,
                        FinishTag.of(a.getOffhandItem()));
                a.setItemInHand(InteractionHand.MAIN_HAND, a.getOffhandItem().copy());
                a.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            }
            case SETTLE + 660 -> {
                // a ten-pull: the ten go to the sprayer's client, which keeps the second (MultiplayerWatch)
                ItemStack gun = a.getMainHandItem().copy();
                a.setItemInHand(InteractionHand.OFF_HAND, gun);
                ItemStack cases = new ItemStack(ModItems.SPRAY_CASE.get());
                a.setItemInHand(InteractionHand.MAIN_HAND, cases);
                cases.getItem().finishUsingItem(cases, a.level(), a);
                tenPull = TenPull.of(a.getOffhandItem());
                TaczSpray.LOG.info("[mp] server: {} ten-pull rolled {}", name(a), tenPull != null);
                checks.check("a ten-pull", tenPull != null, tenPull != null);
            }
            case SETTLE + 760 -> {
                boolean kept = tenPull != null && tenPull.finishes().get(1).equals(FinishTag.of(a.getOffhandItem()));
                boolean gone = TenPull.of(a.getOffhandItem()) == null;
                TaczSpray.LOG.info("[mp] server: {} kept the second of the ten {}; the ten gone {}"
                        + " (expect true, true)", name(a), kept, gone);
                checks.check("the client kept the second of the ten", kept && gone, kept + ", " + gone);
            }
            default -> {
                int since = ticks - (SETTLE + 780);
                if (since >= 0 && since % WORN_FOR == 0) {
                    if (since / WORN_FOR < worn.size()) {
                        holdWorn(a, b, worn.get(since / WORN_FOR));
                    } else {
                        finish(server);
                    }
                }
            }
        }
    }

    /** The first player holds up the gun of a finish, worn; its look is the finish's folder with the prefix. */
    private void holdWorn(ServerPlayer a, ServerPlayer b, String look) {
        FinishTable.Entry entry = null;
        for (FinishTable.Entry e : FinishTables.current().entries()) {
            entry = e.look().equals(look) ? e : entry;
        }
        checks.check("the finish " + look, entry != null, entry);
        if (entry == null) {
            return;
        }
        ItemStack gun = DevGuns.make(entry.gun());
        FinishTag.write(new Finish(entry.id(), look, entry.grade(), 1, WORN, 1, 1), gun);
        a.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        a.setItemInHand(InteractionHand.MAIN_HAND, gun);
        face(a, b);
        TaczSpray.LOG.info("[mp] server: {} holds {} worn", name(a), look);
    }

    /** The player's own client holds use down, as a hand would ({@link MultiplayerWatch}). */
    private static void hold(ServerPlayer player, int ticks) {
        player.sendSystemMessage(Component.literal(HOLD + ticks));
    }

    private final List<String> worn = Stream.of(System.getProperty("taczspray.mpcheck.worn", "").split(","))
            .filter(s -> !s.isEmpty()).toList();
    private static TenPull tenPull;
    /** What the first spray gave, to check the gun held up and seen is that. */
    private Finish sprayed;
    /** The verdicts mp.sh reads ({@code [check]} lines in the server's log, then the summary). */
    private final Checks checks = new Checks(TaczSpray.LOG::info);

    private static void setUp(ServerPlayer a, ServerPlayer b) {
        for (ServerPlayer p : List.of(a, b)) {
            p.getInventory().clearContent();
            p.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 20 * 60 * 5, 0, false, false));
        }
        a.serverLevel().setDayTime(6000);
        ItemStack can = new ItemStack(ModItems.SPRAY_CAN.get());
        CanLabel.ofLook(LOOK).writeTo(can);
        a.setItemInHand(InteractionHand.MAIN_HAND, can);
        a.setItemInHand(InteractionHand.OFF_HAND, DevGuns.make("tacz:ak47"));
        double x = a.getX();
        double y = a.getY();
        double z = a.getZ();
        a.connection.teleport(x, y, z, 0f, 0f);
        b.connection.teleport(x, y, z + 2.5, 180f, 10f);
        TaczSpray.LOG.info("[mp] server: set up {} (sprays) and {} (watches)", name(a), name(b));
    }

    /** Copies the example finish and series out of {@code examples/} as a server owner would, and reloads. */
    private static void addExample(MinecraftServer server) {
        Path examples = FinishTables.folder().resolve("examples");
        Path from = examples.resolve("finishes/example_copper");
        Path to = FinishTables.folder().resolve("finishes/example_copper");
        try {
            Files.createDirectories(to);
            for (String f : List.of("finish.json", "pattern.png")) {
                Files.copy(from.resolve(f), to.resolve(f), StandardCopyOption.REPLACE_EXISTING);
            }
            Files.createDirectories(FinishTables.folder().resolve("series"));
            Files.copy(examples.resolve("series/metal.json"), FinishTables.folder().resolve("series/metal.json"),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            TaczSpray.LOG.error("[mp] server: could not copy the example: {}", e.toString());
        }
        TaczSpray.LOG.info("[mp] server: examples written on the first start: {}", Files.isDirectory(from));
        // -Dtaczspray.mpcheck.extra=<folder>: more finish folders (painted ones made for the check) to put in as well
        String extra = System.getProperty("taczspray.mpcheck.extra", "");
        if (!extra.isEmpty()) {
            Path finishes = FinishTables.folder().resolve("finishes");
            try (Stream<Path> files = Files.walk(Path.of(extra))) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    Path at = finishes.resolve(Path.of(extra).relativize(file).toString());
                    Files.createDirectories(at.getParent());
                    Files.copy(file, at, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                TaczSpray.LOG.error("[mp] server: could not copy {}: {}", extra, e.toString());
            }
        }
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "reload");
    }

    /** The holder turns side-on to the watcher, so the gun is seen from its side. */
    private static void face(ServerPlayer holder, ServerPlayer watcher) {
        holder.connection.teleport(holder.getX(), holder.getY(), holder.getZ(), 90f, 0f);
        watcher.connection.teleport(watcher.getX(), watcher.getY(), watcher.getZ(), 180f, 10f);
    }

    private void finish(MinecraftServer server) {
        server.getPlayerList().broadcastSystemMessage(Component.literal(DONE), false);
        TaczSpray.LOG.info("[mp] server: done");
        checks.summary();
        ticks = Integer.MIN_VALUE / 2;
        server.halt(false);
    }

    private static String name(ServerPlayer p) {
        return p.getGameProfile().getName();
    }
}
