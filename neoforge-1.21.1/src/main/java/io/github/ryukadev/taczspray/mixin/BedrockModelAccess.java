package io.github.ryukadev.taczspray.mixin;

import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.ModelRendererWrapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.HashMap;
import java.util.List;

/**
 * A TaCZ model's parts, as every supported TaCZ release keeps them: the ones it draws, which the others hang on, and
 * all of them by name. Read by {@code client.GunExtras} to draw a gun's glass and to find the bone an item inside it
 * moves with.
 */
@Mixin(value = BedrockModel.class, remap = false)
public interface BedrockModelAccess {
    @Accessor("shouldRender")
    List<BedrockPart> taczspray$shouldRender();

    @Accessor("modelMap")
    HashMap<String, ModelRendererWrapper> taczspray$modelMap();
}
