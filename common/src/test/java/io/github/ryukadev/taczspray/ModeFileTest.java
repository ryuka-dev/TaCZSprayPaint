package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModeFileTest {
    @Test
    void theFileAWorldGetsReadsBack() {
        for (Mode m : Mode.values()) {
            assertEquals(m, ModeFile.read(ModeFile.text(m)));
        }
    }

    @Test
    void readsWhatAnOwnerMightWrite() {
        assertEquals(Mode.UNLOCK, ModeFile.read("mode = \"unlock\""));
        assertEquals(Mode.UNLOCK, ModeFile.read("\uFEFF# hi\r\n  mode='UNLOCK'   # for the PvP map\r\n\r\n"));
        assertEquals(Mode.SPRAY, ModeFile.read("mode=\" spray \""));
        assertEquals(Mode.UNLOCK, ModeFile.read("\"mode\" = \"unlock\""));
        assertEquals(Mode.UNLOCK, ModeFile.read("mode = unlock"));
        assertEquals(Mode.SPRAY, ModeFile.read("mode=Spray# for now\n"));
    }

    @Test
    void refusesAnythingElseSayingWhy() {
        assertTrue(message("").contains("no mode"));
        assertTrue(message("# only a comment").contains("no mode"));
        assertTrue(message("mode = \"unlocked\"").contains("\"unlocked\" is not a mode"));
        assertTrue(message("mode = unlocked").contains("\"unlocked\" is not a mode"));
        assertTrue(message("mode = unlock please").contains("quotes"));
        assertTrue(message("mode = unlock\"").contains("quotes"));
        assertTrue(message("mode = ").contains("quotes"));
        assertTrue(message("mode = # unlock").contains("quotes"));
        assertTrue(message("mode = \"unlock\" extra").contains("quotes"));
        assertTrue(message("mode = \"spray").contains("quotes"));
        assertTrue(message("modes = \"spray\"").contains("line 1"));
        assertTrue(message("mode = \"spray\"\nmode = \"unlock\"").contains("second time"));
        assertTrue(message("#".repeat(ModeFile.MAX_BYTES + 1)).contains("longer"));
    }

    @Test
    void anOwnerIsToldWhenTheDefaultModeDidNotReachTheWorld() {
        String said = ModeFile.defaultNotApplied(Mode.SPRAY, Mode.UNLOCK, "world/taczspray/mode.toml").orElseThrow();
        assertTrue(said.contains("world/taczspray/mode.toml"), said);
        assertTrue(said.contains("mode = \"unlock\" in that file"), said);
        assertTrue(ModeFile.defaultNotApplied(Mode.SPRAY, Mode.SPRAY, "f").isEmpty());
        assertTrue(ModeFile.defaultNotApplied(Mode.UNLOCK, Mode.UNLOCK, "f").isEmpty());
        // one world in unlock mode by its own file is meant
        assertTrue(ModeFile.defaultNotApplied(Mode.UNLOCK, Mode.SPRAY, "f").isEmpty());
    }

    private static String message(String text) {
        return assertThrows(IllegalArgumentException.class, () -> ModeFile.read(text)).getMessage();
    }
}
