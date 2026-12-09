package io.github.ryukadev.taczspray.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.ModelRendererWrapper;
import io.github.ryukadev.taczspray.Shape;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.mixin.BedrockModelAccess;
import io.github.ryukadev.taczspray.mixin.RenderSystemAccess;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.BiConsumer;

/**
 * The shapes a painted finish adds to its gun ({@link Shape}), ready to draw: each one's quads, worked out once
 * ({@link ShapeMesh}), and a small texture for each texture and colours they take, which holds the frame showing and
 * is uploaded again only when that changes.
 *
 * <p>Drawn after the items inside the gun and before its glass, on the bone each hangs on as the items are, and only
 * while TaCZ draws that bone and every one it hangs on. A shape lit fully ({@code "light"} 15) is drawn as TaCZ draws
 * a part of a gun that glows: its faces all facing the game's first light, so that none is shaded. Its textures are
 * the game's until {@link #release}. Render thread only.
 */
public final class GunShapes {
    /** One texture in its colours: the frame it shows now. */
    private static final class Surface {
        final TilingFrames frames;
        final ResourceLocation id;
        final DynamicTexture texture;
        final RenderType type;
        /** The frame last put in it; null before the first. */
        @Nullable
        int[] shown;

        Surface(TilingFrames frames, ResourceLocation id, DynamicTexture texture) {
            this.frames = frames;
            this.id = id;
            this.texture = texture;
            this.type = RenderType.entityCutout(id);
        }
    }

    private record Piece(String name, String bone, ShapeMesh mesh, int light, Surface surface) {
    }

    private static int next;
    /** What drawing one shape needs, kept from one to the next: nothing is made anew each frame. */
    private static final PoseStack POSE = new PoseStack();
    private static final List<BedrockPart> CHAIN = new ArrayList<>();
    private static final Vector3f AT = new Vector3f();
    private static final Vector3f FACING = new Vector3f();
    /** Which way a shape lit fully faces, every face of it: toward the game's first light, as it shines now. */
    private static final Vector3f UNSHADED = new Vector3f();
    private static final float[] SUM = new float[3];
    @Nullable
    private static MultiBufferSource.BufferSource buffers;

    private final List<Piece> pieces;
    private final List<Surface> surfaces;

    private GunShapes(List<Piece> pieces, List<Surface> surfaces) {
        this.pieces = pieces;
        this.surfaces = surfaces;
    }

    /**
     * A finish's shapes made ready to draw; null when none of them can be (none takes a texture that reads, or all of
     * them come to too many quads).
     *
     * @param frames the frames a shape's texture has in its colours; null where they do not read
     * @param report says once why a shape is not drawn: what, why
     */
    @Nullable
    static GunShapes of(List<Shape> shapes, BiFunction<String, int[], TilingFrames> gameFrames,
                        java.util.function.Function<Shape, TilingFrames> ownFrames, BiConsumer<String, String> report) {
        Map<String, Surface> made = new LinkedHashMap<>();
        List<Piece> pieces = new ArrayList<>();
        int room = ShapeMesh.MAX_QUADS;
        for (Shape shape : shapes) {
            String key = shape.texture() + Arrays.toString(shape.colours());
            Surface surface = made.get(key);
            if (surface == null) {
                TilingFrames frames = shape.game() ? gameFrames.apply(shape.texture(), shape.colours())
                        : ownFrames.apply(shape);
                if (frames == null) {
                    report.accept(shape.name(), shape.texture() + " did not read; the shape is not drawn");
                    continue;
                }
                ResourceLocation id = TaczSpray.id("finish/shape_" + next++);
                DynamicTexture texture = new DynamicTexture(frames.width(), frames.height(), false);
                Minecraft.getInstance().getTextureManager().register(id, texture);
                surface = new Surface(frames, id, texture);
                made.put(key, surface);
            }
            ShapeMesh mesh;
            try {
                mesh = ShapeMesh.of(shape.cubes(), shape.unitsPerPixel(), surface.frames.width(),
                        surface.frames.height(), room);
            } catch (IllegalArgumentException e) {
                report.accept(shape.name(), e.getMessage() + "; the shape is not drawn");
                continue;
            }
            room -= mesh.quads;
            pieces.add(new Piece(shape.name(), shape.bone(), mesh, shape.light(), surface));
        }
        List<Surface> surfaces = List.copyOf(made.values());
        if (pieces.isEmpty()) {
            release(surfaces);
            return null;
        }
        return new GunShapes(List.copyOf(pieces), surfaces);
    }

