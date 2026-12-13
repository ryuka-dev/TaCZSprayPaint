package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class LookOrderTest {
    private final List<String> asked = new ArrayList<>();

    private Supplier<String> step(String name, String gives) {
        return () -> {
            asked.add(name);
            return gives;
        };
    }

    @Test
    void sprayModeNeverAsksThePlayer() {
        for (boolean holder : new boolean[]{false, true}) {
            asked.clear();
            assertNull(LookOrder.resolve(LookOrder.Mode.SPRAY, step("preview", null), step("gun", null), holder,
                    step("holder", "chosen")));
            assertEquals(List.of("preview", "gun"), asked);
        }
    }

    @Test
    void thePreviewWinsAndNothingAfterItIsAsked() {
        assertEquals("painting", LookOrder.resolve(LookOrder.Mode.UNLOCK, step("preview", "painting"),
                step("gun", "sprayed"), true, step("holder", "chosen")));
        assertEquals(List.of("preview"), asked);
    }

    @Test
    void aSprayedFinishWinsOverThePlayersChoice() {
        assertEquals("sprayed", LookOrder.resolve(LookOrder.Mode.UNLOCK, step("preview", null),
                step("gun", "sprayed"), true, step("holder", "chosen")));
        assertEquals(List.of("preview", "gun"), asked);
    }

    @Test
    void inUnlockModeTheHolderChoosesForAPlainGun() {
        assertEquals("chosen", LookOrder.resolve(LookOrder.Mode.UNLOCK, step("preview", null), step("gun", null),
                true, step("holder", "chosen")));
        assertEquals(List.of("preview", "gun", "holder"), asked);
    }

    @Test
    void aGunNobodyHoldsIsDrawnPlainInUnlockMode() {
        assertNull(LookOrder.resolve(LookOrder.Mode.UNLOCK, step("preview", null), step("gun", null), false,
                step("holder", "chosen")));
        assertEquals(List.of("preview", "gun"), asked);
    }
}
