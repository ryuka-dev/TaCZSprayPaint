package io.github.ryukadev.taczspray;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.util.Locale;

/** A finish a gun got, as a line in the chat: for the server, which knows it did, and for a client's screens. */
public final class ResultLine {
    private ResultLine() {
    }

    /**
     * The finish's name and grade in the grade's colour, the band and the wear where wear shows.
     *
     * @param name the look's name, as whoever makes the line knows it
     */
    public static Component of(Finish finish, Component name, boolean wear) {
        Style colour = Style.EMPTY.withColor(TextColor.fromRgb(gradeColour(finish.grade())));
        Component named = name.copy().withStyle(colour);
        Component grade = Component.translatable("taczspray.grade." + finish.grade()).withStyle(colour);
        return wear ? Component.translatable("taczspray.reveal.chat", named, grade,
                Component.translatable("taczspray.band." + finish.band()), wear(finish.wear()))
                : Component.translatable("taczspray.reveal.chat.no_wear", named, grade);
    }

    public static String wear(double wear) {
        return String.format(Locale.ROOT, "%.6f", wear);
    }

    public static int gradeColour(int grade) {
        return switch (grade) {
            case 1 -> 0x4FB848;
            case 2 -> 0x4B69FF;
            case 3 -> 0x8847FF;
            case 4 -> 0xD32CE6;
            case 5 -> 0xEB4B4B;
            default -> 0xA0A0A0;
        };
    }
}
