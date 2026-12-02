# Ứng dụng Android InstructIR-7D — module `:app`

> Bản nháp của công việc A7 (đóng gói sớm). Nội dung hướng dẫn build/run/test cho module app,
> sẽ được hoàn thiện khi đóng gói APK cuối.

## 1. Tổng quan

Ứng dụng Android chạy **InstructIR-7D pretrained** ngay trên thiết bị (không training/fine-tuning),
khôi phục ảnh cho 5 loại suy thoái: **Denoising, Deraining, Dehazing, Deblurring, Low-light**.
App gọi engine của TV1 (`android/restoration-engine/`, package `vn.tv1.restoration`) qua wrapper
`RestorationRunner`; không cần login, database hay backend/máy chủ.

Package: `vn.tv3.instructir`. Giao diện Jetpack Compose, bottom navigation gồm 3 màn hình:

| Màn hình | Trạng thái |
|---|---|
| **Restoration** | Hoàn chỉnh: chọn ảnh, chọn task/backend, chạy, xem trước/sau, lưu MediaStore |
| **YOLO Evaluation** | Khung UI **MOCK**, chờ engine TV2 (nhóm B) |
| **Benchmark** | Hoàn chỉnh trên emulator CPU: warm-up 5 + đo 50, số liệu thật |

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
│   │   ├── yolo/                    # YoloEvaluationScreen/ViewModel (mock)
│   │   ├── benchmark/               # BenchmarkRunner, DeviceInfo, ViewModel, Screen
│   │   └── ui/                      # EngineSelectors, theme
│   └── res/
└── test/java/vn/tv3/instructir/     # Unit test JVM (Runner/ViewModel/pipeline...)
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
- Unit test hiện có **50 test JVM** (A4): `RestorationRunnerTest`, `RestorationViewModelTest`,
  `ImagePipelineTest`, `BenchmarkRunnerTest`, `BenchmarkViewModelTest`, `DeviceInfoTest`.
- Kiểm tra model không bị nén trong APK (engine map bằng `AssetManager.openFd`, nếu nén sẽ lỗi):

  ```bash
  unzip -l app/build/outputs/apk/debug/app-debug.apk | grep -i instructir
  # phải thấy assets/instructir/instructir-7d-fp32.tflite ở dạng Stored
  ```

- Test instrumentation của engine (thuộc TV1, cần 20 fixtures trong `results/restoration/`):

  ```bash
  ./gradlew :restoration-engine:connectedDebugAndroidTest
  ```

APK debug chứa sẵn model (~64 MB) nên chạy độc lập, không cần server hay repo gốc.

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
   - Khung **Trước / Sau** cạnh nhau, ảnh ra giữ đúng kích thước gốc kể cả ảnh nhiều patch.
   - Dòng **Kích thước ảnh** dạng `WxH → WxH`.
   - **Thời gian (ms)** đo end-to-end quanh lệnh `engine.restore` ở mức app.
   - **Backend thực tế** và **lý do fallback** (nếu có) hiển thị ngay trên màn hình.
5. Bấm **Lưu ảnh vào thư viện** để ghi PNG vào MediaStore:
   `Pictures/InstructIR/instructir_{task}_{yyyyMMdd_HHmmss}.png` (API 29+ không cần quyền).
6. Nút **Hủy** dừng tác vụ; engine luôn được đóng trong `finally`, không leak.

Lỗi (chưa chọn ảnh, engine init fail, restore fail...) hiển thị trong vùng lỗi của màn hình,
app không crash.

### 4.2. Benchmark

1. Chọn **task**, **backend** và **ảnh test** (kèm kích thước).
2. Bấm **Chạy benchmark (5 warm-up + 50 đo)**.
3. Quy trình đo đúng yêu cầu đồ án:
   - Engine được tạo **một lần** trước khi đo; thời gian khởi tạo engine (`engineInitMs`) đo riêng
     và **không** cộng vào latency.
   - **Warm-up 5 lần**, sau đó **đo 50 lần**.
   - Mỗi lượt đo là **end-to-end latency** ở mức app (tiền xử lý + chia/ghép patch + inference +
     hậu xử lý), đo bằng `System.nanoTime` quanh `engine.restore`.
4. Kết quả hiển thị: trung bình (ms), số lượt đo (+ warm-up), thiết bị, **backend thực tế**,
   fallback, min/trung vị/max, thời gian init và tổng thời gian cả lần chạy.
5. Trên emulator, nhãn thiết bị/backend ghi rõ **"Emulator CPU"** để không nhầm với số liệu máy thật.
   Ảnh > 256 px được ghi chú là "nhiều patch" (end-to-end latency).
6. Hủy chỉ có hiệu lực **sau lượt restore đang chạy** (engine không ngắt được giữa chừng); với ảnh
   lớn như 1280×720, mỗi lượt có thể mất ~15 s nên phải chờ tối đa khoảng một lượt.
7. Thẻ **PENDING** luôn hiển thị cho các cấu hình chưa xác minh: GPU máy thật, Hybrid/AUTO-GPU
   máy thật, benchmark máy thật (CPU/GPU/Hybrid).

### 4.3. YOLO Evaluation (MOCK)

- Màn hình cho chọn **Detection** hoặc **Segmentation** độc lập trên ảnh trước/sau khôi phục.
- Hiện là khung UI **MOCK** (badge "MOCK · Chưa có engine thật"): chưa có box/mask và không hiển thị
  số mAP. Ô **Box mAP** / **Mask mAP** để trống `— (chờ engine thật)`.
- Chờ TV2 bàn giao `yolo-engine` và chốt hợp đồng API (nhóm B). Không điền số giả.

## 5. Ghi chú và hạn chế

- **GPU trên emulator thường không dùng được**: LiteRT GPU delegate báo
  `GPU delegate reports device unsupported`. Chọn `AUTO` sẽ fallback CPU và UI hiển thị đúng lý do,
  backend thực tế là **CPU** (fallback không được ghi nhận là GPU). Chọn `GPU` trực tiếp sẽ hiện lỗi
  init trên UI, app không crash.
- **GPU/Hybrid và benchmark trên điện thoại thật: PENDING** (nhóm C). Chưa có số liệu chính thức;
  không dùng số trên emulator thay cho máy thật.
- Model ~64 MB nằm trong APK và phải để **không nén** (`noCompress += "tflite"`) vì engine đọc bằng
  `AssetManager.openFd`.
- Đây là bản **debug**; APK release hoàn chỉnh thuộc công việc đóng gói C4.
- Trên emulator trống, Photo Picker chỉ thấy các ảnh đã được app lưu vào MediaStore.
- Môi trường dev hiện tại (Fedora 45, emulator 37.2.12): SwiftShader gây crash, cần chạy emulator với
  `-gpu host`, ví dụ
  `~/Android/Sdk/emulator/emulator -avd Medium_Phone_API_35 -no-window -no-audio -no-boot-anim -gpu host -no-snapshot -no-metrics`.
