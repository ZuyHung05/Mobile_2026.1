"""Verify numerical parity between official Ultralytics PyTorch YOLOv8n / YOLOv8n-seg
and exported TFLite FP32 models using the exact preprocessing & postprocessing pipeline
implemented in android/yolo-engine/.

Usage (from repository root):
    .venv/Scripts/python.exe tools/yolo/verify_baseline.py
"""
from __future__ import annotations

import argparse
import json
import math
from pathlib import Path
from typing import Any

import cv2
import numpy as np
import tensorflow as tf
import torch
from PIL import Image
from ultralytics import YOLO

ROOT = Path(__file__).resolve().parents[2]
MODELS_DIR = ROOT / "models" / "yolo"
WEIGHTS_CACHE = ROOT / ".cache" / "yolo_weights"
IMG_SIZE = 640
PAD_VALUE = 114


def letterbox_rgb(img_rgb: np.ndarray, target: int = IMG_SIZE) -> tuple[np.ndarray, float, float, float]:
    h, w = img_rgb.shape[:2]
    scale = min(target / float(w), target / float(h))
    new_w = int(round(w * scale))
    new_h = int(round(h * scale))
    resized = cv2.resize(img_rgb, (new_w, new_h), interpolation=cv2.INTER_LINEAR)
    pad_x = (target - new_w) / 2.0
    pad_y = (target - new_h) / 2.0
    left = int(round(pad_x - 0.1))
    right = int(round(pad_x + 0.1))
    top = int(round(pad_y - 0.1))
    bottom = int(round(pad_y + 0.1))
    canvas = cv2.copyMakeBorder(
        resized,
        top,
        bottom,
        left,
        right,
        cv2.BORDER_CONSTANT,
        value=(PAD_VALUE, PAD_VALUE, PAD_VALUE),
    )
    # Guarantee exact target x target
    if canvas.shape[0] != target or canvas.shape[1] != target:
        canvas = cv2.resize(canvas, (target, target), interpolation=cv2.INTER_LINEAR)
    tensor = (canvas.astype(np.float32) / 255.0)[None, ...]
    return tensor, scale, float(left), float(top)


def box_iou(a: np.ndarray, b: np.ndarray) -> float:
    x1 = max(float(a[0]), float(b[0]))
    y1 = max(float(a[1]), float(b[1]))
    x2 = min(float(a[2]), float(b[2]))
    y2 = min(float(a[3]), float(b[3]))
    inter = max(0.0, x2 - x1) * max(0.0, y2 - y1)
    area_a = max(0.0, float(a[2] - a[0])) * max(0.0, float(a[3] - a[1]))
    area_b = max(0.0, float(b[2] - b[0])) * max(0.0, float(b[3] - b[1]))
    union = area_a + area_b - inter
    return inter / union if union > 0.0 else 0.0


def mask_iou(a: np.ndarray, b: np.ndarray) -> float:
    inter = float(np.logical_and(a, b).sum())
    union = float(np.logical_or(a, b).sum())
    return inter / union if union > 0.0 else 0.0


def per_class_nms(
    candidates: list[dict[str, Any]],
    iou_thresh: float = 0.45,
    max_det: int = 100,
) -> list[dict[str, Any]]:
    by_class: dict[int, list[dict[str, Any]]] = {}
    for c in candidates:
        by_class.setdefault(c["class_id"], []).append(c)

    kept: list[dict[str, Any]] = []
    for cls_items in by_class.values():
        cls_items.sort(key=lambda x: x["confidence"], reverse=True)
        selected: list[dict[str, Any]] = []
        for item in cls_items:
            if all(box_iou(item["box"], s["box"]) <= iou_thresh for s in selected):
                selected.append(item)
        kept.extend(selected)

    kept.sort(key=lambda x: x["confidence"], reverse=True)
    return kept[:max_det]


