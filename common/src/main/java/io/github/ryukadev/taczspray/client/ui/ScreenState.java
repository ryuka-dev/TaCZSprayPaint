package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.Exchange;
import io.github.ryukadev.taczspray.LookPick.Layer;
import io.github.ryukadev.taczspray.UnlockOutcome;
import io.github.ryukadev.taczspray.UnlockPools;
import io.github.ryukadev.taczspray.UnlockRecord;
import io.github.ryukadev.taczspray.UnlockWire;

import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The screen with the three tabs, but for drawing it: what is shown, what a click or a key does, what is said of how it
 * went. A loader hands in what the player does and the time, draws {@link #scene}, and carries out what is asked of
 * its {@link Host}. Nothing here is the player's record: that is the server's, and shows once it has it.
 *
 * <p>Times are in milliseconds of any clock that only goes forward.
 */
public final class ScreenState {
    /**
     * For how long a layer's button that has just become "clear" is not pressed: the second click of a double one on
     * "apply" would clear what the first applied. The buttons under a reel that has just stopped wait as long.
     */
    public static final int GUARD = 500;
    /** How soon after a click on a look another in the same place puts it on the gun. */
    static final int DOUBLE = 250;
    /** How far apart two clicks in the same place may be: a hand moves a little. */
    private static final int NEAR = 4;

    /**
     * Which gun and tab were shown when the screen was last open: kept by the loader until the connection ends.
     *
     * @param gun null before the first time
     */
    public record Last(@Nullable String gun, Tab tab) {
        public static final Last NONE = new Last(null, Tab.LOOKS);
    }

    /**
     * A click on a look's cell, until it is too late for a second. The first may scroll the page to show the whole cell,
     * and what is said above the cells may come or go: so what counts is where the mouse was and what is previewed
     * since, not what lies there by the time of the second.
     *
     * @param told    whether what others are sent of a random pick was to be read before the click, or is sent to nobody
     * @param applied it was put on: another click there does nothing until it is too late for that
     */
    private record Clicked(Chosen what, @Nullable String gun, double x, double y, long until, boolean told,
                           boolean applied) {
        boolean again(double x, double y, long now) {
            return now - until < 0 && Math.abs(x - this.x) <= NEAR && Math.abs(y - this.y) <= NEAR;
        }
    }

    private final Host host;
    private final Wrap wrap;
    private Facts facts;
    private Explained explained;
    @Nullable
    private GunIndex index;
    private Ui ui;
    private final Pages.Beside beside = new Pages.Beside();
    private final Cursor cursor;
    private final Map<Tab, Integer> scrolls = new EnumMap<>(Tab.class);
    /** The price in the open box: it closes when that is no longer the price. */
    private long boxPrice;
    private boolean guarded;
    private long guardUntil;
    private boolean returned;
    private long spendFrom;
    @Nullable
    private Clicked clicked;
    @Nullable
    private String said;
    private int laid;

    public ScreenState(Host host, Metrics font, Last last) {
        this.host = host;
        this.wrap = new Wrap(font);
        this.facts = host.facts();
        this.explained = Explained.of(null, facts);
        this.ui = new Ui(last.tab(), facts.firstGun(last.gun()), null, null, null, null,
                firstPool(""), "", host.asking(), host.slow());
        this.cursor = new Cursor(layout());
    }

    /** For the next time the screen opens. */
    public Last last() {
        return new Last(ui.gun(), ui.tab());
    }

    // --- what is shown

    public Scene scene() {
        return cursor.scene();
    }

    public int scroll() {
        return cursor.scroll();
    }

    /** What is drawn now, the line around what has the focus last; the same list while that is the same. */
    public List<Op> drawn() {
        return cursor.drawn();
    }

    /** The node with the focus; null for none. */
    @Nullable
    public Node focused() {
        return cursor.focused();
    }

    /** What the mouse is on, or, when the focus moved last, what has it: its button is drawn lit, its tip shown. */
    @Nullable
    public Node looked() {
        return cursor.looked();
    }

    /** What is searched for: the loader's text field holds the same. */
    public String search() {
        return ui.search();
    }

    /** What a narrator is to read at once, of what was just done; null for nothing. Once each. */
    @Nullable
    public String takeSaid() {
        String s = said;
        said = null;
        return s;
    }

    /** How often a page was laid out, and a gun's look asked for: neither goes up while nothing changes. */
    public int laidOut() {
        return laid;
    }

    public int explained() {
        return explained.asked();
    }

    // --- what the game says

    /** Looks at what has changed. To be called every tick, and before drawing after the window or the language changed. */
    public void update(long now) {
        Facts next = host.facts();
        boolean asking = host.asking();
        boolean slow = asking && host.slow();
        if (next.same(facts) && asking == ui.asking() && slow == ui.slow()) {
            facts = next;
            return;
        }
        if (!next.sameNames(facts)) {
            wrap.forget();
        }
        facts = next;
        explained = Explained.of(explained, facts);
        Ui then = ui.asking(asking, slow);
        if (then.gun() == null || !facts.table().typeOf().containsKey(then.gun()) && !facts.takes(then.gun())) {
            then = then.gun(facts.firstGun(null));
        }
        Chosen pre = then.preview();
        if (pre != null && pre.kind() == Chosen.Kind.LOOK && !facts.table().inTable(pre.look())) {
            then = then.preview(null);
        }
        then = then.pool(firstPool(then.pool()));
        show(boxed(then), now);
    }

    /** Closes the box when what it asks is no longer so. */
    private Ui boxed(Ui then) {
        Ui.Box box = then.box();
        if (box == null || !then.asking() && price(box) == boxPrice && Pages.stands(box, facts)) {
            return box instanceof Ui.Box.Trade t && t.pigment() > facts.pigment()
                    ? then.box(new Ui.Box.Trade(Math.max(0, facts.pigment()))) : then;
        }
        if (then.asking()) {
            // what was asked is still answered; without rules there is nothing for the box to say
            return facts.rules() == null ? then.box(null) : then;
        }
        if (box instanceof Ui.Box.Unlock u && facts.has(u.look())) {
            return unlocked(then.box(null), u.look());
        }
        return then.box(null).note(told(Texts.NOTE_PRICE));
    }

    /**
     * Says that the look is unlocked. Its preview stays for the player to choose what to put it on, but not where the
     * gun wears it already: the server puts the first look for every gun on all of them, and one bound to a gun on
     * that gun.
     */
    private Ui unlocked(Ui then, String look) {
        String gun = then.gun();
        Chosen it = Chosen.look(look);
        if (gun != null && it.equals(then.preview()) && !facts.painted().containsKey(gun)) {
            Layer by = explained.of(gun).decided();
            // a random choice that happens to pick it is another matter: it may pick another the next time
            if (by != null && it.equals(explained.choice(by, gun))) {
                then = then.preview(null);
            }
        }
        return then.note(new Ui.Note.Unlocked(look));
    }

    /** What the box would take, or give for it: whether a change of the server's rules concerns it. */
    private long price(Ui.Box box) {
        Rules rules = facts.rules();
        if (rules == null) {
            return 0;
        }
        return box instanceof Ui.Box.Unlock u ? rules.price(u.look()) : rules.rules().price() * rules.rules().creditsPercent();
    }

    private static Ui.Note told(String key) {
        return new Ui.Note.Told(key, List.of());
    }

    /** How a request that spends ended ({@link Asking#take}). What a draw gave is shown by a screen of its own. */
    public void ended(Asking.Result result, long now) {
        // what it came to is in the player's data, which came before the answer
        update(now);
        Ui then = ui.asking(host.asking(), false).box(null);
        String look = result.asked() instanceof UnlockWire.ExchangePattern p ? p.look() : null;
        if (result.unknown()) {
            then = look != null && facts.has(look) ? unlocked(then, look) : then.note(told(Texts.NOTE_CHECK));
        } else {
            UnlockWire.Reply reply = Objects.requireNonNull(result.reply());
            then = switch (reply.status()) {
                case DONE -> look == null ? then.note(null) : unlocked(then, look);
                case LIMITED -> then.note(told(Texts.NOTE_LIMITED));
                case REFUSED -> then.note(new Ui.Note.Told(reply.reason(), reply.args()));
                case UNAVAILABLE -> throw new AssertionError();
            };
        }
        show(then, now);
        sayNote();
    }

    /** How something chosen or favoured ended ({@link Wishes#take}): only what was turned down is said. */
    public void ended(Wishes.Outcome outcome, long now) {
        update(now);
        if (outcome.status() == UnlockWire.Status.REFUSED) {
            show(ui.note(told(outcome.reason())), now);
            sayNote();
        } else if (outcome.status() == UnlockWire.Status.UNAVAILABLE) {
            show(ui.note(told(Texts.NOTE_UNAVAILABLE)), now);
            sayNote();
        }
    }

    // --- what the player does

    /**
     * The screen is seen again after another that was over it, the results of a draw. What spends is not pressed for
     * {@link #GUARD} from then: it still has the focus, and a key pressed twice to leave the results would pay again.
     */
    public void returned(long now) {
        returned = true;
        spendFrom = now + GUARD;
    }

    /** The mouse is there. To be called every frame. */
    public void point(double x, double y, long now) {
        cursor.point(x, y);
        hover(now);
    }

    /**
     * A look clicked twice is put on the gun, as the button of its row does: where that cannot be pressed, neither can
     * this, and it never spends.
     *
     * @return whether something was pressed: a sound is played
     */
    public boolean click(double x, double y, long now) {
        cursor.point(x, y);
        Clicked before = clicked;
        clicked = null;
        if (before != null && before.again(x, y, now) && (before.applied() || before.what().equals(ui.preview())
                && Objects.equals(before.gun(), ui.gun()) && ui.box() == null)) {
            return second(before, now);
        }
        Node n = scene().at(x, y, scroll());
        if (n == null) {
            return false;
        }
        cursor.keys(false);
        cursor.focus(n);
        boolean cell = n.act().kind() == Act.Kind.PREVIEW;
        boolean told = facts.alone() || Chosen.UNLOCKED.equals(ui.preview());
        boolean pressed = press(n, now);
        if (cell && pressed && ui.preview() != null) {
            clicked = new Clicked(ui.preview(), ui.gun(), x, y, now + DOUBLE, told, false);
        }
        return pressed;
    }

    private boolean second(Clicked first, long now) {
        if (first.applied()) {
            clicked = first;
            return false;
        }
        Node row = scene().node(LeftColumn.node(Layer.GUN));
        if (row == null || row.act().kind() != Act.Kind.APPLY
                || Chosen.UNLOCKED.equals(first.what()) && !first.told()) {
            return false;
        }
        boolean pressed = press(row, now);
        if (pressed) {
            clicked = new Clicked(first.what(), first.gun(), first.x(), first.y(), now + GUARD, true, true);
        }
        return pressed;
    }

    public boolean wheel(double notches, long now) {
        clicked = null;
        boolean moved = cursor.wheel(notches);
        hover(now);
        return moved;
    }

    /** Tab and the arrows; they may repeat while the key is held. */
    public boolean go(Sweep.Way way, long now) {
        boolean moved = cursor.go(way);
        hover(now);
        return moved;
    }

    /** Where {@link #go} would take the focus; null for nowhere. For whoever moves the focus itself ({@link #focus}). */
    @Nullable
    public Node toward(Sweep.Way way) {
        return cursor.toward(way);
    }

    /** The focus was put on a node by something else than these keys, a controller's say. */
    public void focus(String key, long now) {
        cursor.put(key);
        hover(now);
    }

    /** Page up (-1) and down (1). */
    public boolean page(int by, long now) {
        boolean moved = cursor.page(by);
        hover(now);
        return moved;
    }

    /** To the top of the page, or to its end; not under a box. @return whether the page is one that scrolls */
    public boolean edge(boolean end, long now) {
        if (ui.box() != null || !cursor.edge(end)) {
            return false;
        }
        hover(now);
        return true;
    }

    /**
     * The star of the look the mouse or the focus is on, of the one previewed when that is no cell; of none that is not
     * had. When there is no room for one more favourite, that is said.
     *
     * @return whether it was pressed: a sound is played
     */
    public boolean star(long now) {
        if (ui.box() != null) {
            return false;
        }
        Node on = cursor.looked();
        Act.Kind kind = on == null ? Act.Kind.READ : on.act().kind();
        String look = kind == Act.Kind.PREVIEW || kind == Act.Kind.STAR ? on.act().on()
                : ui.preview() == null ? null : ui.preview().look();
        Node star = look == null ? null : scene().node(LooksPage.STAR + look);
        if (star == null) {
            return false;
        }
        if (!star.enabled()) {
            show(ui.note(new Ui.Note.Told(Texts.NOTE_FAVORITES_FULL,
                    List.of(new UnlockOutcome.Num(UnlockRecord.MAX_FAVORITES)))), now);
            sayNote();
            return false;
        }
        return press(star, now);
    }

    /**
     * Enter or space on what has the focus.
     *
     * @param first whether the key was not down before: held down it does nothing more, or it would pay again as soon
     *              as the first draw was seen
     */
    public boolean press(boolean first, long now) {
        cursor.keys(true);
        Node n = cursor.focused();
        return first && n != null && press(n, now);
    }

    /** The next tab (1) or the one before (-1). */
    public void turn(int by, long now) {
        Tab[] tabs = Tab.values();
        if (ui.box() == null) {
            to(tabs[Math.floorMod(ui.tab().ordinal() + by, tabs.length)], false, now);
        }
    }

    /** To a tab by its place, from 0; nothing for a place there is none at, nor under a box. */
    public void tab(int at, long now) {
        if (ui.box() == null && at >= 0 && at < Tab.values().length) {
            to(Tab.values()[at], false, now);
        }
    }

    /**
     * One step back: out of the box, then out of the preview.
     *
     * @return whether there was one; else the screen is to be closed
     */
    public boolean back(long now) {
        if (ui.box() != null) {
            show(ui.box(null), now);
        } else if (ui.preview() != null) {
            leave(now);
        } else {
            return false;
        }
        return true;
    }

    public void search(String text, long now) {
        if (!text.equals(ui.search())) {
            cursor.scrollTo(0);
            show(ui.search(text), now);
        }
    }

    /** A digit typed while the box asks how much pigment to turn into credits. @return whether it does */
    public boolean digit(int digit, long now) {
        if (!(ui.box() instanceof Ui.Box.Trade t)) {
            return false;
        }
        amount(t.pigment() > UnlockRecord.MOST / 10 ? UnlockRecord.MOST : t.pigment() * 10 + digit, now);
        return true;
    }

    /** Takes the last digit away. */
    public boolean erase(long now) {
        if (!(ui.box() instanceof Ui.Box.Trade t)) {
            return false;
        }
        amount(t.pigment() / 10, now);
        return true;
    }

    // --- what a press does

    private boolean press(Node n, long now) {
        if (!n.enabled()) {
            said = n.why().isEmpty() ? n.speech() : n.why();
            return false;
        }
        if (n.act().kind() == Act.Kind.CLEAR && guarded && now - guardUntil < 0) {
            return false;
        }
        if (n.spends() && returned && now - spendFrom < 0) {
            return false;
        }
        String on = n.act().on();
        switch (n.act().kind()) {
            case READ, PUT_ON, PULL, CLOSE -> {
                return false;
            }
            case TAB -> {
                Chosen pre = ui.preview();
                to(Tab.valueOf(on), n.group() != Node.Group.TABS, now);
                if (ui.tab() == Tab.DRAW && pre != null && pre.kind() == Chosen.Kind.LOOK) {
                    drawnFrom(pre.look(), now);
                }
            }
            case APPLY -> {
                Layer layer = Layer.valueOf(on);
                Chosen choice = Objects.requireNonNull(ui.preview());
                choose(layer, choice);
                cursor.forget(Node.Group.LEFT);
                done(ui.preview(null).note(new Ui.Note.Applied(layer, choice)), now);
                sayRow(layer);
            }
            case CLEAR -> {
                Layer layer = Layer.valueOf(on);
                choose(layer, null);
                done(ui.note(null), now);
                sayRow(layer);
            }
            case PREVIEW -> {
                Chosen what = on.equals(LooksPage.PLAIN) ? Chosen.PLAIN : on.startsWith("?")
                        ? on.equals("?FAVORITES") ? Chosen.FAVORITES : Chosen.UNLOCKED : Chosen.look(on);
                if (!what.equals(ui.preview())) {
                    cursor.forget(Node.Group.LEFT);
                    show(ui.preview(what).note(null), now);
                    Node stage = scene().node("stage");
                    said = stage == null ? null : stage.speech();
                }
            }
            case LEAVE_PREVIEW -> leave(now);
            case STAR -> {
                host.favorite(on, !facts.config().favorites().contains(on));
                done(ui.note(null), now);
            }
            case REROLL -> {
                host.reroll();
                done(ui.note(null), now);
            }
            case GUN -> show(ui.gun(on).preview(null).note(null), now);
            case OTHER_GUN -> {
                String gun = facts.firstGun(on, null);
                if (gun != null) {
                    cursor.forget(Node.Group.LEFT);
                    show(ui.gun(gun).note(null), now);
                }
            }
            case SEARCH -> {
                return false;
            }
            case POOL -> show(ui.pool(on).note(null), now);
            case DRAW -> {
                UnlockPools.Entry pool = DrawPage.picked(facts.rules(), ui.pool());
                if (pool != null && !host.asking()) {
                    boolean ten = n.act().n() > 1;
                    host.draw(pool.pool().key(), ten, ten ? pool.prices().tenPrice() : pool.prices().price());
                    done(ui.note(null), now);
                }
            }
            case ASK_LOOK -> ask(new Ui.Box.Unlock(on), now);
            case ASK_CREDITS -> ask(new Ui.Box.Trade(suggested()), now);
            case LESS -> amount(trade() - step(), now);
            case MORE -> amount(trade() + step(), now);
            case MOST -> amount(Amounts.whole(facts.rules().rules(), Math.min(facts.pigment(), UnlockRecord.MOST)), now);
            case YES -> yes(now);
            case NO -> show(ui.box(null), now);
        }
        return true;
    }

    private void choose(Layer layer, @Nullable Chosen choice) {
        host.choose(UnlockWire.Layer.valueOf(layer.name()), Explained.key(facts, layer, Objects.requireNonNull(ui.gun())),
                choice);
    }

    /** After something was asked for: what is known now may already have it. */
    private void done(Ui then, long now) {
        show(then, now);
        update(now);
    }

    private void leave(long now) {
        cursor.forget(Node.Group.LEFT);
        show(ui.preview(null).note(null), now);
    }

    /** @param into whether the focus goes into the page, not to its tab */
    private void to(Tab tab, boolean into, long now) {
        if (tab == ui.tab()) {
            return;
        }
        scrolls.put(ui.tab(), scroll());
        show(ui.tab(tab).preview(null).note(null), now);
        cursor.turn(scrolls.getOrDefault(tab, 0));
        Node on = Objects.requireNonNull(scene().node(tab.node()));
        said = on.speech();
        if (cursor.focused() != null) {
            cursor.focus(on);
            if (into) {
                cursor.enter(tab == Tab.DRAW ? Node.Group.LEFT : Node.Group.RIGHT);
            }
        }
    }

    /** Shows a pool the look can be drawn from. */
    private void drawnFrom(String look, long now) {
        Rules rules = facts.rules();
        if (rules != null) {
            rules.open().stream().filter(e -> e.pool().gradeOf(look) > 0).findFirst()
                    .ifPresent(e -> show(ui.pool(e.pool().key()), now));
        }
    }

    private void ask(Ui.Box box, long now) {
        boxPrice = price(box);
        show(ui.box(box).note(null), now);
        Node text = scene().node("box:text");
        said = text == null ? null : text.speech();
    }

    private void yes(long now) {
        Ui.Box box = ui.box();
        if (box == null || host.asking()) {
            return;
        }
        if (box instanceof Ui.Box.Unlock u) {
            host.exchangePattern(u.look(), boxPrice);
        } else if (box instanceof Ui.Box.Trade t) {
            host.exchangeCredits(t.pigment(), Exchange.creditsFor(facts.rules().rules(), t.pigment()));
        }
        update(now);
    }

    // --- pigment for credits

    private long trade() {
        return ui.box() instanceof Ui.Box.Trade t ? t.pigment() : 0;
    }

    private long step() {
        return Amounts.step(facts.rules().rules());
    }

    /** Just what is missing for ten draws, or all there is when that is not enough; the least when nothing is missing. */
    private long suggested() {
        Rules rules = Objects.requireNonNull(facts.rules());
        UnlockPools.Entry pool = DrawPage.picked(rules, ui.pool());
        long lacks = pool == null ? 0 : pool.prices().tenPrice() - facts.credits();
        long whole = Amounts.whole(rules.rules(), facts.pigment());
        return Math.min(lacks > 0 ? Amounts.pigmentFor(rules.rules(), lacks) : step(), whole);
    }

    private void amount(long pigment, long now) {
        if (ui.box() instanceof Ui.Box.Trade && !ui.asking()) {
            long most = Math.min(facts.pigment(), UnlockRecord.MOST);
            show(ui.box(new Ui.Box.Trade(Math.max(0, Math.min(pigment, most)))), now);
            Node amount = scene().node("box:amount");
            said = amount == null ? null : amount.speech();
        }
    }

    // --- laying out

    private void show(Ui then, long now) {
        Scene before = cursor.scene();
        String gun = ui.gun();
        ui = then;
        cursor.show(layout());
        if (Objects.equals(gun, ui.gun()) && becameClear(before, cursor.scene())) {
            guarded = true;
            guardUntil = now + GUARD;
        }
        hover(now);
    }

    private Scene layout() {
        laid++;
        ScreenCounts.layOut();
        if (ui.tab() == Tab.GUNS) {
            index = GunIndex.of(index, facts);
        }
        return Pages.scene(facts, wrap, explained, index, ui, beside);
    }

    private static boolean becameClear(Scene before, Scene now) {
        for (Layer layer : Layer.values()) {
            Node a = before.node(LeftColumn.node(layer));
            Node b = now.node(LeftColumn.node(layer));
            if (a != null && b != null && b.act().kind() == Act.Kind.CLEAR && a.act().kind() != Act.Kind.CLEAR) {
                return true;
            }
        }
        return false;
    }

    /** Only what changes the page is part of its state: else moving the mouse would lay it out again and again. */
    private void hover(long now) {
        Node on = cursor.looked();
        String hover = null;
        if (on != null && ui.box() == null) {
            boolean clears = on.act().kind() == Act.Kind.CLEAR && on.key().startsWith("layer:");
            boolean cell = ui.preview() == null && on.key().startsWith(LooksPage.CELL);
            hover = clears || cell ? on.key() : null;
        }
        if (!Objects.equals(hover, ui.hover())) {
            ui = ui.hover(hover);
            cursor.show(layout());
        }
    }

    /** The key of the pool that is shown when that one is asked for. */
    private String firstPool(String key) {
        UnlockPools.Entry e = DrawPage.picked(facts.rules(), key);
        return e == null ? key : e.pool().key();
    }

    private void sayNote() {
        Node note = scene().node(Notes.NOTE);
        if (note != null) {
            said = note.speech();
        }
    }

    private void sayRow(Layer layer) {
        Node row = scene().node(LeftColumn.node(layer));
        Node note = scene().node(Notes.NOTE);
        String text = row == null ? "" : row.speech();
        said = note == null ? text : text.isEmpty() ? note.speech() : text + facts.words().say(Texts.AND) + note.speech();
    }

    // for tests
    Ui ui() {
        return ui;
    }

    Cursor cursor() {
        return cursor;
    }

    Facts facts() {
        return facts;
    }
}
