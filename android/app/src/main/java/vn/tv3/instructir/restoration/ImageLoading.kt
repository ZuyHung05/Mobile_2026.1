package vn.tv3.instructir.restoration

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Giải mã ảnh người dùng chọn từ Photo Picker. Chạy trên [Dispatchers.IO], không đụng
 * tới engine. Ảnh quá lớn bị downsample theo [maxDimension] để tránh OOM; ảnh thường
 * (≤ 4096 px cạnh dài) được giữ nguyên kích thước.
 */
object ImageLoading {

    const val DEFAULT_MAX_DIMENSION = 4096

    suspend fun decode(
        context: Context,
        uri: Uri,
        maxDimension: Int = DEFAULT_MAX_DIMENSION,
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            // BitmapFactory.decodeStream luôn trả null khi inJustDecodeBounds = true, nên phải
            // kiểm tra null trên chính stream thay vì kết quả của .use { decodeStream(...) }.
            val boundsStream = resolver.openInputStream(uri)
                ?: throw IOException("Không mở được ảnh đã chọn.")
            boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw IOException("Không đọc được kích thước ảnh đã chọn.")
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
            }
            val decodeStream = resolver.openInputStream(uri)
                ?: throw IOException("Không mở được ảnh đã chọn.")
            val bitmap = decodeStream.use {
                BitmapFactory.decodeStream(it, null, options)
            } ?: throw IOException("Không giải mã được ảnh đã chọn.")
            Result.success(bitmap)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Result.failure(error)
        } catch (error: OutOfMemoryError) {
            Result.failure(IOException("Ảnh quá lớn để giải mã: $error", error))
        }
    }

    internal fun userMessage(error: Throwable): String {
        val detail = error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName
        return "Không đọc được ảnh đã chọn: $detail"
    }

    internal fun calculateInSampleSize(width: Int, height: Int, maxDimension: Int): Int {
        var sample = 1
        while (maxOf(width, height) / sample > maxDimension) {
            sample *= 2
        }
        return sample
    }
}
