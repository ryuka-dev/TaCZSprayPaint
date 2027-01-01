package io.github.ryukadev.taczspray.dev;

import io.github.ryukadev.taczspray.Checks;
import io.github.ryukadev.taczspray.DrawLog;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockActions;
import io.github.ryukadev.taczspray.UnlockStore;
import io.github.ryukadev.taczspray.Wallet;
import io.github.ryukadev.taczspray.api.UnlockBalances;
import io.github.ryukadev.taczspray.drawlog.DrawLogFormat;
import io.github.ryukadev.taczspray.drawlog.DrawLogJudge;
import io.github.ryukadev.taczspray.drawlog.DrawLogSession;
import io.github.ryukadev.taczspray.drawlog.Kind;
import io.github.ryukadev.taczspray.drawlog.Payment;
import io.github.ryukadev.taczspray.drawlog.Row;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.fml.loading.FMLEnvironment;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Whether the draw log says the right thing about rows after a crash, off unless the game (or a dedicated server) is
 * started with {@code -Dtaczspray.logcheck=<run>} (selftest.sh log1 to log6 and logcheck; mp.sh logsv). Each run but
 * the check writes rows, saves or not, ends the way it is meant to, and writes beside the world what the check must
 * find; run 9 (the check) reads the world's log as the commands do (the judge over every row) and compares.
 * <ul>
 * <li>1, single player, spray mode: a row, a full save, a row, the process killed: saved, rolled back</li>
 * <li>2, single player, unlock mode: a row, a full save, a row, the process killed in the overworld's save (the
 * host's record written, level.dat not): saved, cannot be told</li>
 * <li>3, single player, spray mode: a row, the game paused (which saves at once), the process killed while paused:
 * cannot be told</li>
 * <li>4, single player, unlock mode: the log's folder cannot be written (a file in its place) until the server
 * stops: the rows are missing, a gap says so, the run stopped (no crash)</li>
 * <li>5, single player, unlock mode: a row, a full save, the world copied aside (a backup), a row, a normal stop;
 * selftest.sh then puts the copy back: the first row saved, the second not there, a crash (the copy's run never
 * stopped)</li>
 * <li>6, single player, unlock mode: how long ticks take with a ten-draw every tick, without and with the log's
 * queries kept busy</li>
 * <li>7, dedicated server: rows of a player who is not on, a full save, another, the process killed: saved, rolled
 * back</li>
 * </ul>
 * Not part of the mod's behaviour.
 */
public final class DrawLogCheck {
    public static final String PROPERTY = "taczspray.logcheck";
    private static final int SETTLE = 100;
    /** The player a dedicated server's run changes (never on). */
    static final UUID AWAY = UUID.fromString("00000000-0000-4000-8000-0000000010c9");
    private static final String WANT = "taczspray-logcheck-want.txt";
    private static final int BENCH_TICKS = 200;

    private int ticks = -1;
    private boolean killInSave;
    private final List<List<Long>> tickTimes = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
    private final List<Long> draws = new ArrayList<>();
    /** The end-of-tick handlers of normal priority, less the draw (the log's reading, mostly), by stretch. */
    private final List<List<Long>> endTimes = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
    private long endStart;
    private long drawNow;
    private int answered;
    private long tickStart;

    private DrawLogCheck() {
    }

    public static int run() {
        return Integer.getInteger(PROPERTY, 0);
    }

