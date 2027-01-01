package io.github.ryukadev.taczspray.net;

import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.CustomFinish;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishOffer;
import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.LookTable;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.RulesWire;
import io.github.ryukadev.taczspray.Series;
import io.github.ryukadev.taczspray.UnlockPools;
import io.github.ryukadev.taczspray.UnlockRules;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.WearDisplay;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The catalog's size, at the largest it can be and at the largest a server is likely to have. */
class CatalogMessageTest {
    private static final int GAME_BOUND = 1 << 20;
    private static final byte[] NONE = new byte[0];

    /** Series ids and names, every name as long as allowed in characters of three bytes. */
    private static Map<String, Map<String, String>> series(int count, int languages) {
        Map<String, Map<String, String>> series = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            Map<String, String> names = new LinkedHashMap<>();
            for (int l = 0; l < languages; l++) {
                names.put("xx_" + (char) ('a' + l) + "x", "漆".repeat(64));
            }
            series.put(("series_" + i + "_").repeat(8).substring(0, 64), names);
        }
        return series;
    }

    private static Set<String> custom() {
        Set<String> custom = new HashSet<>();
        for (int i = 0; i < CustomFinish.MAX; i++) {
            custom.add(CustomLook.PREFIX + ("f" + i + "_").repeat(20).substring(0, 40));
        }
        return custom;
    }

    /** Wear hidden, with {@code count} looks starting above 0, as the wire has it. */
    private static WearDisplay hidden(int count) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[]{1, 0, (byte) (count & 0x7F | 0x80), (byte) (count >> 7)});
        for (int i = 0; i < count; i++) {
            byte[] look = ("a_look_of_some_length_" + (1000 + i)).getBytes(StandardCharsets.US_ASCII);
            out.write(look.length);
            out.writeBytes(look);
            out.writeBytes(ByteBuffer.allocate(8).putDouble(0.25).array());
            out.write(0);
        }
        return WearDisplay.decode(out.toByteArray());
    }

    /** As many of those as fit. */
    private static final WearDisplay MOST_WEARS = hidden(WearDisplay.MOST_BYTES / 36 - 1);

    @Test
    void whetherWearShowsGoesWithTheRest() {
        for (WearDisplay wear : List.of(WearDisplay.SHOWN, hidden(0), hidden(2), MOST_WEARS)) {
            CatalogMessage back = NetworkTestAccess.roundTrip(new CatalogMessage(series(2, 2), custom(),
                    Finish.defaultBandUppers(), Mode.SPRAY, new byte[]{1, 2, 3}, wear, NONE));
            assertEquals(wear, back.wear());
            assertArrayEquals(new byte[]{1, 2, 3}, back.table());
        }
        assertFalse(NetworkTestAccess.roundTrip(new CatalogMessage(Map.of(), Set.of(), Finish.defaultBandUppers(),
                Mode.SPRAY, NONE, hidden(1), NONE)).wear().shown());
    }

    @Test
    void aCatalogCutShortOrWithWearThatDoesNotReadIsRefused() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        new CatalogMessage(series(1, 1), Set.of(), Finish.defaultBandUppers(), Mode.SPRAY, NONE, hidden(1), NONE)
                .encode(buf);
        for (int n = 0; n < buf.readableBytes(); n++) {
            FriendlyByteBuf cut = new FriendlyByteBuf(buf.copy(0, n));
            assertThrows(RuntimeException.class, () -> CatalogMessage.decode(cut), n + " bytes");
        }
        // the last byte is the rules' length, the one before it how many odd finishes the look has: one that does not
        // follow
        buf.setByte(buf.writerIndex() - 2, 1);
        assertThrows(UnlockWire.Bad.class, () -> CatalogMessage.decode(buf));
    }

    @Test
    void aTableThatDoesNotFitIsLeftOutAndTheCatalogStillGoes() {
        List<String> problems = new ArrayList<>();
        CatalogMessage alone = CatalogMessage.fitted(series(1, 1), custom(), Finish.defaultBandUppers(), Mode.UNLOCK,
                new byte[CatalogMessage.MAX_TABLE + 1], () -> null, MOST_WEARS, NONE, problems::add);
        assertArrayEquals(NONE, alone.table());
        assertEquals(MOST_WEARS, alone.wear(), "whether wear shows still goes");
        assertEquals(1, problems.size());
        CatalogMessage withTheRest = CatalogMessage.fitted(series(CatalogMessage.MAX_SERIES,
                CatalogMessage.MAX_LANGUAGES), custom(), Finish.defaultBandUppers(), Mode.UNLOCK,
                new byte[200 * 1024], () -> new byte[190 * 1024], MOST_WEARS, NONE, problems::add);
        assertArrayEquals(NONE, withTheRest.table());
        assertEquals(MOST_WEARS, withTheRest.wear());
        assertEquals(2, problems.size());
        assertTrue(withTheRest.size() < CatalogMessage.MOST);
        byte[] small = {1, 2, 3};
        assertArrayEquals(small, CatalogMessage.fitted(series(1, 1), custom(), Finish.defaultBandUppers(), Mode.UNLOCK,
                small, () -> {
                    throw new AssertionError("the whole fits");
                }, WearDisplay.SHOWN, NONE, problems::add).table());
        assertEquals(2, problems.size());
        problems.forEach(p -> assertTrue(p.contains("random looks"), p));
    }

    /** Hundreds of guns of other packs never cost the mod's own guns their looks. */
    @Test
    void whatDoesNotFitGoesWithoutTheGunsOfOtherPacksFirst() {
        List<String> problems = new ArrayList<>();
        byte[] less = new byte[40 * 1024];
        for (int size : new int[]{CatalogMessage.MAX_TABLE + 1, 200 * 1024}) {
            problems.clear();
            CatalogMessage m = CatalogMessage.fitted(series(size > CatalogMessage.MAX_TABLE ? 1
                    : CatalogMessage.MAX_SERIES, CatalogMessage.MAX_LANGUAGES), custom(), Finish.defaultBandUppers(),
                    Mode.UNLOCK, new byte[size], () -> less, MOST_WEARS, NONE, problems::add);
            assertArrayEquals(less, m.table(), size + " bytes");
            assertEquals(MOST_WEARS, m.wear());
            assertTrue(m.size() <= CatalogMessage.MOST);
            assertEquals(1, problems.size());
            assertTrue(problems.get(0).contains("other gun packs") && !problems.get(0).contains("random looks"),
                    problems.get(0));
        }
    }

    /**
     * With a message nearly full of names, what is left out goes in an order: the guns of other packs, the rules, the
     * table. Sizes are tenths of the room there is.
     */
    @Test
    void whatDoesNotFitGoesInOrder() {
        Map<String, Map<String, String>> series = series(CatalogMessage.MAX_SERIES, CatalogMessage.MAX_LANGUAGES);
        int tenth = (CatalogMessage.MOST - new CatalogMessage(series, custom(), Finish.defaultBandUppers(),
                Mode.UNLOCK, NONE, MOST_WEARS, NONE).size()) / 10;
        assertTrue(tenth > 1000 && tenth * 12 < RulesWire.MOST_BYTES, tenth + "");
        // the table, the table without other packs' guns (-1: there are none), the rules; what is left of each
        int[][] cases = {{4, 2, 4, 4, 4}, {8, 2, 4, 2, 4}, {8, 7, 4, 8, 0}, {12, 8, 4, 8, 0}, {12, 11, 4, 0, 4},
                {12, 11, 12, 0, 0}, {8, -1, 4, 8, 0}, {12, -1, 4, 0, 4}, {0, -1, 4, 0, 4}, {0, -1, 12, 0, 0},
                {4, -1, 4, 4, 4}};
        for (int[] c : cases) {
            List<String> problems = new ArrayList<>();
            String what = Arrays.toString(c);
            CatalogMessage m = CatalogMessage.fitted(series, custom(), Finish.defaultBandUppers(), Mode.UNLOCK,
                    new byte[c[0] * tenth], () -> c[1] < 0 ? null : new byte[c[1] * tenth], MOST_WEARS,
                    new byte[c[2] * tenth], problems::add);
            assertEquals(c[3] * tenth, m.table().length, what);
            assertEquals(c[4] * tenth, m.rules().length, what);
            assertTrue(m.size() <= CatalogMessage.MOST, what);
            boolean whole = c[0] == c[3] && c[2] == c[4];
            assertEquals(whole ? 0 : 1, problems.size(), what);
            if (!whole) {
                assertEquals(c[3] > 0 && c[3] < c[0], problems.get(0).contains("other gun packs"), what);
                assertEquals(c[0] > 0 && c[3] == 0, problems.get(0).contains("random looks"), what);
                assertEquals(c[4] == 0, problems.get(0).contains("no prices"), what);
            }
        }
        // too large by themselves, however much room there is
        List<String> problems = new ArrayList<>();
        CatalogMessage m = CatalogMessage.fitted(Map.of(), Set.of(), Finish.defaultBandUppers(), Mode.UNLOCK,
                new byte[8], () -> null, WearDisplay.SHOWN, new byte[RulesWire.MOST_BYTES + 1], problems::add);
        assertEquals(8, m.table().length);
        assertEquals(0, m.rules().length);
        assertEquals(1, problems.size());
        assertThrows(IllegalArgumentException.class, () -> new CatalogMessage(Map.of(), Set.of(),
                Finish.defaultBandUppers(), Mode.UNLOCK, NONE, WearDisplay.SHOWN,
                new byte[RulesWire.MOST_BYTES + 1]));
    }

    @Test
    void theRulesGoWithTheRest() {
        UnlockPools pools = pools(3, 40, 20);
        CatalogMessage back = NetworkTestAccess.roundTrip(new CatalogMessage(series(2, 2), custom(),
                Finish.defaultBandUppers(), Mode.UNLOCK, new byte[]{1, 2, 3}, MOST_WEARS,
                RulesWire.encode(UnlockRules.DEFAULT, pools)));
        RulesWire.Rules rules = RulesWire.decode(back.rules(), Map.of());
        assertEquals(UnlockRules.DEFAULT, rules.rules());
        assertEquals(pools.all().keySet(), rules.pools().all().keySet());
        assertArrayEquals(new byte[]{1, 2, 3}, back.table());
    }

    /** The plain pool of {@code looks} looks, and series of {@code each} of them. */
    private static UnlockPools pools(int series, int looks, int each) {
        List<String> finishes = new ArrayList<>();
        for (int l = 0; l < looks; l++) {
            finishes.add("{\"id\": \"gun_" + l + "\", \"gun\": \"tacz:gun\", \"look\": \"a_look_of_some_length_" + l
                    + "\", \"grade\": " + (1 + l % 5) + ", \"wear_min\": 0, \"wear_max\": 1}");
        }
        FinishTable table = FinishTable.parse(JsonParser.parseString("""
                {"v": 1, "grades": [80, 16, 3, 0.6, 0.3],
                 "bands": [{"upper": 0.2, "weight": 1}, {"upper": 0.4, "weight": 1}, {"upper": 0.6, "weight": 1},
                           {"upper": 0.8, "weight": 1}, {"upper": 1.0, "weight": 1}],
                 "finishes": %s}""".formatted(finishes)).getAsJsonObject());
        List<Series> of = new ArrayList<>();
        for (int s = 0; s < series; s++) {
            Set<String> in = new HashSet<>();
            for (int l = 0; l < each; l++) {
                in.add("a_look_of_some_length_" + (l * 7 + s) % looks);
            }
            of.add(new Series(("series_" + s + "_").repeat(8).substring(0, 64), Map.of(), in, null));
        }
        return UnlockPools.build(FinishOffer.build(table, () -> null, () -> null, null, List.of(), of),
                UnlockRules.DEFAULT, p -> { });
    }

    @Test
    void withoutTheTableAndTheRulesItCannotReachTheBound() {
        CatalogMessage most = new CatalogMessage(series(CatalogMessage.MAX_SERIES, CatalogMessage.MAX_LANGUAGES),
                custom(), Finish.defaultBandUppers(), Mode.UNLOCK, NONE, MOST_WEARS, NONE);
        assertTrue(MOST_WEARS.encode().length > WearDisplay.MOST_BYTES - 100);
        assertTrue(most.size() < CatalogMessage.MOST, most.size() + " bytes");
    }

    @Test
    void atRealisticUpperSizesTheWholeIsUnderHalfTheBound() {
        List<String> guns = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            guns.add("a_gun_pack_of_some_length_" + i % 40 + ":a_gun_model_with_a_long_name_" + i);
        }
        Map<String, LookTable.Entry> looks = new LinkedHashMap<>();
        Map<String, String> types = new LinkedHashMap<>();
        for (int l = 0; l < 300; l++) {
            Set<String> on = new TreeSet<>();
            for (int g = 0; g < guns.size(); g++) {
                if (l < 5 || (g * 31 + l * 17) % 3 == 0) {
                    on.add(guns.get(g));
                    types.put(guns.get(g), "type_" + g % 20);
                }
            }
            // as long as a look's name can be on these guns: a finish id is at most 64 characters
            looks.put("a_look_of_some_length_" + l, new LookTable.Entry(on, false, 1 + l % 5, 0, Map.of()));
        }
        byte[] table = UnlockWire.encodeTable(new LookTable(types, looks));
        byte[] rules = RulesWire.encode(UnlockRules.DEFAULT, pools(64, 300, 60));
        CatalogMessage m = new CatalogMessage(series(64, CatalogMessage.MAX_LANGUAGES), custom(),
                Finish.defaultBandUppers(), Mode.UNLOCK, table, hidden(300), rules);
        assertTrue(rules.length < 32 * 1024, rules.length + " bytes");
        assertTrue(m.size() < GAME_BOUND / 2, m.size() + " bytes");
        assertArrayEquals(table, NetworkTestAccess.roundTrip(m).table());
    }
}
