package io.github.ryukadev.taczspray.item;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.ryukadev.taczspray.Settings;
import io.github.ryukadev.taczspray.WorldMode;
import net.neoforged.neoforge.common.conditions.ICondition;

/**
 * {@code {"type": "taczspray:craftable", "item": "spray_can"}} in a recipe's {@code neoforge:conditions}: the recipe
 * loads only while the server owner's settings let that item be crafted in this world's mode. Checked whenever the
 * recipes load (start, {@code /reload}); see {@link Settings#craftable} for the first load, before the mode is known.
 */
public record CraftableCondition(String item) implements ICondition {
    public static final MapCodec<CraftableCondition> CODEC = RecordCodecBuilder.mapCodec(
            b -> b.group(Codec.STRING.fieldOf("item").forGetter(CraftableCondition::item))
                    .apply(b, CraftableCondition::new));

    @Override
    public boolean test(IContext context) {
        return Settings.craftable(item, WorldMode.known());
    }

    @Override
    public MapCodec<? extends ICondition> codec() {
        return CODEC;
    }
}
