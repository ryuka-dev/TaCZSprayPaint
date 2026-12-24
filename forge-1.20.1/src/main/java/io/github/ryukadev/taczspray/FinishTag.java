package io.github.ryukadev.taczspray;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/** Where a gun keeps its {@link Finish}: a compound under {@link #TAG} in the gun's own tag. */
public final class FinishTag {
    public static final String TAG = "TaczSprayFinish";

    private FinishTag() {
    }

    /** The gun's finish, or null when it has none or the tag is not one this version reads. */
    @Nullable
    public static Finish of(ItemStack gun) {
        CompoundTag tag = gun.getTag();
        return tag == null || !tag.contains(TAG, Tag.TAG_COMPOUND) ? null : fromTag(tag.getCompound(TAG));
    }

    /**
     * The compound itself the gun's finish is in, not a copy: only to tell by it whether it is the one read before.
     * Null when there is none.
     */
    @Nullable
    public static CompoundTag peek(ItemStack gun) {
        CompoundTag tag = gun.getTag();
        return tag != null && tag.get(TAG) instanceof CompoundTag finish ? finish : null;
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
        gun.getOrCreateTag().put(TAG, toTag(f));
    }

    /** Takes the finish off; the gun is exactly as it was before it was sprayed. */
    public static void remove(ItemStack gun) {
        CompoundTag tag = gun.getTag();
        if (tag != null) {
            tag.remove(TAG);
        }
    }
}
