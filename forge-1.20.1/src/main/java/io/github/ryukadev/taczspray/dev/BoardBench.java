package io.github.ryukadev.taczspray.dev;

import com.tacz.guns.api.item.IGun;
import com.tacz.guns.block.entity.GunDisplayBlockEntity;
import com.tacz.guns.block.entity.GunPegboardBlockEntity;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.DisplayFrames;
import io.github.ryukadev.taczspray.client.FinishTextures;
import io.github.ryukadev.taczspray.client.perf.SwapLog;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import io.github.ryukadev.taczspray.FinishTable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

/**
 * Development measurement, off unless the game is started with {@code -Dtaczspray.boards=<guns>} (TaCZ 1.2.0 only): in
 * a singleplayer world, with no input, has TaCZ fill a wall of gun pegboards ({@code /tacz debug pegboard <guns>
 * different}), stands back to see it, and logs how long frames take with the guns plain, while they are being painted
 * (each with a finish rolled as a can rolls it, or with {@code -Dtaczspray.boards.same=true} each kind of gun with one
 * finish), and once they are; with how many were drawn with their paint and how many textures are kept. A screenshot
 * of each, and one close up; then it quits. Lines start {@code [boards]}. Not part of the mod's behaviour.
 */
public final class BoardBench {
    /** A constant, so that reading it does not load this class, whose TaCZ 1.2 classes TaCZ 1.1 has not. */
    public static final String PROPERTY = "taczspray.boards";
    private static final int SETTLE = 60;
    private static final int MOVE = 60;
    private static final String[] PHASES = {"plain", "composing", "painted"};
    /** Each phase's first and last tick, counted from the set-up. */
    private static final int[][] SPANS = {{80, 200}, {200, 360}, {360, 480}};

    private final int guns = Integer.getInteger(PROPERTY, 256);
    private final boolean same = Boolean.getBoolean("taczspray.boards.same");
    private static final boolean FRAMES = Boolean.getBoolean("taczspray.boards.frames");
    /**
     * {@code -Dtaczspray.boards.own=true}: just after the wall was painted, while its textures are being composed, a
     * painted gun is given into the player's hand: how many of the wall's were made before its own is logged. The wall
     * must not keep it waiting.
     */
    private static final boolean OWN = Boolean.getBoolean("taczspray.boards.own");
    private int ticks = -1;
    private int phase = -1;
    private long last;
    private long[] frames = new long[1 << 14];
    private int count;
    private long drawn;
    /** Set by the set-up on the server thread, read by the painting there. */
    private BlockPos wall;
    private int rows;
    private int fpsBefore = 120;
    /** {@link #OWN}: the finish given, how many textures were made before it came, and how many others waited. */
    private String own = "";
    @Nullable
    private ItemStack ownBefore;
    private int ownFrom = -1;
    private int ownWaiting;

    private BoardBench() {
    }

    public static void start() {
        CleanHud.start();
        BoardBench bench = new BoardBench();
        MinecraftForge.EVENT_BUS.addListener(bench::tick);
        MinecraftForge.EVENT_BUS.addListener(bench::frame);
    }

