package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}
