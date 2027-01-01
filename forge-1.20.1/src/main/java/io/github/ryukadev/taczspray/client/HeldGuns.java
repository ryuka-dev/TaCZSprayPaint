package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.PlayerSettings;
import io.github.ryukadev.taczspray.TaczSpray;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

/**
 * For whom a gun drawn on a living thing is drawn ({@link Holder}). The game draws a living thing's held items, and
 * TaCZ the guns on its back, inside that thing's own drawing ({@code LivingEntityRenderer.render}, entered and left
 * here by the mixin); every living thing is noted, so that one drawn inside another's drawing is not taken for it.
 *
 * <p>A gun begins to be drawn on the innermost thing being drawn, unless it is drawn inside another gun (an item in a
 * gun is on nobody). This client's own player is {@link Holder.Hands#OWN}, anything else {@link Holder.Hands#OTHER}.
 * A player's choices apply to a gun only when it is known to be theirs: the very stack in their inventory, or failing
 * that one equal to what is in their hands (for a mod that draws a copy). Otherwise the gun is still on them, and
 * counted as such, but drawn as nobody chose. A mob has no choices.
 *
 * <p>Guns on others are drawn with their finish only for the nearest the player allows ({@code painted_held_guns};
 * {@link DisplayAdmission}, kept apart from the display blocks' own), counted gun by gun: each place a gun can be on a
 * thing (main hand, off hand, a hotbar slot, an armour slot, anywhere else) is a slot of this mod's own, kept as long
 * as the thing is. Not keyed by the stack: another player's stack is replaced each time they fire. Its own player's
 * guns are never counted. Render thread only.
 */
public final class HeldGuns {
    private static final int MAIN = 0;
    private static final int OFF = 1;
    private static final int HOTBAR = 2;
    private static final int ARMOR = 11;
    /** A player's own stack, in their inventory beyond the hotbar. */
    private static final int INVENTORY = 15;
    /** On them, but not known to be theirs (or on a mob, not in its equipment). */
    private static final int ELSEWHERE = 16;
    private static final int SLOTS = 17;
    private static final EquipmentSlot[] EQUIPMENT = EquipmentSlot.values();
    private static final BooleanSupplier ALWAYS = () -> true;

    private static final HolderScopes<LivingEntity> scopes = new HolderScopes<>();
    /** How deep {@link #scopes} was as each entity being drawn now began, innermost last ({@link #beginEntity}). */
    private static final int[] marks = new int[HolderScopes.DEEPEST];
    private static int marked;
    /** The entities being drawn now, as {@link #marks}: how far the outermost is orders what is composed first. */
    private static final Entity[] drawnNow = new Entity[HolderScopes.DEEPEST];
    private static final DisplayAdmission<Object> admission = new DisplayAdmission<>();
    /**
     * Each thing's slots, while it is there. Entities are equal by their id: one that takes the id of another gone
     * may be given its slots, which only places it where that one was in the order.
     */
    private static final Map<LivingEntity, Object[]> slots = new WeakHashMap<>();
    private static boolean on;
    private static boolean failed;
    private static boolean warnedDeep;
    /** Development: how many frames began with a thing or a gun left being drawn. */
    private static long leftAtFrameStart;

    /** The gun asked about last: on whom and where, for {@link #ADMITS}. */
    @Nullable
    private static LivingEntity seatOn;
    private static int seatSlot = ELSEWHERE;
    @Nullable
    private static ItemDisplayContext seatContext;
    private static final BooleanSupplier ADMITS = HeldGuns::admits;

    private HeldGuns() {
    }

    /** A living thing begins to be drawn. Never throws into the game's drawing. */
    public static void enter(LivingEntity thing) {
        if (scopes.enter(thing) && !warnedDeep) {
            warnedDeep = true;
            TaczSpray.LOG.warn("Living things were left being drawn more than {} deep (a drawing that threw?); "
                    + "they were dropped", HolderScopes.DEEPEST);
        }
    }

    /** A living thing is done being drawn. */
    public static void exit(LivingEntity thing) {
        scopes.exit(thing);
    }

