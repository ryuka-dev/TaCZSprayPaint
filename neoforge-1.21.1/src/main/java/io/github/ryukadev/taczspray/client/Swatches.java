package io.github.ryukadev.taczspray.client;

import com.mojang.blaze3d.systems.RenderSystem;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Icon;
import io.github.ryukadev.taczspray.PackPatterns;
import io.github.ryukadev.taczspray.Paintings;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.ui.ScreenCounts;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;

/**
 * The picture of each look for a screen that shows many: the icon its author gave it, or its pattern. Never the gun, as
 * {@link Preview} has it for a painting without an icon: one frame draws one gun, and such a painting is shown by a
 * piece of it. Made as they come into view, within what a frame may make ({@link ScreenCounts#take}). Render thread.
 */
final class Swatches {
    /** @param icon whether it is drawn once, in the middle; else it is a pattern that repeats */
    record Picture(ResourceLocation texture, int width, int height, boolean icon) {
    }

    /** The mod's patterns, by look, whose textures are there and measured. */
    private static final Map<String, Picture> PATTERNS = new HashMap<>();

    private Swatches() {
    }

    /** The resources were read anew: a pattern may have another size. */
    static void forget() {
        PATTERNS.clear();
    }

    /** Null when it has none, or none yet: asked again as long as it is shown. */
    @Nullable
    static Picture of(String look) {
        if (CustomLook.isCustom(look)) {
            CustomLook own = ClientCatalog.custom(look);
            return own == null ? null : picture(ClientCatalog.preview(look, look), own.size());
        }
        if (Paintings.shipped().has(look)) {
            return painting(look);
        }
        Picture known = PATTERNS.get(look);
        return known != null ? known : pattern(look);
    }

    private static Picture picture(Preview p, int size) {
        Icon icon = p.icon();
        return icon != null && p.frames() != null
                ? new Picture(p.frames()[icon.frameAt(Util.getMillis())], icon.size(), icon.size(), true)
                : new Picture(p.pattern(), size, size, false);
    }

    /** One of the mod's own paintings: without an icon it is shown once its folder was read elsewhere. */
    @Nullable
    private static Picture painting(String look) {
        Preview p = ClientCatalog.painted(look);
        if (p == null) {
            return null;
        }
        return picture(p, p.icon() != null ? 0 : Paintings.shipped().content(look).map(CustomLook::size).orElse(16));
    }

    /** One of the mod's patterns: its texture is a file of the resources. */
    @Nullable
    private static Picture pattern(String look) {
        PackPatterns.Pattern p = PackPatterns.of(look);
        if (p == null) {
            return null;
        }
        ResourceLocation id = TaczSpray.id("finishes/" + p.files() + "/pattern.png");
        TextureManager textures = Minecraft.getInstance().getTextureManager();
        if (textures.getTexture(id, null) == null && !ScreenCounts.take()) {
            return null;
        }
        AbstractTexture texture = textures.getTexture(id);
        RenderSystem.bindTexture(texture.getId());
        int width = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
        int height = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
        Picture made = new Picture(id, Math.max(1, width), Math.max(1, height), false);
        PATTERNS.put(look, made);
        return made;
    }
}
