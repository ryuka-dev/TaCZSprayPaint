package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TenChoiceTest {
    @Test
    void oneOfTheTenIsAlwaysTakenAndNoneOnlyWhereTheOwnerAllowsIt() {
        for (int i = 0; i < 10; i++) {
            assertEquals(TenChoice.PICK, TenChoice.of(i, 10, true));
            assertEquals(TenChoice.PICK, TenChoice.of(i, 10, false));
        }
        assertEquals(TenChoice.KEEP, TenChoice.of(10, 10, true));
        assertEquals(TenChoice.MAY_NOT_KEEP, TenChoice.of(10, 10, false), "a client may ask all the same");
        assertThrows(IllegalArgumentException.class, () -> TenChoice.of(11, 10, true));
        assertThrows(IllegalArgumentException.class, () -> TenChoice.of(-1, 10, true));
    }

    @Test
    void theSettingIsOfSprayMode() {
        assertTrue(TenChoice.mayKeep(Mode.SPRAY, true));
        assertFalse(TenChoice.mayKeep(Mode.SPRAY, false));
        assertFalse(TenChoice.mayKeep(Mode.UNLOCK, true));
    }
}
