package com.joyhonest.jh_camera;

final class FrameCombiner {
    private FrameCombiner() {
    }

    static int maximum(int first, int second) {
        int red = Math.max((first >>> 16) & 0xFF, (second >>> 16) & 0xFF);
        int green = Math.max((first >>> 8) & 0xFF, (second >>> 8) & 0xFF);
        int blue = Math.max(first & 0xFF, second & 0xFF);
        return 0xFF000000 | red << 16 | green << 8 | blue;
    }

    static int average(int previousMean, int sample, int previousSamples) {
        if (previousSamples == 0) {
            return 0xFF000000 | (sample & 0x00FFFFFF);
        }

        int totalSamples = previousSamples + 1;
        int red = ((((previousMean >>> 16) & 0xFF) * previousSamples)
                + ((sample >>> 16) & 0xFF) + totalSamples / 2) / totalSamples;
        int green = ((((previousMean >>> 8) & 0xFF) * previousSamples)
                + ((sample >>> 8) & 0xFF) + totalSamples / 2) / totalSamples;
        int blue = (((previousMean & 0xFF) * previousSamples)
                + (sample & 0xFF) + totalSamples / 2) / totalSamples;
        return 0xFF000000 | red << 16 | green << 8 | blue;
    }
}
