package vn.tv3.instructir.restoration

import android.content.Context
import android.graphics.Bitmap
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import vn.tv1.restoration.RestorationEngine

/**
 * Kết quả của một lần chạy restore trọn vòng đời engine.
 *
 * Các field phân vùng lấy nguyên từ `RestorationEngine.Result`:
 * - CPU (kể cả AUTO fallback): `partitionKnown = true`, `fullGpu = false`,
 *   `gpuOpCount = 0`, `totalOpCount = -1`, `gpuPercentage = 0`.
 * - GPU: probe native của engine đo phân vùng graph — `partitionKnown = true` kèm số op thật
 *   (`fullGpu = gpuOpCount == totalOpCount`) khi probe chạy được; `partitionKnown = false`,
 *   các số = `-1` khi probe không đo được (VD emulator, thiếu native lib).
 * - Giá trị mặc định (`false`/`-1`) mang nghĩa "chưa xác định", không khẳng định gì.
 */
data class RestorationOutcome(
    val bitmap: Bitmap,
    /** Backend thực tế engine đã dùng (AUTO fallback thì đây là CPU). */
    val backend: RestorationEngine.Backend,
    /** Lý do fallback, null nếu không fallback. */
    val fallbackReason: String?,
    /** Thời gian quanh đúng lệnh engine.restore (System.nanoTime), mili-giây. */
    val elapsedMs: Long,
    /** Engine xác nhận thông tin phân vùng op GPU/CPU cho lần chạy này. */
    val partitionKnown: Boolean = false,
    /** Chỉ true khi probe native xác minh toàn bộ op chạy GPU delegate (`gpuOpCount == totalOpCount`). */
    val fullGpu: Boolean = false,
    /** Số op delegated cho GPU; 0 với CPU, -1 khi chưa xác định. */
    val gpuOpCount: Int = -1,
    /** Tổng số op của graph; -1 khi chưa xác định. */
    val totalOpCount: Int = -1,
    /** `gpuOpCount / totalOpCount * 100`; 0 với CPU, -1 khi chưa xác định. */
    val gpuPercentage: Float = -1f,
    /** Kích thước trung gian khi bật thu nhỏ trước khi khôi phục; null nếu giữ nguyên gốc. */
    val workingWidth: Int? = null,
    val workingHeight: Int? = null,
)

/**
 * Hợp đồng tối thiểu để ViewModel có thể test bằng fake mà không cần engine TFLite.
 */
interface RestoreExecutor {
    suspend fun restore(
        backend: RestorationEngine.Backend,
        task: RestorationEngine.Task,
        bitmap: Bitmap?,
    ): Result<RestorationOutcome>

    suspend fun restore(
        backend: RestorationEngine.Backend,
        task: RestorationEngine.Task,
        bitmap: Bitmap?,
        maxWorkingDimension: Int?,
    ): Result<RestorationOutcome> = restore(backend, task, bitmap)
}

/**
 * Wrapper quanh [RestorationEngine]: tạo -> restore -> đóng engine trong **một** khối
 * `Dispatchers.Default`. Không có điểm suspend nào giữa các bước nên engine luôn được
 * tạo, dùng và đóng trên cùng một thread (yêu cầu của TV1).
 *
 * - Lỗi (init/restore/ảnh null/engine trả ảnh null) trả về [Result.failure], không ném ra UI.
 * - Hủy coroutine: engine vẫn được đóng trong `finally`, rồi [CancellationException] được
 *   ném tiếp để job kết thúc ở trạng thái cancelled.
 */
