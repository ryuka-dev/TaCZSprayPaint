package io.github.ryukadev.taczspray;

import com.google.gson.JsonParser;
import io.github.ryukadev.taczspray.Timeline.Channel;
import io.github.ryukadev.taczspray.client.MomentClock;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a finish does while its gun is inspected: read, checked, and played on its clock. */
class TimelineTest {
    private static final String SPIN = """
            [{"t": 1, "spin": 0}, {"t": 2, "spin": 360, "ease": "in"}, {"t": 4, "spin": 1800, "ease": "out"}]
            """;

    private static Timeline parse(String json) {
        return Timeline.parse(JsonParser.parseString(json));
    }

    private static String refused(String json) {
        return assertThrows(IllegalArgumentException.class, () -> parse(json)).getMessage();
    }

    @Test
    void aChannelRestsBeforeItsFirstFrameAndAfterItsLast() {
        Timeline t = parse(SPIN);
        assertEquals(4, t.seconds());
        assertEquals(0, t.at(Channel.SPIN, 0.5));
        assertEquals(0, t.at(Channel.SPIN, 1));
        assertEquals(1800, t.at(Channel.SPIN, 4));
        assertEquals(0, t.at(Channel.SPIN, 4.01));
        assertEquals(0, t.at(Channel.SPIN, Double.NaN));
        // a channel nothing names is at rest all along
        assertEquals(1, t.at(Channel.SIZE, 2));
        assertTrue(Double.isNaN(t.at(Channel.SWEEP, 2)));
    }

    @Test
    void aChannelMovesToAFrameAsThatFrameSaysTo() {
        Timeline t = parse(SPIN);
        // speeding up: a quarter of the way after half the time
        assertEquals(90, t.at(Channel.SPIN, 1.5), 1e-9);
        // slowing down: three quarters of the way after half the time
        assertEquals(360 + 1440 * 0.75, t.at(Channel.SPIN, 3), 1e-9);
        Timeline even = parse("[{\"t\": 0, \"lift\": 0}, {\"t\": 1, \"lift\": 2}, {\"t\": 3, \"lift\": 0, "
                + "\"ease\": \"in_out\"}]");
        assertEquals(1, even.at(Channel.LIFT, 0.5), 1e-9);
        assertEquals(1, even.at(Channel.LIFT, 2), 1e-9);
        assertTrue(even.at(Channel.LIFT, 1.2) > 1.9);
    }

    @Test
    void eachChannelGoesByTheFramesThatNameIt() {
        Timeline t = parse("[{\"t\": 0, \"glow\": 0}, {\"t\": 1, \"spin\": 0}, {\"t\": 2, \"glow\": 1}, "
                + "{\"t\": 3, \"spin\": 720}, {\"t\": 4, \"glow\": 0}]");
        assertEquals(0.5, t.at(Channel.GLOW, 1), 1e-9);
        assertEquals(360, t.at(Channel.SPIN, 2), 1e-9);
        assertEquals(0.5, t.at(Channel.GLOW, 3), 1e-9);
        assertTrue(t.movesItem());
        assertTrue(t.lights());
        assertFalse(parse(SPIN).lights());
    }

    @Test
    void theLightOfASweepIsThereOnlyBetweenItsFrames() {
        Timeline t = parse("[{\"t\": 1, \"sweep\": -0.2}, {\"t\": 2, \"sweep\": 1.2}]");
        assertTrue(Double.isNaN(t.at(Channel.SWEEP, 0.9)));
        assertEquals(0.5, t.at(Channel.SWEEP, 1.5), 1e-9);
        assertTrue(Double.isNaN(t.at(Channel.SWEEP, 2.1)));
        assertFalse(t.movesItem());
    }

