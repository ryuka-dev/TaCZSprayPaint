package io.github.ryukadev.taczspray.client.ui;

import java.util.Locale;

/** The pages of the screen, as they stand beside each other. */
public enum Tab {
    LOOKS(Texts.TAB_LOOKS), GUNS(Texts.TAB_GUNS), DRAW(Texts.TAB_DRAW);

    final String text;

    Tab(String text) {
        this.text = text;
    }

    /** The key of its node. */
    String node() {
        return "tab:" + name().toLowerCase(Locale.ROOT);
    }
}
