package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.client.ComposeQueue.Rank;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * The painted guns the player carries, so that their textures are composed before they are drawn: as one comes into
 * the inventory, as it is taken in hand, and all of them (those at hand first) as the player joins or is another.
 * Looked at as each frame starts, by nothing but the stacks and the slot in hand, so that it does not matter how a gun
 * came there. A frame in which nothing changed compares references and does nothing else. All are asked for again when
 * textures are made for something else from now on: a shader pack turned on or off, glass drawn otherwise.
 *
 * <p>Each is asked for once: when its texture has gone again for want of room, it is not composed anew until the gun
 * is drawn, taken in hand, or another comes in its place. A full inventory would otherwise compose for ever. Render
 * thread only.
 */
final class Carried {
    private static final int OFFHAND = Inventory.INVENTORY_SIZE;
    private static final int SLOTS = OFFHAND + 1;
    /** How often the guns are read again whose stacks are the same: their finish may have been changed in place. */
    private static final int LOOK_EVERY_MS = 1000;

    private final ItemStack[] stacks = new ItemStack[SLOTS];
    private final Finish[] finishes = new Finish[SLOTS];
    /** What was asked for each; null while it is not known yet, or when there is nothing to ask for. */
    private final Composer.Key[] keys = new Composer.Key[SLOTS];
    /** Whether a slot's texture is still to be asked for: its finish is being read, or its region worked out. */
    private final boolean[] wanted = new boolean[SLOTS];
    private int anyWanted;
    @Nullable
    private Player player;
    private int inHand = -1;
    private long lookedAt;
    /** What they were asked for ({@link FinishTextures#drawnAs}). */
    private int drawnAs;

    /** As a frame starts, before anything is handed over to be composed. */
    void frame(FinishTextures textures, long now) {
        Player current = Minecraft.getInstance().player;
        if (current == null) {
            if (player != null) {
                forget();
            }
            return;
        }
        if (current != player) {
            // joined, respawned, another world: everything is new
            forget();
            player = current;
        }
        Inventory inventory = current.getInventory();
        boolean again = now - lookedAt >= LOOK_EVERY_MS;
        if (again) {
            lookedAt = now;
        }
        boolean moved = inventory.selected != inHand;
        int as = FinishTextures.drawnAs();
        if (as != drawnAs) {
            drawnAs = as;
            again(f -> true);
            moved = true;
        }
        Holder own = null;
        for (int i = 0; i < SLOTS; i++) {
            ItemStack stack = i == OFFHAND ? inventory.offhand.get(0) : inventory.items.get(i);
            if (stack == stacks[i] && !again) {
                continue;
            }
            stacks[i] = stack;
            if (own == null) {
                own = Holder.own(current.getUUID());
            }
            Finish finish = stack.isEmpty() ? null : FinishTextures.finishOf(stack, own);
            // the same gun handed back, as on firing, is no change
            if (!Objects.equals(finish, finishes[i])) {
                finishes[i] = finish;
                keys[i] = null;
                want(i, finish != null);
                moved = true;
            }
        }
        if (moved) {
            if (inventory.selected != inHand) {
                inHand = inventory.selected;
                // taken in hand: asked for though it was before, its texture may have gone since
                if (inHand >= 0 && inHand < SLOTS && finishes[inHand] != null) {
                    want(inHand, true);
                }
            }
            // what was wanted first a moment ago is no more than carried now, where it is
            textures.carrying(this);
        }
        if (anyWanted > 0) {
            for (int i = 0; i < SLOTS; i++) {
                if (wanted[i]) {
                    FinishTextures.Ahead ahead = textures.ahead(finishes[i], rank(i));
                    if (ahead.known()) {
                        keys[i] = ahead.key();
                        want(i, false);
                    }
                }
            }
        }
    }

    /** Tells what is asked for already where it is carried now. */
    void tell(ComposeQueue<Composer.Key> queue) {
        for (int i = 0; i < SLOTS; i++) {
            if (keys[i] != null) {
                queue.carryOn(keys[i], rank(i));
            }
        }
    }

    private Rank rank(int slot) {
        return slot == inHand || slot == OFFHAND ? Rank.HAND : Inventory.isHotbarSlot(slot) ? Rank.HOTBAR : Rank.PACK;
    }

    private void want(int slot, boolean want) {
        if (wanted[slot] != want) {
            wanted[slot] = want;
            anyWanted += want ? 1 : -1;
        }
    }

    /** The textures of these finishes were forgotten: asked for again. */
    void again(Predicate<Finish> which) {
        for (int i = 0; i < SLOTS; i++) {
            if (finishes[i] != null && which.test(finishes[i])) {
                keys[i] = null;
                want(i, true);
            }
        }
    }

    /** Whether this was the stack in the main hand at the last look. */
    boolean inHand(ItemStack stack) {
        return inHand >= 0 && inHand < SLOTS && stacks[inHand] == stack;
    }

    private void forget() {
        Arrays.fill(stacks, null);
        Arrays.fill(finishes, null);
        Arrays.fill(keys, null);
        Arrays.fill(wanted, false);
        anyWanted = 0;
        player = null;
        inHand = -1;
        lookedAt = 0;
    }
}
