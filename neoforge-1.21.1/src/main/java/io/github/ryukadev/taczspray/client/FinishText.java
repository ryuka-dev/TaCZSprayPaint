package io.github.ryukadev.taczspray.client;

import com.mojang.datafixers.util.Either;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.LookPicks;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.ResultLine;
import io.github.ryukadev.taczspray.TenPull;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import javax.annotation.Nullable;
import java.util.List;

/**
 * How a finish is named: in the reveal and as two lines in a painted gun's tooltip. On a server that does not show wear
 * ({@link ClientCatalog#wear}) nothing here or on the screens says the band or the wear.
 */
@EventBusSubscriber(modid = io.github.ryukadev.taczspray.TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class FinishText {
    private FinishText() {
    }

    public static Component grade(int grade) {
        return Component.translatable("taczspray.grade." + grade);
    }

    public static Component band(int band) {
        return Component.translatable("taczspray.band." + band);
    }

    public static String wear(double wear) {
        return ResultLine.wear(wear);
    }

    /** The finish on the gun, none for one called as this client's own are: such a gun is drawn without it. */
    @Nullable
    static Finish shownOn(ItemStack gun) {
        Finish on = FinishTag.of(gun);
        return on == null || LookPicks.isOwn(on.id()) ? null : on;
    }

    /**
     * Under the gun's name: the finish's name in its grade's colour and the grade; then the band and the wear. In unlock
     * mode what {@link UnlockTips} says instead.
     */
    @SubscribeEvent
    public static void tooltip(ItemTooltipEvent event) {
        if (TenPull.of(event.getItemStack()) != null) {
            List<Component> lines = event.getToolTip();
            lines.add(Math.min(1, lines.size()), Component.translatable("taczspray.tooltip.pending", TenPull.SIZE)
                    .withStyle(ChatFormatting.GOLD));
        }
        if (ClientCatalog.mode() == Mode.UNLOCK) {
            List<Component> lines = event.getToolTip();
            lines.addAll(Math.min(1, lines.size()), UnlockTips.gun(event.getItemStack()));
            return;
        }
        Finish finish = shownOn(event.getItemStack());
        if (finish == null) {
            return;
        }
        Style colour = Style.EMPTY.withColor(TextColor.fromRgb(RevealScreen.gradeColour(finish.grade())));
        MutableComponent name = ClientCatalog.lookName(finish.look()).copy().withStyle(colour)
                .append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY))
                .append(grade(finish.grade()).copy().withStyle(colour));
        List<Component> lines = event.getToolTip();
        int at = Math.min(1, lines.size());
        if (ClientCatalog.wear().shown()) {
            lines.add(at, band(finish.band()).copy().withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(" " + wear(finish.wear())).withStyle(ChatFormatting.DARK_GRAY)));
        }
        lines.add(at, name);
    }

    /** Under the band and wear line, the wear bar (a tooltip can only draw such a part at this later stage). */
    @SubscribeEvent
    public static void wearBar(RenderTooltipEvent.GatherComponents event) {
        Finish finish = ClientCatalog.wear().shown() && ClientCatalog.mode() == Mode.SPRAY
                ? shownOn(event.getItemStack()) : null;
        if (finish == null) {
            return;
        }
        String line = band(finish.band()).getString() + " " + wear(finish.wear());
        List<Either<FormattedText, TooltipComponent>> parts = event.getTooltipElements();
        for (int i = 0; i < parts.size(); i++) {
            if (parts.get(i).left().map(t -> t.getString().equals(line)).orElse(false)) {
                parts.add(i + 1, Either.right(new WearBar.Tooltip(finish.band(), finish.wear())));
                return;
            }
        }
    }
}
