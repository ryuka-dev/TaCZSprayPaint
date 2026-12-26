package io.github.ryukadev.taczspray.client.ui;

/** How wide a text is drawn, in the screen's own pixels: by the game's font, or by a table of widths in a test. */
@FunctionalInterface
public interface Metrics {
    int width(String text);
}
