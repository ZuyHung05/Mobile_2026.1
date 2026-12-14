package vn.tv3.instructir.benchmark

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.restoration.RestorationRunner

/** Cấu hình một lần đo benchmark. Quy trình chuẩn của đồ án: warm-up 5 lần, đo 50 lần. */
data class BenchmarkConfig(
    val backend: RestorationEngine.Backend,
    val task: RestorationEngine.Task,
    /** Kích thước ảnh đo (lấy từ metadata của ảnh test đã chọn). */
    val imageWidth: Int,
    val imageHeight: Int,
    val warmupRuns: Int = DEFAULT_WARMUP_RUNS,
    val measuredRuns: Int = DEFAULT_MEASURED_RUNS,
) {
    init {
        require(imageWidth > 0 && imageHeight > 0) { "Kích thước ảnh đo không hợp lệ." }
        require(warmupRuns >= 0) { "Số lần warm-up không được âm." }
        require(measuredRuns >= 1) { "Cần ít nhất một lượt đo." }
    }

    companion object {
        const val DEFAULT_WARMUP_RUNS = 5
        const val DEFAULT_MEASURED_RUNS = 50
    }
}

enum class BenchmarkPhase { WARMING_UP, MEASURING }

/** Tiến độ gửi từ worker thread về ViewModel sau mỗi lượt chạy xong. */
data class BenchmarkProgress(
    val phase: BenchmarkPhase,
    val completed: Int,
    val total: Int,
)

/**
 * Kết quả đo thật từ một lần chạy. [averageMs] là trung bình cộng của đúng
 * [samplesMs] (chỉ các lượt đo, không gồm warm-up và không gồm thời gian khởi tạo engine).
 */
data class BenchmarkOutcome(
    val averageMs: Double,
    val minMs: Long,
    val maxMs: Long,
    val medianMs: Double,
    val samplesMs: List<Long>,
    val warmupRuns: Int,
    val measuredRuns: Int,
    val actualBackend: RestorationEngine.Backend,
    val fallbackReason: String?,
    /**
     * Thông tin phân vùng lấy từ `RestorationEngine.Result` của lượt đo cuối cùng.
     * CPU (kể cả AUTO fallback) → `true`; GPU → kết quả probe native (false khi probe không đo
     * được phân vùng trên thiết bị/lần chạy đó).
     */
    val partitionKnown: Boolean = false,
    /** Chỉ true khi probe native xác minh 100% op chạy GPU delegate (`gpuOpCount == totalOpCount`). */
    val fullGpu: Boolean = false,
    val gpuOpCount: Int = -1,
    val totalOpCount: Int = -1,
    val gpuPercentage: Float = -1f,
    /** Thời gian khởi tạo engine (load model), chỉ để tham khảo — không tính vào latency. */
    val engineInitMs: Long,
    /** Toàn bộ thời gian chạy (init + warm-up + đo), chỉ để tham khảo. */
    val totalElapsedMs: Long,
    val imageWidth: Int,
    val imageHeight: Int,
) {
    /** Ảnh lớn hơn một patch 256×256 → engine phải chia patch và ghép ảnh. */
    val isMultiPatch: Boolean
        get() = imageWidth > PATCH_SIZE || imageHeight > PATCH_SIZE

    companion object {
        /** Kích thước patch của engine InstructIR (TV1). */
        const val PATCH_SIZE = 256
    }
}

/** Thống kê của các lượt đo; tách hàm thuần để unit test JVM kiểm tra bằng mẫu biết trước. */
internal data class BenchmarkStats(
    val averageMs: Double,
    val minMs: Long,
    val maxMs: Long,
    val medianMs: Double,
)

