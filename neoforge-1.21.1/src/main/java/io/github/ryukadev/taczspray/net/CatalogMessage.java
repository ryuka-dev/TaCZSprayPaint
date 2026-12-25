package io.github.ryukadev.taczspray.net;

import io.github.ryukadev.taczspray.CustomFinish;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.RulesWire;
import io.github.ryukadev.taczspray.Series;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.WearDisplay;
import io.github.ryukadev.taczspray.TaczSpray;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Server to client, on joining and after every {@code /reload}: the names of the server owner's series, so that a
 * labelled can's tooltip can say which series it is, and which finishes of the owner's there are (each follows in a
 * {@link CustomLookMessage}; a client forgets those not listed). Only names; what a can gives is the server's call.
 *
 * @param series series id to {language: name} ({@code ""} for a name in any language)
 * @param custom the owner's finishes, {@code custom_<folder>}
 * @param bands  where each wear band ends, factory new first (a data pack may move them), for the wear bar
 * @param mode   the world's mode (an unlock-mode can needs no gun in the off hand)
 * @param table  in unlock mode, which guns each look of the table can go on ({@link UnlockWire#encodeTable}; decoded
 *               on the game thread); empty otherwise
 * @param wear   whether wear shows, and what guns are drawn at when it does not
 * @param rules  in unlock mode, what draws and exchanges go by ({@link RulesWire}; decoded on the game thread, one
 *               that does not read is left out there); empty otherwise
 */
public record CatalogMessage(Map<String, Map<String, String>> series, Set<String> custom, double[] bands,
                             Mode mode, byte[] table, WearDisplay wear, byte[] rules)
        implements CustomPacketPayload {
    public static final Type<CatalogMessage> TYPE = new Type<>(TaczSpray.id("catalog"));
    static final StreamCodec<FriendlyByteBuf, CatalogMessage> CODEC = StreamCodec.ofMember(CatalogMessage::encode, CatalogMessage::decode);

    static final int MAX_SERIES = 256;
    static final int MAX_LANGUAGES = 16;
    private static final int MAX_ID = 64;
    private static final int MAX_LANGUAGE = 8;
    private static final int MAX_NAME = 64;
    /**
     * The whole message at most, well under the 1 MiB the game allows a message from the server. Without the table and
     * the rules it cannot reach that (256 series of 16 names of 64 characters are about 840 KB, an owner's 64 finishes
     * a few KB, the least wears at most {@link WearDisplay#MOST_BYTES}), but with either it can: what does not fit is
     * left out ({@link #of}). At realistic sizes (64 series in every language, every finish of the owner's, 2000 guns
     * and 300 looks, every id long) the whole is under half of what the game allows ({@code CatalogMessageTest}).
     */
    public static final int MOST = UnlockWire.BUDGET;
    /** What it comes to when the table is not sent. */
    public static final String NO_TABLE = ". Players' random looks have nothing to pick from on any client until the "
            + "server has fewer guns or looks";
    private static final String NO_RULES = ". Clients then show no prices and no odds; draws and exchanges work as "
            + "before";
    /** The table read at most: the whole message's bound. */
    public static final int MAX_TABLE = MOST;

    public CatalogMessage {
        if (series.size() > MAX_SERIES) {
            throw new IllegalArgumentException("too many series");
        }
        Map<String, Map<String, String>> copy = new LinkedHashMap<>();
        series.forEach((id, names) -> {
            if (!Series.ID.matcher(id).matches() || names.size() > MAX_LANGUAGES) {
                throw new IllegalArgumentException("bad series " + id);
            }
            names.forEach((language, name) -> {
                if (language.length() > MAX_LANGUAGE || name.isEmpty() || name.length() > MAX_NAME) {
                    throw new IllegalArgumentException("bad name for series " + id);
                }
            });
            // in the file's order: a name's fallback takes the first variety of a language
            copy.put(id, Collections.unmodifiableMap(new LinkedHashMap<>(names)));
        });
        series = Collections.unmodifiableMap(copy);
        if (custom.size() > CustomFinish.MAX) {
            throw new IllegalArgumentException("too many custom finishes");
        }
        for (String look : custom) {
            if (!CustomLook.isValid(look)) {
                throw new IllegalArgumentException("bad custom finish " + look);
            }
        }
        custom = Set.copyOf(custom);
        if (!Finish.validBandUppers(bands)) {
            throw new IllegalArgumentException("bad wear bands");
        }
        bands = bands.clone();
        Objects.requireNonNull(mode, "mode");
        if (table.length > MAX_TABLE) {
            throw new IllegalArgumentException("table too large");
        }
        table = table.clone();
        Objects.requireNonNull(wear, "wear");
        // here, not in decode: a player's own world hands the message over as it is on one of the loaders
        if (rules.length > RulesWire.MOST_BYTES) {
            throw new IllegalArgumentException("rules too large");
        }
        rules = rules.clone();
    }

    /** The message's size as sent. */
    public int size() {
        FriendlyByteBuf buf = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            encode(buf);
            return buf.readableBytes();
        } finally {
            buf.release();
        }
    }

    /**
     * The catalog to send, with the table and the rules when they fit. When not, first the guns of other gun packs are
     * left out of the table, then the rules, and the table last: what guns show goes before what a screen says. Only
     * thousands of guns or looks come to that; the catalog itself always goes, where a message over the game's bound
     * would not go at all, and a player could not join.
     *
     * @param less the table without those guns, null when it has none; asked for only when the whole does not fit
     */
    public static CatalogMessage of(Map<String, Series> series, Set<String> custom, double[] bands, Mode mode,
                                    byte[] table, Supplier<byte[]> less, WearDisplay wear, byte[] rules,
                                    Consumer<String> problems) {
        Map<String, Map<String, String>> names = new LinkedHashMap<>();
        series.forEach((id, s) -> names.put(id, s.names()));
        return fitted(names, custom, bands, mode, table, less, wear, rules, problems);
    }

    static CatalogMessage fitted(Map<String, Map<String, String>> names, Set<String> custom, double[] bands, Mode mode,
                                 byte[] table, Supplier<byte[]> less, WearDisplay wear, byte[] rules,
                                 Consumer<String> problems) {
        byte[] none = new byte[0];
        CatalogMessage alone = new CatalogMessage(names, custom, bands, mode, none, wear, none);
        CatalogMessage whole = with(alone, table, rules);
        if (whole != null) {
            return whole;
        }
        String problem = "the table of which guns each look goes on is " + table.length + " bytes and the rules are "
                + rules.length + ", more than there is room for in a message beside the rest (" + (MOST - alone.size())
                + "): sent without ";
        String others = "the guns of other gun packs, which show no finish then";
        byte[] fewer = less.get();
        CatalogMessage m = fewer == null ? null : with(alone, fewer, rules);
        if (m != null) {
            problems.accept(problem + others);
            return m;
        }
        m = with(alone, table, none);
        if (m != null) {
            problems.accept(problem + "the rules" + NO_RULES);
            return m;
        }
        m = fewer == null ? null : with(alone, fewer, none);
        if (m != null) {
            problems.accept(problem + "the rules and " + others + NO_RULES);
            return m;
        }
        m = with(alone, none, rules);
        if (m != null) {
            problems.accept(problem + "the table" + NO_TABLE);
            return m;
        }
        problems.accept(problem + "either" + NO_TABLE + NO_RULES);
        return alone;
    }

    /** The catalog with these; null when that is more than a message holds. */
    @Nullable
    private static CatalogMessage with(CatalogMessage alone, byte[] table, byte[] rules) {
        if (table.length > MAX_TABLE || rules.length > RulesWire.MOST_BYTES) {
            return null;
        }
        CatalogMessage m = new CatalogMessage(alone.series, alone.custom, alone.bands, alone.mode, table, alone.wear,
                rules);
        return m.size() > MOST ? null : m;
    }

    void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(series.size());
        series.forEach((id, names) -> {
            buf.writeUtf(id, MAX_ID);
            buf.writeVarInt(names.size());
            names.forEach((language, name) -> {
                buf.writeUtf(language, MAX_LANGUAGE);
                buf.writeUtf(name, MAX_NAME);
            });
        });
        buf.writeVarInt(custom.size());
        custom.forEach(look -> buf.writeUtf(look, MAX_ID));
        for (double b : bands) {
            buf.writeDouble(b);
        }
        buf.writeByte(mode == Mode.UNLOCK ? 1 : 0);
        buf.writeByteArray(table);
        buf.writeByteArray(wear.encode());
        buf.writeByteArray(rules);
    }

    static CatalogMessage decode(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        if (n < 0 || n > MAX_SERIES) {
            throw new IllegalArgumentException("bad series count " + n);
        }
        Map<String, Map<String, String>> series = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            String id = buf.readUtf(MAX_ID);
            int languages = buf.readVarInt();
            if (languages < 0 || languages > MAX_LANGUAGES) {
                throw new IllegalArgumentException("bad language count " + languages);
            }
            Map<String, String> names = new LinkedHashMap<>();
            for (int j = 0; j < languages; j++) {
                names.put(buf.readUtf(MAX_LANGUAGE), buf.readUtf(MAX_NAME));
            }
            series.put(id, names);
        }
        int c = buf.readVarInt();
        if (c < 0 || c > CustomFinish.MAX) {
            throw new IllegalArgumentException("bad custom finish count " + c);
        }
        Set<String> custom = new LinkedHashSet<>();
        for (int i = 0; i < c; i++) {
            custom.add(buf.readUtf(MAX_ID));
        }
        double[] bands = new double[Finish.BANDS];
        for (int i = 0; i < bands.length; i++) {
            bands[i] = buf.readDouble();
        }
        int mode = buf.readByte();
        if (mode != 0 && mode != 1) {
            throw new IllegalArgumentException("bad mode " + mode);
        }
        byte[] table = buf.readByteArray(MAX_TABLE);
        // a wrong one throws, as wrong bands and a wrong mode do
        WearDisplay wear = WearDisplay.decode(buf.readByteArray(WearDisplay.MOST_BYTES));
        return new CatalogMessage(series, custom, bands, mode == 1 ? Mode.UNLOCK : Mode.SPRAY, table, wear,
                buf.readByteArray(RulesWire.MOST_BYTES));
    }

    @Override
    public Type<CatalogMessage> type() {
        return TYPE;
    }
}
