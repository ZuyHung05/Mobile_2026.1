package vn.tv3.instructir.restoration

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Giải mã ảnh người dùng chọn từ Photo Picker. Chạy trên [Dispatchers.IO], không đụng
 * tới engine. Ảnh quá lớn được giảm kích thước hoặc từ chối trước khi giải mã.
 */
object ImageLoading {

    const val DEFAULT_MAX_DIMENSION = 4096

    suspend fun decode(
        context: Context,
        uri: Uri,
        maxDimension: Int = DEFAULT_MAX_DIMENSION,
        rejectOversized: Boolean = false,
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        try {
            // ImageDecoder áp dụng hướng EXIF khi giải mã, không cần tạo thêm bitmap xoay.
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val size = info.size
                val sample = calculateInSampleSize(size.width, size.height, maxDimension, rejectOversized)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                if (sample > 1) decoder.setTargetSampleSize(sample)
            }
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

    internal fun calculateInSampleSize(
        width: Int,
        height: Int,
        maxDimension: Int,
        rejectOversized: Boolean = false,
    ): Int {
        val longestSide = maxOf(width, height)
        if (rejectOversized && longestSide > maxDimension) {
            throw IOException("Ảnh ${width}×${height} px quá lớn. Hãy chọn ảnh có cạnh dài không vượt quá $maxDimension px.")
        }
        var sample = 1
        while (longestSide / sample > maxDimension) {
            sample *= 2
        }
        return sample
    }
}