    private void frame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        long now = System.nanoTime();
        if (phase >= 0 && last != 0) {
            if (count == frames.length) {
                frames = Arrays.copyOf(frames, count * 2);
            }
            frames[count++] = now - last;
            drawn += DisplayFrames.drawnLastFrame();
        }
        last = now;
    }

    private void tick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.player == null || mc.level == null) {
            return;
        }
        ticks++;
        if (ticks == SETTLE) {
            // frame times as they are, not held to the player's limit (put back at the end)
            fpsBefore = mc.options.framerateLimit().get();
            mc.options.framerateLimit().set(260);
            mc.options.hideGui = !OWN;   // hidden, the hand is not drawn either
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            // away from whatever other checks left near the spawn, and given time for the chunks there to load
            onServer(mc, player -> player.connection.teleport(player.getX() + 200, player.getY(), player.getZ(), 0f,
                    0f));
            return;
        }
        if (ticks == SETTLE + MOVE) {
            onServer(mc, this::setUp);
            return;
        }
        if (ticks < SETTLE + MOVE) {
            return;
        }
        int at = ticks - SETTLE - MOVE;
        for (int p = 0; p < PHASES.length; p++) {
            if (at == SPANS[p][0]) {
                phase = p;
                count = 0;
                drawn = 0;
                last = 0;
                if (p == 1) {
                    onServer(mc, this::paint);
                }
            } else if (at == SPANS[p][1]) {
                report(PHASES[p]);
                Screenshot.grab(mc.gameDirectory, "taczspray-boards-" + guns + "-" + PHASES[p] + ".png",
                        mc.getMainRenderTarget(), c -> {
                        });
                phase = -1;
            }
        }
        if (OWN && at == SPANS[1][0] + 2) {
            ItemStack gun = DevGuns.make("tacz:ak47");
            FinishTables.current().roll("tacz:ak47", new Random(77)::nextDouble).ifPresent(f -> {
                FinishTag.write(f, gun);
                own = f.id();
            });
            int slot = mc.player.getInventory().selected;
            ownBefore = mc.player.getMainHandItem();
            onServer(mc, player -> player.getInventory().setItem(slot, gun));
        } else if (OWN && ownBefore != null && ownFrom < 0 && mc.player.getMainHandItem() != ownBefore) {
            ownFrom = FinishTextures.instance().madeCount();
            ownWaiting = FinishTextures.instance().underWay().size();
        } else if (OWN && at == SPANS[1][1]) {
            SwapLog log = SwapLog.RENDER;
            int k = log.size() - 1;
            TaczSpray.LOG.info("[boards] own hand: {}, plain {} frames, {} ms; {} others made before it, {} under way "
                            + "or waiting as it came", k < 0 ? "not recorded" : log.outcome(k),
                    k < 0 ? -1 : log.plainFrames(k),
                    k < 0 || log.shownAt(k) < 0 ? -1 : (log.doneAt(k) - log.shownAt(k)) / 1_000_000,
                    FinishTextures.instance().madeAs(own) <= ownFrom ? "it was not made; no"
                            : FinishTextures.instance().madeAs(own) - ownFrom - 1, ownWaiting);
        }
        int end = SPANS[PHASES.length - 1][1];
        if (at == end + 2) {
            // then close up, the guns at the middle of the wall's lowest row filling the screen
            onServer(mc, player -> player.connection.teleport(wall.getX() + 0.5, wall.getY(), wall.getZ() - 2.2, 0f,
                    -8f));
        } else if (at == end + 30) {
            Screenshot.grab(mc.gameDirectory, "taczspray-boards-" + guns + "-close.png", mc.getMainRenderTarget(),
                    c -> {
                    });
        }
        if (at == end + 39) {
            // what the mod's own meter counted over the run, to set beside a profile of it
            mc.player.connection.sendCommand("taczspray perf");
        }
        if (at == end + 40) {
            TaczSpray.LOG.info("[boards] done");
            mc.options.framerateLimit().set(fpsBefore);
            mc.options.save();
            mc.stop();
        }
    }

    private void report(String name) {
        if (count == 0) {
            TaczSpray.LOG.info("[boards] {} guns, {}: no frames", guns, name);
            return;
        }
        long[] sorted = Arrays.copyOf(frames, count);
        Arrays.sort(sorted);
        double total = 0;
        for (long f : sorted) {
            total += f;
        }
        TaczSpray.LOG.info("[boards] {} guns, {}: {} frames, mean {} ms, p50 {} ms, p99 {} ms, max {} ms; drawn with"
                        + " paint {} a frame; kept {}", guns, name, count, ms(total / count), ms(sorted[count / 2]),
                ms(sorted[Math.min(count - 1, count * 99 / 100)]), ms(sorted[count - 1]),
                String.format("%.1f", (double) drawn / count), FinishTextures.instance().kept());
    }

    private static String ms(double nanos) {
        return String.format("%.2f", nanos / 1e6);
    }

    /**
     * Facing south, has TaCZ build the wall 4 ahead (or, with {@code -Dtaczspray.boards.frames=true}, builds a stone
     * wall of item frames holding guns, 16 across), then steps back to see all of it.
     */
    private void setUp(ServerPlayer player) {
        if (FRAMES) {
            framesUp(player);
            return;
        }
        MinecraftServer server = player.getServer();
        BlockPos at = player.blockPosition();
        player.connection.teleport(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        int done = server.getCommands().performPrefixedCommand(player.createCommandSourceStack().withPermission(4),
                "tacz debug pegboard " + guns + " different");
        int boards = (guns + 3) / 4;
        int rows = (boards + 31) / 32;
        int columns = Math.min(32, boards);
        double back = Math.max(3, Math.max(columns * 0.75, rows * 1.2));
        player.connection.teleport(at.getX() + 0.5, at.getY(), at.getZ() + 0.5 - back, 0f,
                (float) -Math.toDegrees(Math.atan2(rows / 2.0 - 0.6, back + 4)));
        TaczSpray.LOG.info("[boards] {} guns on {} rows of pegboards, {} blocks back (command gave {})", guns, rows,
                back, done);
        this.wall = at.offset(0, 0, 4);
        this.rows = rows;
    }

    private void framesUp(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        BlockPos at = player.blockPosition();
        List<String> kinds = FinishTables.current().entries().stream().map(FinishTable.Entry::gun).distinct()
                .filter(DevGuns::exists).sorted().toList();
        int columns = Math.min(16, guns);
        rows = (guns + columns - 1) / columns;
        wall = at.offset(-columns / 2, 0, 4);
        for (int k = 0; k < guns; k++) {
            BlockPos block = wall.offset(k % columns, k / columns, 0);
            level.setBlockAndUpdate(block, Blocks.STONE.defaultBlockState());
            ItemFrame frame = new ItemFrame(level, block.north(), Direction.NORTH);
            frame.setItem(DevGuns.make(kinds.get(k % kinds.size())), false);
            level.addFreshEntity(frame);
        }
        double back = Math.max(4, columns * 0.75);
        player.connection.teleport(at.getX() + 0.5, at.getY(), at.getZ() + 0.5 - back + 4, 0f,
                (float) -Math.toDegrees(Math.atan2(rows / 2.0, back)));
        wall = at.offset(0, 0, 4);
        TaczSpray.LOG.info("[boards] {} guns in item frames, {} kinds, {} rows", guns, kinds.size(), rows);
    }

    /** Paints every gun on the wall's pegboards, or in its item frames. */
    private void paint(ServerPlayer player) {
        if (FRAMES) {
            ServerLevel level = player.serverLevel();
            Random random = new Random(1);
            int painted = 0;
            for (ItemFrame frame : level.getEntitiesOfClass(ItemFrame.class,
                    new AABB(wall).inflate(20, 0, 2).expandTowards(0, rows + 2, 0))) {
                ItemStack stack = frame.getItem();
                IGun gun = IGun.getIGunOrNull(stack);
                var finish = gun == null ? java.util.Optional.<io.github.ryukadev.taczspray.Finish>empty()
                        : FinishTables.current().roll(gun.getGunId(stack).toString(), random::nextDouble);
                if (finish.isPresent()) {
                    ItemStack copy = stack.copy();
                    FinishTag.write(finish.get(), copy);
                    frame.setItem(copy, false);
                    painted++;
                }
            }
            TaczSpray.LOG.info("[boards] painted {} guns", painted);
            return;
        }
        ServerLevel level = player.serverLevel();
        Random random = new Random(1);
        int painted = 0;
        for (int x = -20; x <= 20; x++) {
            for (int y = 0; y <= rows + 2; y++) {
                BlockEntity be = level.getBlockEntity(wall.offset(x, y, 0));
                if (!(be instanceof GunPegboardBlockEntity board) || !(be instanceof GunDisplayBlockEntity display)) {
                    continue;
                }
                for (int slot = 0; slot < 32; slot++) {
                    ItemStack stack = display.getItem(slot);
                    IGun gun = IGun.getIGunOrNull(stack);
                    if (gun == null) {
                        continue;
                    }
                    String id = gun.getGunId(stack).toString();
                    Random roll = same ? new Random(id.hashCode()) : random;
                    var finish = FinishTables.current().roll(id, roll::nextDouble);
                    if (finish.isEmpty()) {
                        continue;
                    }
                    ItemStack copy = stack.copy();
                    FinishTag.write(finish.get(), copy);
                    if (board.removeItem(slot) && board.setItem(slot, copy)) {
                        painted++;
                    }
                }
            }
        }
        TaczSpray.LOG.info("[boards] painted {} guns", painted);
    }

    private static void onServer(Minecraft mc, Consumer<ServerPlayer> work) {
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) {
            TaczSpray.LOG.error("[boards] needs a singleplayer world");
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
}
