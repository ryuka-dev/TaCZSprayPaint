package io.github.ryukadev.taczspray.region;

/**
 * A gun's model, display or animation the region generator cannot read: not as a TaCZ gun pack writes them, or in a
 * way the generator does not support (box UV, a bone whose parent is missing). The same input always fails the same
 * way, so a failure can be kept and not tried again.
 */
public final class BadModelException extends RuntimeException {
    public BadModelException(String message) {
        super(message);
    }

    public BadModelException(String message, Throwable cause) {
        super(message, cause);
    }
}
