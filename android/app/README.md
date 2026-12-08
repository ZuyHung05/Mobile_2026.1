# Ứng dụng Android InstructIR-7D — module `:app`

> Hướng dẫn build/run/test cho module app, hoàn thiện ở công việc A7 (đóng gói sớm).
> Trạng thái tài liệu: sau A1–A6 (2026-12-03).

## 1. Tổng quan

Ứng dụng Android chạy **InstructIR-7D pretrained** ngay trên thiết bị (không training/fine-tuning),
khôi phục ảnh cho 5 loại suy thoái: **Denoising, Deraining, Dehazing, Deblurring, Low-light**.
App gọi engine của TV1 (`android/restoration-engine/`, package `vn.tv1.restoration`) qua wrapper
`RestorationRunner`; không cần login, database hay backend/máy chủ. Model và embeddings nằm sẵn
trong APK, manifest không khai báo quyền `INTERNET` — app chạy độc lập, không cần server/repo gốc.

Package: `vn.tv3.instructir`. Giao diện Jetpack Compose, bottom navigation gồm 3 màn hình:

| Màn hình | Trạng thái |
|---|---|
| **Restoration** | Hoàn chỉnh (A3): chọn ảnh, chọn task/backend, chạy, xem trước/sau, lưu MediaStore |
| **YOLO Evaluation** | Mock hoàn chỉnh (A6): Detection/Segmentation độc lập, overlay box/mask theo hợp đồng API draft; bảng mAP để trống chờ engine TV2 (nhóm B) |
| **Benchmark** | Hoàn chỉnh (A4): 3 kịch bản, warm-up 5 + đo 50, số liệu thật, có hủy; Hybrid chạy cấu hình GPU và tự phân loại kết quả |

Cấu trúc chính của module:

```
android/app/src/
├── main/
│   ├── AndroidManifest.xml
│   ├── assets/test_images/          # 5 ảnh test đóng gói (denoising, deraining, dehazing,
│   │                                #   deblurring, low_light)
│   ├── java/vn/tv3/instructir/
│   │   ├── MainActivity.kt
│   │   ├── InstructIrApp.kt         # Scaffold + NavigationBar + NavHost
│   │   ├── restoration/             # Runner, ViewModel, Screen, ảnh test, MediaStore
│   │   ├── yolo/
│   │   │   ├── contract/YoloContract.kt   # hợp đồng API gửi TV2 (Detection/Segmentation/
│   │   │   │                              #   YoloEngine/Sample/MapResult)
│   │   │   ├── MockYoloEngine.kt          # engine giả tất định; evaluate* ném lỗi
│   │   │   ├── MockYoloGeometry.kt        # sinh box/mask giả theo kích thước ảnh
│   │   │   ├── YoloRunner.kt              # tạo/dùng/đóng engine trên cùng worker
│   │   │   ├── OverlayTransform.kt        # scale/letterbox tọa độ ảnh gốc → hiển thị
│   │   │   ├── YoloOverlay.kt             # vẽ pane Trước/Sau + box/mask
│   │   │   └── YoloEvaluationScreen.kt, YoloEvaluationViewModel.kt
│   │   ├── benchmark/               # BenchmarkRunner, DeviceInfo, ViewModel, Screen
│   │   └── ui/                      # EngineSelectors, theme
│   └── res/
└── test/java/vn/tv3/instructir/     # Unit test JVM (Runner/ViewModel/pipeline/overlay...)
```

## 2. Yêu cầu môi trường

| Thành phần | Phiên bản / ghi chú |
|---|---|
| Android SDK | `compileSdk 35`, `targetSdk 35`, `minSdk 29` (Android 10+) |
| JDK | 17 (Java/Kotlin target 17) |
| Android Gradle Plugin | 8.7.3 |
| Gradle wrapper | 8.9 |
| Kotlin | 2.2.10 (kèm plugin Compose) |
| Jetpack Compose | BOM 2025.06.01 |
| LiteRT | 1.4.2 (`litert`, `litert-gpu`, `litert-gpu-api`) — kéo vào qua module `:restoration-engine` |
| Thiết bị/emulator | API 29+; emulator chỉ để test chức năng, GPU và benchmark chính thức cần máy thật |

