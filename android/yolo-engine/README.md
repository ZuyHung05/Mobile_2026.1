# YOLO Engine & Evaluation (`android/yolo-engine/`) — TV2

Thư viện Android Library (AAR) bằng **Java 17 thuần**, chạy **YOLOv8n** (Detection), **YOLOv8n-seg** (Instance Segmentation) và **COCO mAP Evaluation** (tách biệt **Box mAP** và **Mask mAP** ở `@0.5` và `@0.5:0.95`) trực tiếp trên Android CPU bằng **LiteRT `1.4.2`**.

---

## 1. Cấu hình tương thích

| Thành phần | Giá trị |
| --- | --- |
| Module / Namespace | `:yolo-engine` / `vn.tv2.yolo` |
| Ngôn ngữ | Java 17 thuần (không phụ thuộc plugin Kotlin → tránh xung đột Kotlin với `:app`) |
| Android SDK | `minSdk 29`, `compileSdk 35` |
| Runtime AI | `com.google.ai.edge.litert:litert:1.4.2` (CPU) |
| Packaging | `androidResources { noCompress += 'tflite' }` (bắt buộc để `AssetManager.openFd` hoạt động) |

---

## 2. Model, Nguồn Weights & Đặc tả Tensor

Cả hai model được export từ trọng số pretrained chính thức của Ultralytics (không training / fine-tuning) bằng [`tools/yolo/export_yolo.py`](../../tools/yolo/export_yolo.py). Xem chi tiết đầy đủ trong [`models/yolo/model_spec.json`](../../models/yolo/model_spec.json) và danh sách 80 lớp COCO trong [`models/yolo/coco_labels.txt`](../../models/yolo/coco_labels.txt).

| Model | Weights nguồn | File TFLite (FP32) | Kích thước | Input Tensor | Output Tensor(s) | SHA-256 |
| --- | --- | --- | --- | --- | --- | --- |
| **YOLOv8n** (Detection) | `yolov8n.pt` (Ultralytics v8.3.0) | `models/yolo/yolov8n-fp32.tflite` | 12.27 MB | `[1, 640, 640, 3]` FP32 NHWC (`[0, 1]`, letterbox pad `114/255`) | `[1, 84, 8400]` FP32 (`cx, cy, w, h` chuẩn hóa `[0, 1]` + 80 class scores) | `bc1e929e18d137fe9f0091a82aef9bf4c0126a60d5713b295b0ff6745fa00fae` |
| **YOLOv8n-seg** (Segmentation) | `yolov8n-seg.pt` (Ultralytics v8.3.0) | `models/yolo/yolov8n-seg-fp32.tflite` | 13.24 MB | `[1, 640, 640, 3]` FP32 NHWC (`[0, 1]`, letterbox pad `114/255`) | `[1, 116, 8400]` FP32 (`4 box + 80 class + 32 mask coeffs`), `[1, 160, 160, 32]` FP32 proto | `7ad83e4bb962d85eddaa54d5fdfdf401b677b292330d919c7483c0d522fe9338` |

> **Lưu ý `.gitignore`**: Các file `*.tflite` bị ignore trong Git. Trước khi build, nhận 2 file `.tflite` từ TV2 (đối chiếu SHA-256 ở bảng trên) đặt vào `models/yolo/`, hoặc tái tạo lại bằng `tools/yolo/export_yolo.py` (xem [`tools/yolo/README.md`](../../tools/yolo/README.md)).

### Đối chiếu TFLite FP32 vs PyTorch Baseline (`tools/yolo/verify_baseline.py`)
Trên 5 ảnh test `results/restoration/*_full_input.png` với cùng tensor RGB `640×640` (`conf=0.25`, `iou=0.45`):
- **Detection Mean Box IoU**: `0.9999995` (`maxConfDiff <= 1.49e-6`)
- **Segmentation Mean Box IoU**: `0.9999992` (`maxConfDiff <= 1.01e-6`)
- **Segmentation Mean Mask IoU**: `1.0000000`

---

## 3. Public API & Cách tích hợp vào `:app` của TV3

### 3.1. Khai báo Gradle trong `android/app/build.gradle.kts`
```kotlin
dependencies {
    implementation(project(":yolo-engine"))
}

android {
    androidResources { noCompress += "tflite" }
}
```
Trong `android/settings.gradle.kts`, đảm bảo đã có `include(":yolo-engine")`.

