package io.github.ryukadev.taczspray.client.perf;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.function.ToDoubleFunction;

/**
 * How long each frame took, in an array of its own, for development checks that judge frames: {@link Meter} tells only
 * of this mod's own work, and of no frame by itself. A frame is from its start to the next one's, so that what is done
 * between frames counts too, and the first of a stretch is what was left of the frame it began in. One thread's.
 */
public final class Frames {
    private final long[] took;
    private int taken;
    private int lost;
    private long last;
    private long collected;
    private boolean taking;

    /** @param most how many are kept of one stretch: one with more of them is not judged ({@link Stretch#lost}) */
    public Frames(int most) {
        took = new long[most];
    }

    /** A stretch begins: called before what is looked at is done, so that doing it is in the first frame. */
    public void begin(long now) {
        taken = 0;
        lost = 0;
        last = now;
        collected = collected();
        taking = true;
    }

    /** At the start of every frame. */
    public void frame(long now) {
        if (!taking) {
            return;
        }
        if (taken < took.length) {
            took[taken++] = now - last;
        } else {
            lost++;
        }
        last = now;
    }

    /** How many frames the stretch has so far; 0 with none under way. */
    public int taken() {
        return taking ? taken : 0;
    }

    public Stretch end() {
        taking = false;
        return new Stretch(Arrays.copyOf(took, taken), lost, collected() - collected);
    }

    /** What the garbage collector has taken since the game started, in milliseconds. */
    private static long collected() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream()
                .mapToLong(GarbageCollectorMXBean::getCollectionTime).filter(t -> t > 0).sum();
    }

    /**
     * The frames of one stretch, in order, in nanoseconds.
     *
     * @param lost      how many there were past what was kept
     * @param collected milliseconds the garbage collector took meanwhile: told with the rest, since a slow frame may be
     *                  its doing, and taken off nothing
     */
    public record Stretch(long[] frames, int lost, long collected) {
        public int count() {
            return frames.length;
        }

        public double mean() {
            return frames.length == 0 ? Double.NaN : Arrays.stream(frames).average().orElseThrow() / 1e6;
        }

        /** In milliseconds; {@code of} from 0 to 1. */
        public double percentile(double of) {
            if (frames.length == 0) {
                return Double.NaN;
            }
            long[] sorted = frames.clone();
            Arrays.sort(sorted);
            return sorted[(int) Math.min(sorted.length - 1, Math.floor(of * sorted.length))] / 1e6;
        }

        public double max() {
            return percentile(1);
        }

        /** Whether it has {@code least} frames or more, all of them kept, and none of them took longer than that. */
        public boolean within(double ms, int least) {
            return lost == 0 && frames.length >= least && max() <= ms;
        }

        @Override
        public String toString() {
            int at = 0;
            for (int k = 1; k < frames.length; k++) {
                at = frames[k] > frames[at] ? k : at;
            }
            return frames.length == 0 ? "no frames" : String.format(Locale.ROOT,
                    "%d frames, mean %.2f p50 %.2f p99 %.2f max %.2f ms (frame %d), collector %d ms%s",
                    frames.length, mean(), percentile(0.5), percentile(0.99), max(), at + 1, collected,
                    lost == 0 ? "" : ", " + lost + " more not kept");
        }
    }

    /**
     * Stretches with something in them against stretches without it, taken in turn in the same run.
     *
     * @param with    the mean of what was measured of each stretch with it, in milliseconds
     * @param without the same without it
     * @param allowed how much more it may be: as much as the stretches without it are apart among themselves, or a
     *                tenth of theirs, whichever is more
     */
    public record Against(String measure, double with, double without, double allowed) {
        public boolean ok() {
            // not the other way round: what could not be measured is not within anything
            return with - without <= allowed;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%s %.2f against %.2f ms, %+.2f of %.2f allowed", measure, with, without,
                    with - without, allowed);
        }
    }

    /** The middle and the slowest hundredth of the frames of {@code with} against those of {@code without}. */
    public static List<Against> against(Collection<Stretch> with, Collection<Stretch> without) {
        return List.of(against("p50", with, without, s -> s.percentile(0.5)),
                against("p99", with, without, s -> s.percentile(0.99)));
    }

    private static Against against(String measure, Collection<Stretch> with, Collection<Stretch> without,
                                   ToDoubleFunction<Stretch> of) {
        double[] base = without.stream().mapToDouble(of).toArray();
        double mean = Arrays.stream(base).average().orElse(Double.NaN);
        double range = Arrays.stream(base).max().orElse(Double.NaN) - Arrays.stream(base).min().orElse(Double.NaN);
        return new Against(measure, with.stream().mapToDouble(of).average().orElse(Double.NaN), mean,
                Math.max(range, mean / 10));
    }
}
