package io.github.ryukadev.taczspray;

import com.google.gson.JsonParser;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static io.github.ryukadev.taczspray.ModLog.LOG;

/**
 * What the server offers once the owner's files are put onto the data pack's table: the table with the owner's odds
 * and finishes, the owner's finishes that landed on some gun, the series whose patterns exist, and what a plain can
 * draws from. Each loader's {@code FinishTables} reads the files and keeps the current offer.
 *
 * @param table  the table cans roll from
 * @param custom the owner's finishes that are on some gun, by look ({@code custom_<folder>})
 * @param series the owner's series, by id
 * @param plain  what a plain can draws from
 */
public record FinishOffer(FinishTable table, Map<String, CustomFinish> custom, Map<String, Series> series,
                          Plain plain) {
    static final int MAX_SERIES = 256;
    public static final FinishOffer EMPTY = new FinishOffer(FinishTable.EMPTY, Map.of(), Map.of(),
            new Plain(FinishTable.Pool.ALL, null));

    /** What a plain can draws from: a pool, or none because the series the owner named is not there. */
    public record Plain(@Nullable FinishTable.Pool pool, @Nullable String missingSeries) {
    }

    /**
     * The offer from the data pack's table and the owner's files. Odds that do not fit are logged and the table's
     * kept; finishes on no gun and series with no known pattern are logged and left out.
     *
     * @param grades      the owner's grade weights, or null for the table's (may throw for a bad setting)
     * @param wearBands   the owner's wear band weights, or null for the table's (may throw for a bad setting)
     * @param plainSeries the series plain cans draw from, or null for every finish
     */
    public static FinishOffer build(FinishTable read, Supplier<double[]> grades, Supplier<double[]> wearBands,
                                    @Nullable String plainSeries, List<CustomFinish> custom, List<Series> series) {
        return build(read, grades, wearBands, plainSeries, custom, series, ShippedPaintings.NONE);
    }

    /**
     * The same with the finishes painted by hand that come with the mod, which join the table as finishes of ours:
     * a plain can gives them, a series may name them.
     */
    public static FinishOffer build(FinishTable read, Supplier<double[]> grades, Supplier<double[]> wearBands,
                                    @Nullable String plainSeries, List<CustomFinish> custom, List<Series> series,
                                    ShippedPaintings shipped) {
        FinishTable table = read;
        try {
            table = table.withOdds(grades.get(), wearBands.get());
        } catch (IllegalArgumentException e) {
            LOG.error("settings.toml odds not used: {}", e.getMessage());
        }
        Set<String> unplaced = new TreeSet<>();
        table = table.withShipped(shipped.entries(), unplaced);
        if (!unplaced.isEmpty()) {
            LOG.error("Painted finishes {} left out: no finish of ours is on their gun, or a pattern has their name",
                    unplaced);
        }
        Map<String, Set<String>> skipped = new TreeMap<>();
        table = table.withCustom(custom, skipped);
        skipped.forEach((look, guns) -> LOG.warn("Custom finish {} is not on {}: no finish of ours is on "
                + "those guns (or the gun's name and the folder's are over 64 characters together)", look, guns));
        Map<String, CustomFinish> mine = new LinkedHashMap<>();
        Set<String> placed = table.looks();
        for (CustomFinish c : custom) {
            if (placed.contains(c.look().look())) {
                mine.put(c.look().look(), c);
            } else {
                LOG.error("Custom finish {} left out: it is on no gun", c.look().look());
            }
        }
        if (!mine.isEmpty()) {
            LOG.info("{} custom finishes loaded: {}", mine.size(), mine.keySet());
        }
        Map<String, Series> checked = check(series, table);
        return new FinishOffer(table, Collections.unmodifiableMap(mine), checked,
                plainOf(plainSeries, checked, mine.values(), table));
    }

    /** The owner's series files, {@code <dir>/<id>.json}; one that fails to read is logged and left out. */
    public static List<Series> readSeries(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(f -> f.getFileName().toString().endsWith(".json")).sorted().limit(MAX_SERIES)
                    .map(FinishOffer::readOneSeries).flatMap(Optional::stream).toList();
        } catch (IOException e) {
            LOG.error("Could not list {}; no series", dir, e);
            return List.of();
        }
    }

    private static Optional<Series> readOneSeries(Path file) {
        String name = file.getFileName().toString();
        String id = name.substring(0, name.length() - ".json".length());
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return Optional.of(Series.parse(id, JsonParser.parseReader(in).getAsJsonObject()));
        } catch (Exception e) {
            LOG.error("Series {} left out: {}", file, e.getMessage());
            return Optional.empty();
        }
    }

    /** A plain can's pool: the series the owner named, else every finish but the owner's kept out of plain cans. */
    static Plain plainOf(@Nullable String plainSeries, Map<String, Series> series, Collection<CustomFinish> custom,
                         FinishTable table) {
        if (plainSeries != null) {
            Series s = series.get(plainSeries);
            if (s == null) {
                LOG.error("settings.toml: plain cans draw from series {}, which is not there: they spray "
                        + "nothing until it is", plainSeries);
                return new Plain(null, plainSeries);
            }
            return new Plain(s.pool(), null);
        }
        Set<String> kept = new HashSet<>();
        custom.stream().filter(c -> !c.plainCans()).forEach(c -> kept.add(c.look().look()));
        if (kept.isEmpty()) {
            return new Plain(FinishTable.Pool.ALL, null);
        }
        Set<String> looks = new HashSet<>(table.looks());
        looks.removeAll(kept);
        return new Plain(new FinishTable.Pool(looks, null), null);
    }

    /** The series whose patterns the table knows; unknown patterns are dropped, a series left with none is too. */
    static Map<String, Series> check(List<Series> read, FinishTable table) {
        Set<String> known = table.looks();
        Map<String, Series> out = new TreeMap<>();
        for (Series s : read) {
            Set<String> looks = new HashSet<>(s.looks());
            looks.retainAll(known);
            if (looks.size() < s.looks().size()) {
                Set<String> unknown = new HashSet<>(s.looks());
                unknown.removeAll(known);
                LOG.warn("Series {}: no such patterns {}", s.id(), unknown);
            }
            if (looks.isEmpty()) {
                LOG.error("Series {} left out: none of its patterns exist", s.id());
                continue;
            }
            out.put(s.id(), new Series(s.id(), s.names(), looks, s.grades()));
        }
        if (!out.isEmpty()) {
            LOG.info("{} series loaded: {}", out.size(), out.keySet());
        }
        return Map.copyOf(out);
    }
}
