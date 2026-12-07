package vn.tv1.restoration;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Debug;
import android.util.Log;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.tensorflow.lite.gpu.CompatibilityList;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.InputStream;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

@RunWith(AndroidJUnit4.class)
public final class EngineDeviceTest {
    @Test public void cpuMatchesFiveReferences() throws Exception { verify(RestorationEngine.Backend.CPU, false); }
    @Test public void cpuMatchesFiveTiledReferences() throws Exception { verify(RestorationEngine.Backend.CPU, true); }

    @Test public void publicCpuRestoresLargeBitmap() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Context tests = InstrumentationRegistry.getInstrumentation().getContext();
        Bitmap input;
        try (InputStream in = tests.getAssets().open("references/deblurring_full_input.png")) {
            input = BitmapFactory.decodeStream(in);
        }
        assertEquals(1280, input.getWidth());
        assertEquals(720, input.getHeight());
        long nativeBefore = Debug.getNativeHeapAllocatedSize();
        try (RestorationEngine engine = new RestorationEngine(context, RestorationEngine.Backend.CPU)) {
            RestorationEngine.Result result = engine.restore(input, RestorationEngine.Task.DEBLURRING);
            assertEquals(RestorationEngine.Backend.CPU, result.backend);
            assertTrue(result.partitionKnown);
            assertFalse(result.fullGpu);
            assertEquals(0, result.gpuOpCount);
            assertEquals(-1, result.totalOpCount);
            assertEquals(0f, result.gpuPercentage, 0f);
            assertNull(result.fallbackReason);
            assertEquals(input.getWidth(), result.bitmap.getWidth());
            assertEquals(input.getHeight(), result.bitmap.getHeight());
            int[] pixels = new int[input.getWidth() * input.getHeight()];
            result.bitmap.getPixels(pixels, 0, input.getWidth(), 0, 0, input.getWidth(), input.getHeight());
            long difference = 0;
            int maxDifference = 0;
            try (DataInputStream ref = new DataInputStream(new BufferedInputStream(
                    tests.getAssets().open("references/deblurring_tiled_pytorch.f32"), 8192))) {
                for (int pixel : pixels) {
                    assertEquals(255, pixel >>> 24);
                    for (int channel = 0; channel < 3; channel++) {
                        float expected = Float.intBitsToFloat(Integer.reverseBytes(ref.readInt()));
                        int reference = (int) Math.rint(Math.max(0f, Math.min(1f, expected)) * 255f);
                        int actual = (pixel >>> (16 - channel * 8)) & 255;
                        int error = Math.abs(actual - reference);
                        difference += error;
                        maxDifference = Math.max(maxDifference, error);
                    }
                }
                assertEquals("Reference contains extra bytes", -1, ref.read());
            }
            double mae = (double) difference / (pixels.length * 3L * 255);
            Log.i("TV1RestorationTest", "PUBLIC_CPU size=1280x720 MAE=" + mae + " max_error_uint8=" + maxDifference +
                    " native_heap_before=" + nativeBefore + " native_heap_after=" + Debug.getNativeHeapAllocatedSize());
            assertTrue("Public bitmap output differs from reference: " + mae, mae <= 1e-4);
            assertTrue("Public bitmap output exceeds one level: " + maxDifference, maxDifference <= 1);
            result.bitmap.recycle();
        } finally {
            input.recycle();
        }
    }

    @Test public void gpuMatchesFiveReferencesWhenSupported() throws Exception {
        try (CompatibilityList list = new CompatibilityList()) {
            assumeTrue("GPU delegate unsupported on device", list.isDelegateSupportedOnThisDevice());
        }
        verify(RestorationEngine.Backend.GPU, false);
    }

    @Test public void gpuMatchesTiledReferencesWhenSupported() throws Exception {
        try (CompatibilityList list = new CompatibilityList()) {
            assumeTrue("GPU delegate unsupported on device", list.isDelegateSupportedOnThisDevice());
        }
        verify(RestorationEngine.Backend.GPU, true);
    }

    @Test public void gpuResultReportsVerifiedPartitionWhenProbeSucceeds() throws Exception {
        try (CompatibilityList list = new CompatibilityList()) {
            assumeTrue("GPU delegate unsupported on device", list.isDelegateSupportedOnThisDevice());
        }
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Bitmap input = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        input.eraseColor(0xff536781);
        try (RestorationEngine engine = new RestorationEngine(context, RestorationEngine.Backend.GPU)) {
            RestorationEngine.Result result = engine.restore(input, RestorationEngine.Task.DENOISING);
            assertEquals(RestorationEngine.Backend.GPU, result.backend);
            assertNull(result.fallbackReason);
            assertGpuPartition(result);
            result.bitmap.recycle();
        } finally {
            input.recycle();
        }
    }

    @Test public void publicApiAndAutoBackend() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Bitmap input = Bitmap.createBitmap(1, 257, Bitmap.Config.ARGB_8888);
        input.eraseColor(0xff536781);
        long nativeBefore = Debug.getNativeHeapAllocatedSize();
        RestorationEngine engine = new RestorationEngine(context, RestorationEngine.Backend.AUTO);
        try {
            RestorationEngine.Result first = engine.restore(input, RestorationEngine.Task.DENOISING);
            RestorationEngine.Result second = engine.restore(input, RestorationEngine.Task.DENOISING);
            Bitmap hardwareInput = input.copy(Bitmap.Config.HARDWARE, false);
            assertNotNull(hardwareInput);
            RestorationEngine.Result hardwareResult = engine.restore(hardwareInput, RestorationEngine.Task.DENOISING);
            assertEquals(1, first.bitmap.getWidth());
            assertEquals(257, first.bitmap.getHeight());
            assertEquals(first.backend, second.backend);
            for (int y = 0; y < input.getHeight(); y++) {
                assertEquals(first.bitmap.getPixel(0, y), second.bitmap.getPixel(0, y));
                assertEquals(first.bitmap.getPixel(0, y), hardwareResult.bitmap.getPixel(0, y));
                assertEquals(255, first.bitmap.getPixel(0, y) >>> 24);
            }
            if (first.backend == RestorationEngine.Backend.CPU) {
                assertNotNull(first.fallbackReason);
                assertTrue("AUTO fallback is a verified all-CPU run", first.partitionKnown);
                assertFalse(first.fullGpu);
                assertEquals(0, first.gpuOpCount);
                assertEquals(-1, first.totalOpCount);
                assertEquals(0f, first.gpuPercentage, 0f);
            } else {
                assertEquals(RestorationEngine.Backend.GPU, first.backend);
                assertGpuPartition(first);
            }
            Log.i("TV1RestorationTest", "AUTO backend=" + first.backend + " reason=" + first.fallbackReason +
                    " native_heap_before=" + nativeBefore + " native_heap_after=" + Debug.getNativeHeapAllocatedSize());
            first.bitmap.recycle();
            second.bitmap.recycle();
            hardwareResult.bitmap.recycle();
            hardwareInput.recycle();
        } finally {
            engine.close();
        }
        engine.close();
        try {
            engine.restore(input, RestorationEngine.Task.DENOISING);
            fail("A closed engine accepted a request");
        } catch (IllegalStateException expected) {
            // Expected lifecycle failure.
        }
        input.recycle();
    }

    private void verify(RestorationEngine.Backend backend, boolean tiled) throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Context tests = InstrumentationRegistry.getInstrumentation().getContext();
        try (RestorationEngine engine = new RestorationEngine(context, backend)) {
            for (RestorationEngine.Task task : RestorationEngine.Task.values()) {
                Bitmap bitmap;
                String inputName = task.asset + (tiled ? "_full_input.png" : "_input.png");
                String referenceName = task.asset + (tiled ? "_tiled_pytorch.f32" : "_pytorch.f32");
                try (InputStream in = tests.getAssets().open("references/" + inputName)) {
                    bitmap = BitmapFactory.decodeStream(in);
                }
                int width = bitmap.getWidth(), height = bitmap.getHeight();
                int[] pixels = new int[width * height];
                bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
                float[] rgb = new float[pixels.length * 3];
                for (int i = 0; i < pixels.length; i++) {
                    rgb[i*3] = ((pixels[i] >>> 16) & 255) / 255f;
                    rgb[i*3+1] = ((pixels[i] >>> 8) & 255) / 255f;
                    rgb[i*3+2] = (pixels[i] & 255) / 255f;
                }
                float[] actual = engine.restoreFloat(rgb, width, height, task);
                bitmap.recycle();
                pixels = null;
                rgb = null;
                float[] expected = new float[actual.length];
                double abs = 0, squared = 0;
                try (DataInputStream ref = new DataInputStream(new BufferedInputStream(
                        tests.getAssets().open("references/" + referenceName), 8192))) {
                    for (int i = 0; i < actual.length; i++) {
                        expected[i] = Float.intBitsToFloat(Integer.reverseBytes(ref.readInt()));
                        double delta = actual[i] - expected[i];
                        abs += Math.abs(delta);
                        squared += delta * delta;
                    }
                    assertEquals("Reference contains extra bytes", -1, ref.read());
                }
                double mae = abs / actual.length;
                double psnr = squared == 0 ? Double.POSITIVE_INFINITY : -10 * Math.log10(squared / actual.length);
                double ssim = ssim(expected, actual, width, height);
                Log.i("TV1RestorationTest", backend + " " + task + " tiled=" + tiled + " MAE=" + mae + " PSNR=" + psnr + " SSIM=" + ssim);
                assertTrue(task + " MAE=" + mae, mae <= (backend == RestorationEngine.Backend.CPU ? 1e-4 : 5e-4));
                assertTrue(task + " PSNR=" + psnr, psnr >= (backend == RestorationEngine.Backend.CPU ? 60 : 55));
                assertTrue(task + " SSIM=" + ssim, ssim >= (backend == RestorationEngine.Backend.CPU ? .999 : .995));
            }
        }
    }

    /**
     * A GPU run either carries verified probe counts or stays fully UNKNOWN. A partial/invented
     * partition is never acceptable.
     */
    private static void assertGpuPartition(RestorationEngine.Result result) {
        if (result.partitionKnown) {
            assertTrue(result.gpuOpCount >= 0);
            assertEquals(1387, result.totalOpCount);
            assertTrue(result.gpuOpCount <= result.totalOpCount);
            assertEquals(result.gpuOpCount == result.totalOpCount, result.fullGpu);
            assertEquals(100f * result.gpuOpCount / result.totalOpCount,
                    result.gpuPercentage, 1e-4f);
        } else {
            assertFalse(result.fullGpu);
            assertEquals(-1, result.gpuOpCount);
            assertEquals(-1, result.totalOpCount);
            assertEquals(-1f, result.gpuPercentage, 0f);
        }
    }

    // Same 7x7 uniform-window, sample-covariance convention as scikit-image.
    private static double ssim(float[] a, float[] b, int width, int height) {
        double total = 0;
        int windows = 0;
        for (int y = 3; y < height - 3; y++) {
            for (int x = 3; x < width - 3; x++) {
                for (int channel = 0; channel < 3; channel++) {
                    double sa = 0, sb = 0, saa = 0, sbb = 0, sab = 0;
                    for (int dy = -3; dy <= 3; dy++) {
                        for (int dx = -3; dx <= 3; dx++) {
                            int i = ((y + dy) * width + x + dx) * 3 + channel;
                            double va = Math.max(0, Math.min(1, a[i]));
                            double vb = Math.max(0, Math.min(1, b[i]));
                            sa += va; sb += vb; saa += va * va; sbb += vb * vb; sab += va * vb;
                        }
                    }
                    double ma = sa / 49, mb = sb / 49;
                    double varianceA = (saa / 49 - ma * ma) * 49 / 48;
                    double varianceB = (sbb / 49 - mb * mb) * 49 / 48;
                    double covariance = (sab / 49 - ma * mb) * 49 / 48;
                    total += ((2 * ma * mb + .0001) * (2 * covariance + .0009)) /
                            ((ma * ma + mb * mb + .0001) * (varianceA + varianceB + .0009));
                    windows++;
                }
            }
        }
        return total / windows;
    }
}
