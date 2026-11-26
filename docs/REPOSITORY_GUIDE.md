# Phạm vi repository và bàn giao

## TV1: phần dùng chung

Giữ `TV1/android/restoration-engine/`, cấu hình Gradle và wrapper trong `TV1/android/`, cùng `TV1/embeddings/`. TV3 dùng API engine để khôi phục ảnh; TV2 dùng ảnh trước và sau khôi phục để đánh giá. Giữ `ANDROID_SETUP.md`, `HANDOFF.md`, báo cáo, mã export/so sánh, test, consumer-smoke và demo để tích hợp và tái lập kết quả. Giấy phép InstructIR nằm trong `TV1/THIRD_PARTY_LICENSES/`.

Model `TV1/instructir-7d-fp32.tflite` (SHA-256 `7f297f67777522781cccfc0676e3c2801ee6b6863604cf73d06bb2bd22a367b4`) cần có trên máy trước khi build module, nhưng không được đưa vào Git theo cấu hình hiện tại. Nhận model từ gói bàn giao TV1 qua kênh riêng hoặc tạo lại theo `TV1/MODEL_CONVERSION_REPORT.md`; kiểm tra checksum trước khi dùng. Export cần repo InstructIR gốc, checkpoint và các dependency tương ứng. Repo này chưa cung cấp địa chỉ tải model đã export. Các test instrumentation còn cần dữ liệu tham chiếu trong `TV1/results/`, cũng được loại khỏi Git; xem hướng dẫn trong báo cáo và cấu hình Gradle.

## TV2: cần phát triển

Tạo module YOLO và evaluation: detection, segmentation, tiền xử lý, giải mã kết quả và tính box/mask mAP trước và sau restoration. Cần source, cấu hình build, API, labels, manifest/annotation hoặc hướng dẫn chuẩn bị dữ liệu, nguồn và cách lấy model, test và hướng dẫn tích hợp. Model và dataset lớn phân phối riêng; không tự động commit. Hiện repo chưa có module TV2.

## TV3: cần phát triển

Tạo app Android tích hợp engine TV1 và TV2, giao diện restoration/YOLO/evaluation, benchmark 5 warm-up và 50 lượt đo, xử lý lifecycle và worker thread. Giữ source, tài nguyên, cấu hình Gradle và hướng dẫn build/test; APK là sản phẩm build, phân phối riêng. `TV1/android/demo-app` là demo TV1, chưa phải app hoàn chỉnh TV3. Cần thống nhất cấu trúc project và API với TV2 trước khi tích hợp.

GPU và benchmark trên điện thoại thật vẫn cần xác minh. Xem yêu cầu chi tiết trong hai tài liệu TV2 và TV3 và `TV1/REAL_DEVICE_TEST.md`.
