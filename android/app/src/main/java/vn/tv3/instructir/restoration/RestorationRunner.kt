package vn.tv3.instructir.restoration

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import vn.tv1.restoration.RestorationEngine

/** Kết quả của một lần chạy restore trọn vòng đời engine. */
data class RestorationOutcome(
    val bitmap: Bitmap,
    /** Backend thực tế engine đã dùng (AUTO fallback thì đây là CPU). */
    val backend: RestorationEngine.Backend,
    /** Lý do fallback, null nếu không fallback. */
    val fallbackReason: String?,
    /** Thời gian quanh đúng lệnh engine.restore (System.nanoTime), mili-giây. */
    val elapsedMs: Long,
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
) : RestoreExecutor {

    constructor(context: Context) : this(DefaultEngineFactory(context.applicationContext))

    override suspend fun restore(
        backend: RestorationEngine.Backend,
        task: RestorationEngine.Task,
        bitmap: Bitmap?,
    ): Result<RestorationOutcome> = withContext(Dispatchers.Default) {
        if (bitmap == null) {
            return@withContext Result.failure(
                IllegalArgumentException("Chưa có ảnh đầu vào. Hãy chọn ảnh trước khi chạy restore."),
            )
        }

        var engine: EngineHandle? = null
        try {
            engine = engineFactory.create(backend)
            // Nếu job đã bị hủy trong lúc engine khởi tạo thì không chạy inference nữa.
            ensureActive()

            val startedNs = System.nanoTime()
            val output = engine.restore(bitmap, task)
            val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000L

            val resultBitmap = output.bitmap
                ?: return@withContext Result.failure(
                    IllegalStateException("Engine trả về ảnh null."),
                )

            Result.success(
                RestorationOutcome(
                    bitmap = resultBitmap,
                    backend = output.backend,
                    fallbackReason = output.fallbackReason,
                    elapsedMs = elapsedMs,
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

    /** Kết quả một lần gọi engine, tách khỏi constructor package-private của engine TV1. */
    data class EngineOutput(
        val bitmap: Bitmap?,
        val backend: RestorationEngine.Backend,
        val fallbackReason: String?,
    )

    /** Handle engine tối thiểu để test vòng đời bằng fake. */
    interface EngineHandle : AutoCloseable {
        fun restore(bitmap: Bitmap, task: RestorationEngine.Task): EngineOutput
    }

    fun interface EngineFactory {
        fun create(backend: RestorationEngine.Backend): EngineHandle
    }

    private class DefaultEngineFactory(private val context: Context) : EngineFactory {
        override fun create(backend: RestorationEngine.Backend): EngineHandle =
            EngineHandleAdapter(RestorationEngine(context, backend))
    }

    private class EngineHandleAdapter(private val engine: RestorationEngine) : EngineHandle {
        override fun restore(bitmap: Bitmap, task: RestorationEngine.Task): EngineOutput {
            val result = engine.restore(bitmap, task)
            return EngineOutput(
                bitmap = result.bitmap,
                backend = result.backend,
                fallbackReason = result.fallbackReason,
            )
        }

        override fun close() = engine.close()
    }
}
