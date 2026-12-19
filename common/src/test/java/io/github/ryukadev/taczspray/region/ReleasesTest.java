package io.github.ryukadev.taczspray.region;

import io.github.ryukadev.taczspray.ReleaseFamily;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** {@code tools/tacz-releases.json}, the one list of supported TaCZ releases the tools go by, against the game's. */
class ReleasesTest {
    @Test
    void theListsFamiliesAreTheGamesReleases() {
        List<Releases.Release> all = Releases.all();
        assertEquals(GunSpec.RELEASES, new TreeSet<>(Releases.families(all)));
    }

    @Test
    void eachReleaseIsOfTheFamilyTheGameTakesItFor() {
        for (Releases.Release r : Releases.all()) {
            assertEquals(r.family(), ReleaseFamily.choose(GunSpec.RELEASES, ReleaseFamily.numbers(r.release())),
                    r.release());
        }
    }

    @Test
    void familiesAreKeyedAsRegionsJsonKeysThem() {
        assertEquals("1.2", Releases.regionsKey("1.2.0"));
        assertEquals("1.1.6", Releases.regionsKey("1.1.6"));
        assertEquals("1.3", Releases.regionsKey("1.3.0.0"));
        assertEquals("12", Releases.suffix("1.2.0"));
        assertEquals("117", Releases.suffix("1.1.7"));
    }

    @Test
    void aReleaseOnTwoLoadersIsLabelledByLoader() {
        List<Releases.Release> rows = List.of(
                new Releases.Release("1.1.6-hotfix", "forge", "a.jar", "", "1.1.6", true),
                new Releases.Release("1.2.0-hotfix", "forge", "b.jar", "", "1.2.0", true),
                new Releases.Release("1.2.0-hotfix", "neoforge", "c.jar", "", "1.2.0", false));
        assertEquals("1.1.6-hotfix", Releases.label(rows.get(0), rows));
        assertEquals("1.2.0-hotfix neoforge", Releases.label(rows.get(2), rows));
        assertEquals(List.of("1.1.6", "1.2.0"), Releases.families(rows));
    }

    @Test
    void eachFamilyUnpacksExactlyOneRelease() {
        Releases.check(List.of(new Releases.Release("1.2.0-hotfix", "forge", "b.jar", "", "1.2.0", true)), "x");
        assertThrows(IllegalStateException.class, () -> Releases.check(List.of(
                new Releases.Release("1.2.0-hotfix", "forge", "b.jar", "", "1.2.0", true),
                new Releases.Release("1.2.0-hotfix2", "forge", "d.jar", "", "1.2.0", true)), "x"));
        assertThrows(IllegalStateException.class, () -> Releases.check(List.of(
                new Releases.Release("1.2.0-hotfix", "forge", "b.jar", "", "1.2.0", false)), "x"));
        assertThrows(IllegalStateException.class, () -> Releases.check(List.of(
                new Releases.Release("1.2.0-hotfix", "forge", "b.jar", "", "1.2.0", true),
                new Releases.Release("1.2.0-hotfix2", "forge", "b.jar", "", "1.2.0", false)), "x"));
        assertThrows(IllegalStateException.class, () -> Releases.check(List.of(
                new Releases.Release("1.2.0-hotfix", "fabric", "b.jar", "", "1.2.0", true)), "x"));
    }
}
