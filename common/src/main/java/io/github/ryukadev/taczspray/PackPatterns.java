package io.github.ryukadev.taczspray;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The mod's patterns as they go on a gun the finish table has no rows for: a gun of another gun pack, or one TaCZ has
 * added since. A pattern's files are the same on every gun but for the region they name ({@code PackPatternsTest}), so
 * such a gun takes them from one finish of the pattern, named here with how much of a gun the pattern covers. The
 * jar's own file, which {@code tools/pack.py} writes: server and client read the same one.
 *
 * <p>Only patterns are here. A finish painted by hand is made for the texture of one gun and goes on no other.
 */
public final class PackPatterns {
    /** Where the jar carries the file. */
    public static final String RESOURCE = "/assets/taczspray/finishes/patterns.json";

    /**
     * One pattern.
     *
     * @param files the finish whose files it is read from ({@code finishes/<files>/})
     * @param full  whether it covers the whole gun; its shell (receiver, handguard, stock, grip) when not
     */
    public record Pattern(String files, boolean full) {
    }

    private static final class Shipped {
        static final Map<String, Pattern> ALL = load();

        private static Map<String, Pattern> load() {
            try (InputStream in = PackPatterns.class.getResourceAsStream(RESOURCE)) {
                if (in == null) {
                    throw new IllegalStateException("the jar has no " + RESOURCE);
                }
                return read(in.readAllBytes());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    private PackPatterns() {
    }

    /** Every pattern of the mod's, by name. */
    public static Map<String, Pattern> shipped() {
        return Shipped.ALL;
    }

    /** @throws IllegalArgumentException for a file that is not laid out as {@link #RESOURCE} is */
    static Map<String, Pattern> read(byte[] json) {
        Map<String, Pattern> out = new TreeMap<>();
        for (Map.Entry<String, JsonElement> e : JsonParser.parseString(new String(json, StandardCharsets.UTF_8))
                .getAsJsonObject().entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            String files = o.get("files").getAsString();
            String cover = o.get("cover").getAsString();
            if (!Finish.NAME.matcher(files).matches() || !files.endsWith("_" + e.getKey())
                    || !cover.equals("full") && !cover.equals("shell")) {
                throw new IllegalArgumentException("patterns.json " + e.getKey());
            }
            out.put(e.getKey(), new Pattern(files, cover.equals("full")));
        }
        return Collections.unmodifiableMap(out);
    }

    /**
     * The looks of a server that may go on guns its finish table has no rows for: the mod's patterns, and the owner's
     * finishes that are a pattern and name no guns. (Whether the table has them on more than one gun, and whether
     * their names are short enough, {@link LookTable} sees to.) A finish of the owner's stands in for nothing here: its
     * look has a name of its own ({@code custom_<folder>}).
     */
    public static Set<String> looks(Collection<CustomFinish> custom) {
        Set<String> out = new TreeSet<>(shipped().keySet());
        for (CustomFinish c : custom) {
            if (c.guns() == null && c.look().picture() == null) {
                out.add(c.look().look());
            }
        }
        return out;
    }

    @Nullable
    public static Pattern of(String look) {
        return shipped().get(look);
    }
}
