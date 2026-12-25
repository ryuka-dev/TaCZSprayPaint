package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.List;

/**
 * What came of something a player did with their credits and pigment (a draw, an exchange, a new round), however
 * they asked: a command words it in chat, a request answers with it ({@link UnlockRequests#reply}).
 */
public sealed interface UnlockOutcome permits UnlockOutcome.Drawn, UnlockOutcome.Exchanged, UnlockOutcome.Rerolled,
        UnlockOutcome.Refused, UnlockOutcome.Unavailable {

    /** A draw or an exchange at another price than the player was shown: nothing was taken. */
    Refused PRICE_CHANGED = new Refused("taczspray.unlock.price_changed", List.of());

    /** An argument of a refusal: the command makes it a chat component, a reply sends it as it is. */
    sealed interface Arg permits Num, Text, Currency, Look {
    }

    record Num(long n) implements Arg {
    }

    record Text(String text) implements Arg {
    }

    /** A currency's name ({@code credits} or {@code pigment}), as the player's language and the owner have it. */
    record Currency(String key) implements Arg {
    }

    /** A look's name. */
    record Look(String look) implements Arg {
    }

    /** @param pulls what the draw gave, with the pigment other mods had their say on (already added) */
    record Drawn(String pool, List<UnlockDraw.Pull> pulls, long cost) implements UnlockOutcome {
        public Drawn {
            pulls = List.copyOf(pulls);
        }
    }

    /**
     * @param look    the pattern unlocked, or null for pigment turned into credits
     * @param applied what the pattern was put on
     */
    record Exchanged(long pigment, long credits, @Nullable String look, UnlockDraw.Applied applied)
            implements UnlockOutcome {
    }

    record Rerolled() implements UnlockOutcome {
    }

    /** @param key the refusal's translation key */
    record Refused(String key, List<Arg> args) implements UnlockOutcome {
        public Refused {
            args = List.copyOf(args);
        }
    }

    /** The player's record cannot be changed now (read-only this run, or no world). */
    record Unavailable() implements UnlockOutcome {
    }
}
