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
        assertFalse("No probe result means the partition must stay unknown", result.partitionKnown);
        assertFalse(result.fullGpu);
        assertEquals(-1, result.gpuOpCount);
        assertEquals(-1, result.totalOpCount);
        assertEquals(-1f, result.gpuPercentage, 0f);
    }

    @Test public void gpuRunWithUnknownProbeStaysUnknown() {
        RestorationEngine.Result result = RestorationEngine.Result.gpu(null,
                GpuPartitionProbe.PartitionInfo.unknown("UNKNOWN:interpreter_create_failed"));
        assertEquals(RestorationEngine.Backend.GPU, result.backend);
        assertFalse(result.partitionKnown);
        assertFalse(result.fullGpu);
        assertEquals(-1, result.gpuOpCount);
        assertEquals(-1, result.totalOpCount);
        assertEquals(-1f, result.gpuPercentage, 0f);
    }

    @Test public void gpuRunWithVerifiedProbeReportsFullGpu() {
        RestorationEngine.Result result = RestorationEngine.Result.gpu(null,
                GpuPartitionProbe.PartitionInfo.verified(1387, 1387, "telemetry"));
        assertEquals(RestorationEngine.Backend.GPU, result.backend);
        assertNull(result.fallbackReason);
        assertTrue(result.partitionKnown);
        assertTrue(result.fullGpu);
        assertEquals(1387, result.gpuOpCount);
        assertEquals(1387, result.totalOpCount);
        assertEquals(100f, result.gpuPercentage, 1e-4f);
    }

    @Test public void gpuRunWithVerifiedProbeReportsHybrid() {
        RestorationEngine.Result result = RestorationEngine.Result.gpu(null,
                GpuPartitionProbe.PartitionInfo.verified(1000, 1387, "telemetry+reporter"));
        assertEquals(RestorationEngine.Backend.GPU, result.backend);
        assertNull(result.fallbackReason);
        assertTrue(result.partitionKnown);
        assertFalse(result.fullGpu);
        assertEquals(1000, result.gpuOpCount);
        assertEquals(1387, result.totalOpCount);
        assertEquals(100f * 1000 / 1387, result.gpuPercentage, 1e-4f);
    }

    @Test public void inconsistentProbeCountsStayUnknown() {
        GpuPartitionProbe.PartitionInfo tooMany =
                GpuPartitionProbe.PartitionInfo.verified(1388, 1387, "telemetry");
        assertFalse(tooMany.known);
        assertEquals(-1, tooMany.gpuOpCount);
        assertEquals(-1, tooMany.totalOpCount);
        assertFalse(tooMany.fullGpu);
        assertEquals("UNKNOWN:inconsistent_counts", tooMany.method);

        GpuPartitionProbe.PartitionInfo noTotal =
                GpuPartitionProbe.PartitionInfo.verified(0, 0, "telemetry");
        assertFalse(noTotal.known);
        assertEquals("UNKNOWN:inconsistent_counts", noTotal.method);
    }
}
