package io.github.ryukadev.taczspray;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import javax.annotation.Nullable;
import java.util.function.Supplier;

/**
 * What this mod keeps on items: a data component each for a gun's finish, its ten waiting to be picked, and a can's
 * label. Each holds the same compound the Forge 1.20.1 build keeps in the item's tag, read and written by the same
 * rules ({@code FinishTag}, {@code TenPull}, {@code CanLabel}), so a value that is not one this version reads is
 * treated as absent rather than failing the whole item.
 *
 * <p>A world from 1.20.1 opened on 1.21.1 has those compounds in {@code minecraft:custom_data} under the old tag
 * names (the game moves unknown tag entries there). They are read from there while the component is absent, and
 * dropped from there when the component is written or removed, or when {@link Kind#migrate} moves them.
 */
public final class ItemData {
    private static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, TaczSpray.MOD_ID);

    public static final Kind FINISH = new Kind(component("finish"), "TaczSprayFinish");
    public static final Kind TEN_PULL = new Kind(component("ten_pull"), "TaczSprayTenPull");
    public static final Kind CAN = new Kind(component("can"), "TaczSprayCan");

    private ItemData() {
    }

    public static void register(IEventBus modBus) {
        COMPONENTS.register(modBus);
    }

    private static DeferredHolder<DataComponentType<?>, DataComponentType<CompoundTag>> component(String name) {
        return COMPONENTS.registerComponentType(name,
                b -> b.persistent(CompoundTag.CODEC).networkSynchronized(ByteBufCodecs.COMPOUND_TAG));
    }

    /**
     * One kind of data: its component, and the tag name it had on 1.20.1.
     *
     * <p>The compounds handed out are copies: a stack's copies share its component values, so changing a stored one
     * would change every copy (and hide the change from slot syncing).
     */
    public record Kind(Supplier<DataComponentType<CompoundTag>> type, String legacyKey) {
        /** Whether the item carries this data at all, readable or not. */
        public boolean present(ItemStack stack) {
            if (stack.has(type.get())) {
                return true;
            }
            CustomData legacy = stack.get(DataComponents.CUSTOM_DATA);
            return legacy != null && legacy.contains(legacyKey);
        }

        /** The compound, or null when there is none (or, from an old world, the entry is not a compound). */
        @Nullable
        public CompoundTag get(ItemStack stack) {
            CompoundTag t = stack.get(type.get());
            if (t != null) {
                return t.copy();
            }
            return legacy(stack);
        }

        /**
         * Moves data carried over from 1.20.1 into the component, so that the item stacks with ones made since. An old
         * entry that is not a compound is left where it is (it reads as damaged either way).
         */
        public void migrate(ItemStack stack) {
            if (!stack.has(type.get())) {
                CompoundTag old = legacy(stack);
                if (old != null) {
                    set(stack, old);
                }
            }
        }

        /**
         * The component as the item holds it, not a copy: only to read values from, for a diagnostic that must not
         * allocate. Null when it is absent, also when the item still carries the entry from 1.20.1.
         */
        @Nullable
        public CompoundTag peek(ItemStack stack) {
            return stack.get(type.get());
        }

        /** The 1.20.1 entry alone (not a copy of everything else in custom_data), or null. */
        @Nullable
        private CompoundTag legacy(ItemStack stack) {
            CustomData legacy = stack.get(DataComponents.CUSTOM_DATA);
            if (legacy == null || !legacy.contains(legacyKey)) {
                return null;
            }
            return legacy.read(CompoundTag.CODEC.fieldOf(legacyKey)).result().orElse(null);
        }

        public void set(ItemStack stack, CompoundTag value) {
            stack.set(type.get(), value);
            dropLegacy(stack);
        }

        public void remove(ItemStack stack) {
            stack.remove(type.get());
            dropLegacy(stack);
        }

        private void dropLegacy(ItemStack stack) {
            CustomData legacy = stack.get(DataComponents.CUSTOM_DATA);
            if (legacy != null && legacy.contains(legacyKey)) {
                CustomData.update(DataComponents.CUSTOM_DATA, stack, t -> t.remove(legacyKey));
            }
        }
    }
}