def decode_tflite_predictions(
    pred: np.ndarray,
    orig_w: int,
    orig_h: int,
    scale: float,
    pad_x: float,
    pad_y: float,
    num_classes: int = 80,
    conf_thresh: float = 0.25,
    iou_thresh: float = 0.45,
    max_det: int = 100,
    protos: np.ndarray | None = None,
    mask_thresh: float = 0.5,
) -> list[dict[str, Any]]:
    # pred: [1, C, 8400] where C = 4 + 80 (det) or 4 + 80 + 32 (seg)
    arr = pred[0]
    channels, anchors = arr.shape
    has_masks = protos is not None and channels == 4 + num_classes + 32

    max_coord = float(np.max(np.abs(arr[:4, :])))
    coord_scale = float(IMG_SIZE) if max_coord <= 2.0 else 1.0

    class_scores = arr[4 : 4 + num_classes, :]
    best_cls = np.argmax(class_scores, axis=0)
    best_conf = class_scores[best_cls, np.arange(anchors)]
    keep_idx = np.where(best_conf >= conf_thresh)[0]

    candidates: list[dict[str, Any]] = []
    for i in keep_idx:
        cx = float(arr[0, i]) * coord_scale
        cy = float(arr[1, i]) * coord_scale
        bw = float(arr[2, i]) * coord_scale
        bh = float(arr[3, i]) * coord_scale

        x1 = max(0.0, min(float(orig_w), (cx - bw / 2.0 - pad_x) / scale))
        y1 = max(0.0, min(float(orig_h), (cy - bh / 2.0 - pad_y) / scale))
        x2 = max(0.0, min(float(orig_w), (cx + bw / 2.0 - pad_x) / scale))
        y2 = max(0.0, min(float(orig_h), (cy + bh / 2.0 - pad_y) / scale))
        if x2 <= x1 or y2 <= y1:
            continue

        item: dict[str, Any] = {
            "box": np.array([x1, y1, x2, y2], dtype=np.float32),
            "class_id": int(best_cls[i]),
            "confidence": float(best_conf[i]),
        }
        if has_masks:
            item["mask_coeffs"] = arr[4 + num_classes : 4 + num_classes + 32, i].astype(np.float32)
        candidates.append(item)

    results = per_class_nms(candidates, iou_thresh=iou_thresh, max_det=max_det)

    if has_masks and protos is not None:
        # protos: [1, 160, 160, 32]
        proto_hwc = protos[0]
        ph, pw, _ = proto_hwc.shape
        gain_x = pw / float(IMG_SIZE)
        gain_y = ph / float(IMG_SIZE)
        px0 = pad_x * gain_x
        py0 = pad_y * gain_y
        p_valid_w = orig_w * scale * gain_x
        p_valid_h = orig_h * scale * gain_y

        for item in results:
            coeffs = item.pop("mask_coeffs")
            logits = np.tensordot(proto_hwc, coeffs, axes=([2], [0]))
            probs = 1.0 / (1.0 + np.exp(-np.clip(logits, -30.0, 30.0)))

            # Map original pixel (x, y) -> proto coordinate directly using bilinear sampling
            x1_i = max(0, int(math.floor(item["box"][0])))
            y1_i = max(0, int(math.floor(item["box"][1])))
            x2_i = min(orig_w, int(math.ceil(item["box"][2])))
            y2_i = min(orig_h, int(math.ceil(item["box"][3])))
            mask = np.zeros((orig_h, orig_w), dtype=bool)
            if x2_i > x1_i and y2_i > y1_i:
                xs = ((np.arange(x1_i, x2_i, dtype=np.float32) + 0.5) / orig_w) * p_valid_w + px0 - 0.5
                ys = ((np.arange(y1_i, y2_i, dtype=np.float32) + 0.5) / orig_h) * p_valid_h + py0 - 0.5
                map_x, map_y = np.meshgrid(xs, ys)
                sampled = cv2.remap(
                    probs.astype(np.float32),
                    map_x.astype(np.float32),
                    map_y.astype(np.float32),
                    interpolation=cv2.INTER_LINEAR,
                    borderMode=cv2.BORDER_REPLICATE,
                )
                mask[y1_i:y2_i, x1_i:x2_i] = sampled >= mask_thresh
            item["mask"] = mask

    return results


def run_tflite_detect(interpreter: tf.lite.Interpreter, img_rgb: np.ndarray, conf: float, iou: float) -> list[dict[str, Any]]:
    h, w = img_rgb.shape[:2]
    tensor, scale, pad_x, pad_y = letterbox_rgb(img_rgb)
    in_idx = interpreter.get_input_details()[0]["index"]
    interpreter.set_tensor(in_idx, tensor)
    interpreter.invoke()
    out_idx = interpreter.get_output_details()[0]["index"]
    pred = interpreter.get_tensor(out_idx)
    return decode_tflite_predictions(pred, w, h, scale, pad_x, pad_y, conf_thresh=conf, iou_thresh=iou)


