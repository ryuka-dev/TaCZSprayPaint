package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.RulesWire;
import io.github.ryukadev.taczspray.UnlockOutcome;
import io.github.ryukadev.taczspray.UnlockRules;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.Wallet;
import io.github.ryukadev.taczspray.client.ui.Asking;
import io.github.ryukadev.taczspray.client.ui.Texts;
import io.github.ryukadev.taczspray.client.ui.Wishes;
import io.github.ryukadev.taczspray.client.ui.Words;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * What the player got in unlock mode, told to them: from a can or a case, on {@link UnlockResultScreen} where
 * it can open; and in the chat what a draw or an exchange came to when no screen is open to show it. Game thread.
 */
public final class CanResults {
    private CanResults() {
    }

    /** On a screen of its own, unless another is open that it would close; then in the chat. */
    public static void show(UnlockWire.CanResult result) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.isAlive() && (mc.screen == null || mc.screen instanceof FinishesScreen)) {
            UnlockResultScreen.open(result.pool(), result.pulls(), true, mc.screen);
        } else {
            tell(result.pulls());
        }
    }

    /** In the chat, a line for each. */
    static void tell(List<UnlockWire.Pull> pulls) {
        pulls.forEach(p -> say(line(p)));
    }

    /** What a request that spends came to: asked from a screen that has closed since. */
    public static void show(Asking.Result result) {
        UnlockWire.Reply reply = result.reply();
        if (reply == null || result.unknown()) {
            say(Component.translatable(Texts.NOTE_CHECK));
            return;
        }
        switch (reply.status()) {
            case LIMITED -> say(Component.translatable(Texts.NOTE_LIMITED));
            case REFUSED -> say(Component.translatable(reply.reason(), args(reply.args())));
            default -> {
                if (result.asked() instanceof UnlockWire.ExchangePattern e) {
                    say(Component.translatable("taczspray.unlock.exchanged_pattern", look(e.look()),
                            e.seen(), currency(Wallet.PIGMENT)));
                } else if (result.asked() instanceof UnlockWire.ExchangeCredits e) {
                    say(Component.translatable("taczspray.unlock.exchanged_credits", e.pigment(),
                            currency(Wallet.PIGMENT), e.seen(), currency(Wallet.CREDITS)));
                } else {
                    tell(reply.pulls());
                }
            }
        }
    }

    /** What became of a choice: only that it was turned down, since the guns show it otherwise. */
    static void show(Wishes.Outcome outcome) {
        if (outcome.status() == UnlockWire.Status.REFUSED) {
            say(Component.translatable(outcome.reason()));
        } else if (outcome.status() == UnlockWire.Status.UNAVAILABLE) {
            say(Component.translatable(Texts.NOTE_UNAVAILABLE));
        }
    }

    private static void say(Component line) {
        Minecraft.getInstance().gui.getChat().addMessage(line);
    }

    /** One pull as a chat line: the finish and its grade, new or one the player had, and what that gave back. */
    static Component line(UnlockWire.Pull p) {
        Component name = look(p.look());
        Component grade = Component.translatable("taczspray.grade." + p.grade());
        return p.fresh() ? Component.translatable("taczspray.message.unlocked", name, grade)
                : p.pigment() > 0 ? Component.translatable("taczspray.unlock.duplicate_pigment", name, grade,
                p.pigment(), currency(Wallet.PIGMENT))
                : Component.translatable("taczspray.message.duplicate", name, grade);
    }

    private static Object[] args(List<UnlockOutcome.Arg> args) {
        return args.stream().map(a -> {
            if (a instanceof UnlockOutcome.Num n) {
                return (Object) n.n();
            }
            if (a instanceof UnlockOutcome.Text t) {
                return t.text();
            }
            return a instanceof UnlockOutcome.Currency c ? currency(c.key())
                    : look(((UnlockOutcome.Look) a).look());
        }).toArray();
    }

    /** A look's name with its owner's colours, on one line. */
    private static Component look(String look) {
        Component name = ClientCatalog.lookName(look);
        String text = name.getString();
        String line = Words.line(text);
        return line.equals(text) ? name : Component.literal(line);
    }

    /** The owner's name for a currency in the game's language, else ours. */
    static Component currency(String key) {
        RulesWire.Rules rules = ClientUnlocks.rules();
        String own = rules == null ? null : UnlockRules.nameFor(key.equals(Wallet.CREDITS)
                ? rules.rules().creditsNames() : rules.rules().pigmentNames(), ClientCatalog.language());
        return own != null ? Component.literal(Words.line(own)) : Component.translatable("taczspray.currency." + key);
    }
}
