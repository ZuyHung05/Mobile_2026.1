package vn.tv1.restoration;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.util.Log;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Exercises the native probe directly, independently of {@link RestorationEngine}'s GPU
 * eligibility check. On the emulator this must load the library and return a reasoned UNKNOWN
 * without crashing; on a real GPU device it may return verified counts.
 */
@RunWith(AndroidJUnit4.class)
public final class GpuPartitionProbeDeviceTest {
    @Test public void probeMeasuresOrFailsClosedWithoutCrashing() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ByteBuffer model;
        try (AssetFileDescriptor descriptor =
                     context.getAssets().openFd("instructir/instructir-7d-fp32.tflite");
             FileInputStream input = descriptor.createInputStream()) {
            model = input.getChannel().map(FileChannel.MapMode.READ_ONLY,
                            descriptor.getStartOffset(), descriptor.getDeclaredLength())
                    .order(ByteOrder.nativeOrder());
        }

        int expectedOps = GpuPartitionProbe.operatorCount(model);
        assertTrue(expectedOps > 0);
        GpuPartitionProbe.PartitionInfo info = GpuPartitionProbe.probe(model);
        Log.i("TV1RestorationTest", "GPU_PARTITION_PROBE known=" + info.known +
                " gpuOps=" + info.gpuOpCount + " totalOps=" + info.totalOpCount +
                " fullGpu=" + info.fullGpu + " method=" + info.method);

        assertNotNull(info.method);
        assertFalse("Native probe library was not packaged or loaded: " + info.method,
                info.method.contains("native_unavailable"));
        if (info.known) {
            assertEquals(expectedOps, info.totalOpCount);
            assertTrue(info.gpuOpCount >= 0);
            assertTrue(info.gpuOpCount <= info.totalOpCount);
            assertEquals(info.gpuOpCount == info.totalOpCount, info.fullGpu);
            assertTrue("Unexpected probe source: " + info.method,
                    info.method.equals("telemetry") || info.method.equals("telemetry+reporter"));
        } else {
            assertTrue("Unknown results must carry a reason: " + info.method,
                    info.method.startsWith("UNKNOWN:"));
            assertFalse(info.fullGpu);
            assertEquals(-1, info.gpuOpCount);
            assertEquals(-1, info.totalOpCount);
        }
    }
}
