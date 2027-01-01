package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LookStateTest {
    private static final RegionSource.Result PENDING = new RegionSource.Pending();
    private static final RegionSource.Result FAILED = new RegionSource.Failed(new IOException("no"));

    @Test
    void madeIsReadyWhateverElseIsAskedFor() {
        assertEquals(LookState.READY, LookState.of(LookState.Read.LANDS, PENDING, LookState.Texture.MADE, true));
        assertEquals(LookState.READY, LookState.of(LookState.Read.LANDS, null, LookState.Texture.MADE, false));
    }

    @Test
    void whatCannotBeDrawnIsSaidSo() {
        assertEquals(LookState.UNSUPPORTED, LookState.of(LookState.Read.NOTHING, null, LookState.Texture.NOT_YET, true));
        assertEquals(LookState.UNSUPPORTED, LookState.of(LookState.Read.LANDS, null, LookState.Texture.NOTHING, true));
        assertEquals(LookState.UNSUPPORTED, LookState.of(LookState.Read.NOT_YET, FAILED, LookState.Texture.NOT_YET, true));
    }

    @Test
    void preparingOnlyWhileSomethingIsUnderWay() {
        assertEquals(LookState.PREPARING, LookState.of(LookState.Read.NOT_YET, null, LookState.Texture.NOT_YET, true));
        assertEquals(LookState.PREPARING, LookState.of(LookState.Read.NOT_YET, PENDING, LookState.Texture.NOT_YET, false));
        assertEquals(LookState.PREPARING, LookState.of(LookState.Read.LANDS, null, LookState.Texture.NOT_YET, true));
        assertEquals(LookState.IDLE, LookState.of(LookState.Read.NOT_YET, null, LookState.Texture.NOT_YET, false));
        // read, its texture let go of since: made again when it is next carried or drawn
        assertEquals(LookState.IDLE, LookState.of(LookState.Read.LANDS, PENDING, LookState.Texture.NOT_YET, false));
    }
}