    @Test
    void aChannelThatWouldJumpIsRefused() {
        assertTrue(refused("[{\"t\": 0, \"spin\": 0}, {\"t\": 1, \"spin\": 400}]").contains("whole number of turns"));
        assertTrue(refused("[{\"t\": 0, \"spin\": 90}, {\"t\": 1, \"spin\": 360}]").contains("whole number of turns"));
        assertTrue(refused("[{\"t\": 0, \"size\": 1}, {\"t\": 1, \"size\": 2}]").contains("begins and ends at 1"));
        assertTrue(refused("[{\"t\": 0, \"glow\": 0.5}, {\"t\": 1, \"glow\": 0}]").contains("begins and ends at 0"));
        assertTrue(refused("[{\"t\": 0, \"lift\": 0}]").contains("at least two frames"));
        // whole turns the other way are a rest too
        assertEquals(-720, parse("[{\"t\": 0, \"spin\": 0}, {\"t\": 1, \"spin\": -720}]").at(Channel.SPIN, 1));
        assertEquals(1080, parse("[{\"t\": 0, \"roll\": 0}, {\"t\": 1, \"roll\": 1080}]").at(Channel.ROLL, 1));
        assertThrows(IllegalArgumentException.class,
                () -> parse("[{\"t\": 0, \"roll\": 0}, {\"t\": 1, \"roll\": 400}]"));
    }

    @Test
    void whatIsOutOfOrderOrOutOfRangeIsRefused() {
        assertTrue(refused("[{\"t\": 1, \"spin\": 0}, {\"t\": 1, \"spin\": 360}]").contains("later than"));
        assertTrue(refused("[{\"t\": 0, \"spin\": 0}, {\"t\": 31, \"spin\": 360}]").contains("0 to 30"));
        assertTrue(refused("[{\"t\": 0, \"glow\": 0}, {\"t\": 1, \"glow\": 2}, {\"t\": 2, \"glow\": 0}]")
                .contains("\"glow\" is 0 to 1"));
        assertTrue(refused("[{\"t\": 0, \"size\": 1}, {\"t\": 1, \"size\": 9}, {\"t\": 2, \"size\": 1}]")
                .contains("\"size\" is 0.25 to 4"));
        assertTrue(refused("[{\"t\": 0, \"twirl\": 0}]").contains("not \"twirl\""));
        assertTrue(refused("[{\"t\": 0, \"spin\": 0, \"ease\": \"bounce\"}]").contains("linear, in, out or in_out"));
        assertTrue(refused("[{\"t\": 0}]").contains("at least one of"));
        assertTrue(refused("{\"t\": 0}").contains("a list of frames"));
        StringBuilder many = new StringBuilder("[");
        for (int i = 0; i <= Timeline.MAX_FRAMES; i++) {
            many.append(i == 0 ? "" : ",").append("{\"t\": ").append(i * 0.1).append(", \"spin\": 0}");
        }
        assertTrue(refused(many + "]").contains("at most 32 frames"));
    }

    @Test
    void aTimeLineThatIsTheSameIsEqual() {
        assertEquals(parse(SPIN), parse(SPIN));
        assertEquals(parse(SPIN).hashCode(), parse(SPIN).hashCode());
        assertFalse(parse(SPIN).equals(Timeline.NONE));
        assertTrue(Timeline.NONE.isEmpty());
        assertEquals(0, Timeline.NONE.seconds());
    }

    @Test
    void onceBegunTheClockPlaysToTheEndAndDoesNotBeginAgainMeanwhile() {
        MomentClock<String> clock = new MomentClock<>();
        assertTrue(Double.isNaN(clock.seconds("ak", Moment.INSPECT, 0)));
        assertTrue(clock.began("ak", Moment.INSPECT, 3, 1000));
        assertEquals(1.5, clock.seconds("ak", Moment.INSPECT, 2500));
        // inspecting again while it plays changes nothing
        assertFalse(clock.began("ak", Moment.INSPECT, 3, 2500));
        assertEquals(2.0, clock.seconds("ak", Moment.INSPECT, 3000));
        assertEquals(3.0, clock.seconds("ak", Moment.INSPECT, 4000));
        assertTrue(Double.isNaN(clock.seconds("ak", Moment.INSPECT, 4001)));
        // played out, it begins anew
        assertTrue(clock.began("ak", Moment.INSPECT, 3, 4001));
        assertEquals(0.0, clock.seconds("ak", Moment.INSPECT, 4001));
    }