**Model và embeddings (bắt buộc, bị gitignore — không có trong repo clone):**

- `models/restoration/instructir-7d-fp32.tflite` (64.040.752 bytes)
- `models/restoration/embeddings/{denoising,deraining,dehazing,deblurring,low_light}.bin` (1024 bytes/file)

Các file này nằm ở thư mục gốc repo (ngang hàng `android/`). Task `stageInstructirAssets` của module
engine sẽ chép chúng vào APK; nếu thiếu, build dừng với lỗi dạng
`Missing models/restoration/instructir-7d-fp32.tflite...` hoặc `Missing or invalid embedding...`.
Đây là lỗi thiếu file trên đĩa, không phải lỗi code.

**`android/local.properties`:** nếu chưa có (file bị gitignore), tạo trước khi build từ terminal:

```properties
sdk.dir=/home/<user>/Android/Sdk
```

Android Studio tự sinh file này khi mở project tại thư mục `android/`.

## 3. Build, cài đặt và kiểm thử

Tất cả lệnh Gradle chạy từ thư mục `android/`:

```bash
cd android

# Build APK debug
./gradlew :app:assembleDebug

# Cài lên emulator/thiết bị đang kết nối
adb install -r app/build/outputs/apk/debug/app-debug.apk

# Mở app
adb shell am start -W -n vn.tv3.instructir/.MainActivity

# Unit test JVM của module app (không cần emulator)
./gradlew :app:testDebugUnitTest
```

- `adb` mặc định nằm ở `~/Android/Sdk/platform-tools/adb` nếu chưa có trong `PATH`.
- Unit test hiện có **97 test JVM**, tất cả PASS (A4.4 + follow-up Hybrid, 2026-12-08):
  - Restoration: `RestorationRunnerTest` (10), `RestorationViewModelTest` (11), `ImagePipelineTest` (4)
  - Benchmark: `BenchmarkRunnerTest` (14), `BenchmarkViewModelTest` (26), `DeviceInfoTest` (4)
  - YOLO: `MockYoloGeometryTest` (6), `OverlayTransformTest` (7), `YoloRunnerTest` (6),
    `YoloEvaluationViewModelTest` (9)
- Kiểm tra model không bị nén trong APK (engine map bằng `AssetManager.openFd`, nếu nén sẽ lỗi):

  ```bash
  unzip -l app/build/outputs/apk/debug/app-debug.apk | grep -i instructir
  # phải thấy assets/instructir/instructir-7d-fp32.tflite với tên gốc;
  # dùng thêm `unzip -v ... | grep -i instructir` để xem Method: dòng tflite phải là "Stored  0%"
  ```

  Kết quả đã xác minh ở A7 (2026-12-03): `64040752  Stored 64040752  0%  assets/instructir/instructir-7d-fp32.tflite`
  (5 file `.bin` embedding nhỏ có thể bị Defl:N — không ảnh hưởng vì engine không dùng `openFd` cho chúng).

- Test instrumentation của engine (thuộc TV1, cần 20 fixtures trong `results/restoration/`):

  ```bash
  ./gradlew :restoration-engine:connectedDebugAndroidTest
  ```

APK debug chứa sẵn model (~64 MB); kích thước APK đầy đủ khoảng **123 MB** (gồm native libs của
LiteRT). App chạy độc lập, không cần server hay repo gốc.

## 4. Hướng dẫn sử dụng

### 4.1. Restoration

1. Chọn ảnh bằng một trong hai cách:
   - **Chọn ảnh từ thư viện**: mở Photo Picker của hệ thống (không cần quyền runtime).
   - **Gallery ảnh test**: 5 ảnh đóng gói trong `assets/test_images/` — `denoising.png` (240×240),
     `deraining.png` (481×321), `dehazing.jpg` (548×412), `deblurring.png` (1280×720),
     `low_light.png` (600×400). Trên màn hình hẹp, chip task thứ 5 (Low-light) có thể phải vuốt
     ngang hàng chip để thấy.
2. Chọn **task** (5 loại suy thoái) và **backend** (`CPU`, `GPU`, `AUTO`). `AUTO` thử GPU trước,
   fallback CPU kèm lý do.
