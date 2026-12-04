package vn.tv3.instructir.benchmark

import android.os.Build

/**
 * Thông tin thiết bị đang chạy benchmark. Tách khỏi [Build] để unit test JVM có thể bơm
 * giá trị giả mà không cần Android runtime.
 */
data class DeviceInfo(
    /** `Build.MODEL` — tên thiết bị hiển thị trong kết quả. */
    val model: String,
    /** true nếu đang chạy trên emulator (theo fingerprint/hardware/product). */
    val isEmulator: Boolean,
) {
    companion object {
        fun current(): DeviceInfo = DeviceInfo(
            model = Build.MODEL ?: "unknown",
            isEmulator = isEmulator(
                fingerprint = Build.FINGERPRINT,
                model = Build.MODEL,
                manufacturer = Build.MANUFACTURER,
                brand = Build.BRAND,
                device = Build.DEVICE,
                product = Build.PRODUCT,
                hardware = Build.HARDWARE,
            ),
        )

        /** Nhận diện emulator theo các dấu hiệu chuẩn của AOSP/Genymotion. */
        internal fun isEmulator(
            fingerprint: String?,
            model: String?,
            manufacturer: String?,
            brand: String?,
            device: String?,
            product: String?,
            hardware: String?,
        ): Boolean {
            val fingerprint = fingerprint.orEmpty()
            val model = model.orEmpty()
            val manufacturer = manufacturer.orEmpty()
            val brand = brand.orEmpty()
            val device = device.orEmpty()
            val product = product.orEmpty()
            val hardware = hardware.orEmpty()
            return fingerprint.startsWith("generic") ||
                fingerprint.startsWith("unknown") ||
                model.contains("google_sdk") ||
                model.contains("Emulator") ||
                model.contains("Android SDK built for") ||
                manufacturer.contains("Genymotion") ||
                (brand.startsWith("generic") && device.startsWith("generic")) ||
                product.contains("sdk") ||
                hardware.contains("goldfish") ||
                hardware.contains("ranchu")
        }
    }
}

/**
 * Nhãn thiết bị/backend hiển thị trong kết quả. Trên emulator luôn ghi rõ "Emulator CPU"
 * để người đọc không nhầm với số đo trên điện thoại thật.
 */
fun deviceLabel(device: DeviceInfo, actualBackend: vn.tv1.restoration.RestorationEngine.Backend): String =
    when {
        device.isEmulator && actualBackend == vn.tv1.restoration.RestorationEngine.Backend.CPU ->
            "Emulator CPU"
        device.isEmulator ->
            "Emulator ${actualBackend.name} (chưa xác minh trên máy thật)"
        actualBackend == vn.tv1.restoration.RestorationEngine.Backend.GPU -> "GPU (máy thật)"
        else -> actualBackend.name
    }
