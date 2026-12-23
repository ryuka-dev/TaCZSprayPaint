package io.github.ryukadev.taczspray.client;

import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What composing keeps of the resources is dropped with them. In the game a gun's own image kept too long is seldom
 * seen: while the resources are read again other guns are composed, and push it out of the few that are kept.
 */
class ComposeCachesTest {
    private static final ResourceLocation TEXTURE = ResourceLocation.tryParse("a:textures/gun.png");
    private static final ResourceLocation MAP = ResourceLocation.tryParse("a:textures/gun_s.png");
    private static final Composer.Source SOURCE = new Composer.Source("gun_look", "look",
            Composer.Kind.values()[0], null, 1, 1);

    private static ComposeCaches.Read fill(ComposeCaches caches) {
        caches.bases.put(TEXTURE, Optional.empty());
        caches.speculars.put(MAP, Optional.empty());
        caches.regions = new JsonObject();
        caches.ownPutOff.failed(MAP, 0);
        assertTrue(caches.ownPutOff.waiting(MAP, 1));
        return caches.read(SOURCE);
    }

    private static void checkDropped(ComposeCaches caches, ComposeCaches.Read read) {
        assertTrue(caches.bases.isEmpty(), "the guns' own textures");
        assertTrue(caches.speculars.isEmpty(), "the guns' own specular maps");
        assertNull(caches.regions, "the table of regions");
        assertFalse(caches.ownPutOff.waiting(MAP, 1), "what could not be read");
        assertNotSame(read, caches.read(SOURCE), "the finishes read");
    }

    @Test
    void nothingReadInAnotherEpochIsKept() {
        ComposeCaches caches = new ComposeCaches();
        caches.readIn(1);
        ComposeCaches.Read read = fill(caches);
        caches.readIn(1);
        assertFalse(caches.bases.isEmpty());
        assertFalse(caches.speculars.isEmpty());
        assertSame(read, caches.read(SOURCE));
        caches.readIn(2);
        checkDropped(caches, read);
    }

    @Test
    void nothingOfAnEarlierGenerationIsKept() {
        ComposeCaches caches = new ComposeCaches();
        assertTrue(caches.at(3));
        ComposeCaches.Read read = fill(caches);
        assertTrue(caches.at(3));
        assertFalse(caches.speculars.isEmpty());
        assertFalse(caches.at(2), "of what was forgotten since");
        assertFalse(caches.speculars.isEmpty());
        assertTrue(caches.at(4));
        checkDropped(caches, read);
    }
}