3. Bấm **Chạy restore**. Inference chạy trên worker (`Dispatchers.Default`), UI không bị treo.
4. Xem kết quả:
   - Khung **So sánh trước / sau** cạnh nhau, ảnh ra giữ đúng kích thước gốc kể cả ảnh nhiều patch.
   - Dòng **Kích thước ảnh** dạng `WxH → WxH`.
   - Dòng **Thời gian (quanh restore)** dạng `N ms`, đo end-to-end quanh lệnh `engine.restore`
     ở mức app.
   - **Backend thực tế** và **Fallback / lý do fallback** (nếu có) hiển thị ngay trên màn hình.
   - Dòng **Phân vùng GPU/CPU** lấy từ API phân vùng của TV1: CPU (kể cả AUTO fallback)
     hiển thị `CPU (0% op GPU)`. Với GPU, engine có **probe native (JNI)** đo phân vùng graph:
     nếu đo được, UI hiển thị số op thật `G/T` và nhãn `Full GPU` (G == T == 1387) hoặc `Hybrid`
     (0 < G < T); nếu probe không đo được (VD emulator), UI hiển thị `Chưa xác định — probe native
     không đo được số op GPU/CPU`. Nhãn `Full GPU`/`Hybrid` chỉ xuất hiện khi engine trả
     `partitionKnown = true`.
5. Bấm **Lưu ảnh vào thư viện** để ghi PNG vào MediaStore:
   `Pictures/InstructIR/instructir_{task}_{yyyyMMdd_HHmmss}.png` (API 29+ không cần quyền).
6. Nút **Hủy** dừng tác vụ; engine luôn được đóng trong `finally`, không leak. Hủy chỉ có hiệu lực
   sau khi lượt `engine.restore` đang chạy kết thúc.

Lỗi (chưa chọn ảnh, engine init fail, restore fail...) hiển thị trong vùng lỗi của màn hình,
app không crash.

### 4.2. Benchmark

Màn hình Benchmark đo **3 kịch bản độc lập** theo yêu cầu mới của thầy:

| Kịch bản | Backend app dùng | Trạng thái trên emulator | Trạng thái trên máy thật |
|---|---|---|---|
| **Full GPU** | `GPU` | **PENDING** — `GPU delegate reports device unsupported` (init fail) | Chạy thật nếu init OK. Probe native đo phân vùng graph: `G == T == 1387` → nhãn **"Full GPU"**, `0 < G < T` → nhãn **"Hybrid"**; probe không đo được → nhãn **"GPU — phân vùng chưa xác định"** |
| **Hybrid** | `GPU` (cùng cấu hình Full GPU) | **PENDING** — GPU delegate unsupported (init fail), không có số | Chạy thật 5 warm-up + 50 đo với `Backend.GPU`, sau đó **tự phân loại** từ số probe: `0 < G < T` → **Hybrid thật**; `G == T` → số thật nhưng **tương đương Full GPU** (không có hybrid thật); probe fail → **UNKNOWN** (không kết luận) |
| **CPU-only** | `CPU` | Chạy thật, nhãn **"Emulator CPU"** | Chạy thật |

API phân vùng của TV1 (`RestorationEngine.Result`) trả `partitionKnown`, `fullGpu`, `gpuOpCount`,
`totalOpCount`, `gpuPercentage`; app lan truyền qua `RestorationOutcome`/`BenchmarkOutcome` và dán
nhãn theo quy tắc cứng:

| `Result.backend` | `partitionKnown` | `fullGpu` | Nhãn app hiển thị |
|---|---|---|---|
| `GPU` | `true` | `true` | `Full GPU` (probe xác minh G == T == 1387 op) |
| `GPU` | `true` | `false` | `Hybrid` (probe xác minh 0 < G < T) |
| `GPU` | `false` | `false` | `GPU — phân vùng chưa xác định` (probe native không đo được) |
| `CPU` (kể cả AUTO fallback) | `true` | `false` | `CPU` — tuyệt đối không gán Hybrid/Full GPU |

