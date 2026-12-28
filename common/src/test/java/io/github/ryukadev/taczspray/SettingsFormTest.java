package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsFormTest {
    @Test
    void onlyWhatThePlayerChangedIsWritten() {
        SettingsForm.Field<Boolean> f = SettingsForm.flag(true, false);
        assertEquals(true, f.value());
        assertEquals(Optional.empty(), f.toWrite(), "nothing picked");
        f.set(false);
        assertEquals(Optional.of(false), f.toWrite());
        f.set(true);
        assertEquals(Optional.empty(), f.toWrite(), "back to what the file has");
    }

    @Test
    void aBadValueIsShownAsTheDefaultAndLeftInTheFile() {
        SettingsForm.Field<Mode> mode = SettingsForm.mode("unlocked");
        assertEquals(Mode.SPRAY, mode.value());
        assertEquals(SettingsForm.Problem.BAD_IN_FILE, mode.problem());
        assertEquals(Optional.empty(), mode.toWrite());
        assertEquals(SettingsForm.Problem.BAD_IN_FILE, SettingsForm.flag("yes", true).problem());
        assertEquals(true, SettingsForm.flag("yes", true).value());
        assertEquals(SettingsForm.Problem.BAD_IN_FILE, SettingsForm.flag(null, false).problem());
        assertEquals(SettingsForm.Problem.BAD_IN_FILE, SettingsForm.mode(3).problem());
        assertEquals(32, SettingsForm.guns(-1, 32).value());
        // picked again, even the default: the bad value is what the player replaced
        mode.set(Mode.UNLOCK);
        mode.set(Mode.SPRAY);
        assertEquals(SettingsForm.Problem.NONE, mode.problem());
        assertEquals(Optional.of(Mode.SPRAY), mode.toWrite());
    }

    @Test
    void aGoodValueHasNoProblem() {
        assertEquals(Mode.UNLOCK, SettingsForm.mode("Unlock").value());
        assertEquals(SettingsForm.Problem.NONE, SettingsForm.mode("Unlock").problem());
        assertEquals(SettingsForm.Problem.NONE, SettingsForm.guns(4096, 32).problem());
    }

    @Test
    void aNumberOutOfRangeCannotBeSaved() {
        assertEquals(0, SettingsForm.typed("0"));
        assertEquals(4096, SettingsForm.typed("04096"));
        for (String bad : new String[]{"", "4097", "-1", "3.5", "99999999999999", "\u0663"}) {
            assertNull(SettingsForm.typed(bad), bad);
        }
        SettingsForm form = new SettingsForm(SettingsForm.mode("spray"), SettingsForm.flag(false, false),
                SettingsForm.flag(true, true), SettingsForm.flag(true, true), SettingsForm.guns(32, 32),
                SettingsForm.guns(38, 38), SettingsForm.flag(true, true));
        assertTrue(form.canSave());
        form.heldGuns().set(SettingsForm.typed("5000"));
        assertFalse(form.canSave());
        assertEquals(SettingsForm.Problem.OUT_OF_RANGE, form.heldGuns().problem());
        assertEquals(Optional.empty(), form.heldGuns().toWrite());
        form.heldGuns().set(SettingsForm.typed("50"));
        assertTrue(form.canSave());
        assertEquals(Optional.of(50), form.heldGuns().toWrite());
    }
}
