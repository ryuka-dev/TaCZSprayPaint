package io.github.ryukadev.taczspray.item;

import io.github.ryukadev.taczspray.UnlockPool;
import io.github.ryukadev.taczspray.UnlockSync;
import io.github.ryukadev.taczspray.Bank;
import io.github.ryukadev.taczspray.DrawRandom;
import io.github.ryukadev.taczspray.Draws;
import io.github.ryukadev.taczspray.DrawLog;
import io.github.ryukadev.taczspray.drawlog.Paid;
import io.github.ryukadev.taczspray.drawlog.Payment;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishOffer;
import io.github.ryukadev.taczspray.FinishTable;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockCan;
import io.github.ryukadev.taczspray.UnlockDraw;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockStore;
import io.github.ryukadev.taczspray.WorldMode;
import io.github.ryukadev.taczspray.ItemData;
import io.github.ryukadev.taczspray.PaintableGuns;
import io.github.ryukadev.taczspray.Series;
import io.github.ryukadev.taczspray.TenPull;
import io.github.ryukadev.taczspray.client.ClientCatalog;
import io.github.ryukadev.taczspray.client.UnlockTips;
import io.github.ryukadev.taczspray.dev.DevKit;
import io.github.ryukadev.taczspray.net.ChoiceMessage;
import io.github.ryukadev.taczspray.net.Network;
import io.github.ryukadev.taczspray.net.RevealMessage;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;

/**
 * Sprays the off-hand gun with a finish rolled anew every time: pattern, grade and wear. One can a spray. A plain can
 * draws from every finish (or the series the server owner set for plain cans); a labelled one ({@link CanLabel}) from
 * a series or gives one finish.
 * <p>
 * The same item class is the spray can case, which rolls {@link TenPull#SIZE} at once from the same pool and is used up
 * in one go; the gun keeps its finish until its owner picks one of the ten ({@link TenPull}).
 */
public final class SprayCanItem extends PaintingItem {
    private static final int[] MIST = {0xE04848, 0xF2C14E, 0x58B368, 0x4A8FE0, 0xB060D0, 0xF08CB0};

    private final int rolls;

    /** @param rolls 1 for a can, {@link TenPull#SIZE} for a case */
    public SprayCanItem(Properties properties, int rolls) {
        super(properties);
        if (rolls != 1 && rolls != TenPull.SIZE) {
            throw new IllegalArgumentException("a can rolls 1, a case " + TenPull.SIZE);
        }
        this.rolls = rolls;
    }