internal fun computeBenchmarkStats(samples: LongArray): BenchmarkStats {
    require(samples.isNotEmpty()) { "Cần ít nhất một mẫu đo." }
    val sorted = samples.sortedArray()
    val medianMs = if (sorted.size % 2 == 1) {
        sorted[sorted.size / 2].toDouble()
    } else {
        (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
    }
    return BenchmarkStats(
        averageMs = samples.average(),
        minMs = sorted.first(),
        maxMs = sorted.last(),
        medianMs = medianMs,
    )
}

/** Hợp đồng để ViewModel test được bằng fake mà không cần engine TFLite. */
interface BenchmarkExecutor {
    suspend fun run(
        config: BenchmarkConfig,
        bitmap: Bitmap?,
        onProgress: (BenchmarkProgress) -> Unit,
    ): Result<BenchmarkOutcome>
}

/**
 * Chạy benchmark đúng quy trình của đồ án: engine được **tạo một lần** trên worker thread,
 * giữ sống qua warm-up và toàn bộ các lượt đo, rồi đóng trong `finally` trên cùng thread.
 *
 * - Thời gian khởi tạo engine (load model) được đo riêng và **không** cộng vào latency.
 * - Mỗi lượt đo bấm `System.nanoTime` quanh đúng lệnh `engine.restore` (end-to-end ở mức app:
 *   gồm tiền xử lý, inference, chia/ghép patch và hậu xử lý do engine thực hiện).
 * - Không có suspension point giữa tạo → dùng → đóng, nên engine luôn ở đúng một thread.
 * - Hủy giữa chừng: kiểm tra `ensureActive()` trước mỗi lượt; `finally` vẫn đóng engine.
 *   Một lượt restore đang chạy sẽ hoàn tất trước khi hủy có hiệu lực (engine không bị ngắt giữa chừng).
 */
class BenchmarkRunner internal constructor(
    private val engineFactory: RestorationRunner.EngineFactory,
    private val startProbe: (() -> DelegationProbe)? = null,
) : BenchmarkExecutor {

    constructor(context: Context) : this(DefaultEngineFactory(context.applicationContext), ::DelegationProbe)

    override suspend fun run(
        config: BenchmarkConfig,
        bitmap: Bitmap?,
        onProgress: (BenchmarkProgress) -> Unit,
    ): Result<BenchmarkOutcome> = withContext(Dispatchers.Default) {
        if (bitmap == null) {
            return@withContext Result.failure(
                IllegalArgumentException("Chưa có ảnh đo. Hãy chọn một ảnh test trước khi chạy benchmark."),
            )
        }

        val probe = startProbe?.invoke()
        val runStartedNs = System.nanoTime()
        var engine: RestorationRunner.EngineHandle? = null
        try {
            val initStartedNs = System.nanoTime()
            val activeEngine = engineFactory.create(config.backend)
            engine = activeEngine
            val engineInitMs = (System.nanoTime() - initStartedNs) / 1_000_000L
            ensureActive()

            var actualBackend: RestorationEngine.Backend? = null
            var lastOutput: RestorationRunner.EngineOutput? = null

            fun runOnce(label: String, measuring: Boolean): Long {
                val startedNs = System.nanoTime()
                val output = activeEngine.restore(bitmap, config.task)
                val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000L
                val outputBitmap = output.bitmap
                    ?: throw IllegalStateException("Engine trả về ảnh null ($label).")
                // Ảnh ra không dùng cho benchmark; trả bộ nhớ ngay để 50 lượt ảnh lớn không dồn GC.
                if (outputBitmap !== bitmap) outputBitmap.recycle()
                check(!measuring || actualBackend == null || actualBackend == output.backend) {
                    "Backend đổi từ $actualBackend sang ${output.backend} trong lúc đo. Hãy đo lại trên ${output.backend}."
                }
                actualBackend = output.backend
                lastOutput = output
                return elapsedMs
            }

            repeat(config.warmupRuns) { index ->
                ensureActive()
                runOnce("warm-up ${index + 1}/${config.warmupRuns}", measuring = false)
                onProgress(BenchmarkProgress(BenchmarkPhase.WARMING_UP, index + 1, config.warmupRuns))
            }

            val samples = LongArray(config.measuredRuns)
            repeat(config.measuredRuns) { index ->
                ensureActive()
                samples[index] = runOnce("lượt đo ${index + 1}/${config.measuredRuns}", measuring = true)
                onProgress(BenchmarkProgress(BenchmarkPhase.MEASURING, index + 1, config.measuredRuns))
            }

            val measuredBackend = checkNotNull(actualBackend)
            val measured = checkNotNull(lastOutput)
            val stats = computeBenchmarkStats(samples)
            val totalElapsedMs = (System.nanoTime() - runStartedNs) / 1_000_000L
            val logReport = if (measured.totalOpCount <= 0) probe?.finish(measuredBackend) else null
            Result.success(
                BenchmarkOutcome(
                    averageMs = stats.averageMs,
                    minMs = stats.minMs,
                    maxMs = stats.maxMs,
                    medianMs = stats.medianMs,
                    samplesMs = samples.toList(),
                    warmupRuns = config.warmupRuns,
                    measuredRuns = config.measuredRuns,
                    actualBackend = measuredBackend,
                    fallbackReason = measured.fallbackReason,
                    partitionKnown = measured.partitionKnown || logReport != null,
                    fullGpu = logReport?.let { it.gpuNodes == it.totalNodes } ?: measured.fullGpu,
                    gpuOpCount = logReport?.gpuNodes ?: measured.gpuOpCount,
                    totalOpCount = logReport?.totalNodes ?: measured.totalOpCount,
                    gpuPercentage = logReport?.gpuPercent?.toFloat() ?: measured.gpuPercentage,
                    engineInitMs = engineInitMs,
                    totalElapsedMs = totalElapsedMs,
                    imageWidth = config.imageWidth,
                    imageHeight = config.imageHeight,
                ),
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Result.failure(error)
        } catch (error: LinkageError) {
            // GPU delegate có thể ném UnsatisfiedLinkError/NoClassDefFoundError.
            Result.failure(error)
        } finally {
            if (engine != null) {
                try {
                    engine.close()
                } catch (closeError: Exception) {
                    // Không để lỗi đóng engine che mất kết quả/lỗi chính.
                } catch (closeError: LinkageError) {
                    // Tương tự với lỗi native khi đóng GPU delegate.
                }
            }
        }
    }

    private class DefaultEngineFactory(private val context: Context) :
        RestorationRunner.EngineFactory {

        override fun create(
            backend: RestorationEngine.Backend,
        ): RestorationRunner.EngineHandle = EngineHandleAdapter(RestorationEngine(context, backend))
    }

    private class EngineHandleAdapter(private val engine: RestorationEngine) :
        RestorationRunner.EngineHandle {

        override fun restore(
            bitmap: Bitmap,
            task: RestorationEngine.Task,
        ): RestorationRunner.EngineOutput {
            val result = engine.restore(bitmap, task)
            return RestorationRunner.EngineOutput(
                bitmap = result.bitmap,
                backend = result.backend,
                fallbackReason = result.fallbackReason,
                partitionKnown = result.partitionKnown,
                fullGpu = result.fullGpu,
                gpuOpCount = result.gpuOpCount,
                totalOpCount = result.totalOpCount,
                gpuPercentage = result.gpuPercentage,
            )
        }

        override fun close() = engine.close()
    }
}
