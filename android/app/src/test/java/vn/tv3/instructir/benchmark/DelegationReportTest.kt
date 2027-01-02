package vn.tv3.instructir.benchmark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import vn.tv1.restoration.RestorationEngine.Backend

class DelegationReportTest {
    private val prefix = "12-14 02:28:09.891 32140 28111 I "
    private val start = "${prefix}IRBenchmark: begin abc"
    private val end = "${prefix}IRBenchmark: end abc"
    private fun record(count: Int, total: Int, delegate: String = "TfLiteGpuDelegateV2") =
        "${prefix}tflite  : Replacing $count out of $total node(s) with delegate ($delegate) node, yielding 1 partitions for subgraph 0."

    private fun read(vararg lines: String, backend: Backend = Backend.GPU) =
        parseDelegation(lines.asSequence(), 32140, 28111, "abc", backend)

    @Test
    fun onlyCountsCurrentMainGraphOnBenchmarkThread() {
        val result = read(
            record(4, 4), start, record(3, 3).replace("28111", "15000"),
            record(7, 7).replace("32140", "99999"), record(9, 9).replace("subgraph 0", "subgraph 1"),
            record(75, 100), record(25, 26, "TfLiteXNNPackDelegate"), end, record(6, 6),
        )!!
        assertEquals("Hybrid", result.mode)
        assertEquals(75, result.gpuNodes)
        assertEquals(25, result.cpuNodes)
        assertEquals(75.0, result.gpuPercent, 0.001)
    }

    @Test
    fun fullGpuAndCpuUseActualBackend() {
        assertEquals("Full GPU", read(start, record(1291, 1291), end)!!.mode)
        val cpu = read(start, record(5, 5, "TfLiteXNNPackDelegate"), end, backend = Backend.CPU)!!
        assertEquals("CPU", cpu.mode)
        assertEquals(5, cpu.cpuNodes)
        assertEquals(0, cpu.gpuNodes)
    }

    @Test
    fun neverInfersGpuCoverageFromMissingAmbiguousOrInvalidEvidence() {
        assertNull(read(start, end))
        assertNull(read(record(3, 3), end))
        assertNull(read(start, record(3, 3)))
        assertNull(read(start, record(3, 2), end))
        assertNull(read(start, record(0, 0), end))
        assertNull(read(start, record(3, 3), record(2, 3), end))
        assertNull(read(start, record(3, 3, "TfLiteXNNPackDelegate"), end))
        assertNull(read(start, record(3, 3), end, backend = Backend.CPU))
    }
}
