# YOLO Engine & Evaluation

**Phụ trách: TV2** — phát triển YOLO detection, segmentation và đánh giá mAP.

## 1. Overview dự án

Nhóm triển khai InstructIR-7D pretrained trên Android, không training hoặc fine-tuning. Yêu cầu của thầy:

- Khôi phục ảnh thuộc 5 loại suy thoái: Denoising, Deraining, Dehazing, Deblurring, Low-light Enhancement; thử vài ảnh từ tập test tương ứng trong bài báo.
- Sử dụng TFLite FP32 với patch 256×256; ghép ảnh về kích thước ban đầu.
- Chạy YOLO Detection và Segmentation độc lập để đánh giá mAP trước/sau khôi phục.
- Kiểm tra CPU/GPU/Hybrid thực tế; warm-up 5 lần, đo 50 lần và hiển thị thời gian trung bình trên app.

YOLO và ứng dụng Android có thể phát triển song song sau khi thống nhất API. Giao diện có thể dùng mock trong lúc chờ YOLO; nghiệm thu tích hợp cần engine thật.

## 2. Restoration engine hiện có

- Sử dụng checkpoint 7D gốc, convert thành TFLite FP32 và chuẩn bị 5 text embedding cố định.
- Xây dựng Restoration Engine Java (gọi được từ Kotlin), chia patch 256×256, overlap/blending và ghép ảnh đúng kích thước.
- Đã build Android Library (AAR), kiểm thử CPU trên Emulator ARM64 cho cả 5 tác vụ và ảnh nhiều patch; output tương đương PyTorch trên các ca thử.
- Đã kiểm thử tích hợp source module và AAR vào ứng dụng độc lập. GPU, bộ nhớ và độ ổn định trên điện thoại thật vẫn PENDING.

YOLO sử dụng ảnh đầu vào và ảnh đã khôi phục từ restoration engine; không cần sửa model hoặc logic restoration. Các ảnh desktop có thể dùng phát triển sơ bộ, nhưng kết quả cuối phải được tạo và đánh giá trên Android.

## 3. Nhiệm vụ và nghiệm thu từng bước

| Bước | Công việc | Nghiệm thu |
|---|---|---|
| 1. Chọn YOLO | Chọn model pretrained nhẹ cho Detection và Instance Segmentation (ví dụ YOLOv8n và YOLOv8n-seg); chốt class labels, input/output. | Có weights, nguồn model, đặc tả tensor và chạy được baseline trên máy tính. |
| 2. Deploy model | Export TFLite hoặc dùng model tương thích Android có nguồn rõ ràng. Đối chiếu với YOLO gốc. | Hai model nạp và inference được trên Android CPU; kết quả trên ảnh mẫu phù hợp baseline. |
| 3. Detection Engine | Xử lý input, inference, decode class/confidence/box, NMS nếu cần; quy đổi tọa độ về ảnh gốc. | API `detect(image)` trả danh sách box/class/confidence; test ảnh mẫu trên Android. |
| 4. Segmentation Engine | Xử lý input, inference và decode instance masks; quy đổi mask về ảnh gốc. | API `segment(image)` trả class/confidence/mask đúng kích thước và vị trí; test độc lập trên Android. |
| 5. Dataset | Phối hợp chọn vài ảnh test mỗi degradation; chuẩn bị ground truth box và mask, class mapping và manifest. | Có ảnh đủ 5 loại, nhãn hợp lệ cho tập tính mAP, ID và kích thước ảnh truy vết được. |
| 6. Evaluation Engine | Chạy cùng YOLO trên ảnh trước/sau restoration; tính box mAP và mask mAP riêng trên tập có nhãn. | Tính mAP thực tế trên Android, kiểm tra metric bằng ca biết trước hoặc đối chiếu evaluator tham chiếu; có bảng trước/sau theo loại suy thoái và tổng hợp. |
| 7. Bàn giao | Đóng gói module, model, dataset, API và hướng dẫn sử dụng. | Build/test độc lập thành công; ứng dụng Android có thể tích hợp mà không sửa logic YOLO. |

### Lưu ý về dataset và đánh giá

- Ảnh test gốc của InstructIR có thể không có annotation đối tượng. Ưu tiên gán nhãn phù hợp cho ảnh test có đối tượng; nếu cần, dùng tập COCO có nhãn và tạo suy thoái làm tập đánh giá bổ sung, không thay thế test gốc theo bài báo.
- Không lấy kết quả YOLO trên ảnh sạch làm ground truth; không dùng confidence trung bình thay mAP. Giữ nguyên model, cấu hình và ground truth khi so sánh trước/sau.
- Đề xuất báo cáo mAP@0.5 và mAP@0.5:0.95 cho box và mask; quy định rõ lớp được đánh giá và cách tổng hợp. mAP không bắt buộc tăng; kết quả giảm cũng phải báo cáo đúng.

## 4. API và phạm vi code

- Sở hữu `tools/yolo/` và `android/yolo-engine/` (đường dẫn đề xuất, thống nhất với project hiện tại).
- API đề xuất: `detect(Bitmap)`, `segment(Bitmap)`, `evaluateDetection(samples)`, `evaluateSegmentation(samples)`; thống nhất kiểu kết quả, lỗi và lifecycle với ứng dụng Android trước khi code.
- Evaluation nhận cặp ảnh trước/sau và ground truth; ứng dụng Android điều phối gọi restoration engine để tạo ảnh khôi phục trên Android. YOLO có thể dùng cặp ảnh cố định để test độc lập.
- Không sửa `restoration-engine`, UI hoặc benchmark. Thay đổi cấu hình Gradle chung phải trao đổi với người phụ trách ứng dụng; dùng branch `feature/yolo`.

## 5. Bàn giao cuối cùng

- Source YOLO Engine + Evaluation Engine, model và class labels.
- Dataset/manifest/annotations hoặc hướng dẫn tải và chuẩn bị dữ liệu.
- Kết quả test Android, bảng mAP thực tế và README hướng dẫn tích hợp.
- Ghi rõ các ca chưa kiểm thử; không báo PASS giả. Không training, không ablation nếu sản phẩm đã đáp ứng yêu cầu.
