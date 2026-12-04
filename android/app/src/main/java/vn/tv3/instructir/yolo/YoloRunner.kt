package vn.tv3.instructir.yolo

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import vn.tv3.instructir.yolo.contract.Detection
import vn.tv3.instructir.yolo.contract.Segmentation
import vn.tv3.instructir.yolo.contract.YoloEngine

/**
 * Hợp đồng tối thiểu để ViewModel test bằng fake, không cần engine/mock thật.
 * Mỗi lần gọi chạy một engine mới trên worker và trả kết quả theo đúng thứ tự ảnh.
 */
interface YoloExecutor {
    suspend fun detectAll(bitmaps: List<Bitmap>): Result<List<List<Detection>>>

    suspend fun segmentAll(bitmaps: List<Bitmap>): Result<List<List<Segmentation>>>
}

fun interface YoloEngineFactory {
    fun create(): YoloEngine
}

/**
 * Wrapper quanh [YoloEngine]: tạo → dùng cho toàn bộ ảnh → đóng trong **một** khối
 * `Dispatchers.Default`, không có điểm suspend nào ở giữa nên engine luôn được tạo,
 * dùng và đóng trên cùng một thread (đúng lifecycle contract Q1 của draft).
 *
 * - Lỗi init/detect/segment, input rỗng → [Result.failure], không ném ra UI.
 * - Hủy coroutine: engine vẫn được đóng trong `finally`, rồi [CancellationException]
 *   được ném tiếp để job kết thúc ở trạng thái cancelled.
 *
 * B1: thay [MockEngineFactory] bằng factory tạo engine thật TV2 (hoặc adapter
 * `vn.tv2.yolo.YoloEngine → contract.YoloEngine`); interface/ViewModel/overlay giữ nguyên.
 */
class YoloRunner internal constructor(
    private val engineFactory: YoloEngineFactory,
) : YoloExecutor {

    /** Constructor mặc định dùng mock (giữ tương thích các test mock cũ). */
    constructor() : this(MockEngineFactory)

    /** Constructor production dùng engine thật `:yolo-engine` của TV2. */
    constructor(context: Context) : this(Tv2EngineFactory(context.applicationContext))

    override suspend fun detectAll(bitmaps: List<Bitmap>): Result<List<List<Detection>>> =
        runEngine(bitmaps) { engine -> bitmaps.map(engine::detect) }

    override suspend fun segmentAll(bitmaps: List<Bitmap>): Result<List<List<Segmentation>>> =
        runEngine(bitmaps) { engine -> bitmaps.map(engine::segment) }

    private suspend fun <T> runEngine(
        bitmaps: List<Bitmap>,
        block: (YoloEngine) -> T,
    ): Result<T> = withContext(Dispatchers.Default) {
        if (bitmaps.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException("Danh sách ảnh đầu vào rỗng."),
            )
        }

        var engine: YoloEngine? = null
        try {
            engine = engineFactory.create()
            // Job có thể bị hủy ngay sau khi engine được tạo.
            ensureActive()
            Result.success(block(engine))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Result.failure(error)
        } catch (error: LinkageError) {
            // TFLite/native có thể ném UnsatisfiedLinkError/NoClassDefFoundError.
            Result.failure(error)
        } finally {
            if (engine != null) {
                try {
                    engine.close()
                } catch (closeError: Exception) {
                    // Không để lỗi đóng engine che mất kết quả/lỗi chính.
                } catch (closeError: LinkageError) {
                    // Tương tự với lỗi native khi đóng engine.
                }
            }
        }
    }

    private object MockEngineFactory : YoloEngineFactory {
        override fun create(): YoloEngine = MockYoloEngine()
    }

    private class Tv2EngineFactory(private val context: Context) : YoloEngineFactory {
        override fun create(): YoloEngine = Tv2YoloEngineAdapter(context)
    }
}
