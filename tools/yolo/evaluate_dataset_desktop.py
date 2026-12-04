"""Evaluate TFLite YOLOv8n (Box mAP) and YOLOv8n-seg (Mask mAP) on a TV2 manifest.json
dataset using official pycocotools.

Supports evaluating:
- `--compare-mode before_vs_after` (default when after/ images exist — e.g. restored on Android)
- `--compare-mode before_vs_clean` (diagnostic check on degraded inputs vs original clean COCO images)

Usage:
    .venv/Scripts/python.exe tools/yolo/evaluate_dataset_desktop.py --compare-mode before_vs_clean
"""
from __future__ import annotations

import argparse
import contextlib
import io
import json
from pathlib import Path
from typing import Any

import numpy as np
import tensorflow as tf
from PIL import Image
from pycocotools import mask as mask_utils
from pycocotools.coco import COCO
from pycocotools.cocoeval import COCOeval

from verify_baseline import run_tflite_detect, run_tflite_segment

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_DATASET = ROOT / "datasets" / "yolo_eval_coco"
MODELS_DIR = ROOT / "models" / "yolo"


def encode_mask(binary_hw: np.ndarray) -> dict[str, Any]:
    rle = mask_utils.encode(np.asfortranarray(binary_hw.astype(np.uint8)))
    rle["counts"] = rle["counts"].decode("ascii")
    return rle


def compute_coco_map(
    samples: list[dict[str, Any]],
    preds_by_id: dict[str, list[dict[str, Any]]],
    dataset_dir: Path,
    iou_type: str,
) -> tuple[float, float]:
    images = []
    annotations = []
    detections = []
    class_ids = set()
    ann_id = 1

    for img_idx, smp in enumerate(samples, start=1):
        w, h = int(smp["width"]), int(smp["height"])
        images.append({"id": img_idx, "width": w, "height": h})

        if iou_type == "bbox":
            for gt in smp["ground_truth_boxes"]:
                cid = int(gt["class_id"])
                class_ids.add(cid)
                x1, y1, x2, y2 = [float(v) for v in gt["box"]]
                bw, bh = x2 - x1, y2 - y1
                annotations.append(
                    {
                        "id": ann_id,
                        "image_id": img_idx,
                        "category_id": cid,
                        "bbox": [x1, y1, bw, bh],
                        "area": bw * bh,
                        "iscrowd": 0,
                    }
                )
                ann_id += 1
        else:
            for gt in smp["ground_truth_masks"]:
                cid = int(gt["class_id"])
                class_ids.add(cid)
                rgba = np.array(Image.open(dataset_dir / gt["mask_path"]).convert("RGBA"))
                binary = (rgba[:, :, 3] > 0).astype(np.uint8)
                rle = encode_mask(binary)
                annotations.append(
                    {
                        "id": ann_id,
                        "image_id": img_idx,
                        "category_id": cid,
                        "segmentation": rle,
                        "area": float(mask_utils.area(rle)),
                        "iscrowd": 0,
                    }
                )
                ann_id += 1

        for p in preds_by_id.get(smp["id"], []):
            cid = int(p["class_id"])
            x1, y1, x2, y2 = [float(v) for v in p["box"]]
            entry: dict[str, Any] = {
                "image_id": img_idx,
                "category_id": cid,
                "score": float(p["confidence"]),
            }
            if iou_type == "bbox":
                entry["bbox"] = [x1, y1, x2 - x1, y2 - y1]
            else:
                entry["segmentation"] = encode_mask(p["mask"].astype(np.uint8))
            detections.append(entry)

    if not annotations or not detections:
        return 0.0, 0.0

    categories = [{"id": cid, "name": str(cid)} for cid in sorted(class_ids)]
    coco_gt = COCO()
    coco_gt.dataset = {"images": images, "annotations": annotations, "categories": categories}
    with contextlib.redirect_stdout(io.StringIO()):
        coco_gt.createIndex()
        coco_dt = coco_gt.loadRes(detections)
        ev = COCOeval(coco_gt, coco_dt, iouType=iou_type)
        ev.params.areaRng = [[0.0, 1e10]]
        ev.params.areaRngLbl = ["all"]
        ev.params.maxDets = [100]
        ev.evaluate()
        ev.accumulate()
        prec = ev.eval["precision"]
        valid_all = prec[:, :, :, 0, 0]
        valid_50 = prec[0, :, :, 0, 0]
        map50_95 = float(np.mean(valid_all[valid_all > -1])) if np.any(valid_all > -1) else 0.0
        map50 = float(np.mean(valid_50[valid_50 > -1])) if np.any(valid_50 > -1) else 0.0
    return map50, map50_95


