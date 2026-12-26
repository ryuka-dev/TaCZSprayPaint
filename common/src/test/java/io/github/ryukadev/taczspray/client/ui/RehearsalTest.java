package io.github.ryukadev.taczspray.client.ui;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** What goes through the screens ahead leaves no class of theirs to be loaded while one is drawn. */
class RehearsalTest {
    private static final String PACKAGE = Rehearsal.class.getPackageName();
    /**
     * Not of the screens' frames: for checks ({@code Approved}, {@code Fits}, {@code Route}, {@code HeldKeys}), of the
     * connection, there since the player joined ({@code Asking}, {@code Wishes}, {@code Endings}), or used where nobody
     * waits for a frame.
     */
    private static final List<String> OTHERS = List.of("Approved", "Fits", "Route", "Asking", "Wishes", "Endings",
            "AskTwice", "GunPreview", "Outline", "ShownAs");

    /** Loads the mod's classes itself, and so has loaded none before it is asked. */
    private static final class Fresh extends URLClassLoader {
        Fresh(URL classes) {
            super(new URL[]{classes}, RehearsalTest.class.getClassLoader());
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.startsWith("io.github.ryukadev.")) {
                return super.loadClass(name, resolve);
            }
            synchronized (getClassLoadingLock(name)) {
                Class<?> c = findLoadedClass(name);
                return c != null ? c : findClass(name);
            }
        }

        boolean loaded(String name) {
            return findLoadedClass(name) != null;
        }
    }

    @Test
    void everyClassOfTheScreensIsLoaded() throws Exception {
        URL classes = Rehearsal.class.getProtectionDomain().getCodeSource().getLocation();
        try (Fresh fresh = new Fresh(classes)) {
            fresh.loadClass(Rehearsal.class.getName()).getMethod("run").invoke(null);
            Set<String> not = names(Path.of(classes.toURI())).filter(n -> !fresh.loaded(PACKAGE + "." + n))
                    .filter(n -> OTHERS.stream().noneMatch(o -> n.equals(o) || n.startsWith(o + "$")))
                    .collect(Collectors.toCollection(TreeSet::new));
            assertEquals(Set.of(), not);
        }
    }

    private static Stream<String> names(Path classes) throws IOException {
        try (Stream<Path> files = Files.list(classes.resolve(PACKAGE.replace('.', '/')))) {
            return files.map(f -> f.getFileName().toString()).filter(f -> f.endsWith(".class"))
                    .map(f -> f.substring(0, f.length() - 6)).toList().stream();
        }
    }

    /** Beside the screens, on a thread of its own, and again: nothing of it is kept. */
    @Test
    void itMayRunTwiceAtOnce() throws Exception {
        Thread other = new Thread(Rehearsal::run);
        Throwable[] thrown = {null};
        other.setUncaughtExceptionHandler((t, e) -> thrown[0] = e);
        other.start();
        assertDoesNotThrow(Rehearsal::run);
        other.join();
        assertEquals(null, thrown[0]);
    }
}
