package io.github.ryukadev.taczspray;

import net.minecraft.advancements.Advancement;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * Which of the mod's recipes the running world has: those its mode lets be crafted, whether they come from the mod or
 * from a data pack that writes over them without our condition. And the recipe book: each recipe has an advancement,
 * done once a player has a gun or the recipe's materials, that shows it there.
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID)
public final class CraftingRecipes {
    /** The recipes, each with an advancement of its name in {@code recipes/tools/}. */
    static final List<String> NAMES = List.of("spray_can", "spray_case", "paint_remover");

    private CraftingRecipes() {
    }

    /**
     * Takes out the recipes a world of {@code mode} does not let be crafted. By name: one a data pack writes over
     * ours has no condition, and goes all the same. An owner's own recipe for unlock mode has an id of its own.
     */
    static void dropUncraftable(RecipeManager recipes, Mode mode) {
        List<Recipe<?>> kept = new ArrayList<>();
        List<ResourceLocation> dropped = new ArrayList<>();
        for (Recipe<?> recipe : recipes.getRecipes()) {
            ResourceLocation id = recipe.getId();
            if (id.getNamespace().equals(TaczSpray.MOD_ID) && NAMES.contains(id.getPath())
                    && !Settings.craftable(id.getPath(), mode)) {
                dropped.add(id);
            } else {
                kept.add(recipe);
            }
        }
        if (!dropped.isEmpty()) {
            recipes.replaceRecipes(kept);
            TaczSpray.LOG.info("Not craftable in {} mode: {}", mode.key(), dropped);
        }
    }

    /**
     * {@code /reload}: listeners an event adds run after the recipes have loaded. The first load has no mode yet, and
     * {@link WorldMode} takes the recipes out as soon as it does.
     */
    @SubscribeEvent
    public static void register(AddReloadListenerEvent event) {
        RecipeManager recipes = event.getServerResources().getRecipeManager();
        event.addListener((ResourceManagerReloadListener) manager -> {
            Mode mode = WorldMode.known();
            if (mode != null) {
                dropUncraftable(recipes, mode);
            }
        });
    }

    @SubscribeEvent
    public static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            show(player);
        }
    }

    /** Everyone on, after {@code /reload}; someone joining is told of above, once they are in. */
    @SubscribeEvent
    public static void reloaded(OnDatapackSyncEvent event) {
        if (event.getPlayer() == null) {
            event.getPlayerList().getPlayers().forEach(CraftingRecipes::show);
        }
    }

    /**
     * Puts the recipes whose advancement is done in the player's recipe book. An advancement done while its recipe is
     * not there gives nothing, and is not done again: cans that become craftable later would never show.
     */
    private static void show(ServerPlayer player) {
        MinecraftServer server = player.server;
        for (String name : NAMES) {
            Advancement advancement = server.getAdvancements().getAdvancement(TaczSpray.id("recipes/tools/" + name));
            if (advancement != null && player.getAdvancements().getOrStartProgress(advancement).isDone()) {
                server.getRecipeManager().byKey(TaczSpray.id(name)).ifPresent(r -> player.awardRecipes(List.of(r)));
            }
        }
    }
}