    public static void start() {
        DrawLogCheck check = new DrawLogCheck();
        MinecraftForge.EVENT_BUS.addListener(check::tick);
        // last at the end of the tick, after the log has read for its queries: the tick's whole length
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST,
                (TickEvent.ServerTickEvent e) -> {
                    if (e.phase == TickEvent.Phase.END) {
                        check.timed();
                    }
                });
        // around the end-of-tick handlers of normal priority (the log's reading among them)
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.HIGH,
                (TickEvent.ServerTickEvent e) -> {
                    if (e.phase == TickEvent.Phase.END) {
                        check.endStart = System.nanoTime();
                    }
                });
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOW,
                (TickEvent.ServerTickEvent e) -> {
                    if (e.phase == TickEvent.Phase.END) {
                        check.endTimed();
                    }
                });
        MinecraftForge.EVENT_BUS.addListener((LevelEvent.Save e) -> check.saved(e));
        MinecraftForge.EVENT_BUS.addListener((ServerAboutToStartEvent e) -> check.aboutToStart(e.getServer()));
        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent e) -> check.ticks = 0);
        MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> check.stopping(e.getServer()));
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST,
                (ServerStoppedEvent e) -> {
                    if (run() == 4 || run() == 5) {
                        // the log's own handler is as late, in no set order: its stop row first, then the end
                        DrawLog.stopped(e);
                        TaczSpray.LOG.info("[logcheck] the server stopped");
                        Runtime.getRuntime().halt(0);
                    }
                });
        if (run() == 3 && FMLEnvironment.dist.isClient()) {
            DrawLogCheckPause.start();
        }
    }

    private void aboutToStart(MinecraftServer server) {
        if (run() != 4) {
            return;
        }
        // a file where the log's folder goes: nothing can be written there until it is taken away
        Path dir = folder(server);
        try {
            if (Files.isDirectory(dir)) {
                try (Stream<Path> s = Files.walk(dir)) {
                    s.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
                }
            }
            Files.createDirectories(dir.getParent());
            Files.writeString(dir, "in the way");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        TaczSpray.LOG.info("[logcheck] the log's folder cannot be written: {}", dir);
    }

    private void stopping(MinecraftServer server) {
        if (run() == 4) {
            try {
                Files.deleteIfExists(folder(server));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            TaczSpray.LOG.info("[logcheck] the log's folder can be written again, as the server stops");
        }
    }

    private void saved(LevelEvent.Save event) {
        if (killInSave && event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD) {
            TaczSpray.LOG.info("[logcheck] in the overworld's save, before level.dat: killing the process");
            Runtime.getRuntime().halt(3);
        }
    }

    private static Path folder(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve(TaczSpray.MOD_ID).resolve("drawlog").normalize();
    }

    private static void want(MinecraftServer server, UUID who, String... lines) {
        want(server.getWorldPath(LevelResource.ROOT).normalize(), who, lines);
    }

    private static void want(Path world, UUID who, String... lines) {
        StringBuilder b = new StringBuilder("who " + who + "\n");
        for (String l : lines) {
            b.append(l).append('\n');
        }
        try {
            Files.writeString(world.resolve(WANT), b.toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A spray-mode row, the finish's pattern its name. */
    private static void sprayRow(ServerPlayer player, String key) {
        DrawLog.sprayed(player, Payment.CAN, "tacz:ak47", "plain",
                List.of(new Finish("ak47_" + key, key, 2, 1, 0.1, 1, 1)), null, null);
    }

    /** An unlock-mode row, another mod's cause its name. */
    private static void unlockRow(UUID player, String key) {
        if (!UnlockBalances.give(player, UnlockBalances.CREDITS, 3, key)) {
            throw new IllegalStateException("could not give " + player + " credits");
        }
    }

    private void tick(TickEvent.ServerTickEvent event) {
        MinecraftServer server = event.getServer();
        if (event.phase == TickEvent.Phase.START) {
            tickStart = System.nanoTime();
            return;
        }
        if (ticks < 0) {
            return;
        }
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        boolean dedicated = server.isDedicatedServer();
        if (!dedicated && players.isEmpty()) {
            return;
        }
        ticks++;
        ServerPlayer player = dedicated ? null : players.get(0);
        switch (run()) {
            case 1 -> {
                if (ticks == SETTLE) {
                    sprayRow(player, "logcheck_a");
                    server.saveEverything(false, true, true);
                } else if (ticks == SETTLE + 10) {
                    sprayRow(player, "logcheck_b");
                    want(server, player.getUUID(), "row logcheck_a ok", "row logcheck_b void", "crash");
                    TaczSpray.LOG.info("[logcheck] a row saved, a row not: killing the process");
                    Runtime.getRuntime().halt(3);
                }
            }
            case 2 -> {
                if (ticks == SETTLE) {
                    unlockRow(player.getUUID(), "logcheck_a");
                    server.saveEverything(false, true, true);
                } else if (ticks == SETTLE + 10) {
                    unlockRow(player.getUUID(), "logcheck_b");
                    want(server, player.getUUID(), "row logcheck_a ok", "row logcheck_b unchecked", "crash");
                    TaczSpray.LOG.info("[logcheck] a row saved, a row in a full save killed before level.dat");
                    killInSave = true;
                    server.saveEverything(false, true, true);
                    throw new IllegalStateException("the full save did not reach the overworld");
                }
            }
            case 3 -> {
                if (ticks == SETTLE) {
                    sprayRow(player, "logcheck_a");
                    want(server, player.getUUID(), "row logcheck_a unchecked", "crash");
                    TaczSpray.LOG.info("[logcheck] a row; pausing the game, then killing it while paused");
                    DrawLogCheckPause.pause();
                }
            }
            case 4 -> {
                if (ticks == SETTLE) {
                    unlockRow(player.getUUID(), "logcheck_a");
                    server.saveEverything(false, true, true);
                } else if (ticks == SETTLE + 10) {
                    unlockRow(player.getUUID(), "logcheck_b");
                    want(server, player.getUUID(), "absent logcheck_a", "absent logcheck_b", "gaps",
                            "nocrash");
                    long credits = UnlockStore.get(player.getUUID()).balance(Wallet.CREDITS);
                    TaczSpray.LOG.info("[logcheck] two rows the log could not take (credits now {}); stopping",
                            credits);
                    server.halt(false);
                }
            }
            case 5 -> {
                if (ticks == SETTLE) {
                    unlockRow(player.getUUID(), "logcheck_a");
                    server.saveEverything(false, true, true);
                } else if (ticks == SETTLE + 5) {
                    Path world = server.getWorldPath(LevelResource.ROOT).normalize();
                    want(world, player.getUUID(), "row logcheck_a ok", "absent logcheck_b", "crash");
                    backup(world);
                    unlockRow(player.getUUID(), "logcheck_b");
                    TaczSpray.LOG.info("[logcheck] a row, a save, the world copied aside, a row; stopping");
                    server.halt(false);
                }
            }
            case 6 -> bench(server, player);
            case 7 -> {
                if (ticks == SETTLE) {
                    unlockRow(AWAY, "logcheck_a");
                    server.saveEverything(false, true, true);
                } else if (ticks == SETTLE + 10) {
                    unlockRow(AWAY, "logcheck_b");
                    want(server, AWAY, "row logcheck_a ok", "row logcheck_b void", "crash");
                    TaczSpray.LOG.info("[logcheck] dedicated server: a row saved, a row not: killing the process");
                    Runtime.getRuntime().halt(3);
                }
            }
            case 9 -> {
                if (ticks == SETTLE) {
                    check(server);
                }
            }
            default -> {
            }
        }
    }

    /** The world folder copied beside it ({@code <name>-backup}), but for the lock. */
    private static void backup(Path world) {
        Path to = world.resolveSibling(world.getFileName() + "-backup");
        try {
            if (Files.exists(to)) {
                try (Stream<Path> s = Files.walk(to)) {
                    s.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
                }
            }
            try (Stream<Path> s = Files.walk(world)) {
                for (Path p : s.toList()) {
                    Path q = to.resolve(world.relativize(p).toString());
                    if (Files.isDirectory(p)) {
                        Files.createDirectories(q);
                    } else if (!p.getFileName().toString().equals("session.lock")) {
                        Files.copy(p, q);
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        TaczSpray.LOG.info("[logcheck] the world copied aside to {}", to);
    }

    /**
     * Run 6, three stretches of ticks: a ten-draw a tick; that and the log's queries kept busy; the queries alone. The
     * ticks' whole lengths, and the draws' own.
     */
    private void bench(MinecraftServer server, ServerPlayer player) {
        if (ticks == SETTLE) {
            UnlockBalances.give(player.getUUID(), UnlockBalances.CREDITS, 1_000_000_000L, "logcheck_bench");
        }
        if (ticks <= SETTLE) {
            return;
        }
        int phase = (ticks - SETTLE - 1) / BENCH_TICKS;
        DrawLogSession s = DrawLog.session();
        if (phase >= 1 && s != null) {
            // as many queries as there is room for: an admin's of anyone, stats of 30 days, the player's own
            s.queries().rows(null, 100, null, true, r -> answered++);
            s.queries().stats(java.time.LocalDate.now().minusDays(29), true, r -> answered++);
            s.queries().rows(player.getUUID(), 10, java.time.Instant.now().minusSeconds(3 * 86400), false,
                    r -> answered++);
        }
        if (phase <= 1) {
            long t = System.nanoTime();
            UnlockActions.draw(player, 10, null);
            drawNow = System.nanoTime() - t;
            draws.add(drawNow);
        }
        if (phase == 3) {
            Checks checks = new Checks(TaczSpray.LOG::info);
            String a = stats(tickTimes.get(0));
            String b = stats(tickTimes.get(1));
            String c = stats(tickTimes.get(2));
            TaczSpray.LOG.info("[logcheck] bench, ticks: a ten-draw a tick {}; and the queries busy {}; the queries "
                    + "alone {}; the draws themselves {}; {} queries answered", a, b, c, stats(draws), answered);
            TaczSpray.LOG.info("[logcheck] bench, the end of the tick less the draw: {}; {}; {}",
                    stats(endTimes.get(0)), stats(endTimes.get(1)), stats(endTimes.get(2)));
            checks.check("the bench ran", answered > 0, a + " / " + b + " / " + c);
            checks.summary();
            Runtime.getRuntime().halt(0);
        }
    }

    private void endTimed() {
        if (run() != 6 || ticks <= SETTLE) {
            return;
        }
        int phase = (ticks - SETTLE - 1) / BENCH_TICKS;
        if (phase < 3) {
            endTimes.get(phase).add(System.nanoTime() - endStart - drawNow);
        }
        drawNow = 0;
    }

    private void timed() {
        if (run() != 6 || ticks <= SETTLE) {
            return;
        }
        int phase = (ticks - SETTLE - 1) / BENCH_TICKS;
        if (phase < 3) {
            tickTimes.get(phase).add(System.nanoTime() - tickStart);
        }
    }

    private static String stats(List<Long> nanos) {
        List<Long> s = new ArrayList<>(nanos);
        s.sort(null);
        double avg = s.stream().mapToLong(Long::longValue).average().orElse(0) / 1e6;
        return String.format(java.util.Locale.ROOT, "avg %.2f ms, p95 %.2f ms, max %.2f ms (%d)", avg,
                s.get((int) (s.size() * 0.95)) / 1e6, s.get(s.size() - 1) / 1e6, s.size());
    }

    /** Run 9: the whole log through the judge, as the commands see it, against what the run before wrote. */
    private static void check(MinecraftServer server) {
        Checks checks = new Checks(TaczSpray.LOG::info);
        Path world = server.getWorldPath(LevelResource.ROOT).normalize();
        List<String> want;
        try {
            want = Files.readAllLines(world.resolve(WANT), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        UUID who = UUID.fromString(want.get(0).substring(4));
        List<Row> rows = new ArrayList<>();
        int bad = 0;
        try (Stream<Path> files = Files.list(folder(server))) {
            for (DrawLogFormat.LogFile f : DrawLogFormat.files(files.map(p -> p.getFileName().toString()).toList())) {
                List<String> lines = Files.readAllLines(folder(server).resolve(f.name()), StandardCharsets.UTF_8);
                List<String> columns = DrawLogFormat.columns(lines.get(0), lines.get(1));
                for (String l : lines.subList(2, lines.size())) {
                    Row r = l.isEmpty() ? null : DrawLogFormat.parse(columns, l);
                    if (r == null) {
                        bad++;
                    } else {
                        rows.add(r);
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Map<Row, DrawLogJudge.Status> status = new IdentityHashMap<>();
        DrawLogJudge judge = new DrawLogJudge((row, before, now) -> status.put(row, now), true);
        rows.forEach(judge::feed);
        judge.finish(true);
        Map<String, DrawLogJudge.Status> byKey = new HashMap<>();
        boolean crash = false;
        for (Row r : rows) {
            Kind k = r.kind();
            crash |= k == Kind.CRASH;
            if (k != null && k.result() && who.equals(r.uuid())) {
                String key = r.has(DrawLogFormat.NOTE) ? r.get(DrawLogFormat.NOTE) : r.get(DrawLogFormat.LOOK);
                byKey.put(key, status.get(r));
            }
        }
        TaczSpray.LOG.info("[logcheck] {} rows ({} that do not read), {} gaps; {}: {}", rows.size(), bad,
                judge.gaps(), who, byKey);
        for (String l : want.subList(1, want.size())) {
            String[] w = l.split(" ");
            switch (w[0]) {
                case "row" -> {
                    DrawLogJudge.Status s = byKey.get(w[1]);
                    checks.check("the log says " + w[1] + " is " + w[2],
                            s != null && s.code().equals(w[2]), "it says " + (s == null ? "nothing" : s.code()));
                }
                case "absent" -> checks.check("the log has no row " + w[1], !byKey.containsKey(w[1]),
                        String.valueOf(byKey.get(w[1])));
                case "gaps" -> checks.check("the log says rows are missing", judge.gaps() > 0,
                        judge.gaps() + " gaps");
                case "crash" -> checks.check("the log says the run before was killed", crash, "");
                case "nocrash" -> checks.check("the log says the run before stopped", !crash, "");
                default -> checks.check("a line of what to find reads", false, l);
            }
        }
        checks.summary();
        Runtime.getRuntime().halt(0);
    }
}
