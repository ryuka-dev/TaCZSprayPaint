package io.github.ryukadev.taczspray.client;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The ring goes round evenly while use is held, tells who lets go early, and never says it worked by itself. */
class UseRingTest {
    private static final int LONG = 30;
    private final UseRing ring = new UseRing();

    /** Holds use from this tick for so many ticks, as the game tells it. */
    private void hold(int from, int ticks) {
        for (int i = 0; i < ticks; i++) {
            ring.used(from + i, i, LONG, true);
        }
    }

    /** Lets go after so many ticks. */
    private void letGo(int from, int ticks) {
        hold(from, ticks);
        ring.released(from + ticks, LONG - ticks);
        ring.stopped(from + ticks, true, false);
    }

    /** One use seen through, over long before tick 0. */
    private void once() {
        hold(-1000, LONG);
        ring.timeUp(-970);
        ring.stopped(-970, true, false);
        ring.answered(-970, true, true);
        assertFalse(ring.look(-900));
    }

    private void shows(double now, int cell, double alpha, double strong, double word) {
        assertTrue(ring.look(now), "something at " + now);
        assertEquals(cell, ring.cell(), "steps at " + now);
        assertEquals(alpha, ring.alpha(), 1e-4, "alpha at " + now);
        assertEquals(strong, ring.strong(), 1e-4, "strong at " + now);
        assertEquals(word, ring.word(), 1e-4, "word at " + now);
    }

    @BeforeEach
    void nothingAtFirst() {
        assertFalse(ring.shows());
        assertFalse(ring.look(0));
    }

    @Test
    void goesRoundEvenlyAndLeavesTheLastStepToTheServer() {
        hold(0, 1);
        shows(0, 5, 1, 0, 0);
        shows(0.99, 7, 1, 0, 0);
        hold(0, 16);
        shows(15, 31, 1, 0, 0);
        hold(0, LONG);
        shows(29.99, 56, 1, 0, 0);
        shows(35, 56, 1, 0, 0);
        ring.timeUp(36);
        ring.stopped(36, true, false);
        shows(36, 60, 1, 0, 0);
    }

    @Test
    void aTickThatCameLateDoesNotJump() {
        hold(0, 10);
        // the game skipped ticks of its own: what is left is what counts
        ring.used(20, 10, LONG, true);
        shows(20, 22, 1, 0, 0);
    }

    @Test
    void waitsForTheServerASecondAndGoes() {
        hold(0, LONG);
        ring.timeUp(30);
        ring.stopped(30, true, false);
        shows(50, 60, 1, 0, 0);
        shows(52.5, 60, 0.5, 0, 0);
        assertFalse(ring.look(55));
        assertFalse(ring.shows());
    }

    @Test
    void neverHeardFromWhileHeldItGoesTooAndStaysAway() {
        hold(0, 60);
        shows(50, 56, 1, 0, 0);
        assertFalse(ring.look(55));
        ring.used(60, 60, LONG, true);
        assertFalse(ring.look(60));
        ring.released(61, -31);
        ring.stopped(61, true, false);
        assertFalse(ring.look(61));
    }

    @Test
    void doneItStaysAMomentAndGoes() {
        hold(0, LONG);
        ring.timeUp(30);
        ring.stopped(30, true, false);
        ring.answered(30, true, true);
        shows(32, 60, 1, 0, 0);
        shows(33.5, 60, 0.5, 0, 0);
        assertFalse(ring.look(35));
    }

    @Test
    void letGoEarlyItSaysSoAndRunsBack() {
        letGo(0, 2);
        shows(2, 8, 1, 0, 0);
        shows(2.8, 8, 1, 0.5, 0.5);
        shows(8, 8, 1, 1, 1);
        assertTrue(ring.look(11.5));
        assertTrue(ring.cell() > 0 && ring.cell() < 9);
        shows(15, 0, 1, 1, 1);
        shows(40, 0, 1, 1, 1);
        shows(43, 0, 0.5, 1, 0.5);
        assertFalse(ring.look(46));
    }

    @Test
    void whoNeverSawItThroughIsToldEveryTime() {
        for (int i = 0; i < 4; i++) {
            letGo(i * 5000, 5);
            assertTrue(ring.look(i * 5000 + 10));
            assertEquals(1, ring.word());
            assertFalse(ring.look(i * 5000 + 100));
        }
    }

    @Test
    void whoKnowsIsNotToldUnlessTwiceSoon() {
        once();
        letGo(0, 5);
        shows(5, 14, 1, 0, 0);
        shows(6.2, 14, 0.5, 0, 0);
        assertFalse(ring.look(7.4));
        // from letting go to letting go: 299 ticks
        letGo(299, 5);
        shows(310, 14, 1, 1, 1);
        assertFalse(ring.look(400));
        letGo(604, 5);
        shows(609, 14, 1, 0, 0);
        assertFalse(ring.look(612));
    }

