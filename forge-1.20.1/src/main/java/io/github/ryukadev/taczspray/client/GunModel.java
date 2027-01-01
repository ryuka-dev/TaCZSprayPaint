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
import io.github.ryukadev.taczspray.ReleaseFamily;
import io.github.ryukadev.taczspray.TaczRelease;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.mixin.RenderBuffersAccess;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.Map;

/**
 * A gun drawn in a screen as an item frame shows it: the 3D model, with its finish (the finish is on the stack's tag,
 * and the gun's texture is swapped wherever TaCZ draws it), fitted to a box and turning a little. TaCZ's item frame
 * pose keeps each gun's real size and does not centre it, so each gun's model is measured once and then scaled and
 * centred to fit. The corners it draws are caught where it is drawn, on the render thread; what they come to is worked
 * out on a thread of its own ({@link GunExtents}), and the gun is not drawn before that is known: a few frames.
 */
final class GunModel {
    /** By {@link #mounted}; off a stage by {@link #flat}, as it may be another model there, of another size. */
    private static final GunExtents EXTENTS = new GunExtents();
    /** How far a gun is tipped towards the player, in degrees: a little of its top is seen. */
    private static final float TIP = 12;
    /** How a gun on a stage is turned through its swing: as far as it goes to either side, and between. */
    private static final float[] SWING = {StageGun.ANGLE - StageGun.SWING, StageGun.ANGLE - StageGun.SWING / 2,
            StageGun.ANGLE, StageGun.ANGLE + StageGun.SWING / 2, StageGun.ANGLE + StageGun.SWING};
    private static boolean measuring;
    /** How deep in drawing a gun for a screen ({@link #draw}): such a gun is never left to TaCZ's cached meshes. */
    private static int drawing;
    /** The gun being drawn, or measured, is on a stage: drawn with the model it has in the hand. */
    private static boolean near;
    /** Whether TaCZ draws its full model in screens: from 1.2 on. */
    private static final boolean FULL_IN_SCREENS = ReleaseFamily.compare(TaczRelease.version(), "1.2") >= 0;

    private GunModel() {
    }

