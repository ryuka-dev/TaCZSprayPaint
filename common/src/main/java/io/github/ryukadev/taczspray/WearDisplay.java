package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Whether wear shows on this server ({@code [wear] show} in the owner's settings), and when it does not, the wear each
 * finish is drawn at instead: the least it can come out with. Made on the server and sent with the catalog, so every
 * client draws a gun alike. Only what is drawn and told: the wear on a gun stays as it was rolled, and shows again when
 * the owner turns it on again.
 *
 * <p>The least wears go along because a client has no other source for them: the table of unlock mode is not sent in
 * spray mode, nor when it is too large. A finish named by none of them has 0, as nearly every one does.
 */
public final class WearDisplay {
    /** Wear as it is on the gun. */
    public static final WearDisplay SHOWN = new WearDisplay(true, Map.of());
    /** What it may be in bytes: an owner's 64 finishes are under 5 KiB, the rest is for data packs. */
    public static final int MOST_BYTES = 32 * 1024;
    private static final int VERSION = 1;

    /** A look's least wear on its finishes, but for the ones named in {@code odd} (by finish id). */
    private record Least(double usual, Map<String, Double> odd) {
    }

    private final boolean shown;
    private final Map<String, Least> leasts;

    private WearDisplay(boolean shown, Map<String, Least> leasts) {
        this.shown = shown;
        this.leasts = Collections.unmodifiableMap(new HashMap<>(leasts));
    }

    /** The setting as the file has it; anything but true or false is told to {@code problems}, and wear shows. */
    public static boolean shown(@Nullable Object value, Consumer<String> problems) {
        if (value instanceof Boolean on) {
            return on;
        }
        problems.accept("[wear] show = " + value + ": should be true or false; using true");
        return true;
    }

    /**
     * Wear hidden, for the finishes of {@code table}. More least wears than a message has room for (hundreds of looks
     * a data pack starts above 0) are told and left out: every finish is then drawn at 0.
     */
    public static WearDisplay hidden(FinishTable table, Consumer<String> problems) {
        Map<String, Map<String, FinishTable.Entry>> rows = new TreeMap<>();
        for (FinishTable.Entry e : table.entries()) {
            rows.computeIfAbsent(e.look(), look -> new TreeMap<>()).putIfAbsent(e.id(), e);
        }
        Map<String, Least> leasts = new HashMap<>();
        rows.forEach((look, byId) -> {
            double usual = LookTable.mostCommonWear(byId.values());
            Map<String, Double> odd = new LinkedHashMap<>();
            byId.forEach((id, e) -> {
                if (e.wearMin() != usual) {
                    odd.put(id, plain(e.wearMin()));
                }
            });
            if (usual != 0 || !odd.isEmpty()) {
                leasts.put(look, new Least(usual, odd));
            }
        });
        WearDisplay made = new WearDisplay(false, leasts);
        int bytes = made.encode().length;
        if (bytes > MOST_BYTES) {
            problems.accept("the least wear of " + leasts.size() + " looks is " + bytes + " bytes, more than a message "
                    + "has room for: with wear not shown, every finish is drawn at wear 0");
            return new WearDisplay(false, Map.of());
        }
        return made;
    }

    /** Whether wear shows: when not, nothing names it either. */
    public boolean shown() {
        return shown;
    }

    /** The wear a gun's finish is drawn at, {@code stored} being the one on the gun. Makes nothing. */
    public double wear(String id, String look, double stored) {
        if (shown) {
            return stored;
        }
        Least least = leasts.get(look);
        if (least == null) {
            return 0;
        }
        Double odd = least.odd().get(id);
        return odd != null ? odd : least.usual();
    }

    /**
     * The finish as it is drawn: {@code on}, the one on the gun, with the wear it shows and that wear's band. The same
     * value when that changes nothing.
     *
     * @param bandUppers where this server's wear bands end
     */
    public Finish drawn(Finish on, double[] bandUppers) {
        if (shown) {
            return on;
        }
        double wear = wear(on.id(), on.look(), on.wear());
        int band = Finish.band(wear, bandUppers);
        return Double.compare(wear, on.wear()) == 0 && band == on.band() ? on
                : new Finish(on.id(), on.look(), on.grade(), band, wear, on.patternNo(), on.wearNo());
    }

    /** {@code -0.0} as {@code 0.0}: a texture is kept by the wear's bits. */
    private static double plain(double wear) {
        return wear + 0.0;
    }

    // --- on the wire

    public byte[] encode() {
        UnlockWire.Out out = new UnlockWire.Out();
        out.raw(VERSION);
        out.raw(shown ? 1 : 0);
        if (!shown) {
            out.varInt(leasts.size());
            // sorted, so that equal values encode alike
            new TreeMap<>(leasts).forEach((look, least) -> {
                out.text(look);
                out.dbl(least.usual());
                out.varInt(least.odd().size());
                new TreeMap<>(least.odd()).forEach((id, wear) -> {
                    out.text(id);
                    out.dbl(wear);
                });
            });
        }
        return out.bytes();
    }

    /**
     * What a server sent. Outside input: gives a value or throws {@link UnlockWire.Bad}, and holds no more than its
     * bytes say.
     */
    public static WearDisplay decode(byte[] bytes) {
        if (bytes.length > MOST_BYTES) {
            throw new UnlockWire.Bad("too long");
        }
        UnlockWire.In in = new UnlockWire.In(bytes);
        int version = in.raw();
        if (version != VERSION) {
            throw new UnlockWire.Bad("version " + version);
        }
        int shown = in.raw();
        if (shown > 1) {
            throw new UnlockWire.Bad("neither shown nor hidden");
        }
        Map<String, Least> leasts = new HashMap<>();
        if (shown == 0) {
            // a look's entry is at least a letter and its length, a wear and a count; an odd one's lacks the count
            for (int looks = in.count(MOST_BYTES, 11); looks > 0; looks--) {
                String look = in.text(Finish.NAME);
                double usual = plain(in.dbl());
                Map<String, Double> odd = new LinkedHashMap<>();
                for (int odds = in.count(MOST_BYTES, 10); odds > 0; odds--) {
                    if (odd.put(in.text(Finish.NAME), plain(in.dbl())) != null) {
                        throw new UnlockWire.Bad("a finish twice");
                    }
                }
                if (leasts.put(look, new Least(usual, odd)) != null) {
                    throw new UnlockWire.Bad("a look twice");
                }
            }
        }
        in.end();
        return shown == 1 ? SHOWN : new WearDisplay(false, leasts);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof WearDisplay w && shown == w.shown && leasts.equals(w.leasts);
    }

    @Override
    public int hashCode() {
        return leasts.hashCode() * 31 + Boolean.hashCode(shown);
    }

    @Override
    public String toString() {
        return shown ? "WearDisplay[shown]" : "WearDisplay[hidden, " + leasts.size() + " looks start above 0]";
    }
}