def run_tflite_segment(interpreter: tf.lite.Interpreter, img_rgb: np.ndarray, conf: float, iou: float) -> list[dict[str, Any]]:
    h, w = img_rgb.shape[:2]
    tensor, scale, pad_x, pad_y = letterbox_rgb(img_rgb)
    in_idx = interpreter.get_input_details()[0]["index"]
    interpreter.set_tensor(in_idx, tensor)
    interpreter.invoke()

    pred = None
    protos = None
    for d in interpreter.get_output_details():
        arr = interpreter.get_tensor(d["index"])
        if arr.ndim == 3 and arr.shape[1] == 116:
            pred = arr
        elif arr.ndim == 4 and arr.shape[-1] == 32:
            protos = arr
    if pred is None or protos is None:
        raise RuntimeError(f"Unexpected segmentation output shapes: {[d['shape'] for d in interpreter.get_output_details()]}")
    return decode_tflite_predictions(pred, w, h, scale, pad_x, pad_y, conf_thresh=conf, iou_thresh=iou, protos=protos)


def compare_predictions(
    pt_items: list[dict[str, Any]],
    tf_items: list[dict[str, Any]],
    check_masks: bool = False,
) -> dict[str, Any]:
    used = set()
    box_ious = []
    mask_ious = []
    conf_diffs = []

    for pt in pt_items:
        best_j = -1
        best_iou = 0.0
        for j, tf_it in enumerate(tf_items):
            if j in used or tf_it["class_id"] != pt["class_id"]:
                continue
            val = box_iou(pt["box"], tf_it["box"])
            if val > best_iou:
                best_iou = val
                best_j = j
        if best_j >= 0 and best_iou >= 0.5:
            used.add(best_j)
            box_ious.append(best_iou)
            conf_diffs.append(abs(pt["confidence"] - tf_items[best_j]["confidence"]))
            if check_masks and "mask" in pt and "mask" in tf_items[best_j]:
                mask_ious.append(mask_iou(pt["mask"], tf_items[best_j]["mask"]))

    return {
        "pytorch_count": len(pt_items),
        "tflite_count": len(tf_items),
        "matched": len(box_ious),
        "mean_box_iou": float(np.mean(box_ious)) if box_ious else None,
        "max_conf_diff": float(np.max(conf_diffs)) if conf_diffs else None,
        "mean_mask_iou": float(np.mean(mask_ious)) if mask_ious else None,
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="Verify TFLite YOLOv8n & YOLOv8n-seg against PyTorch baseline.")
    parser.add_argument("--images", nargs="*", help="Optional image paths. Defaults to results/restoration/*_full_input.png")
    parser.add_argument("--conf", type=float, default=0.25)
    parser.add_argument("--iou", type=float, default=0.45)
    parser.add_argument("--export-android-ref", type=Path, default=None, help="Optional JSON path to save reference predictions for AndroidTest.")
    args = parser.parse_args()

    det_tflite = MODELS_DIR / "yolov8n-fp32.tflite"
    seg_tflite = MODELS_DIR / "yolov8n-seg-fp32.tflite"
    if not det_tflite.is_file() or not seg_tflite.is_file():
        raise FileNotFoundError("Missing TFLite models in models/yolo/. Run tools/yolo/export_yolo.py first.")

    det_pt_path = WEIGHTS_CACHE / "yolov8n.pt"
    seg_pt_path = WEIGHTS_CACHE / "yolov8n-seg.pt"
    pt_det = YOLO(str(det_pt_path if det_pt_path.exists() else "yolov8n.pt"))
    pt_seg = YOLO(str(seg_pt_path if seg_pt_path.exists() else "yolov8n-seg.pt"))

    tf_det = tf.lite.Interpreter(model_path=str(det_tflite))
    tf_det.allocate_tensors()
    tf_seg = tf.lite.Interpreter(model_path=str(seg_tflite))
    tf_seg.allocate_tensors()

    if args.images:
        image_paths = [Path(p) for p in args.images]
    else:
        image_paths = sorted((ROOT / "results" / "restoration").glob("*_full_input.png"))
    if not image_paths:
        raise FileNotFoundError("No test images found to verify.")

    android_refs: dict[str, Any] = {}
    all_det_ious: list[float] = []
    all_seg_box_ious: list[float] = []
    all_seg_mask_ious: list[float] = []

    print(f"=== Baseline Parity Check (conf={args.conf}, iou={args.iou}, exact 640x640 RGB tensor) ===")
    for img_path in image_paths:
        pil_img = Image.open(img_path).convert("RGB")
        img_rgb = np.array(pil_img)
        h, w = img_rgb.shape[:2]
        tensor_nhwc, scale, pad_x, pad_y = letterbox_rgb(img_rgb)
        pt_in = torch.from_numpy(tensor_nhwc).permute(0, 3, 1, 2)

        # PyTorch Detection on exact same 640x640 RGB tensor
        with torch.inference_mode():
            pt_det_raw = pt_det.model(pt_in)[0].detach().cpu().numpy()
        pt_det_items = decode_tflite_predictions(
            pt_det_raw, w, h, scale, pad_x, pad_y, conf_thresh=args.conf, iou_thresh=args.iou
        )

        tf_det_items = run_tflite_detect(tf_det, img_rgb, args.conf, args.iou)
        det_cmp = compare_predictions(pt_det_items, tf_det_items, check_masks=False)
        if det_cmp["mean_box_iou"] is not None:
            all_det_ious.append(det_cmp["mean_box_iou"])

        # PyTorch Segmentation on exact same 640x640 RGB tensor
        with torch.inference_mode():
            pt_seg_out = pt_seg.model(pt_in)
            pt_seg_pred = pt_seg_out[0].detach().cpu().numpy()
            # PyTorch proto output is NCHW [1, 32, 160, 160] -> transpose to NHWC [1, 160, 160, 32]
            pt_seg_proto = pt_seg_out[1][2].detach().cpu().numpy().transpose(0, 2, 3, 1)
        pt_seg_items = decode_tflite_predictions(
            pt_seg_pred,
            w,
            h,
            scale,
            pad_x,
            pad_y,
            conf_thresh=args.conf,
            iou_thresh=args.iou,
            protos=pt_seg_proto,
        )

        tf_seg_items = run_tflite_segment(tf_seg, img_rgb, args.conf, args.iou)
        seg_cmp = compare_predictions(pt_seg_items, tf_seg_items, check_masks=True)
        if seg_cmp["mean_box_iou"] is not None:
            all_seg_box_ious.append(seg_cmp["mean_box_iou"])
        if seg_cmp["mean_mask_iou"] is not None:
            all_seg_mask_ious.append(seg_cmp["mean_mask_iou"])

        print(
            f"[{img_path.name} ({w}x{h})]\n"
            f"  DET: pt={det_cmp['pytorch_count']} tf={det_cmp['tflite_count']} matched={det_cmp['matched']} "
            f"meanBoxIoU={det_cmp['mean_box_iou']} maxConfDiff={det_cmp['max_conf_diff']}\n"
            f"  SEG: pt={seg_cmp['pytorch_count']} tf={seg_cmp['tflite_count']} matched={seg_cmp['matched']} "
            f"meanBoxIoU={seg_cmp['mean_box_iou']} meanMaskIoU={seg_cmp['mean_mask_iou']} maxConfDiff={seg_cmp['max_conf_diff']}"
        )

        android_refs[img_path.name] = {
            "width": w,
            "height": h,
            "detections": [
                {
                    "class_id": int(it["class_id"]),
                    "confidence": round(float(it["confidence"]), 5),
                    "box": [round(float(v), 2) for v in it["box"].tolist()],
                }
                for it in tf_det_items
            ],
            "segmentations": [
                {
                    "class_id": int(it["class_id"]),
                    "confidence": round(float(it["confidence"]), 5),
                    "box": [round(float(v), 2) for v in it["box"].tolist()],
                    "mask_foreground_pixels": int(it["mask"].sum()),
                }
                for it in tf_seg_items
            ],
        }

    print("=== Summary ===")
    print(
        f"Mean DET Box IoU: {np.mean(all_det_ious) if all_det_ious else 'N/A'} | "
        f"Mean SEG Box IoU: {np.mean(all_seg_box_ious) if all_seg_box_ious else 'N/A'} | "
        f"Mean SEG Mask IoU: {np.mean(all_seg_mask_ious) if all_seg_mask_ious else 'N/A'}"
    )

    if args.export_android_ref is not None:
        args.export_android_ref.parent.mkdir(parents=True, exist_ok=True)
        args.export_android_ref.write_text(json.dumps(android_refs, indent=2) + "\n", encoding="utf-8")
        print(f"[verify_baseline] Exported Android reference JSON to {args.export_android_ref}")


if __name__ == "__main__":
    main()
