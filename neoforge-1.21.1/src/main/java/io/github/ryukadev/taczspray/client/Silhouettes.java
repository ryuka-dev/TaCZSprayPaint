package io.github.ryukadev.taczspray.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.tacz.guns.api.TimelessAPI;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.ui.Outline;
import io.github.ryukadev.taczspray.client.ui.ScreenCounts;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import javax.annotation.Nullable;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Guns as light shapes, for lists of them: a gun pack's picture of the gun for an inventory slot, without its colours
 * and the empty edges around it. Read and worked out on the game's threads for that, a few at a time, and made a
 * texture within what a frame may make. A gun without such a picture, or with one that does not read, has no shape.
 *
 * <p>The pictures are other people's files: one larger than {@value #MOST_SIDE} pixels or {@value #MOST_BYTES} bytes is
 * left out. Render thread.
 */
final class Silhouettes {
    record Shape(ResourceLocation texture, int width, int height) {
    }

    private static final int MOST_SIDE = 1024;
    private static final int MOST_BYTES = 1 << 20;
    /** A larger picture is made half as large until it is not: it is drawn a few dozen pixels wide. */
    private static final int KEPT_SIDE = 128;
    /** Shapes kept: more than a large gun pack has guns. */
    private static final int MOST = 256;
    private static final int AT_ONCE = 4;

    private static final Map<String, Optional<Shape>> SHAPES = new LinkedHashMap<>(64, 0.75f, true);
    private static final Map<String, CompletableFuture<NativeImage>> READING = new HashMap<>();

    private Silhouettes() {
    }

    /** The gun packs or the resources were read anew. */
    static void forget() {
        SHAPES.values().forEach(s -> s.ifPresent(Silhouettes::release));
        SHAPES.clear();
        READING.values().forEach(Silhouettes::discard);
        READING.clear();
    }

    /** Null when the gun has none, or none yet: asked again as long as it is shown. */
    @Nullable
    static Shape of(String gun) {
        Optional<Shape> known = SHAPES.get(gun);
        if (known != null) {
            return known.orElse(null);
        }
        CompletableFuture<NativeImage> reading = READING.get(gun);
        if (reading == null) {
            if (READING.size() < AT_ONCE || dropped()) {
                read(gun);
            }
            return null;
        }
        if (!reading.isDone() || !reading.isCompletedExceptionally() && !ScreenCounts.take()) {
            return null;
        }
        READING.remove(gun);
        Shape shape = null;
        try {
            NativeImage image = reading.join();
            ResourceLocation id = TaczSpray.id("gun_shape/" + gun.replace(':', '/'));
            shape = new Shape(id, image.getWidth(), image.getHeight());
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(image));
        } catch (RuntimeException e) {
            TaczSpray.LOG.debug("No shape of {}: {}", gun, e.toString());
        }
        keep(gun, shape);
        return shape;
    }

    /** What was read of a gun scrolled out of view since makes room for another. */
    private static boolean dropped() {
        for (Iterator<Map.Entry<String, CompletableFuture<NativeImage>>> it = READING.entrySet().iterator();
             it.hasNext(); ) {
            Map.Entry<String, CompletableFuture<NativeImage>> e = it.next();
            if (e.getValue().isDone()) {
                discard(e.getValue());
                it.remove();
                return true;
            }
        }
        return false;
    }

    private static void keep(String gun, @Nullable Shape shape) {
        SHAPES.put(gun, Optional.ofNullable(shape));
        if (SHAPES.size() > MOST) {
            Iterator<Optional<Shape>> oldest = SHAPES.values().iterator();
            oldest.next().ifPresent(Silhouettes::release);
            oldest.remove();
        }
    }

    private static void release(Shape shape) {
        Minecraft.getInstance().getTextureManager().release(shape.texture());
    }

    private static void discard(CompletableFuture<NativeImage> reading) {
        reading.whenComplete((image, e) -> {
            if (image != null) {
                image.close();
            }
        });
    }

    private static void read(String gun) {
        ResourceLocation id = ResourceLocation.tryParse(gun);
        ResourceLocation slot = id == null ? null : TimelessAPI.getClientGunIndex(id)
                .map(index -> index.getDefaultDisplay()).map(display -> display.getSlotTexture()).orElse(null);
        if (slot == null || slot.equals(MissingTextureAtlasSprite.getLocation())) {
            keep(gun, null);
            return;
        }
        ResourceManager files = Minecraft.getInstance().getResourceManager();
        READING.put(gun, CompletableFuture.supplyAsync(() -> shape(files, slot), Util.backgroundExecutor()));
    }

    // --- on another thread

    private static NativeImage shape(ResourceManager files, ResourceLocation slot) {
        byte[] file;
        try (InputStream in = files.open(slot)) {
            file = in.readNBytes(MOST_BYTES + 1);
        } catch (IOException e) {
            throw new IllegalArgumentException(slot + " does not read: " + e.getMessage());
        }
        if (file.length > MOST_BYTES) {
            throw new IllegalArgumentException(slot + " is too large a file");
        }
        int[] size = TilingFrames.pngSize(file);
        if (size[0] > MOST_SIDE || size[1] > MOST_SIDE) {
            throw new IllegalArgumentException(slot + " is " + size[0] + " by " + size[1]);
        }
        try (NativeImage image = NativeImage.read(new ByteArrayInputStream(file))) {
            int w = image.getWidth();
            int[] abgr = image.getPixelsRGBA();
            Outline outline = Outline.of(abgr, w, image.getHeight(), KEPT_SIDE);
            NativeImage out = new NativeImage(outline.width(), outline.height(), false);
            for (int i = 0; i < outline.pixels().length; i++) {
                out.setPixelRGBA(i % outline.width(), i / outline.width(), outline.pixels()[i]);
            }
            return out;
        } catch (IOException e) {
            throw new IllegalArgumentException(slot + " is no picture: " + e.getMessage());
        }
    }
}
