package io.github.ryukadev.taczspray.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.PaintableGuns;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.compat.IrisPbr;
import io.github.ryukadev.taczspray.item.CanLabel;
import io.github.ryukadev.taczspray.item.ModItems;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.item.Item;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

@EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class ClientSetup {
    private ClientSetup() {
    }

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        GunTextures.setSource(FinishTextures.instance());
        event.enqueueWork(IrisPbr::registerIfPresent);
        // a can or case for a series or one finish has its own icon (the overrides in models/item/)
        event.enqueueWork(() -> {
            for (var item : new Item[]{ModItems.SPRAY_CAN.get(), ModItems.SPRAY_CASE.get()}) {
                ItemProperties.register(item, TaczSpray.id("labelled"), (stack, level, entity, seed) -> CanLabel.of(stack)
                        .map(l -> l.series() != null || l.look() != null ? 1f : 0f).orElse(0f));
            }
        });
    }

    @SubscribeEvent
    public static void keys(RegisterKeyMappingsEvent event) {
        event.register(FinishesKey.KEY);
    }

    @SubscribeEvent
    public static void overlays(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.CROSSHAIR, TaczSpray.id("spray_ring"), (g, delta) ->
                SprayRing.draw(g, delta.getGameTimeDeltaPartialTick(true)));
    }

    @SubscribeEvent
    public static void tooltipParts(RegisterClientTooltipComponentFactoriesEvent event) {
        event.register(WearBar.Tooltip.class, WearBar.Line::new);
    }

    @SubscribeEvent
    public static void reloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(FinishTextures.instance());
        event.registerReloadListener((ResourceManagerReloadListener) ClientSetup::readPaintableGuns);
    }

    private static void readPaintableGuns(ResourceManager manager) {
        Set<String> guns = new HashSet<>();
        Optional<Resource> resource = manager.getResource(TaczSpray.id("finishes/guns.json"));
        if (resource.isPresent()) {
            try (InputStream in = resource.get().open()) {
                for (JsonElement e : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                        .getAsJsonArray()) {
                    guns.add(e.getAsString());
                }
            } catch (Exception e) {
                TaczSpray.LOG.error("Could not read the list of guns that have finishes", e);
            }
        }
        PaintableGuns.setClient(guns);
        GunModel.forget();
        ScreenFacts.reloaded();
    }
}
