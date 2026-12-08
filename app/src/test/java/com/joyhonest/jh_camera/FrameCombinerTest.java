package com.joyhonest.jh_camera;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class FrameCombinerTest {
    @Test
    public void maximumSelectsTheHighestValueForEachColorChannel() {
        int first = 0xFF12A040;
        int second = 0xFF20A03F;

        assertEquals(0xFF20A040, FrameCombiner.maximum(first, second));
    }

    @Test
    public void averageCombinesSamplesAcrossMultipleFrames() {
        int mean = FrameCombiner.average(0, 0xFF000000, 0);
        mean = FrameCombiner.average(mean, 0xFF646464, 1);
        mean = FrameCombiner.average(mean, 0xFFC8C8C8, 2);

        assertEquals(0xFF646464, mean);
    }

    @Test
    public void digitalGainMultipliesChannelsAndClampsTo255() {
        assertEquals(0xFF3232FF,
                FrameCombiner.applyDigitalGain(0xFF1919A0, 20));
        assertEquals(0xFFFFFFFF,
                FrameCombiner.applyDigitalGain(0xFFFF8040, 40));
    }
}
