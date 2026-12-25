package io.github.ryukadev.taczspray.client.ui;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ShownAsTest {
    private final ShownAs<List<String>, String> shown = new ShownAs<>();
    private final List<String> gun = new java.util.ArrayList<>(List.of("gun"));
    private final List<String> alike = new java.util.ArrayList<>(List.of("gun"));

    @Test
    void onlyThatVeryOneAndOnlyMeanwhile() {
        assertNull(shown.of(gun));
        assertEquals("done", shown.during(gun, Optional.of("gold"), () -> {
            assertEquals(Optional.of("gold"), shown.of(gun));
            assertNull(shown.of(alike), "equal, but another");
            shown.during(alike, Optional.empty(), () -> {
                assertEquals(Optional.empty(), shown.of(alike), "shown with none, whatever it has");
                assertNull(shown.of(gun));
                return null;
            });
            assertEquals(Optional.of("gold"), shown.of(gun));
            return "done";
        }));
        assertNull(shown.of(gun));
        assertNull(shown.of(null));
    }

    @Test
    void nothingIsLeftBehindWhenDrawingThrows() {
        assertThrows(IllegalStateException.class, () -> shown.during(gun, Optional.of("gold"), () -> {
            throw new IllegalStateException();
        }));
        assertNull(shown.of(gun));
    }
}