    /** A can carried over from a 1.20.1 world gets its label moved into the component, to stack with new ones. */
    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (!level.isClientSide()) {
            ItemData.CAN.migrate(stack);
        }
    }

    /** The pool a can draws from on this server, or why it cannot. */
    private record Draw(@Nullable FinishTable.Pool pool, @Nullable Component refusal) {
    }

    @Nullable
    @Override
    protected Component refusal(Player player, ItemStack self, ItemStack gun) {
        if (!(player instanceof ServerPlayer server)) {
            return PaintableGuns.clientKnows(FinishTables.gunId(gun)) ? null
                    : Component.translatable("taczspray.message.no_finishes");
        }
        return draw(self, gun, server.getLanguage()).refusal();
    }

    private static Draw draw(ItemStack can, ItemStack gun, String language) {
        String id = FinishTables.gunId(gun);
        FinishTable table = FinishTables.current();
        Optional<CanLabel> label = CanLabel.of(can);
        if (label.isEmpty()) {
            return new Draw(null, Component.translatable("taczspray.message.bad_can"));
        }
        CanLabel l = label.get();
        if (l.look() != null) {
            FinishTable.Pool pool = FinishTable.Pool.of(l.look());
            return table.paints(id, pool) ? new Draw(pool, null) : new Draw(null,
                    Component.translatable("taczspray.message.no_look", FinishTables.lookName(l.look(), language)));
        }
        if (l.series() != null) {
            Series series = FinishTables.series().get(l.series());
            if (series == null) {
                return new Draw(null, Component.translatable("taczspray.message.no_series", l.series()));
            }
            return table.paints(id, series.pool()) ? new Draw(series.pool(), null) : new Draw(null,
                    Component.translatable("taczspray.message.series_no_gun", series.name(language)));
        }
        FinishOffer.Plain plain = FinishTables.plain();
        if (plain.pool() == null) {
            return new Draw(null, Component.translatable("taczspray.message.no_series", plain.missingSeries()));
        }
        return table.paints(id, plain.pool()) ? new Draw(plain.pool(), null)
                : new Draw(null, Component.translatable("taczspray.message.no_finishes"));
    }

    @Override
    protected int apply(ServerPlayer player, ItemStack self, ItemStack gun) {
        Draw draw = draw(self, gun, player.getLanguage());
        String id = FinishTables.gunId(gun);
        FinishTable table = FinishTables.current();
        var random = DrawRandom.next();
        List<Finish> rolled = draw.pool() == null ? List.of()
                : Draws.roll(table, id, draw.pool(), rolls, random::nextDouble);
        if (rolled.size() != rolls) {
            player.displayClientMessage(draw.refusal() != null ? draw.refusal()
                    : Component.translatable("taczspray.message.no_finishes"), true);
            return 0;
        }
        if (rolls == TenPull.SIZE) {
            TenPull pull = new TenPull(random.nextLong(), rolled);
            pull.writeTo(gun);
            player.getInventory().setChanged();
            DrawLog.sprayed(player, payment(self), id, pool(self), rolled, null, pull.nonce());
            Network.sendTo(player, new ChoiceMessage(gun, pull, true, TenPullChoices.mayKeep()));
            return 1;
        }
        Finish finish = DevKit.rigged(id, table, random::nextDouble).orElse(rolled.get(0));
        Finish replaced = FinishTag.of(gun);
        FinishTag.write(finish, gun);
        player.getInventory().setChanged();
        DrawLog.sprayed(player, payment(self), id, pool(self), List.of(finish), replaced, null);
        Network.sendTo(player, new RevealMessage(gun, finish, table.reel(id, draw.pool(), finish, random::nextDouble)));
        return 1;
    }

    /** In an unlock-mode world a can unlocks finishes for the player: no gun needed. */
    @Override
    protected boolean standsAlone(Level level) {
        return (level.isClientSide ? ClientCatalog.mode() : WorldMode.current()) == Mode.UNLOCK;
    }

    /**
     * Unlock mode: draws (or unlocks the one finish of a labelled can) into the player's record, and tells their client
     * what came out. Nothing is taken when the draw is refused or the record cannot be changed now.
     */
    @Override
    protected int applyAlone(ServerPlayer player, ItemStack self) {
        String language = player.getLanguage();
        Optional<CanLabel> label = CanLabel.of(self);
        if (label.isEmpty()) {
            player.displayClientMessage(Component.translatable("taczspray.message.bad_can"), true);
            return 0;
        }
        if (player instanceof FakePlayer) {
            // a machine's player: unlocks are a person's, and it has no record of its own
            return 0;
        }
        UnlockCan.Result[] result = new UnlockCan.Result[1];
        var random = DrawRandom.next();
        Optional<Bank.Change> kept;
        try {
            kept = Bank.change(player.getUUID(), r -> {
                result[0] = UnlockCan.use(r, label.get().look(), label.get().series(), rolls, FinishTables.current(),
                        FinishTables.pools(), FinishTables.unlock(), random::nextDouble);
                return result[0] instanceof UnlockCan.Done d ? d.record() : r;
            });
        } catch (RuntimeException e) {
            // the record is left as it was (UnlockStore.change keeps it unless the change returns), and so is the can
            TaczSpray.LOG.error("A spray can could not unlock for {}", player.getGameProfile().getName(), e);
            kept = Optional.empty();
        }
        if (kept.isEmpty()) {
            player.displayClientMessage(Component.translatable("taczspray.message.records_unavailable"), true);
            return 0;
        }
        if (result[0] instanceof UnlockCan.Refused no) {
            player.displayClientMessage(refusal(no, language), true);
            return 0;
        }
        List<UnlockDraw.Pull> pulls = ((UnlockCan.Done) result[0]).pulls();
        Bank.tell(kept.get(), "draw", "can", pool(self), pulls, 0,
                Paid.item(payment(self), player.getAbilities().instabuild));
        if (!UnlockSync.canResult(player, pool(self), pulls)) {
            for (UnlockDraw.Pull p : pulls) {
                player.sendSystemMessage(Component.translatable(p.fresh() ? "taczspray.message.unlocked"
                        : "taczspray.message.duplicate", FinishTables.lookName(p.look(), language),
                        Component.translatable("taczspray.grade." + p.grade())));
            }
        }
        // the finishes are unlocked: the can is used up whatever became of telling
        return 1;
    }

    /** How this can (or case) pays, for the draw log. */
    private Payment payment(ItemStack self) {
        Optional<CanLabel> l = CanLabel.of(self);
        return Payment.ofCan(rolls == TenPull.SIZE, l.map(CanLabel::series).orElse(null) != null,
                l.map(CanLabel::look).orElse(null) != null);
    }

    /** The pool a can draws from as the log names it: plain, a series, or "" for one finish. */
    private static String pool(ItemStack self) {
        Optional<CanLabel> l = CanLabel.of(self);
        if (l.isEmpty() || l.get().look() != null) {
            return "";
        }
        return l.get().series() != null ? UnlockPool.seriesKey(l.get().series()) : UnlockPool.PLAIN;
    }

    private static Component refusal(UnlockCan.Refused no, String language) {
        return switch (no.why()) {
            case NO_SERIES -> Component.translatable("taczspray.message.no_series", String.valueOf(no.subject()));
            case EMPTY -> Component.translatable("taczspray.message.nothing_to_unlock");
            case NOTHING_NEW -> Component.translatable("taczspray.message.nothing_new");
            case HAD -> Component.translatable("taczspray.message.had", FinishTables.lookName(no.subject(), language));
            case NO_LOOK -> Component.translatable("taczspray.message.no_look_here",
                    FinishTables.lookName(no.subject(), language));
            case FULL -> Component.translatable("taczspray.message.records_full");
            case CASE_OF_ONE -> Component.translatable("taczspray.message.case_of_one");
        };
    }

    /** The series or the finish a labelled can gives. Client only (tooltips), with the names the server sent. */
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        if (ClientCatalog.mode() == Mode.UNLOCK) {
            tooltip.addAll(UnlockTips.can(rolls > 1));
        } else {
            super.appendHoverText(stack, context, tooltip, flag);
        }
        CanLabel.of(stack).ifPresentOrElse(l -> {
            if (l.series() != null) {
                tooltip.add(Component.translatable("taczspray.tooltip.series", ClientCatalog.seriesName(l.series()))
                        .withStyle(ChatFormatting.AQUA));
            } else if (l.look() != null) {
                tooltip.add(Component.translatable("taczspray.tooltip.look", ClientCatalog.lookName(l.look()))
                        .withStyle(ChatFormatting.AQUA));
            }
        }, () -> tooltip.add(Component.translatable("taczspray.message.bad_can").withStyle(ChatFormatting.RED)));
    }

    @Override
    protected SoundEvent sound() {
        return SoundEvents.FIRE_EXTINGUISH;
    }

    @Override
    protected int mistColour(Level level) {
        return MIST[level.random.nextInt(MIST.length)];
    }
}