Engine chạy **probe native (JNI)** một lần cho mỗi cặp model/options (có cache) trước khi tạo
delegate: probe đọc telemetry `GpuDelegate::DelegatePrepare` để lấy chính xác số op delegate nhận
(G) và đối chiếu với error reporter (`G + op CPU = T`, T = 1387 op của flatbuffer); mọi lỗi/lệch
số đều trả UNKNOWN thay vì đoán. Vì vậy trên **máy thật có GPU**, `Full GPU`/`Hybrid` có thể được
gán nhãn từ số đo thật; trên emulator (GPU delegate không khả dụng) kết quả vẫn PENDING/UNKNOWN như
trước. Chi tiết thiết kế: [`docs/TV1_API_PROPOSAL.md`](../../docs/TV1_API_PROPOSAL.md).

1. Chọn thẻ kịch bản và bấm nút **Chạy** của thẻ đó (tên nút theo kịch bản, vd. "Chạy Full GPU",
   "Chạy Hybrid", "Chạy CPU-only"). Mỗi kịch bản chạy độc lập, có vùng kết quả riêng và hiển thị
   trung bình **ngay trên app** khi chạy xong.
2. Quy trình đo giống nhau cho cả 3 kịch bản:
   - Engine được tạo **một lần** trước khi đo; thời gian khởi tạo engine (`engineInitMs`) đo riêng
     và **không** cộng vào latency.
   - **Warm-up 5 lần**, sau đó **đo 50 lần**.
   - Mỗi lượt đo là **end-to-end latency** ở mức app (tiền xử lý + chia/ghép patch + inference +
     hậu xử lý), đo bằng `System.nanoTime` quanh `engine.restore`.
3. Kết quả mỗi kịch bản hiển thị: trung bình (ms), số lượt đo (+ warm-up), thiết bị, nhãn
   thiết bị/backend, **backend thực tế**, **nhãn phân vùng** + chi tiết phân vùng GPU/CPU, fallback,
   ảnh đo, thời gian init, min/trung vị/max và tổng thời gian cả lần chạy.
4. **CPU-only** chạy thật trên emulator; nhãn thiết bị/backend ghi rõ **"Emulator CPU"** để không nhầm
   với số liệu máy thật; nhãn phân vùng là `CPU` (0% op GPU, đã xác minh). Ảnh có cạnh > 256 px được
   ghi chú là "nhiều patch" (end-to-end latency).
5. **Full GPU** và **Hybrid** trên emulator đều hiển thị **PENDING** kèm lý do
   `GPU delegate reports device unsupported` (engine fail init), không chạy 50 lượt, không hiển thị
   số và không crash. Hybrid chạy cùng cấu hình `Backend.GPU` nên cũng fail init như Full GPU;
   app không tự fallback CPU cho hai kịch bản này.
6. Trên máy thật:
   - **Full GPU**: nếu `Backend.GPU` khởi tạo thành công, app chạy thật 5 warm-up + 50 đo và hiển thị
     số đo. Probe native của engine đo phân vùng graph: `G == T == 1387` → nhãn **"Full GPU"**;
     `0 < G < T` → nhãn **"Hybrid"** kèm số op thật (`G/T`, `gpuPercentage = 100*G/T`) và ghi chú
     rằng đây chính là số Hybrid thật của lần chạy GPU này; probe không đo được (thiếu native lib…)
     → nhãn **"GPU — phân vùng chưa xác định"** kèm cảnh báo *"Engine xác nhận GPU delegate khởi tạo
     thành công, nhưng probe native không đo được phân vùng graph trên thiết bị này. Số đo này không
     khẳng định Full GPU hay Hybrid; nhãn khẳng định chỉ xuất hiện khi engine trả
     partitionKnown=true."* App không bao giờ tự suy ra nhãn khi `partitionKnown = false`.
   - **Hybrid**: bấm **Chạy Hybrid** để chạy thật cấu hình `Backend.GPU` (engine không có
     `Backend.HYBRID`; `max_delegated_partitions=1` để GPU delegate tự quyết định phân vùng — đây là
     đường duy nhất hybrid thực tế có thể xảy ra). Sau khi đo, app tự phân loại và hiển thị kèm số:
     - `partitionKnown = true`, `0 < G < T` → nhãn **"Hybrid"**, dòng *"Đây là số Hybrid thật (G/T op
       trên GPU)."*
     - `partitionKnown = true`, `G == T` → số đo là thật nhưng thông báo *"GPU delegate nhận toàn bộ
       graph (G=T=1387) — không có hybrid thật; kết quả này tương đương Full GPU."* (kết quả này
       trùng với Full GPU, chỉ rõ bản chất).
     - `partitionKnown = false` (probe fail) → vẫn hiển thị số đo kèm cảnh báo *"Phân vùng chưa xác
       định — không kết luận được Hybrid hay Full GPU."*
     App không điền số giả; GPU init fail → PENDING, không số.
