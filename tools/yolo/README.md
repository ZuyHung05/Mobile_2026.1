# TV2 Python Tools (`tools/yolo/`)

Công cụ desktop cho **TV2 (YOLO Engine & Evaluation)** — dùng để:
1. Export pretrained **YOLOv8n** (Detection) và **YOLOv8n-seg** (Instance Segmentation) sang TFLite FP32 (`640×640`, NHWC).
2. Đối chiếu kết quả TFLite FP32 với PyTorch Ultralytics baseline (Box IoU, class match, confidence delta, Mask IoU).
3. Sinh bộ fixture tham chiếu bằng `pycocotools` để kiểm chứng thuật toán `CocoMapEvaluator` trong `android/yolo-engine/`.
4. Chuẩn bị tập đánh giá bổ sung từ **COCO val2017 có ground truth thật** (box + polygon mask của con người) cho 5 loại suy thoái (`denoising`, `deraining`, `dehazing`, `deblurring`, `low_light`), cùng `manifest.json` truy vết được.

---

## 1. Thiết lập môi trường Python (Python 3.12 + `uv`)

Chạy từ thư mục gốc repository:

```bash
uv venv --python 3.12 .venv
# Windows PowerShell:
uv pip install --python .venv\Scripts\python.exe -r tools/yolo/requirements.txt
# macOS / Linux:
uv pip install --python .venv/bin/python -r tools/yolo/requirements.txt
```

## 2. Export YOLOv8n & YOLOv8n-seg sang TFLite FP32

```bash
.venv/Scripts/python.exe tools/yolo/export_yolo.py
```

Kết quả sinh ra:
- `models/yolo/yolov8n-fp32.tflite` *(bị ignore bởi `.gitignore` — bàn giao riêng kèm SHA-256)*
- `models/yolo/yolov8n-seg-fp32.tflite` *(bị ignore bởi `.gitignore` — bàn giao riêng kèm SHA-256)*
- `models/yolo/coco_labels.txt` *(80 nhãn COCO chuẩn — commit trong Git)*
- `models/yolo/model_spec.json` *(tensor shapes, SHA-256, nguồn weights, ngưỡng mặc định — commit trong Git)*

## 3. Đối chiếu TFLite vs PyTorch Baseline

```bash
.venv/Scripts/python.exe tools/yolo/verify_baseline.py
```

Có thể truyền thêm danh sách ảnh cụ thể (`--images path1.jpg path2.png`) hoặc xuất JSON tham chiếu cho `androidTest` (`--export-android-ref ...`).

## 4. Sinh fixture đối chiếu `pycocotools` cho Android `CocoMapEvaluator`

```bash
.venv/Scripts/python.exe tools/yolo/verify_map_evaluator.py
```

Xuất ra `android/yolo-engine/src/test/resources/map_reference_fixtures.json`, được kiểm chứng tự động bởi `CocoMapEvaluatorTest` trong Gradle với sai số yêu cầu `<= 1e-4`.

## 5. Chuẩn bị tập đánh giá mAP có Ground Truth thật

```bash
.venv/Scripts/python.exe tools/yolo/prepare_eval_dataset.py --per-degradation 3
```

> **Nguyên tắc đánh giá (theo `docs/TV2_YOLO_EVALUATION.md`)**:
> - Không lấy kết quả YOLO trên ảnh sạch làm ground truth.
> - Không dùng confidence trung bình thay cho mAP.
> - Giữ nguyên model, ngưỡng và ground truth khi so sánh Trước / Sau khôi phục.
> - Tập COCO bổ sung này **không thay thế** ảnh test gốc của InstructIR (`results/restoration/*_full_input.png`); có thể dùng `--coco-json <manual_annotations.json> --images-dir <dir>` để nhập nhãn gán thủ công cho ảnh test gốc.
