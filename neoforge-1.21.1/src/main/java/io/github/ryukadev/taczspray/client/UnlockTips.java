package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.client.ui.Facts;
import io.github.ryukadev.taczspray.client.ui.Op;
import io.github.ryukadev.taczspray.client.ui.Texts;
import io.github.ryukadev.taczspray.client.ui.Tips;
import io.github.ryukadev.taczspray.client.ui.Wrap;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * What a gun's and a can's tooltip say in unlock mode ({@link Tips}), under the item's name. The game asks for them
 * each frame, so the last are kept for as long as nothing they say can differ.
 */
public final class UnlockTips {
    /** What lines were last made of, and they. */
    private record Kept(Facts facts, Object of, List<Component> lines) {
    }

    private record Gun(String gun, @Nullable String painted, boolean ready) {
    }

    @Nullable
    private static Kept kept;

    private UnlockTips() {
    }

    /**
     * What the player's own choices have a gun drawn with, or the paint on it. Nothing on a thread other than the
     * game's (the texts of items are also gone through to be searched), and before the server sent the choices.
     */
    static List<Component> gun(ItemStack stack) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread() || mc.player == null || ClientUnlocks.own() == null) {
            return List.of();
        }
        String gun = LookResolver.gunId(stack);
        if (gun == null) {
            return List.of();
        }
        if (PackGuns.unsupported(stack)) {
            return List.of(Component.translatable(Texts.TIP_NONE).withStyle(ChatFormatting.GRAY));
        }
        Finish on = FinishText.shownOn(stack);
        // one that nothing is under way for is made as the gun is taken in hand: it does not wait for anything
        boolean ready = FinishTextures.instance().state(stack, Holder.own(mc.player.getUUID())) != LookState.PREPARING;
        Gun of = new Gun(gun, on == null ? null : on.look(), ready);
        Facts facts = ScreenFacts.host().facts();
        return kept(facts, of, () -> Tips.gun(facts, wrap(mc), gun, of.painted(), ready));
    }

    /** How a can, or a case of ten, is used and what comes of it. */
    public static List<Component> can(boolean ten) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread()) {
            return Stream.of(ten ? Texts.TIP_CASE : Texts.TIP_CAN, Texts.TIP_NEW, Texts.TIP_AGAIN)
                    .<Component>map(key -> Component.translatable(key).withStyle(ChatFormatting.GRAY)).toList();
        }
        Facts facts = ScreenFacts.host().facts();
        return kept(facts, ten, () -> Tips.can(facts, wrap(mc), ten));
    }

    private static Wrap wrap(Minecraft mc) {
        return new Wrap(mc.font::width);
    }

    private static List<Component> kept(Facts facts, Object of, Supplier<List<List<Op.Run>>> lines) {
        Kept last = kept;
        if (last == null || !last.of().equals(of) || !last.facts().same(facts)) {
            last = new Kept(facts, of, lines.get().stream().map(UnlockTips::line).toList());
            kept = last;
        }
        return last.lines();
    }

    private static Component line(List<Op.Run> runs) {
        MutableComponent line = Component.empty();
        runs.forEach(r -> line.append(Component.literal(r.text()).withStyle(s -> s.withColor(r.colour()))));
        return line;
    }
}
