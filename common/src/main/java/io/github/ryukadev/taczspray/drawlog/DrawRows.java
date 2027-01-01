package io.github.ryukadev.taczspray.drawlog;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.UnlockDraw;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.Wallet;

import javax.annotation.Nullable;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToIntFunction;

/** The rows each thing a player gets or loses makes, from what the loaders know (no game types here). */
public final class DrawRows {
    public static final String SPRAY = "spray";
    public static final String UNLOCK = "unlock";
    /** {@link DrawLogFormat#BY} for what a player did themselves. */
    public static final String PLAYER = "player";
    public static final String TEMPLATE = "template";
    public static final String API = "api";
    /** A machine's player (a fake player): its items are in the world, saved with it. */
    public static final String MACHINE = "machine";
    /** What a command source's name is written after: no name can be one of the fixed words above. */
    static final String COMMAND = "cmd:";

    private DrawRows() {
    }

    /** {@link DrawLogFormat#BY} for a command, by its source's name. */
    public static String command(String source) {
        return COMMAND + source;
    }

    /**
     * Who a row is about, and how it came about.
     *
     * @param mode    {@link #SPRAY} or {@link #UNLOCK}
     * @param by      {@link #PLAYER}, {@link #command} of a source's name, {@link #TEMPLATE}, {@link #API},
     *                {@link #MACHINE}: shown only, never read back to decide anything
     * @param machine a machine's player's (decides what the row needs, {@link Needs#of})
     */
    public record Who(UUID uuid, String name, String mode, String by, boolean machine) {
        public Who(UUID uuid, String name, String mode, String by) {
            this(uuid, name, mode, by, false);
        }

        public Row row(Kind kind) {
            return Row.of(kind).player(uuid, name).set(DrawLogFormat.MODE, mode).set(DrawLogFormat.BY, by)
                    .machine(machine);
        }
    }

    // --- unlock mode

    /**
     * A committed change of a player's record, as {@code Bank} tells it: a draw's results, an exchange, the refund
     * added, an admin's or another mod's change. A deposit is summed elsewhere ({@link #deposit}); a change that moved
     * nothing the log keeps (a new round of random picks) makes no row.
     *
     * @param gradeOf the grade of a pattern, for a pattern unlocked without a draw
     */
    public static List<Row> told(Who who, Payment pay, boolean free, String pool, List<UnlockDraw.Pull> pulls,
                                 UnlockRecord before, UnlockRecord after, ToIntFunction<String> gradeOf,
                                 @Nullable String note, @Nullable String ref) {
        List<Row> rows = new ArrayList<>();
        switch (pay) {
            case DEPOSIT -> {
                return rows;
            }
            case CAN, CASE, SERIES_CAN, SERIES_CASE, LOOK_CAN, CREDITS, CREDITS_TEN -> {
                for (int i = 0; i < pulls.size(); i++) {
                    UnlockDraw.Pull p = pulls.get(i);
                    Row r = who.row(Kind.DRAW).set(DrawLogFormat.PAY, pay.code()).set(DrawLogFormat.POOL, pool)
                            .set(DrawLogFormat.SLOT, i).set(DrawLogFormat.LOOK, p.look())
                            .set(DrawLogFormat.GRADE, p.grade()).flag(DrawLogFormat.NEW, p.fresh())
                            .flag(DrawLogFormat.PITY, p.forced());
                    if (pay == Payment.CREDITS || pay == Payment.CREDITS_TEN) {
                        r.set(DrawLogFormat.OWED, p.pigment());
                    }
                    if (pay.item()) {
                        r.flag(DrawLogFormat.FREE, free);
                    }
                    rows.add(r);
                }
            }
            case PIGMENT -> {
                Set<String> fresh = fresh(before, after);
                Row r = who.row(Kind.EXCHANGE).set(DrawLogFormat.PAY, pay.code()).set(DrawLogFormat.POOL, pool);
                if (!fresh.isEmpty()) {
                    String look = fresh.iterator().next();
                    r.set(DrawLogFormat.LOOK, look).set(DrawLogFormat.GRADE, grade(gradeOf, look));
                }
                rows.add(r);
            }
            case REFUND -> rows.add(who.row(Kind.REFUND).set(DrawLogFormat.PAY, pay.code())
                    .set(DrawLogFormat.POOL, pool));
            default -> {
                // an admin's command, a template's, another mod's
                if (moved(before, after, Wallet.CREDITS) || moved(before, after, Wallet.PIGMENT)) {
                    rows.add(who.row(Kind.BALANCE).set(DrawLogFormat.PAY, pay.code()));
                }
                Set<String> fresh = fresh(before, after);
                if (fresh.size() == 1) {
                    String look = fresh.iterator().next();
                    rows.add(who.row(Kind.UNLOCK).set(DrawLogFormat.PAY, pay.code()).set(DrawLogFormat.LOOK, look)
                            .set(DrawLogFormat.GRADE, grade(gradeOf, look)));
                } else if (!fresh.isEmpty()) {
                    rows.add(who.row(Kind.UNLOCK).set(DrawLogFormat.PAY, pay.code()).set(DrawLogFormat.LOOK, "*")
                            .set(DrawLogFormat.NOTE, fresh.size() + " patterns"));
                }
                for (String look : fresh(after, before)) {
                    rows.add(who.row(Kind.LOCK).set(DrawLogFormat.PAY, pay.code()).set(DrawLogFormat.LOOK, look));
                }
            }
        }
        if (!rows.isEmpty()) {
            balances(rows.get(0), before, after);
            if (note != null && !note.isEmpty()) {
                rows.get(0).set(DrawLogFormat.NOTE, note);
            }
            if (ref != null && !ref.isEmpty()) {
                // a refund goes with the draw that owed it
                rows.forEach(r -> r.set(DrawLogFormat.REF, ref));
            }
        }
        return rows;
    }

