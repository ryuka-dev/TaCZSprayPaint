package io.github.ryukadev.taczspray.client.region;

/**
 * A gun's file could not be read just now: the game's resources threw (a pack being closed by a reload, a zip that
 * does not open, a file another program holds). Says nothing about the file itself, so it is never kept as a reason
 * the gun has no region; the read is done again later. The loaders' readers turn whatever the game threw into this, so
 * that no type of theirs goes further.
 */
public final class ResourceUnavailable extends RuntimeException {
    public ResourceUnavailable(String what, Throwable cause) {
        super(what + ": " + cause, cause);
    }
}
