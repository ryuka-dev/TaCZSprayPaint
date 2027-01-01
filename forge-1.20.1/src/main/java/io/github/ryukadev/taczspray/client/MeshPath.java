package io.github.ryukadev.taczspray.client;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.resource.GunDisplayInstance;
import io.github.ryukadev.taczspray.TaczSpray;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.apache.commons.lang3.tuple.Pair;

/**
 * Guns TaCZ 1.2.0 would draw from its cached meshes (third person, on the ground, in an item frame). A mesh carries
 * the texture it was built with and is shared by every gun of its kind, so a gun drawn with its paint leaves that path
 * and is drawn the regular way, where the texture hooks give it its paint. It does so only once its texture is ready:
 * until then, and when it is beyond the player's limit of guns on others, it stays, drawn as it is, and everything
 * TaCZ reads of its display meanwhile is TaCZ's own ({@link GunTextures#intoMesh}). Guns in this mod's screens always
 * leave it. Only the mixin on TaCZ's cached-mesh path calls this, so nothing here loads on TaCZ releases without it.
 * Never throws into TaCZ's drawing: on a failure the gun stays, as it is. Render thread only.
 */
public final class MeshPath {
    private static boolean failed;

    private MeshPath() {
    }

    /**
     * TaCZ's cached-mesh path is about to draw {@code gun}: whether it is to leave it, to be drawn the regular way.
     *
     * @param outsideFullDetail what TaCZ passes on: whether the gun is beyond the distance its full model is drawn at
     */
    public static boolean leaves(ItemStack gun, boolean outsideFullDetail) {
        try {
            switch (GunTextures.meshCase(gun, GunModel.inScreen())) {
                case LEAVE:
                    GunTextures.leftMesh();
                    return true;
                case KEEP:
                    GunTextures.intoMesh(false);
                    return false;
                default:
                    break;
            }
            if (!failed && ready(gun, outsideFullDetail)) {
                GunTextures.leftMesh();
                return true;
            }
        } catch (RuntimeException | LinkageError e) {
            failed = true;
            TaczSpray.LOG.error("Choosing between TaCZ's cached meshes and the regular way failed; until restart guns "
                    + "it would draw are drawn plain there", e);
        }
        GunTextures.intoMesh(true);
        return false;
    }

    /** TaCZ's cached-mesh path is done with the gun being drawn now. */
    public static void done() {
        GunTextures.outOfMesh();
    }

    /** Whether the texture of the model TaCZ's regular path would draw is ready, composing it if it may be. */
    private static boolean ready(ItemStack gun, boolean outsideFullDetail) {
        // TaCZ may not have loaded the gun's model yet, and asking it for the texture would make it, here and now
        Boolean named = GunTextures.readyByName(outsideFullDetail);
        GunDisplayInstance display = TimelessAPI.getGunDisplay(gun).orElse(null);
        if (display == null) {
            return false;
        }
        if (named != null) {
            // the regular way loads what is missing of the gun's models as it draws: left to it once they are there
            return named && display.getExternalModels().prepare();
        }
        // as TaCZ's regular path chooses, reading the display's own textures
        boolean far;
        ResourceLocation original;
        boolean before = GunTextures.beginReadingOwn();
        try {
            Pair<BedrockGunModel, ResourceLocation> lod = display.getLodModel();
            far = lod != null && outsideFullDetail;
            original = far ? lod.getRight() : display.getModelTexture();
        } finally {
            GunTextures.endReadingOwn(before);
        }
        return GunTextures.readyAsDrawn(original, far);
    }
}