    /** One deposit, summed: the objective, its batch, the players it gave to and the credits they got. */
    /** @param by {@link #command} of the source's name, or {@link #TEMPLATE} */
    public static Row deposit(String objective, long batch, int players, long credits, String by) {
        return Row.of(Kind.DEPOSIT).set(DrawLogFormat.MODE, UNLOCK).set(DrawLogFormat.PAY, Payment.DEPOSIT.code())
                .set(DrawLogFormat.POOL, objective).set(DrawLogFormat.CREDITS, credits).set(DrawLogFormat.BY, by)
                .set(DrawLogFormat.NOTE, "batch " + batch + ", " + players + " players");
    }

    // --- spray mode

    /**
     * Finishes a can or a case rolled onto a gun: one row each. A can's replaces the gun's finish ({@code replaced});
     * a case's wait on the gun for a pick ({@link #picked}), with the same {@code ref}.
     */
    public static List<Row> sprayed(Who who, Payment pay, boolean free, String gun, String pool,
                                    List<Finish> finishes, @Nullable Finish replaced, @Nullable String ref) {
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < finishes.size(); i++) {
            Row r = finish(who.row(Kind.DRAW), finishes.get(i)).set(DrawLogFormat.PAY, pay.code())
                    .set(DrawLogFormat.POOL, pool).set(DrawLogFormat.SLOT, i).set(DrawLogFormat.GUN, gun)
                    .set(DrawLogFormat.REF, ref).flag(DrawLogFormat.FREE, free);
            if (finishes.size() == 1) {
                r.set(DrawLogFormat.REPLACED, replaced == null ? null : finish(replaced));
            }
            rows.add(r);
        }
        return rows;
    }

    /** One of a ten picked: the gun gets it, in place of {@code replaced}. */
    public static Row picked(Who who, String gun, Finish picked, int index, String ref, @Nullable Finish replaced) {
        return finish(who.row(Kind.PICK), picked).set(DrawLogFormat.PAY, Payment.NONE.code())
                .set(DrawLogFormat.GUN, gun).set(DrawLogFormat.SLOT, index).set(DrawLogFormat.REF, ref)
                .set(DrawLogFormat.REPLACED, replaced == null ? null : finish(replaced));
    }

    /** None of a ten picked: the gun stays as it was, {@code kept} being the finish it has, if any. */
    public static Row kept(Who who, String gun, String ref, @Nullable Finish kept) {
        return who.row(Kind.PICK).set(DrawLogFormat.PAY, Payment.NONE.code()).set(DrawLogFormat.GUN, gun)
                .set(DrawLogFormat.REF, ref).set(DrawLogFormat.REPLACED, kept == null ? null : finish(kept));
    }

    /** A finish taken off a gun with paint remover. */
    public static Row stripped(Who who, boolean free, String gun, Finish removed) {
        return who.row(Kind.STRIP).set(DrawLogFormat.PAY, Payment.REMOVER.code()).set(DrawLogFormat.GUN, gun)
                .set(DrawLogFormat.REPLACED, finish(removed)).flag(DrawLogFormat.FREE, free);
    }

    /**
     * Cans or cases {@code /taczspray give} gave.
     *
     * @param item  {@code spray_can} or {@code spray_case}
     * @param label {@code plain}, {@code series:<id>} or {@code look:<pattern>}
     */
    public static Row given(Who who, String item, String label, int count) {
        return who.row(Kind.GIVE).set(DrawLogFormat.PAY, Payment.ADMIN.code()).set(DrawLogFormat.POOL, label)
                .set(DrawLogFormat.NOTE, item + " x" + count);
    }

    /** A ten's nonce as its rows' {@code ref}. */
    public static String ref(long nonce) {
        return "t" + Long.toHexString(nonce);
    }

    // ---

    private static Row finish(Row r, Finish f) {
        return r.set(DrawLogFormat.LOOK, f.look()).set(DrawLogFormat.GRADE, f.grade())
                .set(DrawLogFormat.WEAR, wear(f.wear())).set(DrawLogFormat.NOS, f.patternNo() + "/" + f.wearNo());
    }

    /** A finish in one value: {@code <look>:<grade>:<wear>}. */
    static String finish(Finish f) {
        return f.look() + ":" + f.grade() + ":" + wear(f.wear());
    }

    static String wear(double wear) {
        return BigDecimal.valueOf(wear).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static void balances(Row r, UnlockRecord before, UnlockRecord after) {
        long cb = before.balance(Wallet.CREDITS);
        long ca = after.balance(Wallet.CREDITS);
        long pb = before.balance(Wallet.PIGMENT);
        long pa = after.balance(Wallet.PIGMENT);
        if (cb != ca) {
            r.set(DrawLogFormat.CREDITS, ca - cb);
        }
        if (pb != pa) {
            r.set(DrawLogFormat.PIGMENT, pa - pb);
        }
        r.set(DrawLogFormat.CREDITS_AFTER, ca).set(DrawLogFormat.PIGMENT_AFTER, pa);
    }

    private static boolean moved(UnlockRecord before, UnlockRecord after, String currency) {
        return before.balance(currency) != after.balance(currency);
    }

    private static Set<String> fresh(UnlockRecord before, UnlockRecord after) {
        Set<String> s = new LinkedHashSet<>(after.unlocked());
        s.removeAll(before.unlocked());
        return s;
    }

    private static int grade(ToIntFunction<String> gradeOf, String look) {
        try {
            return gradeOf.applyAsInt(look);
        } catch (RuntimeException e) {
            return 0;
        }
    }
}
