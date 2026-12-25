package io.github.ryukadev.taczspray.client;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.mixin.RenderBuffersAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A gun drawn in a screen as an item frame shows it: the 3D model, with its finish (the finish is on the stack's tag,
 * and the gun's texture is swapped wherever TaCZ draws it), fitted to a box and turning a little. TaCZ's item frame
 * pose keeps each gun's real size and does not centre it, so each gun's model is measured once (by catching the
 * corners it draws) and then scaled and centred to fit.
 */
final class GunModel {
    /** By the gun's id; on a stage by {@link #mounted}, which is always longer. */
    private static final Map<String, Bounds> BOUNDS = new HashMap<>();
    private static final int MOST_BOUNDS = 512;
    private static boolean measuring;
    /** How deep in drawing a gun for a screen ({@link #draw}): such a gun is never left to TaCZ's cached meshes. */
    private static int drawing;
    /** The gun being drawn, or measured, is on a stage: drawn with the model it has in the hand. */
    private static boolean near;

    private GunModel() {
    }

    /** The model's extent in the item frame pose, in blocks. */
    private record Bounds(float minX, float maxX, float minY, float maxY, float minZ, float maxZ) {
        float width() {
            return maxX - minX;
        }

        float height() {
            return maxY - minY;
        }
    }

    /** Forgets the measured guns (a resource reload may change the models). */
    static void forget() {
        BOUNDS.clear();
    }

    /**
     * @param x, y  the middle of the box
     * @param w, h  the box, in GUI pixels
     * @param yaw   degrees about the vertical axis; 0 shows the gun's side
     */
    static void draw(GuiGraphics g, ItemStack gun, float x, float y, float w, float h, float yaw) {
        draw(g, gun, x, y, w, h, yaw, 0);
    }

    /**
     * The same, the gun leaned in the screen's plane: its muzzle end raised by {@code lean} degrees, as much of it
     * as fits the box that way.
     *
     * @return whether it was drawn: not a gun whose size could not be told
     */
    static boolean draw(GuiGraphics g, ItemStack gun, float x, float y, float w, float h, float yaw, float lean) {
        return draw(g, gun, bounds(gun), x, y, w, h, yaw, lean);
    }

    /**
     * The same on a screen's stage: with the model it has in the hand, which TaCZ keeps for guns nearby, and fitted
     * with what is mounted on it.
     *
     * @param mounted {@link #mounted} of it, told once for as long as it stays the same
     */
    static boolean drawNear(GuiGraphics g, ItemStack gun, @Nullable String mounted, float x, float y, float w, float h,
                            float yaw, float lean) {
        near = true;
        try {
            return draw(g, gun, mounted == null ? null : bounds(gun, mounted), x, y, w, h, yaw, lean);
        } finally {
            near = false;
        }
    }

    private static boolean draw(GuiGraphics g, ItemStack gun, @Nullable Bounds b, float x, float y, float w, float h,
                                float yaw, float lean) {
        if (b == null) {
            return false;
        }
        float c = Math.abs((float) Math.cos(Math.toRadians(lean)));
        float s = Math.abs((float) Math.sin(Math.toRadians(lean)));
        float size = Math.min(w / (b.width() * c + b.height() * s), h / (b.width() * s + b.height() * c));
        Minecraft mc = Minecraft.getInstance();
        // what the screen drew so far goes out first; TaCZ's model (a scope's, on 1.1.8) may leave the matrices
        // changed, so they are put back after it
        g.flush();
        RenderSystem.backupProjectionMatrix();
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        PoseStack pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(x, y, 150);
            // screens count y downwards, models upwards
            pose.scale(size, -size, size);
            // drawn from its side the muzzle is on the left
            pose.mulPose(Axis.ZP.rotationDegrees(-lean));
            pose.mulPose(Axis.XP.rotationDegrees(12));
            pose.mulPose(Axis.YP.rotationDegrees(yaw));
            pose.translate(-(b.minX() + b.maxX()) / 2, -(b.minY() + b.maxY()) / 2, -(b.minZ() + b.maxZ()) / 2);
            Lighting.setupFor3DItems();
            drawing++;
            try {
                mc.getItemRenderer().renderStatic(gun, ItemDisplayContext.FIXED, LightTexture.FULL_BRIGHT,
                        OverlayTexture.NO_OVERLAY, pose, g.bufferSource(), mc.level, 0);
            } finally {
                drawing--;
            }
            g.flush();
        } finally {
            // put back even when TaCZ throws, or every later frame would draw with this gun's matrices
            pose.popPose();
            view.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.restoreProjectionMatrix();
        }
        return true;
    }

    /**
     * Measures the gun now, when a screen opens, rather than in the middle of its animation: the first time TaCZ
     * draws a gun it may set things up, which can spoil that one frame.
     */
    static void prepare(ItemStack gun) {
        bounds(gun);
    }

    /** Whether a gun is being drawn only to be measured: nothing of it is to reach the screen. */
    static boolean measuring() {
        return measuring;
    }

    /**
     * Whether a gun is being drawn, or measured, for one of this mod's screens: TaCZ 1.2.0's cached meshes would build
     * it over some frames, drawing nothing meanwhile and nothing that can be measured, so it is drawn the regular way.
     */
    static boolean inScreen() {
        return measuring || drawing > 0;
    }

    /** Whether the gun being drawn is on a stage: as if it were nearby. */
    static boolean near() {
        return near;
    }

    /** The gun with what is mounted on it, by which it is measured for a stage; null when it is none of TaCZ's. */
    @Nullable
    static String mounted(ItemStack gun) {
        IGun tacz = IGun.getIGunOrNull(gun);
        String id = FinishTables.gunId(gun);
        if (tacz == null || id == null) {
            return null;
        }
        StringBuilder key = new StringBuilder(id);
        for (AttachmentType type : AttachmentType.values()) {
            if (type != AttachmentType.NONE) {
                key.append(' ').append(tacz.getAttachmentId(gun, type));
            }
        }
        return key.toString();
    }

    @Nullable
    private static Bounds bounds(ItemStack gun) {
        String key = FinishTables.gunId(gun);
        return key == null ? null : bounds(gun, key);
    }

    @Nullable
    private static Bounds bounds(ItemStack gun, String key) {
        Bounds known = BOUNDS.get(key);
        if (known != null) {
            return known;
        }
        Corners corners = new Corners();
        Minecraft mc = Minecraft.getInstance();
        measuring = true;
        // TaCZ 1.2 draws into the buffers it is handed, 1.1.8 into the game's shared ones: catch both
        RenderBuffersAccess buffers = (RenderBuffersAccess) mc.renderBuffers();
        MultiBufferSource.BufferSource shared = buffers.taczspray$bufferSource();
        buffers.taczspray$setBufferSource(new Catcher(corners));
        RenderSystem.backupProjectionMatrix();
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        try {
            mc.getItemRenderer().renderStatic(gun, ItemDisplayContext.FIXED, LightTexture.FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY, new PoseStack(), type -> corners, mc.level, 0);
        } finally {
            measuring = false;
            buffers.taczspray$setBufferSource(shared);
            view.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.restoreProjectionMatrix();
        }
        Bounds b = corners.bounds();
        TaczSpray.LOG.debug("Gun model {} measured for screens: {} ({} vertices)", key, b, corners.count);
        if (b != null) {
            if (BOUNDS.size() >= MOST_BOUNDS) {
                BOUNDS.clear();
            }
            BOUNDS.put(key, b);
        }
        return b;
    }

    /** Stands in for the game's shared buffers while a gun is measured: every buffer is the one that notes corners. */
    private static final class Catcher extends MultiBufferSource.BufferSource {
        private final Corners corners;

        Catcher(Corners corners) {
            super(new BufferBuilder(256), Map.of());
            this.corners = corners;
        }

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            return corners;
        }

        @Override
        public void endBatch() {
        }

        @Override
        public void endBatch(RenderType type) {
        }

        @Override
        public void endLastBatch() {
        }
    }

    /**
     * Takes in vertices to note how far the gun reaches. Some models also draw helper faces nobody sees (a transparent
     * sheet above the gun, a point at the muzzle); they lie apart from the gun. So on each axis, the faces' spans are
     * joined where they overlap or nearly touch, and the extent is that of the group with the most faces.
     */
    private static final class Corners implements VertexConsumer {
        /** Spans closer than this share of the whole extent count as touching. */
        private static final float TOUCH = 0.01f;
        private final List<float[]> faces = new ArrayList<>();
        private float[] face;
        private int corners;
        private int count;

        Bounds bounds() {
            if (faces.isEmpty()) {
                return null;
            }
            float[] x = run(0);
            float[] y = run(1);
            float[] z = run(2);
            return x[1] > x[0] && y[1] > y[0] ? new Bounds(x[0], x[1], y[0], y[1], z[0], z[1]) : null;
        }

        /** On one axis: the joined spans with the most faces. */
        private float[] run(int axis) {
            List<float[]> spans = new ArrayList<>();
            float lo = Float.MAX_VALUE;
            float hi = -Float.MAX_VALUE;
            for (float[] f : faces) {
                spans.add(new float[]{f[axis * 2], f[axis * 2 + 1]});
                lo = Math.min(lo, f[axis * 2]);
                hi = Math.max(hi, f[axis * 2 + 1]);
            }
            spans.sort((a, b) -> Float.compare(a[0], b[0]));
            float touch = Math.max(1e-4f, (hi - lo) * TOUCH);
            float[] best = null;
            int bestCount = 0;
            float[] now = null;
            int nowCount = 0;
            for (float[] span : spans) {
                if (now != null && span[0] <= now[1] + touch) {
                    now[1] = Math.max(now[1], span[1]);
                    nowCount++;
                } else {
                    now = span.clone();
                    nowCount = 1;
                }
                if (nowCount > bestCount) {
                    best = now;
                    bestCount = nowCount;
                }
            }
            return best;
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            count++;
            if (face == null) {
                face = new float[]{Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE,
                        Float.MAX_VALUE, -Float.MAX_VALUE};
            }
            float[] v = {(float) x, (float) y, (float) z};
            for (int a = 0; a < 3; a++) {
                face[a * 2] = Math.min(face[a * 2], v[a]);
                face[a * 2 + 1] = Math.max(face[a * 2 + 1], v[a]);
            }
            // quads: every four corners make a face
            if (++corners == 4) {
                faces.add(face);
                face = null;
                corners = 0;
            }
            return this;
        }

        @Override
        public VertexConsumer color(int r, int g, int b, int a) {
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            return this;
        }

        @Override
        public void endVertex() {
        }

        @Override
        public void defaultColor(int r, int g, int b, int a) {
        }

        @Override
        public void unsetDefaultColor() {
        }
    }
}
