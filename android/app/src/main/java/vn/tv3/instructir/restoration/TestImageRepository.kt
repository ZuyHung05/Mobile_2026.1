package vn.tv3.instructir.restoration

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.tv1.restoration.RestorationEngine

/**
 * Một ảnh test đóng gói trong `assets/test_images/`. Kích thước được đọc từ header
 * (inJustDecodeBounds) để gallery hiển thị mà không cần giải mã toàn bộ ảnh.
 */
data class TestImage(
    val assetPath: String,
    val fileName: String,
    val width: Int,
    val height: Int,
    /** Tác vụ mặc định khi chọn ảnh mẫu; người dùng vẫn có thể đổi thủ công. */
    val suggestedTask: RestorationEngine.Task?,
) {
    val sizeLabel: String get() = "${width}×$height"
}

/**
 * Truy cập bộ ảnh test đóng gói sẵn (copy từ demo của TV1, không sửa demo).
 * Mọi thao tác đọc asset đều chạy trên [Dispatchers.IO].
 */
object TestImageRepository {

    const val ASSET_DIR = "test_images"

    private val SUPPORTED_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")

    @Volatile
    private var cachedList: List<TestImage>? = null
    private val cachedThumbnails = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()

    fun peekCached(): List<TestImage> = cachedList.orEmpty()

    fun peekCachedThumbnail(assetPath: String): Bitmap? = cachedThumbnails[assetPath]

    suspend fun list(context: Context): List<TestImage> {
        cachedList?.let { return it }
        return withContext(Dispatchers.IO) {
            val assets = context.assets
            assets.list(ASSET_DIR)
                .orEmpty()
                .filter { it.substringAfterLast('.', "").lowercase() in SUPPORTED_EXTENSIONS }
                .sorted()
                .mapNotNull { fileName -> readMetadata(assets, fileName) }
                .also { cachedList = it }
        }
    }

    suspend fun load(context: Context, image: TestImage): Bitmap? = withContext(Dispatchers.IO) {
        context.assets.open(image.assetPath).use { BitmapFactory.decodeStream(it) }
    }

    /** Giải mã thumbnail với `inSampleSize` để gallery nhẹ bộ nhớ và cache 5 ảnh mẫu nhỏ. */
    suspend fun loadThumbnail(
        context: Context,
        image: TestImage,
        targetPx: Int = 160,
    ): Bitmap? {
        cachedThumbnails[image.assetPath]?.let { return it }
        return withContext(Dispatchers.IO) {
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSizeFor(image.width, image.height, targetPx)
            }
            context.assets.open(image.assetPath).use { BitmapFactory.decodeStream(it, null, options) }
                ?.also { cachedThumbnails[image.assetPath] = it }
        }
    }

    internal fun sampleSizeFor(width: Int, height: Int, targetPx: Int): Int {
        var sample = 1
        while (maxOf(width, height) / sample > targetPx * 2) {
            sample *= 2
        }
        return sample
    }

    internal fun taskFromFileName(fileName: String): RestorationEngine.Task? {
        val lower = fileName.lowercase()
        return when {
            lower.startsWith("denoising") -> RestorationEngine.Task.DENOISING
            lower.startsWith("deraining") -> RestorationEngine.Task.DERAINING
            lower.startsWith("dehazing") -> RestorationEngine.Task.DEHAZING
            lower.startsWith("deblurring") -> RestorationEngine.Task.DEBLURRING
            lower.startsWith("low_light") || lower.startsWith("low-light") ->
                RestorationEngine.Task.LOW_LIGHT
            else -> null
        }
    }

    private fun readMetadata(
        assets: android.content.res.AssetManager,
        fileName: String,
    ): TestImage? {
        val assetPath = "$ASSET_DIR/$fileName"
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        assets.open(assetPath).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        return TestImage(
            assetPath = assetPath,
            fileName = fileName,
            width = bounds.outWidth,
            height = bounds.outHeight,
            suggestedTask = taskFromFileName(fileName),
        )
    }
}
