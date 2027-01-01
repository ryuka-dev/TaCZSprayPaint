package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.UnlockWire;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * What is pressed on a screen that shows what draws or cans gave, once it shows it: the plate under a reel that has
 * stopped, or all ten. Handed the same things as {@link ScreenState}.
 */
public final class ResultState {
    private final Host host;
    private final Wrap wrap;
    private final List<Got> got;
    private final boolean ten;
    @Nullable
    private final String lastGun;
    private Facts facts;
    private int picked;
    @Nullable
    private String gun;
    private final Cursor cursor;
    private final long from;
    private boolean closed;
    @Nullable
    private String said;
    /** What was put on every gun here, each with what they had before: the last is the one that can be taken back. */
    private final Deque<PutOn> onAll = new ArrayDeque<>();
    /** What was taken back last. */
    @Nullable
    private PutOn taken;
    /** When that was last pressed, or taken back. */
    private long turnedAt;

    /** @param before as the server told it: it tells nothing of a look it no longer has, and that is put back as no choice */
    private record PutOn(String look, @Nullable Chosen before) {
    }

    private ResultState(Host host, Metrics font, List<Got> got, boolean ten, @Nullable String lastGun, long now) {
        if (got.isEmpty()) {
            throw new IllegalArgumentException("nothing to show");
        }
        this.host = host;
        this.wrap = new Wrap(font);
        this.got = List.copyOf(got);
        this.ten = ten;
        this.lastGun = lastGun;
        this.facts = host.facts();
        this.from = now;
        this.turnedAt = now;
        this.cursor = new Cursor(layout());
        Node text = scene().node(ten ? ResultScenes.PULL + 0 : ResultScenes.TEXT);
        said = text == null ? null : text.speech();
    }

    /**
     * One look, under the reel.
     *
     * @param lastGun the gun looked at last, for when none that is carried takes the look
     * @param now     when the reel stopped; its buttons are not pressed for {@link ScreenState#GUARD} from then
     */
    public static ResultState reveal(Host host, Metrics font, Got got, @Nullable String lastGun, long now) {
        return new ResultState(host, font, List.of(got), false, lastGun, now);
    }

    public static ResultState ten(Host host, Metrics font, List<Got> got, @Nullable String lastGun, long now) {
        return new ResultState(host, font, got, true, lastGun, now);
    }

    /** Whether the screen is to be closed. */
    public boolean closed() {
        return closed;
    }

    /** What it is laid out from. */
    Facts facts() {
        return facts;
    }

    Cursor cursor() {
        return cursor;
    }

    public Scene scene() {
        return cursor.scene();
    }

    /** What is drawn now; the same list while that is the same. */
    public List<Op> drawn() {
        return cursor.drawn();
    }

    /** The look shown, and the gun it is on; the gun is null when there is none it goes on. */
    public Got shown() {
        return got.get(picked);
    }

    @Nullable
    public String gun() {
        return gun;
    }

    @Nullable
    public Node focused() {
        return cursor.focused();
    }

    @Nullable
    public Node looked() {
        return cursor.looked();
    }

    @Nullable
    public String takeSaid() {
        String s = said;
        said = null;
        return s;
    }

    public void update() {
        Facts next = host.facts();
        if (next.same(facts)) {
            facts = next;
            return;
        }
        if (!next.sameNames(facts)) {
            wrap.forget();
        }
        facts = next;
        // the server may refuse what the game showed as taken back: then it still can be
        if (taken != null && everyGunHas(taken)) {
            onAll.addLast(taken);
            taken = null;
        }
        cursor.show(layout());
    }

    public void point(double x, double y) {
        cursor.point(x, y);
    }

    public boolean click(double x, double y, long now) {
        cursor.point(x, y);
        Node n = scene().at(x, y, 0);
        if (n == null) {
            return false;
        }
        cursor.keys(false);
        cursor.focus(n);
        return press(n, now);
    }

    public boolean go(Sweep.Way way) {
        return cursor.go(way);
    }

    /** {@link ScreenState#toward}. */
    @Nullable
    public Node toward(Sweep.Way way) {
        return cursor.toward(way);
    }

    /** {@link ScreenState#focus}. */
    public void focus(String key) {
        cursor.put(key);
    }

    /** @param first whether the key was not down before */
    public boolean press(boolean first, long now) {
        cursor.keys(true);
        Node n = cursor.focused();
        return first && n != null && press(n, now);
    }

    private boolean press(Node n, long now) {
        if (now - from < ScreenState.GUARD) {
            return false;
        }
        if (!n.enabled()) {
            said = n.why().isEmpty() ? n.speech() : n.why();
            return false;
        }
        switch (n.act().kind()) {
            case PULL -> {
                picked = n.act().n();
                turnedAt = from;
                cursor.show(layout());
                said = n.speech();
            }
            case PUT_ON -> {
                if (gun != null) {
                    host.choose(UnlockWire.Layer.GUN, gun, Chosen.look(shown().look()));
                }
                closed = !ten;
                update();
            }
            case PUT_ON_ALL, TAKE_BACK -> {
                // the button is both: the second click of a double one is not meant for what the first made of it
                if (now - turnedAt < ScreenState.GUARD) {
                    return false;
                }
                turnedAt = now;
                if (takesBack()) {
                    taken = onAll.removeLast();
                    host.choose(UnlockWire.Layer.DEFAULT, null, taken.before());
                } else {
                    taken = null;
                    onAll.addLast(new PutOn(shown().look(), Chosen.of(facts.config().fallback())));
                    host.choose(UnlockWire.Layer.DEFAULT, null, Chosen.look(shown().look()));
                }
                update();
                Node button = scene().node(ResultScenes.PUT_ON_ALL);
                said = button == null ? null : button.speech();
            }
            case CLOSE -> closed = true;
            default -> {
                return false;
            }
        }
        return true;
    }

    /** Whether the look shown was the last put on every gun here, and they have it: else it was changed elsewhere since. */
    private boolean takesBack() {
        PutOn last = onAll.peekLast();
        return last != null && last.look().equals(shown().look()) && everyGunHas(last);
    }

    private boolean everyGunHas(PutOn what) {
        return Chosen.look(what.look()).equals(Chosen.of(facts.config().fallback()));
    }

    private Scene layout() {
        ScreenCounts.layOut();
        gun = facts.firstGun(shown().look(), lastGun);
        return ten ? ResultScenes.ten(facts, wrap, got, picked, gun, takesBack())
                : ResultScenes.reveal(facts, wrap, shown(), gun, takesBack());
    }
}
