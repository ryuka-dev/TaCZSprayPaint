package io.github.ryukadev.taczspray.client;

import com.mojang.blaze3d.systems.RenderSystem;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.Icon;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import org.lwjgl.opengl.GL11;

import javax.annotation.Nullable;

/**
 * What stands for a finish in a cell where finishes are drawn from, the reveal's reel and a case's ten: the icon its
 * author gave it; without one, a finish painted by hand is shown by its gun, drawn there and then, since its picture
 * is the gun's unfolded skin and says nothing laid flat; and a pattern is shown by its pattern, as it always was.
 *
 * @param icon     the finish's icon; or null
 * @param frames   the icon's frames as textures; null without an icon
 * @param pattern  the finish's pattern as one texture, which is also what is drawn when the gun cannot be
 * @param drawsGun whether the gun itself stands for it
 */
public record Preview(@Nullable Icon icon, @Nullable ResourceLocation[] frames, ResourceLocation pattern,
                      boolean drawsGun) {
    /** Behind an icon's clear places and around a gun. */
    private static final int BACK = 0xFF1B1B1F;
    /** How far a gun leans across its cell, the way the game's tools lie across their icons. */
    private static final float LEAN = 38f;
    /**
     * How much larger than its cell the box a gun is fitted to is: a leaned gun is fitted by the corners of the box
     * around it, where a gun has nothing, so it may be drawn somewhat larger than that allows.
     */
    private static final float ROOM = 1.15f;

    /**
     * Draws it as a square, over which the screen goes on drawing as over any flat picture: a gun is drawn in front
     * of the screen's flat things, and what depth it left in its cell is cleared again.
     *
     * @param gun the gun carrying this finish, for one that is shown by its gun; or empty
     */
    void draw(GuiGraphics g, ItemStack gun, int x, int y, int size) {
        if (icon != null && frames != null) {
            g.fill(x, y, x + size, y + size, BACK);
            RenderSystem.enableBlend();
            g.blit(frames[icon.frameAt(Util.getMillis())], x, y, size, size, 0, 0, 1, 1, 1, 1);
            return;
        }
        if (drawsGun && !gun.isEmpty()) {
            g.fill(x, y, x + size, y + size, BACK);
            g.enableScissor(x, y, x + size, y + size);
            boolean drawn = GunModel.draw(g, gun, x + size / 2f, y + size / 2f, size * ROOM, size * ROOM, 0, LEAN);
            // only the cell's, the scissor seeing to that: a name, a bar or a panel drawn over the cell after this
            // is then not behind the gun
            g.flush();
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            g.disableScissor();
            if (drawn) {
                return;
            }
        }
        // the whole tile, whatever its size, nearest-neighbour as the game draws its textures
        g.blit(pattern, x, y, size, size, 0, 0, 1, 1, 1, 1);
    }

    /** The gun as it would carry a finish fresh from the can, for a cell that shows a finish no gun carries yet. */
    static ItemStack carrying(ItemStack gun, String id, String look, int grade) {
        ItemStack copy = gun.copy();
        FinishTag.write(new Finish(id, look, grade, 1, 0, 0, 0), copy);
        return copy;
    }
}
