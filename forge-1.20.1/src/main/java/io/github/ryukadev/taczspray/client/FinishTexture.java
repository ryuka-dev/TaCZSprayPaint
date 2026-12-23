package io.github.ryukadev.taczspray.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import javax.annotation.Nullable;
import java.util.BitSet;

/**
 * A painted gun's texture: the gun's own texture drawn up {@code scale} times with the paint on it. Besides the
 * colours it remembers where the paint shows, so that a shader pack reading LabPBR maps (through Oculus) can be given
 * one to match: the gun pack's own {@code _s} map, drawn up the same way, with the paint's material wherever paint
 * shows. Bare metal where the paint has worn through keeps the gun pack's values. A gun pack without an {@code _s} map
 * gets none for its painted guns either, as before painting.
 */
public final class FinishTexture extends DynamicTexture {
    private final ResourceLocation original;
    /** The specular map made with it, ready to be handed over; null for none. Closed with it, whoever has it by then. */
    @Nullable
    private DynamicTexture specular;

    /** The paint's look under a LabPBR shader pack. */
    public record Material(double smoothness, boolean metal) {
        /** Gun paint: fairly matte, not metal. */
        public static final Material PAINT = new Material(0.35, false);
        /** LabPBR: an F0 of about 4 %, a dielectric's. */
        static final int DIELECTRIC_F0 = 10;
        /** LabPBR: 255 in the green channel is a metal that reflects in its own colour. */
        static final int ALBEDO_METAL = 255;

        public Material {
            if (!(smoothness >= 0 && smoothness <= 1)) {
                throw new IllegalArgumentException("smoothness " + smoothness);
            }
        }

        /** Red smoothness, green F0 or metal, blue porosity none, alpha no emission; as ARGB. */
        int labPbr() {
            int r = (int) Math.round(smoothness * 255);
            int g = metal ? ALBEDO_METAL : DIELECTRIC_F0;
            return 0xFF000000 | r << 16 | g << 8;
        }
    }

    FinishTexture(NativeImage image, ResourceLocation original) {
        super(image);
        this.original = original;
    }

    /**
     * Made with {@code image} its pixels and room for them on the graphics card, nothing of them there yet: they are
     * uploaded a band of rows at a time ({@link #uploadRows}). The texture owns the image from here.
     */
    static FinishTexture inBands(NativeImage image, ResourceLocation original) {
        return new FinishTexture(original, image);
    }

    private FinishTexture(ResourceLocation original, NativeImage image) {
        super(1, 1, false);
        this.original = original;
        roomFor(this, image);
    }

    /** {@code image} a texture's pixels (the one it was made with closed), and room for them on the graphics card. */
    private static void roomFor(DynamicTexture texture, NativeImage image) {
        texture.setPixels(image);
        TextureUtil.prepareImage(texture.getId(), image.getWidth(), image.getHeight());
    }

    /**
     * Uploads {@code rows} rows of a texture's pixels from row {@code from}, as uploading it whole would put them.
     * Render thread.
     */
    static void uploadRows(DynamicTexture texture, int from, int rows) {
        NativeImage image = texture.getPixels();
        texture.bind();
        image.upload(0, 0, from, 0, from, image.getWidth(), rows, false, false, false, false);
    }

    /**
     * The texture number the last texture of this mod's made took while {@link #noteNumbers noting}, -1 for none; so
     * that one whose making fails after it took a number gives it back. Render thread.
     */
    private static int noted = -1;
    private static boolean noting;

    /** From now on until {@link #stopNoting}, note the number a texture of this mod's takes. */
    static void noteNumbers() {
        noted = -1;
        noting = true;
    }

    static int notedNumber() {
        return noted;
    }

    static void stopNoting() {
        noting = false;
        noted = -1;
    }

    private static int note(int id) {
        if (noting) {
            noted = id;
        }
        return id;
    }

    @Override
    public int getId() {
        return note(super.getId());
    }

    /** Its image, made for it ({@link NativeImages#opened}), is closed with it, and so is its specular map. */
    @Override
    public void close() {
        if (getPixels() != null) {
            NativeImages.closed();
        }
        // a shader mod that was handed the specular map closes it as this one's number is given back; closing it
        // again after that does nothing
        super.close();
        if (specular != null) {
            specular.close();
            specular = null;
        }
    }

    /** This texture's own from here: its specular map, made with it. */
    void withSpecular(DynamicTexture map) {
        specular = map;
    }

    /**
     * The specular map made with this texture, uploaded; null when there is none (none was wanted as it was composed,
     * or the gun pack has none for the gun), and once it was closed by whoever it was handed to. Whoever takes it may
     * close it, but not before it is done with this texture.
     */
    @Nullable
    public DynamicTexture specular() {
        return specular == null || specular.getPixels() == null ? null : specular;
    }

    /**
     * What a painted gun has besides its texture: its glass alone, its specular map. Its image, made for it ({@link
     * NativeImages#opened}), is closed with it.
     */
    static final class Part extends DynamicTexture {
        Part(NativeImage image) {
            super(image);
        }

        /** As {@link FinishTexture#inBands}. */
        static Part inBands(NativeImage image) {
            Part part = new Part();
            roomFor(part, image);
            return part;
        }

        private Part() {
            super(1, 1, false);
        }

        @Override
        public int getId() {
            return note(super.getId());
        }

        @Override
        public void close() {
            if (getPixels() != null) {
                NativeImages.closed();
            }
            super.close();
        }
    }

    /** The gun pack's {@code <texture>_n.png}, unchanged (paint does not change the surface's shape), or null. */
    @Nullable
    public ResourceLocation normal(ResourceManager rm) {
        ResourceLocation n = suffixed(original, "_n");
        return rm.getResource(n).isPresent() ? n : null;
    }

    /** Where a texture's pixels are put, one by one: ABGR, as the game's images have them. */
    interface Pixels {
        void set(int x, int y, int abgr);
    }

    /**
     * Puts the specular map, {@code width} by {@code height}, into {@code to}: the material wherever {@code paint} is
     * set, elsewhere the gun pack's own map ({@code own}: ARGB by row, {@code ownWidth} by {@code ownHeight})
     * stretched to fit, nearest texel.
     */
    static void specular(int[] own, int ownWidth, int ownHeight, int width, int height, BitSet paint,
                         Material material, Pixels to) {
        int value = abgr(material.labPbr());
        int[] columns = new int[width];
        for (int x = 0; x < width; x++) {
            columns[x] = (int) ((long) x * ownWidth / width);
        }
        for (int y = 0; y < height; y++) {
            int from = (int) ((long) y * ownHeight / height) * ownWidth;
            int at = y * width;
            for (int x = 0; x < width; x++) {
                to.set(x, y, paint.get(at + x) ? value : abgr(own[from + columns[x]]));
            }
        }
    }

    static ResourceLocation suffixed(ResourceLocation texture, String suffix) {
        String path = texture.getPath();
        String withSuffix = path.endsWith(".png") ? path.substring(0, path.length() - 4) + suffix + ".png" : path + suffix;
        return ResourceLocation.tryBuild(texture.getNamespace(), withSuffix);
    }

    /** ARGB to NativeImage's ABGR and back: the same swap. */
    private static int abgr(int c) {
        return (c & 0xFF00FF00) | ((c >> 16) & 0xFF) | ((c & 0xFF) << 16);
    }
}