### 3.2. Lifecycle & Quy ước tọa độ / mask
- `YoloEngine(Context)` / `YoloEngine(Context, YoloConfig)` cài đặt `AutoCloseable`.
- **Thread affinity**: BẮT BUỘC tạo, gọi `detect`/`segment`/`evaluate*` và `close()` trên **cùng một worker thread** (khớp `YoloRunner.kt` của TV3). `close()` idempotent; gọi sau khi đóng ném `IllegalStateException`.
- **Lazy model init**: Interpreter của Detection chỉ được nạp khi gọi `detect`/`evaluateDetection`, interpreter của Segmentation chỉ được nạp khi gọi `segment`/`evaluateSegmentation` — tiết kiệm ~50% RAM khi chạy độc lập từng tác vụ.
- **Tọa độ & Mask**:
  - `Detection.box` và `Segmentation.box` là `RectF` theo **pixel của ảnh gốc**, đã clip trong `[0, width] × [0, height]`, `left < right`, `top < bottom`.
  - `Segmentation.mask` là `Bitmap.Config.ARGB_8888` **cùng kích thước ảnh gốc**, foreground có màu bán trong suốt theo `classId` (`alpha = 110 != 0`), background `0x00000000` — vẽ trực tiếp bằng `Canvas.drawImage(...)` trong `YoloOverlay.kt`. Caller sở hữu `mask` và tự recycle khi không còn dùng.

### 3.3. Adapter Kotlin mẫu gắn trực tiếp vào `YoloRunner.kt` của TV3 (không sửa UI)
```kotlin
import android.content.Context
import android.graphics.Bitmap
import vn.tv2.yolo.YoloEngine as Tv2YoloEngine
import vn.tv3.instructir.yolo.contract.*

class Tv2YoloAdapter(context: Context) : YoloEngine {
    private val delegate = Tv2YoloEngine(context)

    override fun detect(bitmap: Bitmap): List<Detection> =
        delegate.detect(bitmap).map { Detection(it.box, it.classId, it.label, it.confidence) }

    override fun segment(bitmap: Bitmap): List<Segmentation> =
        delegate.segment(bitmap).map { Segmentation(it.box, it.classId, it.label, it.confidence, it.mask) }

    override fun evaluateDetection(samples: List<Sample>): MapResult =
        delegate.evaluateDetection(samples.map(::toTv2Sample)).toTv3()

    override fun evaluateSegmentation(samples: List<Sample>): MapResult =
        delegate.evaluateSegmentation(samples.map(::toTv2Sample)).toTv3()

    override fun close() = delegate.close()

    private fun toTv2Sample(s: Sample) = vn.tv2.yolo.Sample(
        s.id,
        s.before,
        s.after,
        s.groundTruthBoxes.map { vn.tv2.yolo.GroundTruthBox(it.classId, it.box) },
        s.groundTruthMasks.map { vn.tv2.yolo.GroundTruthMask(it.classId, it.mask) },
    )

    private fun vn.tv2.yolo.MapResult.toTv3() = MapResult(
        kind = if (kind == vn.tv2.yolo.MapKind.BOX) MapKind.BOX else MapKind.MASK,
        before = MapMetrics(before.map50, before.map50_95),
        after = MapMetrics(after.map50, after.map50_95),
        sampleCount = sampleCount,
        perClass = perClass.map {
            ClassMapResult(
                it.classId, it.label,
                MapMetrics(it.before.map50, it.before.map50_95),
                MapMetrics(it.after.map50, it.after.map50_95),
                it.groundTruthInstances,
            )
        },
    )
}
```

---

## 4. Thuật toán tính mAP (`CocoMapEvaluator`)

- Tính **Box mAP** (Box IoU) và **Mask mAP** (Mask IoU theo từng pixel `alpha != 0`) **hoàn toàn tách biệt**.
- Áp dụng tiêu chuẩn **COCO 101-point interpolated AP** trên 10 ngưỡng IoU `0.50:0.05:0.95` (báo cáo cả `mAP@0.5` và `mAP@0.5:0.95`).
- Tổng hợp theo trung bình trên tất cả các lớp có ít nhất 1 ground truth (`perClass`), đồng thời trả thêm phân rã theo từng loại suy thoái (`perDegradation`) khi `Sample.degradation` được cung cấp.
- Đã kiểm chứng đối chiếu trực tiếp với `pycocotools` (sai số `<= 1e-4`) trong `CocoMapEvaluatorTest`.

---

## 5. Lệnh Build & Kiểm thử độc lập

Chạy từ thư mục `android/`:

```bash
# Unit test JVM (Letterbox, Decoder/NMS/Mask, CocoMapEvaluator đối chiếu pycocotools, ManifestLoader)
./gradlew :yolo-engine:testDebugUnitTest

# Build AAR Debug & Release (đóng gói tự động model + coco_labels.txt vào assets/yolo/)
./gradlew :yolo-engine:assembleDebug :yolo-engine:assembleRelease

# Instrumentation test trên Android Emulator / Điện thoại thật (yêu cầu adb devices có thiết bị)
./gradlew :yolo-engine:connectedDebugAndroidTest
```
