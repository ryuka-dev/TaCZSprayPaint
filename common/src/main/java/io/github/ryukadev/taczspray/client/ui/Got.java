package io.github.ryukadev.taczspray.client.ui;

/**
 * One look a draw or a can gave, for the scenes that show it.
 *
 * @param fresh   the player did not have it
 * @param pity    the pity gave it
 * @param placed  what it was put on at once
 * @param pigment what it gave back as a duplicate
 * @param can     from a can or a case, which give nothing back; else from a draw paid with credits
 */
public record Got(String look, int grade, boolean fresh, boolean pity, Placed placed, long pigment, boolean can) {
    public enum Placed { NONE, EVERY_GUN, ITS_GUN }
}
