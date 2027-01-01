package io.github.ryukadev.taczspray.region;

/**
 * A gun's model, display, animation or texture the region generator cannot read: not as a TaCZ gun pack writes them,
 * in a way the generator does not support (box UV, a bone whose parent is missing), past a size limit, or numbers the
 * least squares does not take ({@link Gelsd32.OutsideCopiedPath}). The only failure the package gives for its input.
 * It is deterministic: the same bytes always fail the same way, on every machine, so a failure can be cached with the
 * input it came from and not tried again.
 *
 * <p>Nothing else the package throws is to be cached so: an {@link IllegalStateException} from {@link Trig} (its table
 * missing or damaged in the mod's own jar) is a fault of the build, not of the model, and says nothing about it.
 */
public class BadModelException extends RuntimeException {
    public BadModelException(String message) {
        super(message);
    }

    public BadModelException(String message, Throwable cause) {
        super(message, cause);
    }
}
