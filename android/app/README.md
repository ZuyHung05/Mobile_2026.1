# Ứng dụng Android InstructIR-7D — module `:app`

> Hướng dẫn build, chạy và kiểm thử ứng dụng với `:restoration-engine` và `:yolo-engine`.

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
| **YOLO Evaluation** | YOLOv8n và YOLOv8n-seg trên LiteRT CPU: xem box/mask trước và sau khôi phục, tính Box mAP và Mask mAP trên tập COCO đóng gói |
| **Benchmark** | Warm-up 5 + đo 50, hiển thị backend thực tế và số liệu của cấu hình đang chọn, hỗ trợ hủy |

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
│   │   │   ├── contract/YoloContract.kt   # kiểu dữ liệu và giao diện YOLO của app
│   │   │   ├── Tv2YoloEngineAdapter.kt    # kết nối với :yolo-engine
│   │   │   ├── EvaluationPipelineRunner.kt # khôi phục và đánh giá mAP trên tập COCO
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
| Android NDK / CMake | 27.0.12077973 / 3.22.1 cho probe JNI |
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
- Xem kết quả kiểm thử tại `app/build/reports/tests/testDebugUnitTest/index.html`.
  Chạy `./gradlew :yolo-engine:testDebugUnitTest :app:lintDebug` để kiểm tra thêm engine YOLO và Android Lint.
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

APK debug chứa InstructIR cùng hai model YOLO và các thư viện native của LiteRT. Dung lượng phụ thuộc vào tài nguyên được đóng gói. App chạy độc lập, không cần server hay repo gốc.

## 4. Hướng dẫn sử dụng

### 4.1. Restoration

1. Chọn ảnh bằng một trong hai cách:
   - **Chọn ảnh từ thư viện**: Photo Picker không cần quyền runtime. App đọc đúng hướng EXIF và từ chối ảnh có cạnh dài hơn 4096 px ở tab Restoration.
   - **Gallery ảnh test**: 5 ảnh đóng gói trong `assets/test_images/` — `denoising.png` (240×240),
     `deraining.png` (481×321), `dehazing.jpg` (548×412), `deblurring.png` (1280×720),
     `low_light.png` (600×400). Chọn mẫu sẽ đặt tác vụ tương ứng, vẫn có thể đổi thủ công.
     Quy tắc này cũng áp dụng cho Benchmark và ô Ảnh trước trong YOLO.
2. Chọn **task** (5 loại suy thoái) và **backend** (`CPU`, `GPU`, `AUTO`). `AUTO` thử GPU trước,
   fallback CPU kèm lý do.
3. Bấm **Chạy restore**. Inference chạy trên worker (`Dispatchers.Default`), UI không bị treo.
4. Xem kết quả:
   - Khung **So sánh trước / sau** cạnh nhau, ảnh ra giữ đúng kích thước gốc kể cả ảnh nhiều patch.
   - Chạm ảnh để xem toàn màn hình. Dùng hai ngón hoặc các nút thu phóng, kéo ảnh và chuyển **Trước/Sau** để so sánh cùng vùng. **Vừa màn hình** đặt lại góc nhìn.
   - Dòng **Kích thước ảnh** dạng `WxH → WxH`.
   - Dòng **Thời gian (quanh restore)** dạng `N ms`, đo end-to-end quanh lệnh `engine.restore`
     ở mức app.
   - **Backend thực tế** và **Fallback / lý do fallback** (nếu có) hiển thị ngay trên màn hình.
   - Dòng **Phân vùng GPU/CPU** lấy từ API phân vùng của TV1: CPU (kể cả AUTO fallback)
     hiển thị `CPU (0% op GPU)`. Với GPU, engine có **probe native (JNI)** đo phân vùng graph:
     nếu đo được, UI hiển thị nhãn `Full GPU` (G == T) hoặc `Hybrid`
     (0 < G < T); nếu probe không đo được (VD emulator), UI hiển thị `Chưa xác định — probe native
     không đo được số op GPU/CPU`. Nhãn `Full GPU`/`Hybrid` chỉ xuất hiện khi engine trả
     `partitionKnown = true`.
5. Bấm **Lưu ảnh vào thư viện** để ghi PNG vào MediaStore:
   `Pictures/InstructIR/instructir_{task}_{yyyyMMdd_HHmmss}.png` (API 29+ không cần quyền).
6. Tùy chọn **Cải thiện chất lượng khôi phục** (mặc định **tắt**): thu nhỏ ảnh lớn có cạnh dài `> 1024 px` về tối đa `1024 px` trước khi chạy `RestorationEngine` rồi phóng lại đúng kích thước gốc. Có cảnh báo ngay trên giao diện rằng bước nội suy thu/phóng có thể làm giảm độ nét chi tiết gốc.
7. Nút **Hủy** dừng khôi phục ở điểm kiểm tra giữa các ô ảnh. App không hiển thị ảnh ghép dở và đóng engine trong `finally`.

Lỗi (chưa chọn ảnh, engine init fail, restore fail...) hiển thị trong vùng lỗi của màn hình,
app không crash.

### 4.2. Benchmark

