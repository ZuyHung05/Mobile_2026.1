package vn.tv1.restoration;

import java.util.Arrays;
import java.util.Random;

public final class PatchProcessorTest {
    public static void main(String[] args) {
        int[][] sizes = {{1, 1}, {1, 300}, {240, 240}, {256, 256}, {257, 257}, {481, 321}, {1000, 517}, {705, 33}};
        Random random = new Random(43);
        for (int[] size : sizes) {
            int w = size[0], h = size[1];
            float[] image = new float[w * h * 3];
            for (int i = 0; i < image.length; i++) image[i] = random.nextFloat();
            float[] output = PatchProcessor.restore(image, w, h, (in, out) -> System.arraycopy(in, 0, out, 0, in.length));
            float max = 0;
            for (int i = 0; i < image.length; i++) max = Math.max(max, Math.abs(image[i] - output[i]));
            if (max > 2e-6) throw new AssertionError(Arrays.toString(size) + " error " + max);
            System.out.println(w + "x" + h + " max_abs=" + max);
        }
        int[] expected = {0, 224, 225};
        if (!Arrays.equals(PatchProcessor.positions(481), expected)) throw new AssertionError("End patch placement");
        final int[] count = {0};
        float[] single = {0.1f, 0.2f, 0.3f};
        PatchProcessor.restore(single, 1, 1, (in, out) -> {
            count[0]++;
            for (int i = 0; i < in.length; i++) if (in[i] != single[i % 3]) throw new AssertionError("Edge padding");
            System.arraycopy(in, 0, out, 0, in.length);
        });
        if (count[0] != 1) throw new AssertionError("Unexpected patch count");
        final int[] patchIndex = {0};
        float[] blended = PatchProcessor.restore(new float[257 * 3], 257, 1, (in, out) -> {
            Arrays.fill(out, patchIndex[0]++);
        });
        for (int x = 1; x < 256; x++) {
            float expectedWeight = x / 256f;
            if (Math.abs(blended[x * 3] - expectedWeight) > 1e-6f) {
                throw new AssertionError("Blend mismatch at " + x + ": " + blended[x * 3]);
            }
        }
        try {
            PatchProcessor.restore(new float[3], 0, 1, (in, out) -> {});
            throw new AssertionError("Invalid dimensions accepted");
        } catch (IllegalArgumentException expectedException) { }
        System.out.println("All patch tests passed");
    }
}
