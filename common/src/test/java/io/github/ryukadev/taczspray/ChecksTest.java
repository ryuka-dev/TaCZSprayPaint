package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ChecksTest {
    @Test
    void eachVerdictIsOneLineAndTheSummaryCountsThem() {
        List<String> lines = new ArrayList<>();
        Checks checks = new Checks(lines::add);
        checks.check("remover", true, "0 left");
        checks.check("ten-pull screen", false, "not open");
        checks.summary();
        assertEquals(List.of("[check] PASS remover: 0 left", "[check] FAIL ten-pull screen: not open",
                "[check] summary: 1 passed, 1 failed"), lines);
        assertEquals(1, checks.failed());
    }

    @Test
    void thePartsOfAListTakeEachOfItOnce() {
        List<String> all = List.of("a", "b", "c", "d", "e");
        assertEquals(List.of("a", "c", "e"), Checks.part(all, "1/2"));
        assertEquals(List.of("b", "d"), Checks.part(all, "2/2"));
        assertEquals(all, Checks.part(all, "1/1"));
        assertEquals(all, Checks.part(all, null));
        assertEquals(all, Checks.part(all, ""));
        assertEquals(List.of(), Checks.part(all, "7/9"));
        for (String none : new String[]{"0/2", "3/2", "1", "1/0", "-1/2", "1/2/3", "a/b", "/", "1/"}) {
            assertThrows(IllegalArgumentException.class, () -> Checks.part(all, none), none);
        }
    }
}
