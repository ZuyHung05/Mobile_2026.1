package vn.tv3.instructir.restoration

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lưu ảnh kết quả thành PNG. Trả về tên file đã lưu. */
fun interface OutputSaver {
    suspend fun save(bitmap: Bitmap, displayName: String): String
}

/**
 * Lưu ảnh vào MediaStore dưới `Pictures/InstructIR` (API 29+ không cần runtime permission).
 * Dùng IS_PENDING để ảnh chỉ hiển thị trong thư viện khi đã ghi xong; nếu lỗi thì xóa mục
 * vừa tạo để không để lại file hỏng.
 */
class MediaStoreOutputSaver(private val context: Context) : OutputSaver {

    override suspend fun save(bitmap: Bitmap, displayName: String): String =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/InstructIR",
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val uri = resolver.insert(collection, values)
                ?: throw IOException("Không tạo được mục ảnh trong MediaStore.")
            try {
                val written = resolver.openOutputStream(uri)?.use { output ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                } ?: false
                if (!written) {
                    throw IOException("Không ghi được dữ liệu ảnh vào MediaStore.")
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                displayName
            } catch (error: Throwable) {
                try {
                    resolver.delete(uri, null, null)
                } catch (_: Exception) {
                    // Không để lỗi dọn dẹp che mất lỗi chính.
                }
                throw error
            }
        }
}
