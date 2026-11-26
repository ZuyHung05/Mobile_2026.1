# Android App & Benchmark

**Phụ trách: TV3** — phát triển ứng dụng Android, tích hợp các engine và benchmark.

## 1. Overview dự án

Nhóm triển khai InstructIR-7D pretrained trên Android, không training hoặc fine-tuning. Yêu cầu của thầy:

- Khôi phục ảnh thuộc 5 loại suy thoái: Denoising, Deraining, Dehazing, Deblurring, Low-light Enhancement; thử vài ảnh từ tập test tương ứng trong bài báo.
- Sử dụng TFLite FP32 với patch 256×256; ghép ảnh về kích thước ban đầu.
- Chạy YOLO Detection và Segmentation độc lập để đánh giá mAP trước/sau khôi phục.
- Kiểm tra CPU/GPU/Hybrid thực tế; warm-up 5 lần, đo 50 lần và hiển thị thời gian trung bình trên app.

YOLO và ứng dụng Android có thể phát triển song song sau khi thống nhất API. Giao diện có thể dùng mock trong lúc chờ YOLO; nghiệm thu tích hợp cần engine thật.

## 2. Restoration engine hiện có

- Đã convert InstructIR-7D sang TFLite FP32 và tạo 5 embedding cố định.
- Đã triển khai Restoration Engine Java (gọi được từ Kotlin), bao gồm preprocessing, inference, chia/ghép patch và postprocessing.
- Đã build AAR và chạy Android CPU thành công trên Emulator ARM64 cho 5 tác vụ, cả ảnh 256×256 và ảnh nhiều patch; output tương đương PyTorch trên các ca thử.
- Đã kiểm thử ứng dụng consumer độc lập với source module và AAR. API hỗ trợ CPU/GPU/AUTO; fallback khi GPU không tương thích đã kiểm thử trên Emulator. GPU thật, bộ nhớ và độ ổn định trên điện thoại vẫn PENDING.

Ứng dụng Android sử dụng gồm source/AAR, model, embeddings, API và tài liệu tích hợp. Không cần convert lại hoặc viết lại pipeline AI.

## 3. Nhiệm vụ và nghiệm thu từng bước

| Bước | Công việc | Nghiệm thu |
|---|---|---|
| 1. Khởi tạo app | Tận dụng Android project hiện tại; thống nhất Gradle, SDK, LiteRT và API hai engine. | App build/cài được trên Emulator; giữ tương thích minSdk 29 và cấu hình restoration engine, không tạo project trùng lặp. |
| 2. Restoration UI | Chọn ảnh từ thư viện hoặc tập test, chọn 5 degradation và CPU/GPU/AUTO; gọi restoration engine; hiển thị trước/sau và lưu ảnh. | Chạy thật đủ 5 tác vụ, ảnh đầu ra đúng kích thước, hiển thị thời gian và backend thực tế/lý do fallback. |
| 3. YOLO UI | Tích hợp API YOLO; chọn Detection hoặc Segmentation độc lập, hiển thị box/mask trên ảnh trước/sau. | Cả hai chức năng hoạt động trên Android, overlay đúng tọa độ ảnh. |
| 4. Evaluation UI | Điều phối chạy restoration cho tập test có nhãn, chuyển cặp ảnh cho YOLO tính mAP; hiển thị kết quả trước/sau. | App tính/hiển thị mAP thực tế theo tập đánh giá; không hardcode số liệu; phân biệt box mAP và mask mAP. |
| 5. Benchmark | Đo InstructIR trên patch 256×256: warm-up 5 lần, đo 50 lần, lấy trung bình cho mỗi cấu hình thực tế khả thi. | Hiển thị số lượt, latency trung bình (ms), thiết bị và backend thực tế; không tính warm-up; không gán nhãn Full GPU/Hybrid khi chưa xác minh. |
| 6. Kiểm thử tích hợp | Kiểm tra xử lý lỗi, worker thread, lifecycle, bộ nhớ, ảnh lớn và các chế độ CPU/GPU/AUTO; phối hợp restoration engine trên điện thoại thật. | Không crash/treo UI trong phạm vi test đã thống nhất; kết quả đúng; chế độ không hỗ trợ được báo rõ. |
| 7. Đóng gói | Build APK và hoàn thiện source code, README hướng dẫn build/run/test. | APK cài và chạy độc lập; đủ 5 degradation, YOLO, mAP và benchmark; không cần server hoặc repo InstructIR gốc để inference. |

## 4. Giao diện tối thiểu

| Màn hình | Chức năng |
|---|---|
| Restoration | Chọn ảnh, tác vụ, runtime; Restore; xem trước/sau, lưu ảnh và xem thời gian. |
| YOLO Evaluation | Chọn Detection/Segmentation; xem kết quả trước/sau; chạy tập đánh giá và xem mAP. |
| Benchmark | Chọn cấu hình, chạy 5 warm-up + 50 lượt đo; xem latency và trạng thái CPU/GPU/Hybrid thực tế. |

Không cần login, database, backend hoặc UI phức tạp. Ưu tiên sản phẩm chạy tốt.

## 5. Benchmark và lưu ý tích hợp

- Benchmark dùng cùng input, task và điều kiện đo; khởi tạo model trước warm-up, không tính thời gian load model hoặc UI vào latency inference. Nếu đo cả ảnh nhiều patch thì ghi riêng end-to-end latency. Nếu API restoration engine chưa cung cấp thời gian inference riêng, trao đổi với người phụ trách engine để bổ sung thay vì sửa engine.
- Cần xác minh GPU delegation và cung cấp trạng thái runtime để ứng dụng đo và hiển thị. Full GPU, Hybrid, CPU-only là trạng thái thực thi, không phải ba nút bật tùy ý. AUTO fallback không được ghi thành kết quả GPU.
- Emulator dùng để test chức năng; benchmark cuối và GPU phải kiểm tra điện thoại thật. Cấu hình không khả thi ghi rõ không hỗ trợ hoặc PENDING, không tạo số liệu giả.
- Restoration engine phải được tạo, sử dụng và đóng trên cùng worker thread; không chạy inference trên UI thread. Kiểm tra model TFLite không nén trong APK cuối để `AssetManager.openFd` hoạt động.

## 6. Phạm vi code và bàn giao

- Sở hữu `android/app/`, navigation, integration, benchmark và cấu hình Gradle chung; dùng branch `feature/android-app`.
- Chỉ gọi API của `restoration-engine` (restoration engine) và `yolo-engine` (YOLO). Nếu cần sửa nội bộ engine, báo người phụ trách; không tự sửa.
- Bàn giao source app hoàn chỉnh, APK, kết quả test và hướng dẫn build/run. Phối hợp restoration và YOLO nghiệm thu trên điện thoại thật trước khi nộp.
- Không tự động push model/dataset lớn hoặc repo gốc; giữ `.gitignore` chung. Không mở rộng ablation khi chưa hoàn thành sản phẩm.
