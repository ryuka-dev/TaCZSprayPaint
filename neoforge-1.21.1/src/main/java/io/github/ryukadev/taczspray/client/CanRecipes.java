package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.item.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.crafting.RecipeHolder;

/**
 * Whether cans can be crafted in this world, told by what the recipes the server sent make: the owner's setting takes
 * effect only with the recipes, and a data pack may take the mod's own away or add others under any name.
 */
public final class CanRecipes {
    private CanRecipes() {
    }

    /**
     * Goes through every recipe: to be asked as a page is made, not each frame, and not as the catalog comes in, which
     * is before the recipes do.
     */
    public static boolean craftable() {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            return false;
        }
        for (RecipeHolder<?> recipe : level.getRecipeManager().getRecipes()) {
            try {
                if (recipe.value().getResultItem(level.registryAccess()).is(ModItems.SPRAY_CAN.get())) {
                    return true;
                }
            } catch (RuntimeException | LinkageError e) {
                // another mod's recipe that cannot say what it makes: not a can
            }
        }
        return false;
    }
}