    @Test
    void aLampThatIsAlwaysOnBlinksWhileItsGunIsInspected() {
        String json = """
                {"lit": 1,
                 "on_inspect": [{"t": 0, "glow": 0}, {"t": 1, "lit": 1}, {"t": 2, "lit": 0.5}, {"t": 3, "lit": 1},
                                {"t": 4, "glow": 0}]}
                """;
        Reactions lamp = Reactions.parse(JsonParser.parseString(json).getAsJsonObject());
        assertEquals(1, lamp.lit());
        assertTrue(lamp.usesLit());
        assertTrue(lamp.lights());
        assertFalse(lamp.movesItem());
        assertEquals(1, lamp.at(Channel.LIT, Reactions.Playing.NOTHING), "at rest it is on");
        assertEquals(0.75, lamp.at(Channel.LIT, new Reactions.Playing().with(Moment.INSPECT, 1.5, 100)), 1e-9);
        assertEquals(0.5, lamp.at(Channel.LIT, new Reactions.Playing().with(Moment.INSPECT, 2, 100)), 1e-9);
        assertEquals(1, lamp.at(Channel.LIT, new Reactions.Playing().with(Moment.INSPECT, 3.5, 100)),
                "its frames are done with it, and it rests where the finish does");
        assertEquals(1, lamp.rest(Channel.LIT));

        // a time line begins and ends where the finish rests, whatever that is
        String refused = assertThrows(IllegalArgumentException.class, () -> Reactions.parse(JsonParser.parseString(
                "{\"lit\": 1, \"on_inspect\": [{\"t\": 0, \"lit\": 0}, {\"t\": 1, \"lit\": 1}]}")
                .getAsJsonObject())).getMessage();
        assertTrue(refused.contains("on_inspect") && refused.contains("lit"), refused);
        assertThrows(IllegalArgumentException.class, () -> Reactions.parse(
                JsonParser.parseString("{\"lit\": 1.5}").getAsJsonObject()));
        assertEquals(Reactions.NONE, Reactions.parse(JsonParser.parseString("{\"v\": 1}").getAsJsonObject()));
        assertEquals(lamp, Reactions.parse(JsonParser.parseString(json).getAsJsonObject()));
        // a finish that is unlit at rest and comes on when inspected
        Reactions off = Reactions.parse(JsonParser.parseString(
                "{\"on_inspect\": [{\"t\": 0, \"lit\": 0}, {\"t\": 1, \"lit\": 1}, {\"t\": 2, \"lit\": 0}]}")
                .getAsJsonObject());
        assertEquals(0, off.lit());
        assertTrue(off.usesLit());
        assertEquals(1, off.at(Channel.LIT, new Reactions.Playing().with(Moment.INSPECT, 1, 0)));
    }

    @Test
    void theClockIsOneGunsAtATime() {
        MomentClock<String> clock = new MomentClock<>();
        clock.began("ak", Moment.INSPECT, 3, 0);
        assertTrue(Double.isNaN(clock.seconds("m4", Moment.INSPECT, 100)));
        // another gun's inspection takes the clock at once
        assertTrue(clock.began("m4", Moment.INSPECT, 2, 100));
        assertTrue(Double.isNaN(clock.seconds("ak", Moment.INSPECT, 200)));
        assertFalse(clock.playing("ak", 200).any());
        assertEquals(0.1, clock.playing("m4", 200).seconds(Moment.INSPECT), 1e-9);
        assertEquals(0.1, clock.seconds("m4", Moment.INSPECT, 200), 1e-9);
        clock.stop();
        assertTrue(Double.isNaN(clock.seconds("m4", Moment.INSPECT, 300)));
    }
}
