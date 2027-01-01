package io.github.ryukadev.taczspray;

import javax.annotation.Nullable;
import java.util.Optional;

/**
 * What the settings page is filled in with: the settings of {@code settings.toml} that matter in a single-player game
 * and those of {@code client.toml}, as the files have them and as the player left them. Nothing is written until the
 * player is done, and then only what they changed: a value the page does not understand stays in the file as its owner
 * wrote it, and is shown as the default the game uses in its place, until someone picks another.
 *
 * @param defaultMode  the mode a new world starts in
 * @param craftCans    whether cans and cases can be crafted in unlock mode
 * @param wear         whether painted guns show how worn they are
 * @param glass        whether glass is see-through under a shader pack
 * @param displayGuns  how many guns on display blocks are drawn with their paint
 * @param heldGuns     how many guns on others are drawn with their paint
 * @param closeWhenHurt whether taking damage closes the My Finishes screen
 */
public record SettingsForm(Field<Mode> defaultMode, Field<Boolean> craftCans, Field<Boolean> wear, Field<Boolean> glass,
                           Field<Integer> displayGuns, Field<Integer> heldGuns, Field<Boolean> closeWhenHurt) {
    /** The highest a number of guns may be, as {@code client.toml} takes it. */
    public static final int MOST_GUNS = 4096;

    /** What is said below a setting. */
    public enum Problem {
        NONE,
        /** The file's value is none this setting can have: the default is shown, and used. */
        BAD_IN_FILE,
        /** What is typed is no value; there is nothing to save. */
        OUT_OF_RANGE
    }

    /** One setting. Client thread only. */
    public static final class Field<T> {
        @Nullable
        private final T inFile;
        @Nullable
        private T value;
        private boolean touched;

        /**
         * @param inFile    the file's value, or null when it is none this setting can have
         * @param otherwise what is used then
         */
        public Field(@Nullable T inFile, T otherwise) {
            this.inFile = inFile;
            this.value = inFile != null ? inFile : otherwise;
        }

        /** What is picked now; null while what is typed is no value. */
        @Nullable
        public T value() {
            return value;
        }

        public void set(@Nullable T value) {
            this.value = value;
            touched = true;
        }

        public Problem problem() {
            if (value == null) {
                return Problem.OUT_OF_RANGE;
            }
            return inFile == null && !touched ? Problem.BAD_IN_FILE : Problem.NONE;
        }

        /** The value to write, or empty when the file is to be left alone: nothing was picked, or what it has already. */
        public Optional<T> toWrite() {
            return touched && value != null && !value.equals(inFile) ? Optional.of(value) : Optional.empty();
        }
    }

    /** Whether every setting has a value, so that there is something to save. */
    public boolean canSave() {
        return displayGuns.value() != null && heldGuns.value() != null;
    }

    public static Field<Mode> mode(@Nullable Object inFile) {
        return new Field<>(Mode.parse(inFile instanceof String s ? s : null).orElse(null), Mode.SPRAY);
    }

    public static Field<Boolean> flag(@Nullable Object inFile, boolean otherwise) {
        return new Field<>(inFile instanceof Boolean on ? on : null, otherwise);
    }

    public static Field<Integer> guns(int inFile, int otherwise) {
        return new Field<>(inFile >= 0 && inFile <= MOST_GUNS ? inFile : null, otherwise);
    }

    /** What is typed as a number of guns, or null when it is not a whole number from 0 to {@link #MOST_GUNS}. */
    @Nullable
    public static Integer typed(String text) {
        if (text.isEmpty() || text.length() > 9 || !text.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return null;
        }
        int n = Integer.parseInt(text);
        return n <= MOST_GUNS ? n : null;
    }
}
