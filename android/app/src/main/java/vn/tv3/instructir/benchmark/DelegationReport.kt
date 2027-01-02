package vn.tv3.instructir.benchmark

import android.os.Process
import android.util.Log
import java.io.IOException
import java.util.UUID
import vn.tv1.restoration.RestorationEngine.Backend

/** Counts refer to original nodes in the main inference graph, not preprocessing or partitions. */
data class DelegationReport(val totalNodes: Int, val gpuNodes: Int) {
    init {
        require(totalNodes > 0 && gpuNodes in 0..totalNodes)
    }

    val cpuNodes: Int get() = totalNodes - gpuNodes
    val gpuPercent: Double get() = 100.0 * gpuNodes / totalNodes
    val mode: String get() = when (gpuNodes) {
        0 -> "CPU"
        totalNodes -> "Full GPU"
        else -> "Hybrid"
    }
}

private const val TAG = "IRBenchmark"
private val replacement = Regex(
    """Replacing (\d+) out of (\d+) node\(s\) with delegate \((TfLiteGpuDelegateV2|TfLiteXNNPackDelegate)\) node, yielding \d+ partitions for subgraph 0\.?""",
)

internal fun parseDelegation(
    lines: Sequence<String>, pid: Int, tid: Int, id: String, backend: Backend,
): DelegationReport? {
    val entry = Regex("""^\s*\S+\s+\S+\s+$pid\s+$tid\s+I\s+($TAG|tflite)\s*:\s*(.*)$""")
    var started = false
    var report: DelegationReport? = null
    for (line in lines) {
        val (tag, message) = entry.matchEntire(line)?.destructured ?: continue
        if (tag == TAG) {
            if (message == "begin $id") started = true
            if (message == "end $id") return if (started) report else null
            continue
        }
        if (!started) continue
        val (countText, totalText, delegate) = replacement.matchEntire(message)?.destructured ?: continue
        val gpu = delegate == "TfLiteGpuDelegateV2"
        // XNNPACK can run after GPU delegation, when the execution plan is already smaller.
        if (gpu && backend != Backend.GPU || !gpu && backend != Backend.CPU) continue
        val count = countText.toIntOrNull() ?: return null
        val total = totalText.toIntOrNull() ?: return null
        if (report != null || count !in 1..total) return null
        report = DelegationReport(total, if (gpu) count else 0)
    }
    return null
}

/** LiteRT 1.4.2 exposes partition counts in its native log, not through InterpreterApi. */
internal class DelegationProbe {
    private val id = UUID.randomUUID().toString()
    private val pid = Process.myPid()
    private val tid = Process.myTid()

    init {
        Log.i(TAG, "begin $id")
    }

    fun finish(backend: Backend): DelegationReport? {
        Log.i(TAG, "end $id")
        return try {
            val process = ProcessBuilder(
                "/system/bin/logcat", "-b", "main", "-d", "-v", "threadtime", "--pid=$pid",
                "$TAG:I", "tflite:I", "*:S",
            ).redirectErrorStream(true).start()
            try {
                process.inputStream.bufferedReader().useLines { lines ->
                    parseDelegation(lines, pid, tid, id, backend)
                }
            } finally {
                process.destroy()
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }
}
