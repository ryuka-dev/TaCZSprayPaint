package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.Exchange;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockRules;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * The two boxes that ask before pigment is spent. They lie over the page beside the gun, which stays as it is; the
 * button that spends nothing has the focus.
 */
final class Dialogs {
    static final String YES = "box:yes";
    static final String NO = "box:no";
    /** What is over the parts of the page a box does not lie on. */
    static final int DIMMED = 0x90000000 | Tone.DIM;
    private static final int UNDER_BOX = 0xB0000000 | Tone.DIM;
    private static final int WIDTH = 232;

    private final Pen pen;
    private final Ui ui;
    private final float x;
    private final float right;

    Dialogs(Pen pen, Ui ui, int left) {
        this.pen = pen;
        this.ui = ui;
        this.x = Pen.EDGE + left + 8;
        this.right = pen.width - 6;
    }

    void draw(Ui.Box box) {
        pen.beginBox();
        int below = pen.height - (pen.narrow ? 14 : 0);
        pen.fill(x - 4, Pen.HEADER + 1, pen.width, below, UNDER_BOX);
        pen.fill(0, 0, pen.width, Pen.HEADER + 1, DIMMED);
        if (box instanceof Ui.Box.Unlock u) {
            unlock(u.look());
        } else if (box instanceof Ui.Box.Trade t) {
            pen.fill(0, Pen.HEADER + 1, x - 4, below, DIMMED);
            trade(t.pigment());
        }
        pen.focus(NO);
    }

    private int width() {
        return (int) Math.min(WIDTH, right - x);
    }

    private float left(int width) {
        return x + Math.floorDiv((int) (right - x) - width, 2);
    }

    private float top(int height) {
        return Pen.HEADER + 1 + Math.floorDiv(pen.height - Pen.HEADER - 1 - height, 2);
    }

    private void shell(float bx, float by, int width, int height, int edge) {
        pen.fill(bx - 2, by - 2, bx + width + 2, by + height + 2, edge);
        pen.fill(bx, by, bx + width, by + height, Tone.STAGE);
    }

    private void button(String key, String label, float bx, float by, float width, @Nullable String why,
                        Act act) {
        pen.button(label, bx, by, width, 20, why == null, key);
        Pen.Making node = pen.node(key, Node.Group.BOX, Node.Role.BUTTON, bx, by, width, 20).says(label).off(why);
        (key.equals(YES) ? node.spends() : node).add(act);
    }

    private void unlock(String look) {
        Rules rules = pen.facts.rules();
        long price = rules == null ? 0 : rules.price(look);
        long pigment = pen.facts.pigment();
        String name = pen.facts.pigmentName();
        int width = width();
        int inner = width - 20;
        String yes = pen.say(Texts.PRICE, pen.amount(price), name);
        String no = pen.say(Texts.CANCEL);
        boolean beside = Math.max(pen.width(yes), pen.width(no)) + 10 <= Math.floorDiv(inner - 6, 2);
        List<String> title = pen.wrap.wrap(pen.say(Texts.BUY, pen.look(look), name), inner);
        List<String> carried = pen.facts.carried();
        String goes = pen.say(Texts.BUY_FITS, carried.size(),
                carried.stream().filter(g -> pen.facts.table().on(look, g)).count());
        List<String> fits = new ArrayList<>(pen.wrap.wrap(goes, inner));
        String then = first(look) ? pen.say(Texts.BUY_FIRST) : "";
        if (!then.isEmpty()) {
            fits.addAll(pen.wrap.wrap(then, inner));
        }
        List<String> last = pen.wrap.wrap(pen.say(Texts.BUY_FINAL), inner);
        int height = 48 + 10 * (title.size() + fits.size() + last.size()) + (beside ? 20 : 42);
        float bx = left(width);
        float by = top(height);
        shell(bx, by, width, height, Tone.solid(Tone.grade(pen.grade(look))));
        float y = pen.lines(title, bx + 10, by + 10, Tone.WHITE, 10) + 6;
        balance(name, pigment, pigment - price, bx + 10, y, inner);
        y = pen.lines(fits, bx + 10, y + 12, Tone.SUB, 10) + 2;
        y = pen.lines(last, bx + 10, y, Tone.SUB, 10) + 8;
        read(bx + 10, by + 10, inner, y - 8 - by - 10, String.join(" ", title),
                name + " " + pen.amount(pigment) + " → " + pen.amount(pigment - price), goes, then,
                pen.say(Texts.BUY_FINAL));
        String why = ui.asking() ? pen.say(Texts.WAITING) : price > pigment
                ? pen.say(Texts.SHORT_PIGMENT, pen.amount(price - pigment), name) : null;
        yes = Amounts.first(pen, (beside ? Math.floorDiv(inner - 6, 2) : inner) - 8, yes,
                pen.say(Texts.PRICE_SHORT, pen.amount(price), name), pen.amount(price));
        if (beside) {
            int half = Math.floorDiv(inner - 6, 2);
            button(YES, yes, bx + 10, y, half, why, Act.of(Act.Kind.YES));
            button(NO, no, bx + width - 10 - half, y, half, null, Act.of(Act.Kind.NO));
        } else {
            button(YES, yes, bx + 10, y, inner, why, Act.of(Act.Kind.YES));
            button(NO, no, bx + 10, y + 22, inner, null, Act.of(Act.Kind.NO));
        }
    }

    /** Whether having the look puts it on every gun, as the server does with the first that is not for one gun. */
    private boolean first(String look) {
        Facts f = pen.facts;
        return f.mine() != null && f.config().fallback() == null && f.boundTo(look) == null
                && f.mine().unlocked().stream().allMatch(l -> f.boundTo(l) != null);
    }

