package io.github.ryukadev.taczspray.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AskTwiceTest {
    private final AskTwice button = new AskTwice();

    @Test
    void theSecondPressDoesIt() {
        assertFalse(button.press(1000));
        assertTrue(button.asking());
        assertTrue(button.press(1000 + ScreenState.GUARD));
    }

    @Test
    void aDoubleClickIsOnePress() {
        assertFalse(button.press(1000));
        assertFalse(button.press(1000 + ScreenState.GUARD - 1));
        assertTrue(button.asking());
        // the wait is from the first press: clicking on does not put it off
        assertTrue(button.press(1000 + ScreenState.GUARD));
    }

    @Test
    void anythingElseTakesTheQuestionBack() {
        assertFalse(button.press(1000));
        button.forget();
        assertFalse(button.asking());
        assertFalse(button.press(5000));
        assertTrue(button.asking());
    }
}