    /**
     * Draws the shapes on the gun just drawn, and has them drawn at once.
     *
     * @param gunPose as the gun's model was drawn with
     * @param light   the light where the gun is
     * @param report  says once why a shape is not drawn: what, why
     */
    void draw(BedrockModelAccess parts, PoseStack gunPose, int light, BiConsumer<String, String> report) {
        long now = Util.getMillis();
        MultiBufferSource.BufferSource out = buffers();
        boolean unshaded = false;
        for (Piece piece : pieces) {
            if (!place(parts, piece, gunPose, report)) {
                continue;
            }
            Surface surface = piece.surface();
            show(surface, now);
            // lit by blocks at least as its finish says; the sky's light is the light where the gun is
            int lit = LightTexture.pack(Math.max(LightTexture.block(light), piece.light()), LightTexture.sky(light));
            boolean flat = piece.light() >= Shape.MAX_LIGHT;
            if (flat && !unshaded) {
                unshaded = true;
                unshaded(UNSHADED);
            }
            VertexConsumer to = out.getBuffer(surface.type);
            Matrix4f pose = POSE.last().pose();
            Matrix3f normal = POSE.last().normal();
            ShapeMesh mesh = piece.mesh();
            for (int q = 0; q < mesh.quads; q++) {
                if (flat) {
                    FACING.set(UNSHADED);
                } else {
                    FACING.set(mesh.facing[q * 3], mesh.facing[q * 3 + 1], mesh.facing[q * 3 + 2]);
                    normal.transform(FACING);
                    FACING.normalize();
                }
                for (int k = 0; k < 4; k++) {
                    int c = q * 12 + k * 3;
                    // in the bone's own frame: the pivots along the chain add up to where the bone is
                    AT.set((mesh.corners[c] - SUM[0]) / 16f, (mesh.corners[c + 1] - SUM[1]) / 16f,
                            (mesh.corners[c + 2] - SUM[2]) / 16f);
                    pose.transformPosition(AT);
                    to.addVertex(AT.x, AT.y, AT.z, 0xFFFFFFFF, mesh.uv[q * 8 + k * 2], mesh.uv[q * 8 + k * 2 + 1],
                            OverlayTexture.NO_OVERLAY, lit, FACING.x, FACING.y, FACING.z);
                }
            }
        }
        out.endBatch();
    }

    /**
     * Which way a face that no light shades faces, as TaCZ has its glowing parts face: toward the game's first light,
     * made as long as it takes for that light to light it fully (its largest part 1). Straight up where there is no
     * such light.
     */
    private static void unshaded(Vector3f out) {
        Vector3f[] lights = RenderSystemAccess.taczspray$lights();
        Vector3f first = lights != null && lights.length > 0 ? lights[0] : null;
        float largest = first == null ? 0 : Math.max(Math.abs(first.x()), Math.max(Math.abs(first.y()),
                Math.abs(first.z())));
        if (largest < 1e-6f) {
            out.set(0, 1, 0);
        } else {
            out.set(first.x() / largest, first.y() / largest, first.z() / largest);
        }
    }

    /**
     * Sets {@link #POSE} to the bone's frame and {@link #SUM} to where the bone is in the model as drawn.
     *
     * @return false when the shape is not drawn now: TaCZ does not draw its bone, or one it hangs on, or there is none
     */
    private static boolean place(BedrockModelAccess parts, Piece piece, PoseStack gunPose,
                                 BiConsumer<String, String> report) {
        ModelRendererWrapper wrapper = parts.taczspray$modelMap().get(piece.bone());
        BedrockPart bone = wrapper == null ? null : wrapper.getModelRenderer();
        if (bone == null) {
            report.accept(piece.name() + " on " + piece.bone(), "this gun's model has no bone " + piece.bone()
                    + "; the shape " + piece.name() + " is not drawn");
            return false;
        }
        CHAIN.clear();
        SUM[0] = 0;
        SUM[1] = 0;
        SUM[2] = 0;
        for (BedrockPart p = bone; p != null && CHAIN.size() < Parents.DEEPEST; p = GunBones.parent(parts, p)) {
            if (!GunBones.drawn(p)) {
                return false;
            }
            CHAIN.add(p);
            SUM[0] += p.x;
            SUM[1] += p.y;
            SUM[2] += p.z;
        }
        POSE.last().pose().set(gunPose.last().pose());
        POSE.last().normal().set(gunPose.last().normal());
        for (int i = CHAIN.size() - 1; i >= 0; i--) {
            CHAIN.get(i).translateAndRotateAndScale(POSE);
        }
        return true;
    }

    /** Puts the frame showing now in the surface's texture, when it is not there already. */
    private static void show(Surface surface, long now) {
        int[] frame = surface.frames.at(now);
        if (frame == surface.shown) {
            return;
        }
        NativeImage image = surface.texture.getPixels();
        if (image == null) {
            return;
        }
        int w = surface.frames.width();
        int h = surface.frames.height();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = frame[y * w + x];
                // NativeImage keeps ABGR
                image.setPixelRGBA(x, y, (argb & 0xFF00FF00) | ((argb >> 16) & 0xFF) | ((argb & 0xFF) << 16));
            }
        }
        surface.texture.upload();
        surface.shown = frame;
    }

    private static MultiBufferSource.BufferSource buffers() {
        if (buffers == null) {
            buffers = MultiBufferSource.immediate(new ByteBufferBuilder(1536));
        }
        return buffers;
    }

    /** How many shapes are drawn of those the finish has. */
    int count() {
        return pieces.size();
    }

    /** Gives its textures back to the game. */
    void release() {
        release(surfaces);
    }

    private static void release(List<Surface> surfaces) {
        for (Surface s : surfaces) {
            Minecraft.getInstance().getTextureManager().release(s.id);
        }
    }
}