    /** Forgets the measured guns, and what is still being worked out (a resource reload may change the models). */
    static void forget() {
        EXTENTS.forget();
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
     * @return false for a gun of no size; true too while that is still being worked out, with nothing drawn
     */
    static boolean draw(GuiGraphics g, ItemStack gun, float x, float y, float w, float h, float yaw, float lean) {
        return draw(g, gun, flat(gun), x, y, w, h, yaw, lean);
    }

    /**
     * The same on a screen's stage: with the model it has in the hand, which TaCZ keeps for guns nearby, and as large
     * as fits the box, with what is mounted on it, all through the swing of {@link StageGun}.
     *
     * @param mounted {@link #mounted} of it, told once for as long as it stays the same
     */
    static boolean drawNear(GuiGraphics g, ItemStack gun, @Nullable String mounted, float x, float y, float w, float h,
                            float yaw) {
        near = true;
        try {
            return draw(g, gun, mounted, x, y, w, h, yaw, 0);
        } finally {
            near = false;
        }
    }

    private static boolean draw(GuiGraphics g, ItemStack gun, @Nullable String key, float x, float y, float w, float h,
                                float yaw, float lean) {
        if (key == null) {
            return false;
        }
        measure(gun, key);
        if (!measured(key)) {
            return true;
        }
        GunExtent b = EXTENTS.of(key);
        if (b == null) {
            return false;
        }
        float c = Math.abs((float) Math.cos(Math.toRadians(lean)));
        float s = Math.abs((float) Math.sin(Math.toRadians(lean)));
        float size = Math.min(w / (b.width() * c + b.height() * s), h / (b.width() * s + b.height() * c));
        GunExtent.Seen seen = b.seen();
        if (seen != null) {
            size = Math.min(w / seen.width(), h / seen.height());
        }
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
            if (seen != null) {
                pose.translate(-(seen.minX() + seen.maxX()) / 2, -(seen.minY() + seen.maxY()) / 2, 0);
            }
            // drawn from its side the muzzle is on the left
            pose.mulPose(Axis.ZP.rotationDegrees(-lean));
            pose.mulPose(Axis.XP.rotationDegrees(TIP));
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
        String key = flat(gun);
        if (key != null) {
            measure(gun, key);
        }
    }

    /**
     * {@link #prepare} for {@link #drawNear}, which measures a gun by itself: with what is mounted on it.
     *
     * @return whether it was drawn for that: not when it is measured already, or being so
     */
    static boolean prepareNear(ItemStack gun, @Nullable String mounted) {
        if (mounted == null) {
            return false;
        }
        near = true;
        try {
            return measure(gun, mounted);
        } finally {
            near = false;
        }
    }

    /**
     * Whether it is known how large the gun is, or that it has no size: until then {@link #draw} draws nothing of it.
     *
     * @param key what it is measured by, for {@link #drawNear} its {@link #mounted}; null for a gun that is none of
     *            TaCZ's
     */
    static boolean measured(@Nullable String key) {
        return key == null || EXTENTS.known(key);
    }

    /** Measures something made up, so that measuring the first gun has no classes to load. On any thread. */
    static void rehearse() {
        Caught caught = new Caught();
        for (int i = 0; i < 4096; i++) {
            caught.corners.add(i % 64, i % 7, i % 5);
        }
        caught.corners.extent(TIP, SWING);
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

    /**
     * Whether a gun being drawn, or measured, for one of this mod's screens is TaCZ's full model, and not its
     * low-detail one; null for a gun in none of them. TaCZ's own answer would be another for the same gun while a
     * screen is being drawn, before that and under the loading overlay, and by where on the screen it is; the two need
     * not be the same size (the DB-2's low-detail one has no long stock), so it would be fitted by one and drawn as
     * the other.
     */
    @Nullable
    static Boolean full() {
        return near ? Boolean.TRUE : inScreen() ? (Boolean) FULL_IN_SCREENS : null;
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

    /** By which a gun is measured that is on no stage; null when it is none of TaCZ's. */
    @Nullable
    private static String flat(ItemStack gun) {
        String mounted = mounted(gun);
        return mounted == null ? null : "flat " + mounted;
    }

    /**
     * Has the gun measured, once: it is drawn here, to catch its corners.
     *
     * @return whether that was done now
     */
    private static boolean measure(ItemStack gun, String key) {
        if (!EXTENTS.due(key, Util.getMillis())) {
            return false;
        }
        Caught caught = new Caught();
        Minecraft mc = Minecraft.getInstance();
        measuring = true;
        // TaCZ 1.2 draws into the buffers it is handed, 1.1.8 into the game's shared ones: catch both
        RenderBuffersAccess buffers = (RenderBuffersAccess) mc.renderBuffers();
        MultiBufferSource.BufferSource shared = buffers.taczspray$bufferSource();
        buffers.taczspray$setBufferSource(new Catcher(caught));
        RenderSystem.backupProjectionMatrix();
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        try {
            mc.getItemRenderer().renderStatic(gun, ItemDisplayContext.FIXED, LightTexture.FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY, new PoseStack(), type -> caught, mc.level, 0);
        } finally {
            measuring = false;
            buffers.taczspray$setBufferSource(shared);
            view.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.restoreProjectionMatrix();
        }
        TaczSpray.LOG.debug("Gun model {} measured for screens: {} vertices", key, caught.corners.count());
        GunExtent.Corners corners = caught.corners;
        boolean stage = near;
        EXTENTS.measure(key, () -> stage ? corners.extent(TIP, SWING) : corners.extent(), Util.getMillis());
        return true;
    }

    /** Stands in for the game's shared buffers while a gun is measured: every buffer is the one that catches corners. */
    private static final class Catcher extends MultiBufferSource.BufferSource {
        private final Caught caught;

        Catcher(Caught caught) {
            super(new BufferBuilder(256), Map.of());
            this.caught = caught;
        }

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            return caught;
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

    /** Takes in vertices for where they are, and nothing else of them. */
    private static final class Caught implements VertexConsumer {
        private final GunExtent.Corners corners = new GunExtent.Corners();

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            corners.add((float) x, (float) y, (float) z);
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
