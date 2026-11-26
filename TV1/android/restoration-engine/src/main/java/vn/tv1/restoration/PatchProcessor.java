package vn.tv1.restoration;

import java.util.ArrayList;
import java.util.List;

/** Platform-independent RGB patch processing. Input and output are interleaved float RGB. */
public final class PatchProcessor {
    public static final int PATCH = 256;
    public static final int STRIDE = 224;

    public interface Inference {
        void run(float[] input, float[] output);
    }

    private PatchProcessor() {}

    static int[] positions(int length) {
        if (length <= 0) throw new IllegalArgumentException("Image dimensions must be positive");
        if (length <= PATCH) return new int[]{0};
        List<Integer> positions = new ArrayList<>();
        positions.add(0);
        while (positions.get(positions.size() - 1) + PATCH < length) {
            int next = Math.min(positions.get(positions.size() - 1) + STRIDE, length - PATCH);
            positions.add(next);
        }
        return positions.stream().mapToInt(Integer::intValue).toArray();
    }

    private static float weight(int coordinate, int index, int[] positions) {
        float value = 1f;
        if (index > 0) {
            int overlap = positions[index - 1] + PATCH - positions[index];
            if (coordinate < overlap) value *= (coordinate + 1f) / (overlap + 1f);
        }
        if (index + 1 < positions.length) {
            int overlap = positions[index] + PATCH - positions[index + 1];
            if (coordinate >= PATCH - overlap) value *= (PATCH - coordinate) / (overlap + 1f);
        }
        return value;
    }

    public static float[] restore(float[] input, int width, int height, Inference inference) {
        if (width <= 0 || height <= 0 || (long) width * height * 3 != input.length) {
            throw new IllegalArgumentException("Expected a nonempty interleaved RGB image");
        }
        int[] xs = positions(width);
        int[] ys = positions(height);
        float[] sums = new float[input.length];
        float[] weights = new float[width * height];
        float[] tile = new float[PATCH * PATCH * 3];
        float[] output = new float[tile.length];
        for (int yi = 0; yi < ys.length; yi++) {
            for (int xi = 0; xi < xs.length; xi++) {
                int x0 = xs[xi], y0 = ys[yi];
                for (int y = 0; y < PATCH; y++) {
                    int sourceY = Math.min(y0 + y, height - 1);
                    for (int x = 0; x < PATCH; x++) {
                        int sourceX = Math.min(x0 + x, width - 1);
                        System.arraycopy(input, (sourceY * width + sourceX) * 3, tile, (y * PATCH + x) * 3, 3);
                    }
                }
                inference.run(tile, output);
                int validHeight = Math.min(PATCH, height - y0);
                int validWidth = Math.min(PATCH, width - x0);
                for (int y = 0; y < validHeight; y++) {
                    float wy = weight(y, yi, ys);
                    for (int x = 0; x < validWidth; x++) {
                        float w = wy * weight(x, xi, xs);
                        int pixel = (y0 + y) * width + x0 + x;
                        int source = (y * PATCH + x) * 3;
                        weights[pixel] += w;
                        for (int c = 0; c < 3; c++) sums[pixel * 3 + c] += output[source + c] * w;
                    }
                }
            }
        }
        for (int pixel = 0; pixel < weights.length; pixel++) {
            if (!(weights[pixel] > 0)) throw new IllegalStateException("Uncovered image pixel");
            for (int c = 0; c < 3; c++) sums[pixel * 3 + c] /= weights[pixel];
        }
        return sums;
    }
}
