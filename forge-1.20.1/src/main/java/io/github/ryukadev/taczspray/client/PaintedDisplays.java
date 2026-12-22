package io.github.ryukadev.taczspray.client;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.block.entity.DisplayGunSlot;
import com.tacz.guns.block.entity.GunDisplayBlockEntity;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.config.client.RenderConfig;
import io.github.ryukadev.taczspray.TaczSpray;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.apache.commons.lang3.tuple.Pair;
import org.jetbrains.annotations.Nullable;

/**
 * Painted guns on TaCZ's gun pegboards and display cases (TaCZ 1.2.0 and later). TaCZ draws the guns on those from
 * cached meshes baked with each gun's own texture, which this mod's paint never reaches. The nearest painted ones
 * ({@link DisplayAdmission}, as many as the player's {@code painted_display_guns}) are left by TaCZ to be drawn the
 * regular way, as TaCZ draws them all with its cached meshes turned off: there they are painted as in an item frame.
 * The rest, and any whose texture is not composed yet, stay TaCZ's, drawn as they were.
 *
 * <p>TaCZ's own entry for such a slot is left as it is: TaCZ draws an entry only in a frame it asked to, so the gun is
 * not drawn twice, and when the gun goes back to TaCZ its mesh is there at once.
 *
 * <p>Only TaCZ's display blocks call this, through the mixin; the frames are counted by {@link DisplayFrames}, which
 * knows no TaCZ class. Render thread only.
 */
public final class PaintedDisplays {
    private static boolean failed;

    private PaintedDisplays() {
    }

    /**
     * Whether TaCZ is to leave this slot's gun to be drawn the regular way this frame: it is painted, among the
     * nearest, and its texture is ready. Never throws into TaCZ's drawing: on a failure the display blocks are left
     * to TaCZ until restart.
     *
     * @param centre where the block is drawn, when it is on something that moves (TaCZ's moving displays, NeoForge);
     *               null for a block drawn where it stands
     */
    public static boolean drawnRegularly(GunDisplayBlockEntity owner, int index, int overlay, @Nullable Vec3 centre) {
        if (!DisplayFrames.on() || failed || overlay != OverlayTexture.NO_OVERLAY) {
            return false;
        }
        try {
            if (!RenderConfig.DISPLAY_GUN_VBO.get()) {
                // TaCZ draws every gun the regular way itself
                return false;
            }
            Minecraft mc = Minecraft.getInstance();
            // as TaCZ: a block of another level (a preview of one, say) is TaCZ's to draw, and not counted
            if (owner.getBlockEntity().getLevel() != mc.level) {
                return false;
            }
            ItemStack stack = owner.getItem(index);
            // a gun on a display block is on nobody
            if (stack.isEmpty() || !GunTextures.paints(stack, Holder.NONE)) {
                return false;
            }
            Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
            // measured as TaCZ measures it to choose the model
            double distanceSq = centre == null ? owner.getBlockEntity().getBlockPos().distToCenterSqr(camera)
                    : centre.distanceToSqr(camera);
            DisplayGunSlot slot = owner.getDisplaySlot(index);
            long order = owner.getBlockEntity().getBlockPos().asLong() * 31 + index;
            return DisplayFrames.admission().draws(slot, distanceSq, order, () -> ready(stack, distanceSq));
        } catch (RuntimeException | LinkageError e) {
            // a LinkageError too: a TaCZ that kept tryRender but changed what is used here
            failed = true;
            TaczSpray.LOG.error("Painted guns on display blocks failed; they are drawn plain until restart", e);
            return false;
        }
    }

    /** Whether the texture the gun will be drawn with is ready, for the model TaCZ will draw at this distance. */
    private static boolean ready(ItemStack stack, double distanceSq) {
        // as TaCZ chooses (RenderDistance.inRenderHighPolyModelDistance): 0 is the low-detail model at any distance
        int range = RenderConfig.GUN_LOD_RENDER_DISTANCE.get();
        boolean beyond = range <= 0 || distanceSq >= (double) range * range;
        // TaCZ may not have loaded the gun's model yet, and asking it for the texture would make it, here and now
        Boolean named = GunTextures.readyByName(stack, Holder.NONE, beyond, distanceSq);
        GunDisplayInstance display = TimelessAPI.getGunDisplay(stack).orElse(null);
        if (display == null) {
            return false;
        }
        if (named != null) {
            // the regular way loads what is missing of the gun's models as it draws: left to it once they are there
            return named && display.getExternalModels().prepare();
        }
        Pair<BedrockGunModel, ResourceLocation> lod = display.getLodModel();
        boolean far = lod != null && beyond;
        return GunTextures.ready(stack, Holder.NONE, far ? lod.getRight() : display.getModelTexture(), far,
                distanceSq);
    }
}
