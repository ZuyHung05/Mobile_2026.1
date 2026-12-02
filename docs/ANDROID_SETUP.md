# Tích hợp restoration engine trên Android

**Tài liệu dùng chung cho TV2 và TV3.** TV3 dùng để tích hợp engine vào ứng dụng; TV2 tham khảo khi cần hiểu cách tạo ảnh khôi phục và kiểm thử trên Android.

Xem phiên bản SDK, Java, Gradle và cách chuẩn bị model trong [README](../README.md). Giữ module `android/restoration-engine`, model và các embedding theo cấu trúc repository; Gradle tự sao chép chúng vào assets. Model TFLite phải được đóng gói không nén để engine đọc bằng `AssetManager.openFd`.

Trong `android/settings.gradle.kts`, module `:restoration-engine` đã được khai báo. Khi thêm module ứng dụng, khai báo dependency trong `android/app/build.gradle.kts`:

```kotlin
dependencies {
    implementation(project(":restoration-engine"))
}

android {
    androidResources { noCompress += "tflite" }
}
```

Tạo, gọi và đóng engine trên cùng một worker thread; không chạy inference trên UI thread. Ví dụ Kotlin:

```kotlin
RestorationEngine(context, RestorationEngine.Backend.AUTO).use { engine ->
    val result = engine.restore(bitmap, RestorationEngine.Task.DEHAZING)
    val restoredBitmap = result.bitmap
    val backendUsed = result.backend
    val fallbackReason = result.fallbackReason
    // Chuyển kết quả về UI thread để hiển thị.
}
```

Engine xử lý patch 256 × 256, ghép ảnh và trả bitmap ARGB_8888 cùng kích thước với ảnh đầu vào. Có năm tác vụ: denoising, deraining, dehazing, deblurring và low-light. `AUTO` thử GPU và chuyển sang CPU khi GPU gặp lỗi; `GPU` báo lỗi nếu không thể chạy. Backend GPU chỉ cho biết delegate đã được gắn; cần xác minh mức độ chạy GPU trên thiết bị thật.

Kiểm thử instrumentation cần 20 file tham chiếu trong `results/restoration/`, được cho phép đưa vào Git: với mỗi tác vụ `denoising`, `deraining`, `dehazing`, `deblurring`, `low_light`, cần `{task}_input.png`, `{task}_pytorch.f32`, `{task}_full_input.png` và `{task}_tiled_pytorch.f32`. Các kết quả, log và báo cáo sinh thêm vẫn bị ignore. Có thể tạo lại tham chiếu bằng `tools/restoration/baseline.py` và `tools/restoration/compare_tiled.py` sau khi chuẩn bị repo InstructIR gốc và môi trường Python phù hợp. Chỉ bản build AndroidTest cần các tham chiếu này; build engine/demo thông thường chỉ cần model và embedding. Với điện thoại đã bật USB debugging và được `adb devices` nhận diện, chạy từ `android/`:

```bash
./gradlew :restoration-engine:connectedDebugAndroidTest
./tests/run_real_device_tests.sh SERIAL_CUA_DIEN_THOAI
```

GPU và độ ổn định trên điện thoại thật chưa được xác minh. Demo có hướng dẫn riêng tại [android/demo/README.md](../android/demo/README.md).
