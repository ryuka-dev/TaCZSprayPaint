package io.github.ryukadev.taczspray.item;

import com.mojang.serialization.MapCodec;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.TenPull;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class ModItems {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(TaczSpray.MOD_ID);
    private static final DeferredRegister<MapCodec<? extends ICondition>> CONDITIONS =
            DeferredRegister.create(NeoForgeRegistries.Keys.CONDITION_CODECS, TaczSpray.MOD_ID);

    public static final DeferredItem<Item> SPRAY_CAN =
            ITEMS.register("spray_can", () -> new SprayCanItem(new Item.Properties(), 1));
    /** Ten finishes at once, one to keep. */
    public static final DeferredItem<Item> SPRAY_CASE =
            ITEMS.register("spray_case", () -> new SprayCanItem(new Item.Properties(), TenPull.SIZE));
    public static final DeferredItem<Item> PAINT_REMOVER =
            ITEMS.register("paint_remover", () -> new PaintRemoverItem(new Item.Properties()));

    static {
        CONDITIONS.register("craftable", () -> CraftableCondition.CODEC);
    }

    private ModItems() {
    }

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        CONDITIONS.register(modBus);
        modBus.addListener(ModItems::creativeTab);
    }

    private static void creativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(SPRAY_CAN);
            event.accept(SPRAY_CASE);
            event.accept(PAINT_REMOVER);
        }
    }
}