7. Hủy chỉ có hiệu lực **sau lượt restore đang chạy** (engine không ngắt được giữa chừng); với ảnh
   lớn như 1280×720, mỗi lượt có thể mất từ ~15 s (host nhanh) đến ~40–60 s (host chậm), nên phải
   chờ tối đa khoảng một lượt.
8. Thẻ **PENDING** hiển thị khi: Full GPU hoặc Hybrid fail init (emulator — GPU delegate unsupported),
   và mọi kịch bản chưa chạy được. AUTO fallback (nếu có) không được tính là GPU: nhãn vẫn là `CPU`.

**Số liệu tham khảo lịch sử** — đo thật trên emulator ở phiên bản màn hình benchmark một cấu hình
trước đây (A4/A5), chỉ để kiểm chức năng, **không dùng cho báo cáo** và không phải số liệu chính thức
của màn hình 3 kịch bản:

| Cấu hình | Trung bình | Số lượt | Init | Min / trung vị / max | Ghi chú |
|---|---|---|---|---|---|
| Denoising · CPU · 240×240 | 1668.3 ms | 50 (+5) | 230 ms | 1079 / 1677.0 / 2189 | A5, emulator CPU |
| Denoising · AUTO → CPU · 240×240 | 1536.0 ms | 50 (+5) | 216 ms | 1470 / 1522.5 / 1696 | A5, fallback `GPU delegate reports device unsupported` |
| Deblurring · CPU · 1280×720 (nhiều patch) | 14445.9 ms | 50 (+5) | 107 ms | 14029 / 14459.5 / 15337 | A4, host nhanh; chưa xác minh lại |

Cùng code/AVD, số Denoising CPU từng đo 607.6 ms (phiên đầu) rồi 1651.4 ms và 1668.3 ms (các phiên
sau) — phương sai do tải/thermal của host. Vì vậy số emulator chỉ để kiểm chức năng; số liệu chính
thức phải đo trên điện thoại thật (nhóm C).

### 4.3. YOLO Evaluation (MOCK)

- Màn hình chạy bằng `MockYoloEngine` theo đúng hợp đồng API draft gửi TV2
  (`docs/YOLO_API_DRAFT.md`, `yolo/contract/YoloContract.kt`): badge **MOCK** và thẻ
  **MOCK · MockYoloEngine** luôn hiển thị. Box/mask là giả tất định theo kích thước ảnh
  (cùng ảnh → cùng kết quả), không đọc nội dung pixel.
- Chọn **Detection** hoặc **Segmentation** độc lập. Chọn ô nhận ảnh **Ảnh trước** / **Ảnh sau**,
  rồi chọn từ Photo Picker hoặc gallery ảnh test đóng gói (cần đủ cả hai ảnh).
- Bấm **Chạy Detection (MOCK)** hoặc **Chạy Segmentation (MOCK)**: mock chạy trên worker
  (`Dispatchers.Default`, engine tạo/dùng/đóng cùng thread), sau đó vẽ overlay lên cả hai pane
  **Trước** và **Sau**. Ảnh giữ đúng tỷ lệ (letterbox); box/mask ở tọa độ pixel ảnh gốc được scale
  bằng `OverlayTransform` (có 7 unit test).
- Kết quả mock:
  - Detection: 3 box `mock_person 0.91`, `mock_car 0.78`, `mock_bicycle 0.64`.
  - Segmentation: 2 mask (ảnh > 4 MP còn 1 mask để tránh OOM vì mask cùng kích thước ảnh gốc).
  - Tóm tắt dạng `Trước: MOCK · Detection · 3 box: ...` / `Sau: MOCK · Segmentation · 2 mask: ...`;
    content-desc overlay dạng `MOCK overlay Trước: 3 box, 0 mask` (dùng cho kiểm thử UI).
