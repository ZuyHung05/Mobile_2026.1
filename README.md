# InstructIR Android

Dự án khôi phục ảnh bằng InstructIR-7D trên Android. Restoration engine đã có; YOLO và ứng dụng hoàn chỉnh đang cần phát triển.

## Cấu hình chung

| Thành phần | Phiên bản hoặc yêu cầu |
| --- | --- |
| Android tối thiểu | Android 10, API 29 (`minSdk 29`) |
| Android SDK để build | API 35 (`compileSdk 35`) |
| Java | JDK 17 |
| Gradle wrapper | 8.9 |
| Android Gradle Plugin | 8.7.3 |
| LiteRT | 1.4.2, gồm interpreter và GPU delegate |
| Model restoration | InstructIR-7D TFLite FP32, patch 256 × 256 |

Cài Android SDK Platform 35 và Platform-Tools qua Android Studio. Mở thư mục `android/` bằng Android Studio hoặc dùng Gradle wrapper đi kèm. Thiết lập SDK theo [hướng dẫn Android](docs/ANDROID_SETUP.md).

## Chuẩn bị model

Trước khi build, đặt model tại `models/restoration/instructir-7d-fp32.tflite`. Model không nằm trong Git; nhận file từ nhóm hoặc tạo lại bằng `tools/restoration/export.py`, cần repo `InstructIR/` gốc, checkpoint và các dependency trong `tools/restoration/requirements-lock.txt`. SHA-256 của model đã bàn giao:

```text
7f297f67777522781cccfc0676e3c2801ee6b6863604cf73d06bb2bd22a367b4
```

Để tạo biến thể GPU cho model bàn giao ở trên, chạy `python tools/restoration/rewrite_gpu_model.py models/restoration/instructir-7d-fp32.tflite models/restoration/instructir-7d-gpu-nhwc.tflite` trong môi trường có TensorFlow, NumPy và FlatBuffers. Gradle ưu tiên biến thể GPU nếu có; model gốc không bị ghi đè. Script thay bốn chuỗi đổi layout của bộ giải mã bằng `DEPTH_TO_SPACE` và thay `MEAN` theo kênh bằng tích chập `1×1` với trọng số `1/C`. Các phép `MEAN` theo chiều cao và chiều rộng được giữ nguyên. Model vẫn dùng FP32 và cùng kích thước đầu vào.

Năm embedding trong `models/restoration/embeddings/` được Gradle đóng gói cùng model. Với macOS, kiểm tra checksum bằng `shasum -a 256 models/restoration/instructir-7d-fp32.tflite`.

Quy tắc `*.tflite` trong `.gitignore` chỉ chặn Git thêm model chưa được theo dõi; không xóa file và không chặn Gradle đọc model trên máy. Vì vậy `git pull` không cung cấp model. Nếu nhận gói `restoration-model-handoff.zip`, giải nén tại thư mục gốc repository bằng `unzip -o restoration-model-handoff.zip`, rồi kiểm tra SHA-256 ở trên trước khi build. Gói chứa model tại đúng đường dẫn `models/restoration/instructir-7d-fp32.tflite`.

20 file tham chiếu AndroidTest trong `results/restoration/` được cho phép đưa vào Git để bàn giao cùng source; các output và log còn lại vẫn bị ignore. Xem [hướng dẫn kiểm thử](docs/ANDROID_SETUP.md).

```bash
cd android
./gradlew :restoration-engine:assembleDebug
./gradlew -p demo :app:assembleDebug
```

## Cấu trúc và tài liệu

- `android/restoration-engine/`: engine khôi phục ảnh; `android/demo/` là ứng dụng demo, `android/consumer-smoke/` và `android/tests/` dùng kiểm thử.
- `tools/restoration/`: công cụ export và đối chiếu kết quả.
- `models/restoration/`: model và embedding. Model lớn không được commit.
- [Tích hợp Android](docs/ANDROID_SETUP.md), [YOLO và evaluation](docs/TV2_YOLO_EVALUATION.md), [ứng dụng và benchmark](docs/TV3_ANDROID_APP.md).

CPU đã được kiểm thử trên emulator trước khi sắp xếp lại thư mục. GPU, bộ nhớ và benchmark trên điện thoại thật còn cần xác minh; cần build và kiểm thử lại sau khi tích hợp.