    @Test
    void oneThatWorkedBetweenStartsTheCountAnew() {
        once();
        letGo(0, 5);
        hold(20, LONG);
        ring.timeUp(50);
        ring.stopped(50, true, false);
        ring.answered(50, true, true);
        letGo(60, 5);
        shows(65, 14, 1, 0, 0);
    }

    @Test
    void pressedAgainTheWordAndTheClearRingStayAWhile() {
        letGo(0, 2);
        hold(20, 1);
        shows(20, 5, 1, 1, 1);
        shows(26, 15, 1, 1, 1);
        shows(29, 20, 1, 0.5, 0.5);
        shows(32, 25, 1, 0, 0);
        // let go again while it is still there: it does not blink
        letGo(20, 3);
        shows(23, 10, 1, 1, 1);
        shows(23.1, 10, 1, 1, 1);
    }

    @Test
    void pressedAgainAsItWasFadingGoesOnFromThere() {
        letGo(0, 2);
        shows(43, 0, 0.5, 1, 0.5);
        hold(43, 1);
        shows(43, 5, 1, 0.5, 0.5);
    }

    @Test
    void letGoOnceFullIsNoFaultOfTheirs() {
        hold(0, 31);
        ring.released(31, -1);
        ring.stopped(31, true, false);
        shows(31, 56, 1, 0, 0);
        shows(50, 56, 1, 0, 0);
        assertFalse(ring.look(55));
    }

    @Test
    void turnedDownItGoesAtOnceWordAndAll() {
        letGo(0, 2);
        assertTrue(ring.look(6));
        ring.answered(6, false, true);
        assertFalse(ring.look(6));
        // while held: gone until the use is over, and the next one shows again
        hold(100, 3);
        ring.answered(102, false, true);
        ring.used(103, 3, LONG, true);
        assertFalse(ring.look(103));
        ring.released(104, 26);
        ring.stopped(104, true, false);
        assertFalse(ring.look(104));
        hold(110, 1);
        assertTrue(ring.look(110));
    }

    @Test
    void anAnswerNobodyWaitsForIsOnlyRemembered() {
        ring.answered(0, false, true);
        assertFalse(ring.look(0));
        ring.answered(0, true, true);
        assertFalse(ring.look(0));
        letGo(10, 5);
        shows(15, 14, 1, 0, 0);
    }

    @Test
    void theServerSawItThroughAndTheClientLetGo() {
        letGo(0, 29);
        assertTrue(ring.look(31));
        ring.answered(31, true, true);
        shows(31, 60, 1, 0, 0);
        assertFalse(ring.look(36));
    }

    @Test
    void takenAwayMidUseItStaysAwayUntilTheNext() {
        hold(0, 5);
        ring.gone();
        ring.used(5, 5, LONG, true);
        assertFalse(ring.look(5));
        ring.released(6, 24);
        ring.stopped(6, true, false);
        assertFalse(ring.look(6));
        hold(10, 1);
        assertTrue(ring.look(10));
    }

    @Test
    void noLongerInHandItOnlyGoes() {
        hold(0, 5);
        ring.stopped(5, false, true);
        assertFalse(ring.look(5));
        hold(9, 1);
        shows(9, 5, 1, 0, 0);
    }

    /** From afar: let go of, and before the game says so the end of the tap before ends this use. */
    @Test
    void endedByTheTapBeforeAsItIsLetGoItIsLetGoEarly() {
        letGo(0, 2);
        hold(6, 2);
        ring.stopped(7.5, true, false);
        shows(8, 8, 1, 1, 1);
        shows(20, 0, 1, 1, 1);
        // held as long as it takes, it is no fault of theirs
        hold(100, LONG);
        ring.stopped(130, true, false);
        shows(131, UseRing.OPEN, 1, 0, 0);
        assertTrue(ring.awaits(131));
    }

    @Test
    void onlyWhatWorkedTeaches() {
        hold(0, LONG);
        ring.timeUp(30);
        ring.answered(30, false, true);
        letGo(100, 5);
        shows(106, 14, 1, 0.625, 0.625);
    }

    /** What was in hand before was seen through, or turned down; this has begun meanwhile. */
    @Test
    void anAnswerToAnotherLeavesThisOne() {
        hold(0, 5);
        ring.answered(4, false, false);
        shows(4, 12, 1, 0, 0);
        ring.answered(4, true, false);
        shows(4, 12, 1, 0, 0);
        ring.released(5, 25);
        // it did teach
        assertFalse(ring.look(8));
    }

    @Test
    void whatCameOfTheLastIsAwaitedAWhile() {
        hold(0, LONG);
        assertFalse(ring.awaits(29));
        ring.released(31, -1);
        assertTrue(ring.awaits(31));
        assertTrue(ring.awaits(54));
        // though nobody looks
        assertFalse(ring.awaits(55));
        hold(60, LONG);
        ring.released(91, -1);
        ring.answered(95, true, true);
        assertFalse(ring.awaits(95));
    }

