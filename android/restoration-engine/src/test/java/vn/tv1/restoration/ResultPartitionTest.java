package vn.tv1.restoration;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Verifies the partition-field contract exposed by {@link RestorationEngine.Result}. */
public final class ResultPartitionTest {
    @Test public void cpuRunReportsKnownZeroGpuPartition() {
        RestorationEngine.Result result = RestorationEngine.Result.cpu(null, null);
        assertEquals(RestorationEngine.Backend.CPU, result.backend);
        assertNull(result.fallbackReason);
        assertTrue(result.partitionKnown);
        assertFalse(result.fullGpu);
        assertEquals(0, result.gpuOpCount);
        assertEquals(-1, result.totalOpCount);
        assertEquals(0f, result.gpuPercentage, 0f);
    }

    @Test public void autoFallbackReportsKnownZeroGpuPartitionWithReason() {
        RestorationEngine.Result result = RestorationEngine.Result.cpu(null, "GPU initialization failed: no device");
        assertEquals(RestorationEngine.Backend.CPU, result.backend);
        assertEquals("GPU initialization failed: no device", result.fallbackReason);
        assertTrue("AUTO fallback is a verified CPU run", result.partitionKnown);
        assertFalse(result.fullGpu);
        assertEquals(0, result.gpuOpCount);
        assertEquals(-1, result.totalOpCount);
        assertEquals(0f, result.gpuPercentage, 0f);
    }

    @Test public void gpuRunNeverClaimsUnverifiedPartition() {
        RestorationEngine.Result result = RestorationEngine.Result.gpu(null);
        assertEquals(RestorationEngine.Backend.GPU, result.backend);
        assertNull(result.fallbackReason);
        assertFalse("LiteRT 1.4.2 Java API exposes no partition counters", result.partitionKnown);
        assertFalse(result.fullGpu);
        assertEquals(-1, result.gpuOpCount);
        assertEquals(-1, result.totalOpCount);
        assertEquals(-1f, result.gpuPercentage, 0f);
    }
}