def main() -> None:
    parser = argparse.ArgumentParser(description="Evaluate TFLite YOLOv8n/YOLOv8n-seg mAP on manifest.json.")
    parser.add_argument("--dataset-dir", type=Path, default=DEFAULT_DATASET)
    parser.add_argument("--compare-mode", choices=["before_vs_after", "before_vs_clean"], default="before_vs_clean")
    parser.add_argument("--conf", type=float, default=0.25)
    parser.add_argument("--iou", type=float, default=0.45)
    args = parser.parse_args()

    manifest = json.loads((args.dataset_dir / "manifest.json").read_text(encoding="utf-8"))
    samples = manifest["samples"]
    second_key = "after_path" if args.compare_mode == "before_vs_after" else "clean_path"
    second_label = "After(Restored)" if args.compare_mode == "before_vs_after" else "Clean(Ref)"

    det_interp = tf.lite.Interpreter(model_path=str(MODELS_DIR / "yolov8n-fp32.tflite"))
    det_interp.allocate_tensors()
    seg_interp = tf.lite.Interpreter(model_path=str(MODELS_DIR / "yolov8n-seg-fp32.tflite"))
    seg_interp.allocate_tensors()

    det_a, det_b = {}, {}
    seg_a, seg_b = {}, {}

    for smp in samples:
        sid = smp["id"]
        img_a = np.array(Image.open(args.dataset_dir / smp["before_path"]).convert("RGB"))
        second_path = args.dataset_dir / smp[second_key]
        if not second_path.is_file():
            raise FileNotFoundError(f"Missing {second_key}: {second_path}")
        img_b = np.array(Image.open(second_path).convert("RGB"))

        det_a[sid] = run_tflite_detect(det_interp, img_a, args.conf, args.iou)
        det_b[sid] = run_tflite_detect(det_interp, img_b, args.conf, args.iou)
        seg_a[sid] = run_tflite_segment(seg_interp, img_a, args.conf, args.iou)
        seg_b[sid] = run_tflite_segment(seg_interp, img_b, args.conf, args.iou)

    print(f"=== Desktop TFLite Evaluation ({len(samples)} samples, Before vs {second_label}, conf={args.conf}, iou={args.iou}) ===")
    print(f"{'Degradation':12s} | {'N':2s} | {'Box Before (.5/.5:.95)':22s} | {'Box ' + second_label + ' (.5/.5:.95)':26s} | {'Mask Before (.5/.5:.95)':23s} | {'Mask ' + second_label + ' (.5/.5:.95)':27s}")
    print("-" * 126)

    for deg in manifest["degradations"]:
        sub = [s for s in samples if s["degradation"] == deg]
        bb50, bb95 = compute_coco_map(sub, det_a, args.dataset_dir, "bbox")
        ba50, ba95 = compute_coco_map(sub, det_b, args.dataset_dir, "bbox")
        mb50, mb95 = compute_coco_map(sub, seg_a, args.dataset_dir, "segm")
        ma50, ma95 = compute_coco_map(sub, seg_b, args.dataset_dir, "segm")
        print(
            f"{deg:12s} | {len(sub):2d} | "
            f"{bb50:.4f} / {bb95:.4f}        | {ba50:.4f} / {ba95:.4f}            | "
            f"{mb50:.4f} / {mb95:.4f}         | {ma50:.4f} / {ma95:.4f}"
        )

    obb50, obb95 = compute_coco_map(samples, det_a, args.dataset_dir, "bbox")
    oba50, oba95 = compute_coco_map(samples, det_b, args.dataset_dir, "bbox")
    omb50, omb95 = compute_coco_map(samples, seg_a, args.dataset_dir, "segm")
    oma50, oma95 = compute_coco_map(samples, seg_b, args.dataset_dir, "segm")
    print("-" * 126)
    print(
        f"{'OVERALL':12s} | {len(samples):2d} | "
        f"{obb50:.4f} / {obb95:.4f}        | {oba50:.4f} / {oba95:.4f}            | "
        f"{omb50:.4f} / {omb95:.4f}         | {oma50:.4f} / {oma95:.4f}"
    )


if __name__ == "__main__":
    main()