- Đổi mode hoặc đổi một trong hai ảnh sẽ xóa overlay cũ ở cả hai phía.
- Bảng **Box mAP (Detection)** và **Mask mAP (Segmentation)** tách riêng (mAP@0.5 và mAP@0.5:0.95);
  mọi ô để trống `— chờ engine thật`, dòng `Số mẫu: — chờ engine thật`. Nút **Chạy đánh giá** chỉ
  báo: `Chưa chạy đánh giá: chưa có engine YOLO thật và tập đánh giá từ TV2. Box mAP / mask mAP
  để trống — không điền số giả.` Không có số mAP nào được hardcode; `MockYoloEngine.evaluate*`
  ném `UnsupportedOperationException`.
- Chờ TV2 bàn giao `yolo-engine` (nhóm B). Điểm nối khi thay mock: factory trong `YoloRunner.kt`;
  giữ nguyên `OverlayTransform`, overlay và toàn bộ unit test. Pipeline "restore → YOLO → mAP tự động"
  thuộc B2; hiện người dùng chọn ảnh trước/sau thủ công.

## 5. Ghi chú và hạn chế

- **GPU trên emulator thường không dùng được**: LiteRT GPU delegate báo
  `GPU delegate reports device unsupported`. Chọn `AUTO` sẽ fallback CPU và UI hiển thị đúng lý do,
  backend thực tế là **CPU** (fallback không được ghi nhận là GPU). Chọn `GPU` trực tiếp sẽ hiện lỗi
  init trên UI, app không crash.
- **Phân vùng GPU/Full GPU/Hybrid trên điện thoại thật (nhóm C):** engine đã có probe JNI
  (telemetry + error reporter, T = 1387 op) nên trên máy thật có GPU, kết quả `Backend.GPU` có thể
  trả `partitionKnown = true` với số op thật: `G == T` → `Full GPU`, `0 < G < T` → `Hybrid`,
  `gpuPercentage = 100*G/T`. Khi probe fail (hoặc emulator), `partitionKnown = false` và app hiển
  thị "GPU — phân vùng chưa xác định", không dán nhãn khẳng định. **Hybrid chạy bằng cấu hình GPU**:
  engine không có `Backend.HYBRID` và không ép được phân vùng (`max_delegated_partitions=1`), nên
  nút "Chạy Hybrid" chạy đúng `Backend.GPU` rồi tự phân loại từ số probe (Hybrid thật / tương đương
  Full GPU / UNKNOWN). Trên emulator Hybrid báo PENDING do GPU init fail, không có số. Chưa có số
  liệu chính thức trên máy thật; không dùng số trên emulator thay cho máy thật.
- **ABI của probe JNI:** `libgpu_partition_probe.so` chỉ đóng gói cho `arm64-v8a` + `x86_64`; thiết bị
  benchmark chính thức nên là **arm64** — ABI khác probe fail-closed về UNKNOWN (`partitionKnown =
  false`), app hiển thị "phân vùng chưa xác định" thay vì đoán.
- Model ~64 MB nằm trong APK và phải để **không nén** (`noCompress += "tflite"`) vì engine đọc bằng
  `AssetManager.openFd`.
- Đây là bản **debug**; APK release hoàn chỉnh thuộc công việc đóng gói C4.
- **Photo Picker trên emulator**: trên emulator trống chỉ thấy các ảnh đã được app lưu vào MediaStore.
  Ở phiên A6, Photo Picker mở và trả URI nhưng `ContentResolver.openInputStream` trả null → UI báo
  `Không đọc được ảnh đã chọn: Không mở được ảnh đã chọn.` (không crash). Lỗi tái hiện ở cả
  Restoration lẫn YOLO với cùng `ImageLoading`, nên là lỗi MediaProvider/Photo Picker của emulator,
  không phải code app; dùng gallery ảnh test hoặc kiểm lại trên máy thật/phiên emulator mới.
- Môi trường dev hiện tại (Fedora 45, emulator 37.2.12): SwiftShader gây crash, cần chạy emulator với
  `-gpu host`, ví dụ
  `~/Android/Sdk/emulator/emulator -avd Medium_Phone_API_35 -no-window -no-audio -no-boot-anim -gpu host -no-snapshot -no-metrics`.