1. Chọn ảnh mẫu và tác vụ. Chạy từng thẻ riêng biệt: **Full GPU**, **Hybrid**, **CPU-only** hoặc **AUTO**. Đổi ảnh hoặc tác vụ sẽ xóa các kết quả cũ.
2. **Full GPU** và **Hybrid** đều yêu cầu GPU, không ép chia đồ thị. Khi GPU không khởi tạo được, thẻ báo PENDING thay vì tạo số giả. **CPU-only** chỉ dùng CPU. **AUTO** có thể chuyển về CPU và hiển thị lý do.
3. Engine khởi tạo một lần, warm-up 5 lượt, đo 50 lượt. Thời gian trung bình không bao gồm khởi tạo, warm-up hoặc đọc log. Thời gian mỗi lượt gồm xử lý ảnh, chia/ghép ô và inference. Nếu backend thay đổi trong lúc đo, app không gộp hai backend. Hủy có hiệu lực sau lượt restore đang chạy.
4. Xem backend yêu cầu, backend thực tế, phân vùng, ảnh đo, thiết bị, min/trung vị/max và tổng thời gian. Không dùng kết quả emulator thay số liệu máy thật.

**Cách đọc phân vùng:** G là số node GPU, T là tổng số node của đồ thị chính trong model đóng gói. G = T là Full GPU, 0 < G < T là Hybrid, phần còn lại chạy CPU. AUTO chuyển CPU không phải Hybrid. Tỷ lệ node không phải tỷ lệ thời gian chạy GPU.

Engine dùng probe JNI cho cấu hình GPU mặc định (`arm64-v8a`, `x86_64`), không dùng lại kết quả probe khi thử lại với OpenGL. Nếu thiếu số node, Benchmark thử đọc log LiteRT của chính tiến trình, luồng và lần chạy, không yêu cầu `READ_LOGS`. Nếu không đủ bằng chứng, app không khẳng định Full GPU hoặc Hybrid.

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

### 4.3. YOLO Evaluation

**So sánh một cặp ảnh**

1. Chọn **Ảnh trước** từ thư viện hoặc bộ ảnh mẫu. Chọn tác vụ và bấm **Khôi phục Ảnh trước → Ảnh sau**, hoặc chọn **Ảnh sau** thủ công.
2. Chọn **Detection** để chạy YOLOv8n và vẽ khung, hoặc **Segmentation** để chạy YOLOv8n-seg và vẽ mặt nạ. Bấm nút chạy tương ứng để xử lý cả hai ảnh.
3. So sánh nhãn, độ tin cậy và lớp phủ trên hai ảnh. Đổi chế độ hoặc ảnh sẽ xóa lớp phủ cũ. Độ tin cậy trên một ảnh không phải mAP.

**Đánh giá tập dữ liệu (mAP)**

1. Chọn backend **CPU**, **GPU** hoặc **AUTO** cho bước khôi phục InstructIR. YOLO chạy riêng trên CPU.
2. Bấm **Chạy đánh giá**. App dùng tập COCO val2017 đóng gói (15 ảnh, 5 loại suy thoái), không dùng cặp ảnh đang xem. Mỗi ảnh được khôi phục và so sánh với nhãn chuẩn trước/sau khôi phục.
3. Xem **Box mAP** và **Mask mAP** tại IoU 0,5 và trung bình từ 0,5 đến 0,95, theo nhóm và tổng hợp. Bấm **Hủy** để dừng rồi có thể chạy lại.

Để có dữ liệu mAP, dùng [script chuẩn bị tập COCO](../../tools/yolo/prepare_eval_dataset.py) trước khi build. `stageYoloEvalDataset` chỉ đóng gói ảnh và mặt nạ khi có `datasets/yolo_eval_coco/manifest.json`.

## 5. Ghi chú và hạn chế

- **Giới hạn chất lượng của mô hình pretrained (InstructIR-7D):** do giữ nguyên trọng số gốc (không fine-tune) và chia ô cố định `256×256` để bảo toàn kích thước ảnh gốc, kết quả có thể ít cải thiện khi gặp *domain gap* (ví dụ giọt nước đọng trên kính khác với vệt mưa mảnh), ảnh chụp camera rất lớn (`2000–4000 px` so với tập test `~480–1280 px`), suy thoái hỗn hợp/chọn lệch tác vụ (mỗi lượt chỉ dùng 1 embedding cố định), hoặc vùng đã mất chi tiết hoàn toàn (mô hình không sinh ảnh mới). Các giới hạn này cũng được hiển thị ngay trong thẻ lưu ý của tab **Restoration**.
- **GPU trên emulator thường không dùng được**: LiteRT GPU delegate báo
  `GPU delegate reports device unsupported`. Chọn `AUTO` sẽ fallback CPU và UI hiển thị đúng lý do,
  backend thực tế là **CPU** (fallback không được ghi nhận là GPU). Chọn `GPU` trực tiếp sẽ hiện lỗi
  init trên UI, app không crash.
- Kết quả chỉ phản ánh thiết bị và cấu hình đã đo. Không dùng số emulator thay cho máy thật; cần log phân vùng đồ thị để phân biệt GPU toàn phần và Hybrid.
- Model ~64 MB nằm trong APK và phải để **không nén** (`noCompress += "tflite"`) vì engine đọc bằng
  `AssetManager.openFd`.
- Đây là bản **debug**; APK release hoàn chỉnh thuộc công việc đóng gói C4.
- **Photo Picker trên emulator**: nếu thư viện trống, lưu một ảnh khôi phục từ bộ mẫu rồi chọn lại ảnh đó. Restoration và YOLO dùng chung `ImageLoading` để giải mã URI bằng `ImageDecoder`.
- Môi trường dev hiện tại (Fedora 45, emulator 37.2.12): SwiftShader gây crash, cần chạy emulator với
  `-gpu host`, ví dụ
  `~/Android/Sdk/emulator/emulator -avd Medium_Phone_API_35 -no-window -no-audio -no-boot-anim -gpu host -no-snapshot -no-metrics`.