    /**
     * Any entity begins to be drawn ({@code EntityRenderDispatcher.render}). With {@link #endEntity}, it bounds what
     * is entered inside it: a living thing whose drawing someone else cut short at its start (its end never reached)
     * is left as the entity's drawing ends, not carried on to what is drawn after it. Never throws.
     */
    public static void beginEntity(Entity entity) {
        if (marked == marks.length) {
            // ends that never came: forget them, the frame's start would anyway
            marked = 0;
        }
        drawnNow[marked] = entity;
        marks[marked++] = scopes.depth();
    }

    /** That entity is done being drawn: back to the living things being drawn as it began. */
    public static void endEntity() {
        if (marked > 0) {
            scopes.truncate(marks[--marked]);
            drawnNow[marked] = null;
        }
    }

    /** How far the entity being drawn now is from the camera, squared; 0 when none is. */
    static double distanceSq() {
        Entity entity = marked > 0 ? drawnNow[0] : null;
        return entity == null ? 0
                : entity.position().distanceToSqr(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
    }

    /**
     * Whether the gun being drawn now is in the hands of what it is on; so is one whose place there is not known, on
     * what is no player.
     */
    static boolean seatInHand() {
        return seatSlot == MAIN || seatSlot == OFF || seatSlot == ELSEWHERE && !(seatOn instanceof Player);
    }

    /**
     * As a frame starts, before anything is drawn: whatever was left being drawn (a drawing that threw) is not, and
     * the guns on others to be drawn with their finish are chosen by the last frame's order.
     */
    public static void frame() {
        marked = 0;
        Arrays.fill(drawnNow, null);
        boolean left = scopes.settle();
        left |= GunTextures.settle();
        if (left) {
            leftAtFrameStart++;
        }
        seatOn = null;
        int limit = PlayerSettings.paintedHeldGuns();
        on = limit > 0;
        if (on) {
            admission.frame(limit);
        }
    }

    /** Between ticks: as at a frame's start, nothing is being drawn. */
    public static void settle() {
        marked = 0;
        Arrays.fill(drawnNow, null);
        scopes.settle();
    }

    /** TaCZ begins to draw a gun the way items are drawn ({@code renderByItem}): enters it for whom it is drawn. */
    public static void enterGun(ItemStack gun, ItemDisplayContext context) {
        seatOn = null;
        seatSlot = ELSEWHERE;
        seatContext = context;
        Holder holder = Holder.NONE;
        BooleanSupplier admitted = null;
        LivingEntity drawnOn = null;
        // TaCZ draws nothing of the model in these: no texture is asked for, so nobody is worked out
        if (context != ItemDisplayContext.FIRST_PERSON_LEFT_HAND && context != ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                && context != ItemDisplayContext.THIRD_PERSON_LEFT_HAND && context != ItemDisplayContext.GUI
                && !failed && !GunTextures.drawingAny()) {
            try {
                LivingEntity thing = scopes.top();
                if (thing != null) {
                    drawnOn = thing;
                    holder = seat(thing, gun);
                    if (holder.hands() == Holder.Hands.OTHER) {
                        admitted = ADMITS;
                    }
                }
            } catch (RuntimeException | LinkageError e) {
                holder = Holder.NONE;
                admitted = null;
                drawnOn = null;
                fail(e);
            }
        }
        GunTextures.enter(gun, holder, admitted, drawnOn);
    }

    private static void fail(Throwable e) {
        failed = true;
        TaczSpray.LOG.error("Telling on whom a gun is drawn failed; until restart guns are drawn as on nobody", e);
    }

    /**
     * For whom a gun on this living thing is drawn: as {@link #enterGun} works it out for a gun drawn on it (the same
     * answer, for asking ahead). Notes nothing.
     */
    public static Holder holderOf(LivingEntity thing, ItemStack gun) {
        Holder.Hands hands = thing == Minecraft.getInstance().player ? Holder.Hands.OWN : Holder.Hands.OTHER;
        return new Holder(hands, thing instanceof Player player && playerSlot(player, gun) >= 0 ? player.getUUID()
                : null);
    }

    /** {@link #holderOf}, noting where on the thing the gun is, for the next {@link #ADMITS}. */
    private static Holder seat(LivingEntity thing, ItemStack gun) {
        seatOn = thing;
        Holder.Hands hands = thing == Minecraft.getInstance().player ? Holder.Hands.OWN : Holder.Hands.OTHER;
        if (thing instanceof Player player) {
            int slot = playerSlot(player, gun);
            seatSlot = slot < 0 ? ELSEWHERE : slot;
            return new Holder(hands, slot < 0 ? null : player.getUUID());
        }
        seatSlot = ELSEWHERE;
        for (EquipmentSlot e : EQUIPMENT) {
            if (thing.getItemBySlot(e) == gun) {
                seatSlot = equipmentSlot(e);
                break;
            }
        }
        // a mob, an armour stand: on it, nobody's choices
        return new Holder(hands, null);
    }

    /** Where this very stack is in the player's inventory, or one equal to it in their hands; -1 when neither. */
    private static int playerSlot(Player player, ItemStack gun) {
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.items.size(); i++) {
            if (inv.items.get(i) == gun) {
                return i == inv.selected ? MAIN : i < Inventory.getSelectionSize() ? HOTBAR + i : INVENTORY;
            }
        }
        for (int i = 0; i < inv.offhand.size(); i++) {
            if (inv.offhand.get(i) == gun) {
                return OFF;
            }
        }
        for (int i = 0; i < inv.armor.size() && i < 4; i++) {
            if (inv.armor.get(i) == gun) {
                return ARMOR + i;
            }
        }
        // drawn from a copy: only the hands are matched by what the stack is
        if (ItemStack.matches(gun, player.getMainHandItem())) {
            return MAIN;
        }
        if (ItemStack.matches(gun, player.getOffhandItem())) {
            return OFF;
        }
        return -1;
    }

