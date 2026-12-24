package io.github.ryukadev.taczspray;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/** Where a gun keeps its {@link Finish}: the {@code taczspray:finish} component ({@link ItemData#FINISH}). */
public final class FinishTag {
    private FinishTag() {
    }

    /** The gun's finish, or null when it has none or it is not one this version reads. */
    @Nullable
    public static Finish of(ItemStack gun) {
        CompoundTag t = ItemData.FINISH.get(gun);
        return t == null ? null : fromTag(t);
    }

    /**
     * The compound itself the gun's finish is in, not a copy: only to tell by it whether it is the one read before.
     * Null when there is none, also while it is still where 1.20.1 had it.
     */
    @Nullable
    public static CompoundTag peek(ItemStack gun) {
        return ItemData.FINISH.peek(gun);
    }

    /** A finish as {@link #toTag} wrote it, or null when it is not one this version reads. */
    @Nullable
    public static Finish fromTag(CompoundTag t) {
        if (t.getInt("v") != Finish.VERSION) {
            return null;
        }
        try {
            return new Finish(t.getString("id"), t.getString("look"), t.getInt("grade"), t.getInt("band"),
                    t.getDouble("wear"), t.getInt("pattern_no"), t.getInt("wear_no"));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static CompoundTag toTag(Finish f) {
        CompoundTag t = new CompoundTag();
        t.putInt("v", Finish.VERSION);
        t.putString("id", f.id());
        t.putString("look", f.look());
        t.putInt("grade", f.grade());
        t.putInt("band", f.band());
        t.putDouble("wear", f.wear());
        t.putInt("pattern_no", f.patternNo());
        t.putInt("wear_no", f.wearNo());
        return t;
    }

    public static void write(Finish f, ItemStack gun) {
        ItemData.FINISH.set(gun, toTag(f));
    }

    /** Takes the finish off; the gun is exactly as it was before it was sprayed. */
    public static void remove(ItemStack gun) {
        ItemData.FINISH.remove(gun);
    }
}