class RestorationRunner internal constructor(
    private val engineFactory: EngineFactory,
    private val scaler: BitmapScaler = AndroidBitmapScaler,
) : RestoreExecutor {

    constructor(context: Context) : this(DefaultEngineFactory(context.applicationContext))

    override suspend fun restore(
        backend: RestorationEngine.Backend,
        task: RestorationEngine.Task,
        bitmap: Bitmap?,
    ): Result<RestorationOutcome> = restore(backend, task, bitmap, maxWorkingDimension = null)

    override suspend fun restore(
        backend: RestorationEngine.Backend,
        task: RestorationEngine.Task,
        bitmap: Bitmap?,
        maxWorkingDimension: Int?,
    ): Result<RestorationOutcome> = withContext(Dispatchers.Default) {
        if (bitmap == null) {
            return@withContext Result.failure(
                IllegalArgumentException("Chưa có ảnh đầu vào. Hãy chọn ảnh trước khi chạy restore."),
            )
        }

        var engine: EngineHandle? = null
        var scaledInput: Bitmap? = null
        var restoredSmall: Bitmap? = null
        var finalBitmap: Bitmap? = null
        try {
            engine = engineFactory.create(backend)
            // Nếu job đã bị hủy trong lúc engine khởi tạo thì không chạy inference nữa.
            ensureActive()

            val startedNs = System.nanoTime()
            val workSize = if (maxWorkingDimension != null) {
                computeWorkingSize(scaler.widthOf(bitmap), scaler.heightOf(bitmap), maxWorkingDimension)
            } else {
                null
            }
            val origWidth = if (workSize != null) scaler.widthOf(bitmap) else 0
            val origHeight = if (workSize != null) scaler.heightOf(bitmap) else 0

            val inputForEngine = if (workSize != null) {
                scaler.scale(bitmap, workSize.first, workSize.second).also { scaledInput = it }
            } else {
                bitmap
            }
            ensureActive()

            val output = engine.restore(inputForEngine, task) { ensureActive() }
            val resultBitmap = output.bitmap
                ?: return@withContext Result.failure(
                    IllegalStateException("Engine trả về ảnh null."),
                )

            finalBitmap = if (workSize != null) {
                restoredSmall = resultBitmap
                ensureActive()
                scaler.scale(resultBitmap, origWidth, origHeight)
            } else {
                resultBitmap
            }
            val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000L

            Result.success(
                RestorationOutcome(
                    bitmap = finalBitmap,
                    backend = output.backend,
                    fallbackReason = output.fallbackReason,
                    elapsedMs = elapsedMs,
                    partitionKnown = output.partitionKnown,
                    fullGpu = output.fullGpu,
                    gpuOpCount = output.gpuOpCount,
                    totalOpCount = output.totalOpCount,
                    gpuPercentage = output.gpuPercentage,
                    workingWidth = workSize?.first,
                    workingHeight = workSize?.second,
                ),
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Result.failure(error)
        } catch (error: OutOfMemoryError) {
            Result.failure(error)
        } catch (error: LinkageError) {
            // GPU delegate có thể ném UnsatisfiedLinkError/NoClassDefFoundError.
            Result.failure(error)
        } finally {
            scaledInput?.let { temp ->
                if (temp !== bitmap && temp !== finalBitmap) scaler.recycle(temp)
            }
            restoredSmall?.let { temp ->
                if (temp !== bitmap && temp !== finalBitmap) scaler.recycle(temp)
            }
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

    internal interface BitmapScaler {
        fun widthOf(bitmap: Bitmap): Int
        fun heightOf(bitmap: Bitmap): Int
        fun scale(bitmap: Bitmap, width: Int, height: Int): Bitmap
        fun recycle(bitmap: Bitmap)
    }

    private object AndroidBitmapScaler : BitmapScaler {
        override fun widthOf(bitmap: Bitmap): Int = bitmap.width
        override fun heightOf(bitmap: Bitmap): Int = bitmap.height
        override fun scale(bitmap: Bitmap, width: Int, height: Int): Bitmap =
            Bitmap.createScaledBitmap(bitmap, width, height, true)
        override fun recycle(bitmap: Bitmap) {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    companion object {
        const val OPTIMAL_MAX_WORKING_DIMENSION = 1024

        internal fun computeWorkingSize(width: Int, height: Int, maxDimension: Int): Pair<Int, Int>? {
            if (maxDimension <= 0 || width <= 0 || height <= 0) return null
            val maxSide = maxOf(width, height)
            if (maxSide <= maxDimension) return null
            return if (width >= height) {
                maxDimension to maxOf(1, (height * maxDimension.toDouble() / width).roundToInt())
            } else {
                maxOf(1, (width * maxDimension.toDouble() / height).roundToInt()) to maxDimension
            }
        }
    }

    /** Kết quả một lần gọi engine, tách khỏi constructor package-private của engine TV1. */
    data class EngineOutput(
        val bitmap: Bitmap?,
        val backend: RestorationEngine.Backend,
        val fallbackReason: String?,
        val partitionKnown: Boolean = false,
        val fullGpu: Boolean = false,
        val gpuOpCount: Int = -1,
        val totalOpCount: Int = -1,
        val gpuPercentage: Float = -1f,
    )

    /** Handle engine tối thiểu để test vòng đời bằng fake. */
    interface EngineHandle : AutoCloseable {
        fun restore(bitmap: Bitmap, task: RestorationEngine.Task): EngineOutput
        fun restore(bitmap: Bitmap, task: RestorationEngine.Task, checkpoint: Runnable): EngineOutput =
            restore(bitmap, task)
    }

    fun interface EngineFactory {
        fun create(backend: RestorationEngine.Backend): EngineHandle
    }

    private class DefaultEngineFactory(private val context: Context) : EngineFactory {
        override fun create(backend: RestorationEngine.Backend): EngineHandle =
            EngineHandleAdapter(RestorationEngine(context, backend))
    }

    private class EngineHandleAdapter(private val engine: RestorationEngine) : EngineHandle {
        override fun restore(bitmap: Bitmap, task: RestorationEngine.Task): EngineOutput =
            restore(bitmap, task) {}

        override fun restore(
            bitmap: Bitmap,
            task: RestorationEngine.Task,
            checkpoint: Runnable,
        ): EngineOutput {
            val result = engine.restore(bitmap, task, checkpoint)
            return EngineOutput(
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