    private static int equipmentSlot(EquipmentSlot e) {
        return switch (e) {
            case MAINHAND -> MAIN;
            case OFFHAND -> OFF;
            case FEET -> ARMOR;
            case LEGS -> ARMOR + 1;
            case CHEST -> ARMOR + 2;
            case HEAD -> ARMOR + 3;
            default -> ELSEWHERE;
        };
    }

    /**
     * Whether the gun asked about last ({@link #seat}) is among the nearest drawn with their finish this frame. Asked
     * from inside the drawing: never throws; on a failure it is not, and from then on guns are on nobody.
     */
    private static boolean admits() {
        LivingEntity thing = seatOn;
        if (!on || thing == null || failed) {
            return false;
        }
        try {
            Object slot = slots.computeIfAbsent(thing, t -> {
                Object[] made = new Object[SLOTS];
                for (int i = 0; i < SLOTS; i++) {
                    made[i] = new Object();
                }
                return made;
            })[seatSlot];
            Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double distanceSq = thing.position().distanceToSqr(camera);
            long order = (long) thing.getId() * SLOTS + seatSlot;
            return admission.draws(slot, distanceSq, order, ALWAYS);
        } catch (RuntimeException | LinkageError e) {
            fail(e);
            return false;
        }
    }

    /** How many guns on others the last frame drew with their finish. For a diagnostic. */
    public static int drawnLastFrame() {
        return admission.drawnLast();
    }

    /** Development: how many frames began with something left being drawn. */
    public static long leftAtFrameStart() {
        return leftAtFrameStart;
    }

    /** Development: what the gun asked about last is on, and where: the slot's number ({@link #SLOTS} places). */
    @Nullable
    public static LivingEntity seatOn() {
        return seatOn;
    }

    public static int seatSlot() {
        return seatSlot;
    }

    /** Development: the way TaCZ was asked to draw the gun entered last ({@link #enterGun}). */
    @Nullable
    public static ItemDisplayContext seatContext() {
        return seatContext;
    }

    /** Development: a slot's name. */
    public static String slotName(int slot) {
        return slot == MAIN ? "main" : slot == OFF ? "off" : slot >= HOTBAR && slot < ARMOR ? "hotbar" + (slot - HOTBAR)
                : slot >= ARMOR && slot < INVENTORY ? "armor" + (slot - ARMOR) : slot == INVENTORY ? "inventory"
                : "elsewhere";
    }
}
