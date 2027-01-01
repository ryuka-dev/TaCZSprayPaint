package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TemplatesTest {
    private static final UUID ID = UUID.fromString("0b9e0d3c-6d8e-4f36-9a1f-2a3a2f6a7b10");

    @Test
    void fillsWhatItHasAndLeavesTheRest() {
        assertEquals("give Steve diamond 3 {nope}",
                Templates.fill("give {player} diamond {amount} {nope}", Map.of("player", "Steve", "amount", "3")));
        assertEquals("say {", Templates.fill("say {", Map.of()));
        assertEquals("say {}", Templates.fill("say {}", Map.of()));
    }

    @Test
    void aPlaceholderInsideJsonIsFilledToo() {
        // how an owner says a pattern's name in each player's language: the braces of the JSON are not placeholders
        assertEquals("tellraw @a [{\"text\":\"Steve \"},{\"translate\":\"taczspray.pattern.dragon\"}]",
                Templates.fill("tellraw @a [{\"text\":\"{name} \"},{\"translate\":\"taczspray.pattern.{look}\"}]",
                        Map.of("name", "Steve", "look", "dragon")));
    }

    @Test
    void aValueCannotBreakOutOfItsPlace() {
        assertEquals("say a_b__run_op_x_",
                Templates.fill("say {v}", Map.of("v", "a b\"\nrun op x}")));
        // filled once: a value that looks like a placeholder stays as it is
        assertEquals("say __player_", Templates.fill("say {v}", Map.of("v", "{{player}", "player", "Steve")));
        assertEquals("x".repeat(Templates.MOST_VALUE), Templates.fill("{v}", Map.of("v", "x".repeat(500))));
        assertEquals("tacz:ak47 -5 +3 #b", Templates.fill("{g} {a} {b} {c}",
                Map.of("g", "tacz:ak47", "a", "-5", "b", "+3", "c", "#b")));
    }

    @Test
    void aNameThatIsNotPlainIsTheUuid() {
        assertEquals("Steve_1", Templates.player("Steve_1", ID));
        assertEquals(ID.toString(), Templates.player("Ste ve", ID));
        assertEquals(ID.toString(), Templates.player("@a", ID));
        assertEquals(ID.toString(), Templates.player("abcdefghijklmnopq", ID));
        assertEquals(ID.toString(), Templates.player(null, ID));
        assertEquals(".Bedrock_1", Templates.scoreName(".Bedrock_1", ID));
        assertEquals(ID.toString(), Templates.player(".Bedrock_1", ID));
        assertEquals(ID.toString(), Templates.scoreName("a b", ID));
    }
}
