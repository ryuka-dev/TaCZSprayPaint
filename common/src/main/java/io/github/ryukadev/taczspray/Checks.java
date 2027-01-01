package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

/**
 * The verdicts of a development run (the self-test): each check is one log line {@code [check] PASS <name>: <detail>}
 * or {@code [check] FAIL ...}, and the run ends with {@code [check] summary: <n> passed, <m> failed}, which the scripts
 * that start the run read. A run that never logs its summary did not finish. Not part of the mod's behaviour.
 */
public final class Checks {
    public static final String SUMMARY = "[check] summary: ";
    private final Consumer<String> log;
    private int passed;
    private int failed;

    public Checks(Consumer<String> log) {
        this.log = log;
    }

    /**
     * What one of several runs that share a long list takes of it: {@code 2/3} is the second of every three, in the
     * list's order; null or empty is all of it. The runs together take each once.
     *
     * @throws IllegalArgumentException for a part that is none
     */
    public static <T> List<T> part(Collection<T> all, @Nullable String part) {
        if (part == null || part.isEmpty()) {
            return List.copyOf(all);
        }
        String[] of = part.split("/", -1);
        int which;
        int parts;
        try {
            which = Integer.parseInt(of[0]);
            parts = of.length == 2 ? Integer.parseInt(of[1]) : 0;
        } catch (NumberFormatException e) {
            parts = 0;
            which = 0;
        }
        if (which < 1 || which > parts) {
            throw new IllegalArgumentException("\"" + part + "\" is no part: write 1/2 for the first of every two");
        }
        List<T> out = new ArrayList<>();
        int i = 0;
        for (T t : all) {
            if (i++ % parts == which - 1) {
                out.add(t);
            }
        }
        return out;
    }

    /** Logs the verdict; returns {@code ok}. */
    public boolean check(String name, boolean ok, Object detail) {
        if (ok) {
            passed++;
        } else {
            failed++;
        }
        log.accept("[check] " + (ok ? "PASS " : "FAIL ") + name + ": " + detail);
        return ok;
    }

    public int failed() {
        return failed;
    }

    /** Logs the last line, with the counts. */
    public void summary() {
        log.accept(SUMMARY + passed + " passed, " + failed + " failed");
    }
}
