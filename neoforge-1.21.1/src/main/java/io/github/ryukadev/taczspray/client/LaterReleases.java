package io.github.ryukadev.taczspray.client;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Textures this mod lets go of, given back to the game between frames rather than at once. One let go of while guns
 * are drawn may already be in a buffer that is drawn later in the frame (under a shader pack everything is), which
 * then draws the missing texture in its place. Render thread only.
 */
public final class LaterReleases {
    private static final List<ResourceLocation> pending = new ArrayList<>();

    private LaterReleases() {
    }

    /** Gives this texture back to the game once nothing more is drawn this frame; it must not be drawn again. */
    public static void release(ResourceLocation id) {
        pending.add(id);
    }

    /** Whether this texture was let go of and is not given back yet. */
    public static boolean waiting(ResourceLocation id) {
        return pending.contains(id);
    }

    /** How many of the textures let go of and not given back yet are of these. */
    public static long waiting(java.util.function.Predicate<ResourceLocation> of) {
        return pending.stream().filter(of).count();
    }

    /** Between frames: gives back what was let go of. */
    static void settle() {
        if (pending.isEmpty()) {
            return;
        }
        List<ResourceLocation> now = new ArrayList<>(pending);
        pending.clear();
        for (ResourceLocation id : now) {
            SharedPages.forget(id);
            Minecraft.getInstance().getTextureManager().release(id);
        }
    }
}
