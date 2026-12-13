package io.github.ryukadev.taczspray;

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
