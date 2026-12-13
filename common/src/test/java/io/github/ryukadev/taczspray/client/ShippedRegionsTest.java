package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The regions that ship with the mod, read through {@link RegionSource}. */
class ShippedRegionsTest {
    private static final Path ASSETS = Path.of("src/main/resources/assets/taczspray");

    /** The mod's own files, and every path asked for. */
    private static final class Opened implements ShippedRegions.Files {
        final List<String> asked = new ArrayList<>();

        @Override
        public InputStream open(String path) throws IOException {
            asked.add(path);
            Path p = ASSETS.resolve(path);
            return Files.exists(p) ? Files.newInputStream(p) : null;
        }
    }

    private static SkinTexels direct(String path) throws IOException {
        try (InputStream in = Files.newInputStream(ASSETS.resolve(path))) {
            return SkinTexels.read(in);
        }
    }

    @Test
    void aRegionWithLongerMagazinesHasThemJoinedOnTheHandPaintedModelOnly() throws IOException {
        Opened files = new Opened();
        ShippedRegions regions = new ShippedRegions(files, "finishes/");
        RegionSource.Models m = assertInstanceOf(RegionSource.Ready.class, regions.get("ak47_full_12")).models();
        SkinTexels main = direct("finishes/ak47_full_12/main.bin");
        SkinTexels mags = direct("finishes/ak47_full_12/mags.bin");
        assertEquals(main.count, m.main().count);
        assertEquals(direct("finishes/ak47_full_12/lod.bin").count, m.lod().count);
        assertEquals(main.count + mags.count, m.painted().count);
        assertEquals(main.standing, m.painted().standing);
        // the order the files were read in before: full detail, magazines, low detail
        assertEquals(List.of("finishes/ak47_full_12/main.bin", "finishes/ak47_full_12/mags.bin",
                "finishes/ak47_full_12/lod.bin"), files.asked);
    }

    @Test
    void readOnceThenKeptUntilForgotten() {
        Opened files = new Opened();
        ShippedRegions regions = new ShippedRegions(files, "finishes/");
        RegionSource.Models first = ((RegionSource.Ready) regions.get("ak47_shell_12")).models();
        int reads = files.asked.size();
        assertSame(first, ((RegionSource.Ready) regions.get("ak47_shell_12")).models());
        assertEquals(reads, files.asked.size());
        regions.forget();
        regions.get("ak47_shell_12");
        assertEquals(2 * reads, files.asked.size());
    }

    @Test
    void aShellRegionWithoutMagazinesPaintsItsOwnModel() {
        ShippedRegions regions = new ShippedRegions(new Opened(), "finishes/");
        RegionSource.Models m = ((RegionSource.Ready) regions.get("ak47_shell_12")).models();
        assertSame(m.main(), m.painted());
        assertEquals(3, m.array().length);
    }

    @Test
    void aRegionThatIsNotThereHasNoModels() {
        Opened files = new Opened();
        RegionSource.Models m = ((RegionSource.Ready) new ShippedRegions(files, "finishes/").get("no_such_region"))
                .models();
        assertNull(m.main());
        assertNull(m.lod());
        assertNull(m.painted());
        // no magazines looked for without the gun's own model
        assertEquals(List.of("finishes/no_such_region/main.bin", "finishes/no_such_region/lod.bin"), files.asked);
    }

    @Test
    void aFileThatDoesNotReadFailsTheRegionAndIsReadAgainNextTime() {
        List<String> asked = new ArrayList<>();
        ShippedRegions regions = new ShippedRegions(path -> {
            asked.add(path);
            return new ByteArrayInputStream("not texels".getBytes());
        }, "finishes/");
        RegionSource.Failed failed = assertInstanceOf(RegionSource.Failed.class, regions.get("broken"));
        assertNotNull(failed.cause());
        assertInstanceOf(RegionSource.Failed.class, regions.get("broken"));
        assertEquals(2, asked.size());
    }

    @Test
    void aFinishsOwnDirectoryIsReadWithoutMagazinesAndNotKept() throws IOException {
        Opened files = new Opened();
        ShippedRegions regions = new ShippedRegions(files, "finishes/");
        RegionSource.Models m = regions.own("ak47_full_12");
        assertSame(m.main(), m.painted());
        assertTrue(files.asked.stream().noneMatch(p -> p.endsWith("mags.bin")));
        regions.own("ak47_full_12");
        assertEquals(4, files.asked.size());
    }
}
