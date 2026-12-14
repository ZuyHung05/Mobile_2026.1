package vn.tv3.instructir

import android.graphics.Bitmap

/**
 * Test-only helper: unit test JVM không có Android runtime nên không thể gọi
 * `Bitmap.createBitmap`. Engine giả trong test không dùng nội dung ảnh, nên ta tạo một
 * instance `Bitmap` chưa khởi tạo bằng Unsafe (cùng cách Robolectric-free để giữ test nhẹ).
 */
internal object TestBitmaps {
    @Suppress("UNCHECKED_CAST")
    fun fake(): Bitmap {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val theUnsafe = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = theUnsafe.get(null)
        val allocateInstance = unsafeClass.getMethod("allocateInstance", Class::class.java)
        return allocateInstance.invoke(unsafe, Bitmap::class.java) as Bitmap
    }
}