    private void trade(long amount) {
        UnlockRules rules = pen.facts.rules().rules();
        long pigment = pen.facts.pigment();
        long credits = pen.facts.credits();
        long gives = Exchange.creditsFor(rules, amount);
        String pigmentName = pen.facts.pigmentName();
        String creditsName = pen.facts.creditsName();
        int width = width();
        int inner = width - 20;
        String title = pen.say(Texts.CONVERT, pigmentName, creditsName);
        long step = Amounts.step(rules);
        String rate = pen.say(Texts.RATE, pen.amount(Exchange.creditsFor(rules, step)), pen.amount(step), creditsName,
                pigmentName);
        List<String> last = pen.wrap.wrap(pen.say(Texts.BUY_FINAL), inner);
        // the rate gets a line of its own when it does not fit beside the title
        boolean broken = pen.width(title) + 8 + pen.width(rate) > inner;
        List<String> titles = broken ? pen.wrap.wrap(title, inner) : List.of(title);
        List<String> rates = broken ? pen.wrap.wrap(rate, inner) : List.of();
        String most = pen.say(Texts.MOST);
        int mostWide = pen.width(most) + 12;
        int field = inner - mostWide - 100;
        List<String> amounts = pen.wrap.wrap(pen.say(Texts.AMOUNT, pigmentName), field - 4);
        boolean above = pen.width(pen.say(Texts.AMOUNT, pigmentName)) > field - 4;
        int extra = 10 * (titles.size() - 1 + rates.size()) + (above ? 10 * amounts.size() + 2 : 0)
                + 10 * (last.size() - 1);
        int height = 126 + extra;
        float bx = left(width);
        float by = top(height);
        shell(bx, by, width, height, Tone.BOX_EDGE);
        float x = bx + 10;
        float end = x + inner;
        float y = pen.lines(titles, x, by + 10, Tone.WHITE, 10) - 10;
        if (broken) {
            y = pen.lines(rates, x, y + 10, Tone.HINT, 10) - 10;
        } else {
            pen.right(rate, end, y, Tone.HINT);
        }
        y += 16;
        if (above) {
            y = pen.lines(pen.wrap.wrap(pen.say(Texts.AMOUNT, pigmentName), inner), x, y, Tone.SUB, 10) + 2;
        } else {
            pen.text(pen.say(Texts.AMOUNT, pigmentName), x, y + 6, Tone.SUB);
        }
        long whole = Amounts.whole(rules, Math.min(pigment, UnlockRecord.MOST));
        small("box:most", most, end - mostWide, y, mostWide, amount < whole, pen.say(Texts.MOST), Act.Kind.MOST);
        small("box:more", "+", end - mostWide - 24, y, 20, amount + step <= pigment, pen.say(Texts.MORE), Act.Kind.MORE);
        pen.fill(end - mostWide - 76, y, end - mostWide - 28, y + 20, Tone.FIELD_EDGE);
        pen.fill(end - mostWide - 75, y + 1, end - mostWide - 29, y + 19, Tone.BLACK);
        pen.text(Amounts.first(pen, 42, pen.amount(amount), Amounts.held(amount)), end - mostWide - 71, y + 6, 0xE0E0E0);
        String said = pen.say(Texts.AMOUNT, pigmentName) + " " + pen.amount(amount);
        pen.node("box:amount", Node.Group.BOX, Node.Role.LINE, end - mostWide - 76, y, 48, 20).says(said)
                .tip(said, Tone.WHITE).add(Act.READ);
        small("box:less", "-", end - mostWide - 100, y, 20, amount > step, pen.say(Texts.LESS), Act.Kind.LESS);
        y += 26;
        float from = y;
        balance(pigmentName, pigment, pigment - amount, x, y, inner);
        y += 12;
        balance(creditsName, credits, credits + gives, x, y, inner);
        y += 12;
        y = pen.lines(last, x, y, Tone.SUB, 10) - 10;
        read(x, from, inner, y + 10 - from, title, rate,
                pigmentName + " " + pen.amount(pigment) + " → " + pen.amount(pigment - amount),
                creditsName + " " + pen.amount(credits) + " → " + pen.amount(credits + gives), pen.say(Texts.BUY_FINAL));
        y += 20;
        int half = Math.floorDiv(inner - 6, 2);
        String why = ui.asking() ? pen.say(Texts.WAITING)
                : gives < 1 || amount > pigment ? pen.say(Texts.NO_PIGMENT, pigmentName) : null;
        button(YES, pen.say(Texts.TRADE), x, y, half, why, Act.of(Act.Kind.YES));
        button(NO, pen.say(Texts.CANCEL), end - half, y, half, null, Act.of(Act.Kind.NO));
    }

    private void small(String key, String label, float x, float y, int width, boolean on, String speech, Act.Kind act) {
        pen.button(label, x, y, width, 20, on, key);
        pen.node(key, Node.Group.BOX, Node.Role.BUTTON, x, y, width, 20).says(speech).off(on ? null : "")
                .add(Act.of(act));
    }

    /** What the box says, read as one. */
    private void read(float x, float y, float width, float height, String... said) {
        pen.node("box:text", Node.Group.BOX, Node.Role.LINE, x, y, width, height).says(said).add(Act.READ);
    }

    private void balance(String name, long now, long then, float x, float y, int room) {
        List<Op.Run> whole = change(name, pen.amount(now), pen.amount(then));
        pen.text(pen.width(whole) <= room ? whole : change(name, Amounts.held(now), Amounts.held(then)), x, y);
    }

    private static List<Op.Run> change(String name, String now, String then) {
        return List.of(Pen.run(name + " ", Tone.SUB), Pen.run(now, Tone.WHITE), Pen.run(" → ", Tone.SUB),
                Pen.run(then, Tone.GOLD));
    }
}