    @Test
    void aUseBegunUnderAScreenIsNotShown() {
        ring.used(0, 0, LONG, false);
        assertFalse(ring.look(0));
        ring.used(1, 1, LONG, true);
        assertFalse(ring.look(1));
        ring.stopped(0, true, false);
        hold(5, 1);
        assertTrue(ring.look(5));
    }

    /** What was in hand is taken out of it in the inventory: the game does not tell that the use is over. */
    @Test
    void aUseWhoseEndIsNotToldDoesNotHideTheNext() {
        hold(0, 5);
        ring.used(5, 5, LONG, false);
        assertFalse(ring.look(5));
        hold(20, 1);
        assertTrue(ring.look(20));
        // nor does being turned down once the use is over
        hold(100, LONG);
        ring.timeUp(130);
        ring.stopped(130, true, false);
        ring.answered(131, false, true);
        assertFalse(ring.look(131));
        hold(140, 1);
        assertTrue(ring.look(140));
    }

    @Test
    void theEndOfTheLastTapReachingThisUseDoesNotBlinkIt() {
        letGo(0, 2);
        hold(7, 3);
        ring.stopped(10, true, true);
        assertTrue(ring.broken());
        shows(12, 10, 1, 1, 1);
        // the game begins it again: from the start, the word as it was
        hold(12, 1);
        assertFalse(ring.broken());
        shows(12, 5, 1, 1, 1);
    }

    /** Told between two ticks, with the time of the last one. */
    @Test
    void whatTheServerSaysDoesNotTakeItBack() {
        letGo(0, 2);
        hold(7, 9);
        assertTrue(ring.look(15.9));
        float word = ring.word();
        int cell = ring.cell();
        assertTrue(word > 0 && word < 1);
        ring.stopped(15, true, true);
        assertTrue(ring.look(15.95));
        assertEquals(word, ring.word());
        assertEquals(cell, ring.cell());
    }

    @Test
    void letGoBeforeTheGameBeganItAgainIsLetGoEarly() {
        letGo(0, 2);
        hold(100, 3);
        ring.stopped(103, true, true);
        ring.letGo(104);
        assertFalse(ring.broken());
        shows(106, 10, 1, 1, 1);
        ring.letGo(107);
        shows(119, 0, 1, 1, 1);
    }

    @Test
    void notBegunAgainItGoes() {
        hold(0, 3);
        ring.stopped(3, true, true);
        ring.letGo(9);
        assertFalse(ring.shows());
        hold(20, 3);
        ring.stopped(23, true, true);
        assertTrue(ring.look(28.9));
        assertFalse(ring.look(29));
        assertFalse(ring.shows());
        hold(0, 3);
        ring.stopped(3, true, true);
        assertTrue(ring.look(8.9));
        assertFalse(ring.look(9));
        assertFalse(ring.shows());
    }

    @Test
    void anotherPlayerObjectStartsAfresh() {
        hold(0, 5);
        ring.gone();
        ring.forget();
        hold(50, 1);
        assertTrue(ring.look(50));
    }

    /** Every cell the ring can ask for is in the picture, and each is what it says. */
    @Test
    void thePictureHasEveryCell() throws Exception {
        BufferedImage img = ImageIO.read(new File(
                "src/main/resources/assets/taczspray/textures/gui/spray_ring.png"));
        int side = UseRing.SIDE;
        assertEquals(side * UseRing.ACROSS, img.getWidth());
        assertEquals(side * UseRing.ACROSS, img.getHeight());
        int before = -1;
        int open = 0;
        for (int k = 0; k <= UseRing.CELLS; k++) {
            int lit = 0;
            for (int y = 0; y < side; y++) {
                for (int x = 0; x < side; x++) {
                    int ring = img.getRGB(UseRing.across(k, false) + x, UseRing.down(k, false) + y);
                    lit += ring == 0xFFFFFFFF ? 1 : 0;
                    if (k < UseRing.CELLS) {
                        // what is laid over it is there where it is not lit, and nowhere else
                        int more = img.getRGB(UseRing.across(k, true) + x, UseRing.down(k, true) + y);
                        boolean faint = ring >>> 24 == 140 || ring >>> 24 == 72;
                        assertEquals(faint, more >>> 24 != 0, k + " steps, at " + x + ", " + y);
                    }
                }
            }
            assertTrue(lit >= before && (k > 0 || lit == 0), k + " steps lit " + lit + " pixels");
            before = lit;
            open = k == UseRing.OPEN ? lit : open;
        }
        assertTrue(before > 45, "the whole ring is lit in the end: " + before);
        assertTrue(before - open >= 3, "what is left to the server is to be seen: " + (before - open));
    }
}
