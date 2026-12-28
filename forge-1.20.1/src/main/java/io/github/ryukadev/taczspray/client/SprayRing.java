package io.github.ryukadev.taczspray.client;

import com.mojang.blaze3d.systems.RenderSystem;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.item.PaintingItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;

/**
 * The ring around the crosshair while a {@link PaintingItem} is held in use ({@link UseRing}): told by the item what
 * the game does with it and by the server what came of it, and drawn over the crosshair. While there is none, a frame
 * costs one look at whether there is.
 *
 * <p>And once a use has run its time, use has to be let go of before the next begins: held on, the game would begin it
 * again at once, and what the server says of that would cover what it said of the one that worked. Nor does one begin
 * while it is not known what came of the last: from afar it would be one too many.
 *
 * <p>Render thread only; the item calls it on the client only, so a dedicated server never loads it.
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class SprayRing {
    public static final ResourceLocation PICTURE = TaczSpray.id("textures/gui/spray_ring.png");
    private static final int SHEET = UseRing.SIDE * UseRing.ACROSS;
    public static final String HOLD = "taczspray.message.hold";
    private static final Component WORD = Component.translatable(HOLD);
    /** From the middle of the window to the top of the word. */
    private static final int WORD_DOWN = 18;
    private static final int WORD_BACK = 0x70;
    /** The game's own text is drawn solid where it should be all but gone. */
    private static final int LEAST_ALPHA = 8;

    private static final UseRing RING = new UseRing();
    /** Whose use it is, and what is used where; the player is not kept from being forgotten with its world. */
    private static WeakReference<LocalPlayer> player = new WeakReference<>(null);
    private static int slot;
    private static Item item = Items.AIR;
    private static boolean locked;
    /** A use has begun that nobody holds. */
    private static boolean unheld;

    private SprayRing() {
    }

    /** A tick of an item in use: this many of so many were done before it. */
    public static void used(LivingEntity who, int done, int of) {
        Minecraft mc = Minecraft.getInstance();
        if (who != mc.player) {
            return;
        }
        if (player.get() != mc.player) {
            RING.forget();
            player = new WeakReference<>(mc.player);
        }
        if (!RING.holding()) {
            slot = mc.player.getInventory().selected;
            item = mc.player.getMainHandItem().getItem();
        }
        if (done == 0) {
            // under a screen only the server can have begun it: pressed again before what came of the last had arrived
            unheld = mc.screen != null;
        }
        RING.used(mc.gui.getGuiTicks(), done, of, mc.screen == null);
    }

    /** Let go of, with this many ticks left. */
    public static void released(LivingEntity who, int left) {
        Minecraft mc = Minecraft.getInstance();
        if (who == mc.player) {
            RING.released(mc.gui.getGuiTicks(), left);
        }
    }

    /** The time is up, says the server; not what came of it. */
    public static void timeUp(LivingEntity who) {
        Minecraft mc = Minecraft.getInstance();
        if (who == mc.player) {
            // a screen may have let go of the key for the player; it is looked at once that is closed
            locked = mc.screen != null || mc.options.keyUse.isDown();
            RING.timeUp(mc.gui.getGuiTicks());
        }
    }

    /** The use is over, after {@link #released} or {@link #timeUp} or by itself. */
    public static void stopped(LivingEntity who) {
        Minecraft mc = Minecraft.getInstance();
        if (who == mc.player) {
            RING.stopped(mc.gui.getGuiTicks(), mc.screen == null && inHand(mc.player), mc.options.keyUse.isDown());
        }
    }

    /** The server says whether anything was done with what was in this slot. */
    public static void answered(boolean worked, int of) {
        Minecraft mc = Minecraft.getInstance();
        boolean same = of == slot;
        // let go of and pressed again before it was known: that was meant for this one
        locked |= worked && same && (mc.screen != null || mc.options.keyUse.isDown());
        RING.answered(mc.gui.getGuiTicks(), worked, same);
    }

    private static boolean inHand(LocalPlayer p) {
        return p == player.get() && p.getInventory().selected == slot && p.getMainHandItem().is(item);
    }

    /** The ring as the frame just drawn has it, for a check of the game to read; null for none. */
    @Nullable
    public static Drawn drawn() {
        return RING.shows() ? new Drawn(RING.cell(), RING.alpha(), RING.strong(), RING.word()) : null;
    }

    /** What {@link UseRing} gives of the same names. */
    public record Drawn(int cell, float alpha, float strong, float word) {
    }

    @SubscribeEvent
    public static void pressed(InputEvent.InteractionKeyMappingTriggered event) {
        if (event.isUseItem() && (locked || RING.awaits(Minecraft.getInstance().gui.getGuiTicks()))
                && painting(Minecraft.getInstance().player)) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }

    /** Let go of between two ticks, and perhaps pressed again: the ticks would not see it. */
    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        if (locked && event.getAction() == GLFW.GLFW_RELEASE
                && Minecraft.getInstance().options.keyUse.matches(event.getKey(), event.getScanCode())) {
            letGo();
        }
    }

    @SubscribeEvent
    public static void mouse(InputEvent.MouseButton.Post event) {
        if (locked && event.getAction() == GLFW.GLFW_RELEASE
                && Minecraft.getInstance().options.keyUse.matchesMouse(event.getButton())) {
            letGo();
        }
    }

    private static void letGo() {
        locked &= Minecraft.getInstance().screen != null;
    }

    /**
     * Whether use was let go of, before the game looks at its keys. Not while a screen is open: one opening lets go of
     * every key, and closing takes up again those of the keyboard still down. And lets go of a use nobody holds, which
     * the game does not under a screen: it would run its time.
     */
    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (!locked && !unheld || event.phase != TickEvent.Phase.START) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (unheld) {
            unheld = false;
            if (mc.player != null && mc.player.getUseItem().getItem() instanceof PaintingItem) {
                mc.gameMode.releaseUsingItem(mc.player);
            }
        }
        if (locked && mc.screen == null && mc.getOverlay() == null && !mc.options.keyUse.isDown()) {
            locked = false;
        }
    }

    private static boolean painting(@Nullable LocalPlayer p) {
        return p != null && p.getMainHandItem().getItem() instanceof PaintingItem;
    }

    /** Over the crosshair, every frame. */
    static void draw(GuiGraphics g, float partial) {
        if (!RING.shows()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        // used up, it is no longer in hand while the ring says that it worked
        if (p == null || mc.screen != null
                || !(RING.settling() ? p == player.get() && p.getInventory().selected == slot : inHand(p))) {
            RING.gone();
            return;
        }
        double now = mc.gui.getGuiTicks() + partial;
        if (RING.broken() && !mc.options.keyUse.isDown()) {
            RING.letGo(now);
        }
        if (!RING.look(now)) {
            return;
        }
        int x = (g.guiWidth() - UseRing.SIDE) / 2;
        int y = (g.guiHeight() - UseRing.SIDE) / 2;
        float strong = RING.strong();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        ring(g, x, y, false, 1);
        ring(g, x, y, true, strong);
        g.setColor(1, 1, 1, 1);
        float word = RING.word();
        int alpha = (int) (255 * word);
        if (alpha >= LEAST_ALPHA) {
            int width = mc.font.width(WORD);
            int left = (g.guiWidth() - width) / 2;
            int top = (g.guiHeight() - 1) / 2 + WORD_DOWN;
            g.fill(left - 4, top - 3, left + width + 3, top + 10, (int) (WORD_BACK * word) << 24);
            g.drawString(mc.font, WORD, left, top, alpha << 24 | 0xFFFFFF);
        }
        // as the crosshair leaves it; the word's background turned it off
        RenderSystem.enableBlend();
    }

    private static void ring(GuiGraphics g, int x, int y, boolean strong, float share) {
        if (share > 0) {
            g.setColor(1, 1, 1, share * RING.alpha());
            g.blit(PICTURE, x, y, UseRing.across(RING.cell(), strong), UseRing.down(RING.cell(), strong),
                    UseRing.SIDE, UseRing.SIDE, SHEET, SHEET);
        }
    }
}
