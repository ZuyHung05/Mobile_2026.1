# restoration engine Restoration Demo

Demo Android độc lập để nghiệm thu `restoration-engine`. Ứng dụng dùng model và năm embedding hiện có, chạy inference trên worker thread, hiển thị ảnh đầu vào/đầu ra, số patch, backend, lý do fallback và thời gian từ lúc khởi tạo engine đến khi hoàn tất inference. GPU delegate có thể chạy một phần graph trên CPU; thông tin trên giao diện cho biết delegate được gắn, còn phân vùng graph cần xem log thiết bị. Emulator SwiftShader hiện báo GPU không tương thích, AUTO sẽ chọn CPU.

## Build, cài và mở

Giữ cấu trúc `android/demo`, `android/restoration-engine`, `models/restoration/instructir-7d-fp32.tflite` và `models/restoration/embeddings`. Cần Android SDK Platform 35, Build-Tools 34.0.0, JDK 17 và emulator Android 10 / API 29 trở lên. Từ thư mục `android`:

```bash
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew -p demo :app:assembleDebug
"$ANDROID_HOME/platform-tools/adb" -s emulator-5554 install -r demo/app/build/outputs/apk/debug/app-debug.apk
"$ANDROID_HOME/platform-tools/adb" -s emulator-5554 shell am start -n vn.tv1.demo/.MainActivity
```

APK debug ở `android/demo/app/build/outputs/apk/debug/app-debug.apk`. Package ứng dụng là `vn.tv1.demo`, tách khỏi `restoration-engine` và app ứng dụng Android.

## Cách sử dụng

1. Ở mục **Ảnh mẫu**, chọn một trong năm loại và nhấn **Dùng ảnh mẫu**. Nút này đồng thời chọn tác vụ tương ứng. Có thể đổi tác vụ riêng sau đó.
2. Hoặc nhấn **Chọn ảnh** để mở trình chọn ảnh Android, rồi chọn file ảnh. Ảnh được xử lý theo kích thước gốc, nên ảnh lớn có thể vượt bộ nhớ emulator hoặc thiết bị.
3. Chọn **CPU**, **GPU** hoặc **AUTO**, rồi nhấn **Restore**. Trong lúc chạy, các điều khiển bị khóa và giao diện vẫn hiển thị trạng thái.
4. Cuộn xuống xem ảnh trước/sau, backend và thời gian. Chọn **Lưu ảnh kết quả**, chọn vị trí và xác nhận **Save** để xuất PNG.

## Đưa ảnh từ Mac vào emulator

Khi emulator-5554 đang chạy, thay đường dẫn trong ví dụ bằng file ảnh của bạn:

```bash
"$ANDROID_HOME/platform-tools/adb" -s emulator-5554 push "$HOME/Desktop/photo.jpg" /sdcard/Download/
```

Trong demo, nhấn **Chọn ảnh**, mở menu bên trái của trình chọn file và vào **Downloads**, sau đó chọn ảnh. Có thể kéo thả file vào cửa sổ emulator nếu emulator hỗ trợ tính năng này. Ảnh đầu ra có thể lưu về Downloads; để sao chép về Mac:

```bash
"$ANDROID_HOME/platform-tools/adb" -s emulator-5554 pull /sdcard/Download/restored.png "$HOME/Desktop/restored.png"
```

## Tình trạng kiểm thử

Đã build và mở trên emulator Android 10 API 29. Đã thử ảnh Denoising mẫu với AUTO, xác nhận CPU fallback, hiển thị ảnh sau, lưu PNG vào Downloads và chọn lại PNG qua bộ chọn Android. Đã kiểm tra lựa chọn GPU trả lỗi khi delegate emulator không hỗ trợ. Các kiểm thử GPU và hiệu năng trên điện thoại thật vẫn PENDING.
