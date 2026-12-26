package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.ui.Rehearsal;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Has the classes of unlock mode's screens loaded before one is opened ({@link Rehearsal}), once a game, on a thread of
 * its own that ends with it. A screen opened meanwhile loads what it needs as it always would.
 */
final class ScreensAhead {
    private static final AtomicBoolean BEGUN = new AtomicBoolean();

    private ScreensAhead() {
    }

    /** The server has said that this is a world in unlock mode. */
    static void begin() {
        if (BEGUN.compareAndSet(false, true)) {
            Thread t = new Thread(ScreensAhead::run, "taczspray-screens");
            t.setDaemon(true);
            t.start();
        }
    }

    private static void run() {
        long since = System.nanoTime();
        try {
            // nothing of these is drawn or asked of the game here: their fields are constants and empty tables
            for (Class<?> c : List.of(FinishesScreen.class, UnlockResultScreen.class, SceneScreen.class,
                    SceneWidget.class, ScenePainter.class, ScreenFacts.class, StageGun.class, PreviewedGun.class,
                    GunModel.class, Silhouettes.class, Swatches.class, HeldKeys.class)) {
                load(c);
            }
            GunModel.rehearse();
            Rehearsal.run();
        } catch (RuntimeException | LinkageError | ClassNotFoundException e) {
            // only time is lost: the screens load them themselves
            TaczSpray.LOG.warn("Unlock mode's screens were not made ready ahead", e);
            return;
        }
        TaczSpray.LOG.debug("Unlock mode's screens made ready in {} ms", (System.nanoTime() - since) / 1_000_000);
    }

    /** With the classes in it. */
    private static void load(Class<?> c) throws ClassNotFoundException {
        Class.forName(c.getName(), true, c.getClassLoader());
        for (Class<?> inner : c.getDeclaredClasses()) {
            load(inner);
        }
    }
}
