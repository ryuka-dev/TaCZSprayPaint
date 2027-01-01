package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.LookPick;
import io.github.ryukadev.taczspray.UnlockPool;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Collects a scene: the operations, the nodes, and what the pages share of both. Coordinates that are halved are
 * rounded as {@link Math#rint} does, half to even: what the pictures the pages are held to were drawn with.
 */
final class Pen {
    /** The page's margin. */
    static final int EDGE = 8;
    static final int HEADER = 24;
    private static final int NARROW = 400;

    final Facts facts;
    final Words words;
    final Wrap wrap;
    final int width;
    final int height;
    /** Too narrow for the balances beside the tabs: they are at the bottom. */
    final boolean narrow;
    final int top = HEADER + 6;
    final int bottom;

    private final List<Op> under = new ArrayList<>();
    private final List<Op> moving = new ArrayList<>();
    private final List<Op> over = new ArrayList<>();
    private final List<Node> nodes = new ArrayList<>();
    private List<Op> to = under;
    @Nullable
    private Scene.Scroll scroll;
    @Nullable
    private Scene.Stage stage;
    @Nullable
    private String focus;

    Pen(Facts facts, Wrap wrap) {
        this.facts = facts;
        this.words = Words.clean(facts.words());
        this.wrap = wrap;
        this.width = facts.width();
        this.height = facts.height();
        this.narrow = width < NARROW;
        this.bottom = height - (narrow ? 16 : 6);
    }

    /** What is drawn from here on scrolls, until {@link #scrolls}. */
    void beginMoving() {
        to = moving;
    }

    /** What was drawn since {@link #beginMoving} scrolls in there. */
    void scrolls(Scene.Scroll in) {
        scroll = in;
        to = under;
    }

    /** What a page beside the gun is drawn as. */
    record Part(List<Op> under, List<Op> moving, List<Node> nodes, @Nullable Scene.Scroll scroll) {
    }

    /** What the drawing adds, for {@link #put} to add to another pen of the same window. */
    Part part(Runnable drawing) {
        int ops = under.size();
        int before = nodes.size();
        drawing.run();
        return new Part(List.copyOf(under.subList(ops, under.size())), List.copyOf(moving),
                List.copyOf(nodes.subList(before, nodes.size())), scroll);
    }

    void put(Part part) {
        under.addAll(part.under);
        moving.addAll(part.moving);
        nodes.addAll(part.nodes);
        scroll = part.scroll;
    }

    /** What is drawn from here on is a box over the page: what is under it can be neither pointed at nor focused. */
    void beginBox() {
        to = over;
        nodes.clear();
    }

    void stage(Scene.Stage shown) {
        stage = shown;
    }

    void focus(String key) {
        focus = key;
    }

    Scene scene() {
        return new Scene(width, height, under, scroll, moving, over, nodes, stage, focus);
    }

    void node(Node node) {
        nodes.add(node);
    }

    /** A node of what is being drawn: it scrolls when that does. */
    Making node(String key, Node.Group group, Node.Role role, float x, float y, float w, float h) {
        return new Making(this, key, group, role, x, y, w, h, to == moving);
    }

    /** A node as it is put together; {@link #add} ends it. */
    static final class Making {
        private final Pen pen;
        private final String key;
        private final Node.Group group;
        private final Node.Role role;
        private final float x;
        private final float y;
        private final float w;
        private final float h;
        private final boolean moving;
        private final List<List<Op.Run>> tip = new ArrayList<>();
        private final List<String> speech = new ArrayList<>();
        private List<Op> over = List.of();
        private String why = "";
        private boolean enabled = true;
        private boolean spends;
        private boolean picked;

        private Making(Pen pen, String key, Node.Group group, Node.Role role, float x, float y, float w, float h,
                       boolean moving) {
            this.pen = pen;
            this.key = key;
            this.group = group;
            this.role = role;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.moving = moving;
        }

        /** Read out; more than one part is read as a list. Empty parts are left out. */
        Making says(String... parts) {
            speech.addAll(said(parts));
            return this;
        }

        /** Pressing it does nothing now, for this reason; null for a reason not to is none. */
        Making off(@Nullable String reason) {
            if (reason != null) {
                enabled = false;
                why = reason;
                if (!reason.isEmpty() && role == Node.Role.BUTTON) {
                    tip(reason, Tone.WARN);
                }
            }
            return this;
        }

        Making spends() {
            spends = true;
            return this;
        }

        Making picked(boolean is) {
            picked = is;
            return this;
        }

        Making tip(String line, int colour) {
            pen.wrap.wrap(line, TIP).forEach(l -> tip.add(List.of(new Op.Run(l, colour))));
            return this;
        }

        Making tip(List<Op.Run> line) {
            tip.add(line);
            return this;
        }

        Making over(List<Op> drawn) {
            over = drawn;
            return this;
        }

        void add(Act act) {
            pen.nodes.add(new Node(key, group, role, x, y, w, h, moving, enabled && act != Act.READ, spends, picked,
                    String.join(pen.words.say(Texts.AND), speech), why, tip, act, over));
        }
    }

    /** How wide the lines beside the mouse are at most. */
    static final int TIP = 220;

    void add(List<Op> drawn) {
        to.addAll(drawn);
    }

    // --- texts

    int width(String s) {
        return wrap.width(s);
    }

    int width(List<Op.Run> runs) {
        int w = 0;
        for (Op.Run r : runs) {
            w += width(r.text());
        }
        return w;
    }

    static Op.Run run(String s, int colour) {
        return new Op.Run(s, colour);
    }

    /** @return where the text ends */
    float text(String s, float x, float y, int colour) {
        return text(List.of(run(s, colour)), x, y);
    }

    float text(List<Op.Run> runs, float x, float y) {
        return text(runs, x, y, 1, true);
    }

    private float text(List<Op.Run> runs, float x, float y, int scale, boolean shadow) {
        List<Op.Run> said = runs.stream().filter(r -> !r.text().isEmpty()).toList();
        if (!said.isEmpty()) {
            to.add(new Op.Text(said, x, y, scale, shadow));
        }
        return x + width(runs) * scale;
    }

    void right(String s, float x1, float y, int colour) {
        right(List.of(run(s, colour)), x1, y);
    }

    void right(List<Op.Run> runs, float x1, float y) {
        text(runs, x1 - width(runs), y);
    }

    void centred(List<Op.Run> runs, float x, float y, int scale) {
        text(runs, (float) Math.rint(x - width(runs) * scale / 2.0), y, scale, true);
    }

    void centred(String s, float x, float y, int colour) {
        centred(List.of(run(s, colour)), x, y, 1);
    }

    /** @return below the last line */
    float lines(List<String> lines, float x, float y, int colour, int pitch) {
        for (String l : lines) {
            text(l, x, y, colour);
            y += pitch;
        }
        return y;
    }

    // --- shapes

    void fill(float x0, float y0, float x1, float y1, int argb) {
        to.add(new Op.Fill(x0, y0, x1, y1, argb));
    }

    void frame(float x0, float y0, float x1, float y1, int argb) {
        to.add(new Op.Frame(x0, y0, x1, y1, argb));
    }

    void icon(Op.Mark mark, float x, float y, int colour, boolean outlined) {
        to.add(new Op.Icon(mark, x, y, colour, outlined));
    }

    void swatch(String look, float x, float y, float w, float h, float tint) {
        to.add(new Op.Swatch(look, x, y, w, h, tint));
    }

    void gun(float x0, float y0, float x1, float y1) {
        to.add(new Op.Gun(x0, y0, x1, y1));
    }

    void silhouette(String gun, float x, float y, float w, float h) {
        to.add(new Op.Silhouette(gun, x, y, w, h));
    }

    void edit(float x, float y, float w, float h, String hint) {
        to.add(new Op.Edit(x, y, w, h, hint));
    }

    void button(String label, float x, float y, float w, float h, boolean on, String node) {
        to.add(new Op.Button(label, x, y, w, h, on ? Op.Face.ON : Op.Face.OFF, node));
    }

    /** How wide a small button (12 high) is. */
    int mini(String label) {
        return width(label) + 9;
    }

    /** A small button that ends at {@code x1}. @return where it begins */
    float mini(String label, float x1, float y, boolean on, String node) {
        float x = x1 - mini(label);
        button(label, x, y, mini(label), 12, on, node);
        return x;
    }

    /** How wide a plate (11 high) is. */
    int plate(String s) {
        return width(s) + 5;
    }

    /** Dark letters on a coloured ground. @return where it ends */
    float plate(String s, float x, float y, int rgb) {
        add(plated(s, x, y, rgb));
        return x + plate(s);
    }

    List<Op> plated(String s, float x, float y, int rgb) {
        return List.of(new Op.Fill(x, y, x + plate(s), y + 11, Tone.solid(rgb)),
                new Op.Text(List.of(run(s, Tone.INK)), x + 3, y + 2, 1, false));
    }

    /** A look's cell: its pattern, its grade's colour along the bottom, a thick white border when picked. */
    void tile(String look, int grade, float x, float y, float w, float h, float tint, boolean picked, int strip) {
        border(x, y, w, h, picked);
        swatch(look, x, y, w, h, tint);
        fill(x, y + h - strip, x + w, y + h, Tone.solid(Tone.grade(grade)));
    }

    /** The cell of the gun as it is: no pattern, but its outline, and a grey that is no grade's. */
    void plainTile(String gun, float x, float y, float w, float h, boolean picked) {
        border(x, y, w, h, picked);
        fill(x, y, x + w, y + h, Tone.PLAIN_CELL);
        silhouette(gun, x + 7, y + (h - 2) / 2 - (h - 14) / 2, w - 14, h - 14);
        fill(x, y + h - 4, x + w, y + h, Tone.solid(Tone.PLAIN_BAR));
    }

    private void border(float x, float y, float w, float h, boolean picked) {
        if (picked) {
            fill(x - 2, y - 2, x + w + 2, y + h + 2, Tone.solid(Tone.WHITE));
        } else {
            fill(x - 1, y - 1, x + w + 1, y + h + 1, Tone.BLACK);
        }
    }

    // --- names

    /** The parts as one list to be read out, without the empty ones. */
    String list(String... parts) {
        return String.join(say(Texts.AND), said(parts));
    }

    private static List<String> said(String... parts) {
        List<String> out = new ArrayList<>();
        for (String p : parts) {
            if (p != null && !p.isBlank()) {
                out.add(p);
            }
        }
        return out;
    }

    String say(String key, Object... args) {
        return words.say(key, args);
    }

    String amount(long n) {
        return Long.toString(n);
    }

    int grade(String look) {
        return facts.grade(look);
    }

    String look(String look) {
        return look.isEmpty() ? "" : words.look(look);
    }

    String gradeName(int grade) {
        return grade < 1 ? "" : say(Texts.grade(grade));
    }

    String pool(String key) {
        return key.equals(UnlockPool.PLAIN) ? say(Texts.POOL_PLAIN) : words.series(key);
    }

    /** What a gun's layer covers, as a heading; a gun without a type says so. */
    String layer(LookPick.Layer layer, String gun) {
        return scope(Texts.layer(layer), layer, gun);
    }

    /** The same inside a sentence. */
    String where(LookPick.Layer layer, String gun) {
        return scope(Texts.where(layer), layer, gun);
    }

    private String scope(String key, LookPick.Layer layer, String gun) {
        if (layer != LookPick.Layer.TYPE) {
            return say(key);
        }
        String type = facts.table().typeOf(gun);
        return type == null ? say(Texts.NO_TYPE) : say(key, words.type(type));
    }

    /** What is chosen, as it is written: a look in its grade's colour. */
    Op.Run choice(@Nullable Chosen c) {
        if (c == null) {
            return run(say(Texts.UNSET), Tone.HINT);
        }
        return switch (c.kind()) {
            case PLAIN -> run(say(Texts.PLAIN), Tone.WHITE);
            case FAVORITES, UNLOCKED -> run(say(Texts.random(c.kind())), Tone.WHITE);
            case LOOK -> run(look(c.look()), Tone.gradeText(grade(c.look())));
        };
    }

    /** Why a layer gives a gun nothing. */
    String why(LookPick.Skip why, @Nullable Chosen choice) {
        String look = choice == null ? "" : choice.look();
        if (why == LookPick.Skip.ONE_GUN_FINISH) {
            String gun = facts.boundTo(look);
            return say(Texts.BOUND, gun == null ? "" : words.gun(gun));
        }
        return say(Texts.skip(why), look.isEmpty() ? "" : look(look));
    }

    /** A look's name and grade for the lines beside the mouse. */
    List<List<Op.Run>> about(String look) {
        int grade = grade(look);
        List<List<Op.Run>> out = new ArrayList<>();
        out.add(List.of(run(look(look), Tone.WHITE)));
        if (grade > 0) {
            out.add(List.of(run(gradeName(grade), Tone.gradeText(grade)),
                    run("  " + say(Texts.GRADE_OF, grade, Finish.GRADES), Tone.HINT)));
        }
        return out;
    }
}
