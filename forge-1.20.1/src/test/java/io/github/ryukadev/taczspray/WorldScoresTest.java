package io.github.ryukadev.taczspray;

import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.Scoreboard;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What the objectives are called: as the owner calls the currencies, unless somebody titled them with a command. */
class WorldScoresTest {
    private final Scoreboard board = new Scoreboard();
    private final WorldScores scores = new WorldScores(board);

    private void named(String... names) {
        Mirror.ensure(scores, UnlockRules.read(Map.of("names.credits", List.of(names)), problem -> {
            throw new AssertionError(problem);
        }));
    }

    private Component title() {
        return board.getObjective(Mirror.CREDITS).getDisplayName();
    }

    /** Kept in the world's files and read again, a title is another object, and its style is not the empty one itself. */
    private void saved() {
        board.getObjective(Mirror.CREDITS).setDisplayName(Component.Serializer.fromJson(Component.Serializer.toJson(title())));
    }

    @Test
    void aTitleIsTheTranslationUntilTheOwnerHasAName() {
        named();
        assertEquals(Component.translatable("taczspray.currency.credits"), title());
        saved();
        named("zh_cn=\u91d1\u5e01", "*=Coins");
        assertEquals("Coins", title().getString());
        saved();
        named("zh_cn=\u91d1\u5e01", "en_us=Coins");
        assertEquals("\u91d1\u5e01", title().getString(), "the first listed, without one for every language");
        saved();
        named();
        assertEquals(Component.translatable("taczspray.currency.credits"), title());
    }

    @Test
    void aNameIsShownAsItIsWritten() {
        for (String name : List.of("100%", "%s", "%1$s and %d", "%%", "a b")) {
            named("*=" + name);
            assertEquals(name, title().getString());
            saved();
        }
    }

    @Test
    void aTitleSetWithACommandStays() {
        named();
        Map<String, Component> set = new LinkedHashMap<>();
        set.put("text", Component.literal("Coins"));
        set.put("coloured", Component.translatable("taczspray.currency.credits").withStyle(net.minecraft.ChatFormatting.GOLD));
        set.put("with more", Component.translatable("taczspray.currency.credits").append("!"));
        set.put("another text", Component.translatable("taczspray.currency.pigment"));
        set.forEach((what, title) -> {
            board.getObjective(Mirror.CREDITS).setDisplayName(title);
            saved();
            named("*=Coins of the server");
            assertEquals(title, title(), what);
        });
    }
}
