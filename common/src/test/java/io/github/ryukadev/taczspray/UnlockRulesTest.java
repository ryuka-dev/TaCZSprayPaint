package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnlockRulesTest {
    private final List<String> problems = new ArrayList<>();

    private UnlockRules read(Map<String, ?> values) {
        problems.clear();
        return UnlockRules.read(values, problems::add);
    }

    @Test
    void nothingWrittenIsTheDefaultsQuietly() {
        assertEquals(UnlockRules.DEFAULT, read(Map.of()));
        assertEquals(List.of(), problems);
        UnlockRules d = UnlockRules.DEFAULT;
        // what the owner decided: cans not craftable, pity at the fourth grade in 90, pigment by grade, prices
        assertEquals(false, d.craftCans());
        assertEquals(new UnlockRules.Pity(true, 4, 90), d.pity());
        assertEquals(List.of(1L, 3L, 10L, 40L, 100L), d.pigment());
        assertEquals(10, d.creditsPercent());
        assertEquals(List.of(20L, 50L, 150L, 600L, 0L), d.patternPrices());
        assertEquals(0, d.patternPrice(5));
        assertTrue(d.creditsExchange() && d.patternExchange() && d.duplicates());
    }

    @Test
    void readsWhatTheOwnerWrote() {
        Map<String, Object> v = new HashMap<>();
        v.put("craft_cans", true);
        v.put("duplicates", false);
        v.put("price", 50);
        v.put("ten_price", 450L);
        v.put("pity.enabled", false);
        v.put("pity.grade", 5);
        v.put("pity.draws", 200);
        v.put("pigment.per_grade", List.of(0, 0, 5, 20, 80));
        v.put("exchange.credits", false);
        v.put("exchange.credits_percent", 0);
        v.put("exchange.patterns", false);
        v.put("exchange.pattern_prices", List.of(10, 25, 75.0, 300, 900));
        v.put("names.credits", List.of("*=Coins", "zh_cn=金币"));
        v.put("names.pigment", List.of());
        UnlockRules r = read(v);
        assertEquals(List.of(), problems);
        assertEquals(new UnlockRules(true, false, 50, 450, new UnlockRules.Pity(false, 5, 200),
                List.of(0L, 0L, 5L, 20L, 80L), false, 0, false, List.of(10L, 25L, 75L, 300L, 900L),
                Map.of("*", "Coins", "zh_cn", "金币"), Map.of()), r);
        assertEquals("金币", UnlockRules.nameFor(r.creditsNames(), "zh_cn"));
        assertEquals("Coins", UnlockRules.nameFor(r.creditsNames(), "de_de"));
        assertNull(UnlockRules.nameFor(r.pigmentNames(), "de_de"));
    }

    @Test
    void aWrongValueTakesItsDefaultAndSaysSoTheOthersStay() {
        Map<String, Object> v = new HashMap<>();
        v.put("price", 0);
        v.put("ten_price", 2.5);
        v.put("craft_cans", "yes");
        v.put("pity.grade", 6);
        v.put("pity.draws", 90);
        v.put("pigment.per_grade", List.of(1, 2, 3));
        v.put("exchange.pattern_prices", List.of(1, 2, -3, 4, 5));
        v.put("exchange.credits_percent", 5_000);
        UnlockRules r = read(v);
        UnlockRules d = UnlockRules.DEFAULT;
        assertEquals(d.price(), r.price());
        assertEquals(d.tenPrice(), r.tenPrice());
        assertEquals(d.craftCans(), r.craftCans());
        assertEquals(d.pity(), r.pity());
        assertEquals(d.pigment(), r.pigment());
        assertEquals(d.patternPrices(), r.patternPrices());
        assertEquals(d.creditsPercent(), r.creditsPercent());
        assertEquals(7, problems.size(), problems.toString());
        for (String key : List.of("price", "ten_price", "craft_cans", "pity.grade", "pigment.per_grade",
                "exchange.pattern_prices", "exchange.credits_percent")) {
            assertTrue(problems.stream().anyMatch(p -> p.startsWith("[unlock] " + key + " = ")), key);
        }
    }

    @Test
    void badNamesAreLeftOutOneByOne() {
        UnlockRules r = read(Map.of("names.pigment", List.of("en_us=Paint", "nope", "EN=Caps", "fr_fr=", "de_de=§cRed",
                "ja_jp=" + "長".repeat(33), "en_us=Again", 7, "ko_kr=물감")));
        // a language code in capitals is read in small letters
        assertEquals(Map.of("en_us", "Paint", "en", "Caps", "ko_kr", "물감"), r.pigmentNames());
        assertEquals(6, problems.size(), problems.toString());
        read(Map.of("names.credits", "Coins"));
        assertEquals(1, problems.size());
    }

    @Test
    void valuesThatAreFineAloneButOddTogetherAreToldOf() {
        read(Map.of("price", 100, "ten_price", 1500));
        assertEquals(1, problems.size(), problems.toString());
        problems.clear();
        read(Map.of("price", 100, "ten_price", 50));
        assertEquals(1, problems.size(), problems.toString());
        assertTrue(problems.get(0).contains("less than one draw"), problems.toString());
        // ten for less than five draws' price: more likely one price changed without the other than a sale
        read(Map.of("price", 100, "ten_price", 499));
        assertEquals(1, problems.size(), problems.toString());
        assertTrue(problems.get(0).contains("less than half of ten single draws (1000)"), problems.toString());
        read(Map.of("price", 100, "ten_price", 500));
        assertEquals(List.of(), problems);
        problems.clear();
        read(Map.of("exchange.credits_percent", 0));
        assertEquals(1, problems.size(), problems.toString());
        assertThrows(IllegalArgumentException.class, () -> new UnlockRules(false, true, 0, 1000,
                UnlockRules.DEFAULT.pity(), UnlockRules.DEFAULT.pigment(), true, 10, true, UnlockRules.DEFAULT
                .patternPrices(), Map.of(), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new UnlockRules(false, true, 100, 1000,
                UnlockRules.DEFAULT.pity(), List.of(1L, 2L), true, 10, true, UnlockRules.DEFAULT.patternPrices(),
                Map.of(), Map.of()));
    }

    @Test
    void theRulesInEffectAreSaidInOneLine() {
        assertEquals("unlock: one draw 100, ten 1000; pity grade 4 within 90 draws; duplicates on; cans craftable: no",
                UnlockRules.DEFAULT.inEffect());
        assertEquals("unlock: one draw 60, ten 480; no pity; duplicates off; cans craftable: yes",
                read(Map.of("price", 60, "ten_price", 480, "pity.enabled", false, "duplicates", false, "craft_cans",
                        true)).inEffect());
    }

    @Test
    void theRulesCannotBeChangedAfter() {
        UnlockRules r = UnlockRules.DEFAULT;
        assertThrows(UnsupportedOperationException.class, () -> r.pigment().set(0, 99L));
        assertThrows(UnsupportedOperationException.class, () -> r.creditsNames().put("x", "y"));
    }
}
