"""Generate official pycocotools reference fixtures (both bbox and segm mAP@0.5 and mAP@0.5:0.95)
so android/yolo-engine's Java CocoMapEvaluatorTest can cross-verify mathematical parity <= 1e-4.

Usage (from repository root):
    .venv/Scripts/python.exe tools/yolo/verify_map_evaluator.py
"""
from __future__ import annotations

import contextlib
import io
import json
from pathlib import Path
from typing import Any

import numpy as np
from pycocotools import mask as mask_utils
from pycocotools.coco import COCO
from pycocotools.cocoeval import COCOeval

ROOT = Path(__file__).resolve().parents[2]
FIXTURE_PATH = ROOT / "android" / "yolo-engine" / "src" / "test" / "resources" / "map_reference_fixtures.json"


def rect_to_mask(width: int, height: int, rect: list[int]) -> np.ndarray:
    m = np.zeros((height, width), dtype=np.uint8)
    x1, y1, x2, y2 = rect
    m[max(0, y1) : min(height, y2), max(0, x1) : min(width, x2)] = 1
    return m


def encode_binary_mask(binary_hw: np.ndarray) -> dict[str, Any]:
    rle = mask_utils.encode(np.asfortranarray(binary_hw.astype(np.uint8)))
    rle["counts"] = rle["counts"].decode("ascii")
    return rle


def eval_with_pycocotools(scenario: dict[str, Any], iou_type: str) -> dict[str, Any]:
    images = []
    annotations = []
    detections = []
    class_ids = set()

    ann_id = 1
    for img_idx, sample in enumerate(scenario["samples"], start=1):
        w = sample["width"]
        h = sample["height"]
        images.append({"id": img_idx, "width": w, "height": h})

        for gt in sample["gt"]:
            cid = gt["class_id"]
            class_ids.add(cid)
            bx1, by1, bx2, by2 = gt["box"]
            bw = bx2 - bx1
            bh = by2 - by1
            gt_mask = rect_to_mask(w, h, gt["mask_rect"])
            rle = encode_binary_mask(gt_mask)
            area = float(mask_utils.area(rle)) if iou_type == "segm" else float(bw * bh)
            annotations.append(
                {
                    "id": ann_id,
                    "image_id": img_idx,
                    "category_id": cid,
                    "bbox": [float(bx1), float(by1), float(bw), float(bh)],
                    "segmentation": rle,
                    "area": area,
                    "iscrowd": 0,
                }
            )
            ann_id += 1

        for pred in sample["pred"]:
            cid = pred["class_id"]
            bx1, by1, bx2, by2 = pred["box"]
            bw = bx2 - bx1
            bh = by2 - by1
            det_entry: dict[str, Any] = {
                "image_id": img_idx,
                "category_id": cid,
                "score": float(pred["confidence"]),
            }
            if iou_type == "bbox":
                det_entry["bbox"] = [float(bx1), float(by1), float(bw), float(bh)]
            else:
                pred_mask = rect_to_mask(w, h, pred["mask_rect"])
                det_entry["segmentation"] = encode_binary_mask(pred_mask)
            detections.append(det_entry)

    categories = [{"id": cid, "name": f"cls_{cid}"} for cid in sorted(class_ids)]
    coco_gt = COCO()
    coco_gt.dataset = {"images": images, "annotations": annotations, "categories": categories}
    with contextlib.redirect_stdout(io.StringIO()):
        coco_gt.createIndex()

    if not detections:
        return {"map50": 0.0, "map50_95": 0.0}

    with contextlib.redirect_stdout(io.StringIO()):
        coco_dt = coco_gt.loadRes(detections)
        evaluator = COCOeval(coco_gt, coco_dt, iouType=iou_type)
        # Keep areaRng=['all'] and maxDets=[100] matching standard overall COCO mAP
        evaluator.params.areaRng = [[0.0, 1e10]]
        evaluator.params.areaRngLbl = ["all"]
        evaluator.params.maxDets = [100]
        evaluator.evaluate()
        evaluator.accumulate()
        # precision shape: [T=10, R=101, K, A=1, M=1]
        prec = evaluator.eval["precision"]
        valid_all = prec[:, :, :, 0, 0]
        valid_50 = prec[0, :, :, 0, 0]
        map50_95 = float(np.mean(valid_all[valid_all > -1])) if np.any(valid_all > -1) else 0.0
        map50 = float(np.mean(valid_50[valid_50 > -1])) if np.any(valid_50 > -1) else 0.0

    return {
        "map50": round(map50, 6),
        "map50_95": round(map50_95, 6),
    }


def build_scenarios() -> list[dict[str, Any]]:
    return [
        {
            "name": "perfect_match",
            "samples": [
                {
                    "id": "s1",
                    "degradation": "denoising",
                    "width": 64,
                    "height": 64,
                    "gt": [
                        {"class_id": 0, "box": [4, 4, 24, 24], "mask_rect": [4, 4, 24, 24]},
                        {"class_id": 2, "box": [30, 30, 56, 56], "mask_rect": [30, 30, 56, 56]},
                    ],
                    "pred": [
                        {"class_id": 0, "confidence": 0.95, "box": [4, 4, 24, 24], "mask_rect": [4, 4, 24, 24]},
                        {"class_id": 2, "confidence": 0.88, "box": [30, 30, 56, 56], "mask_rect": [30, 30, 56, 56]},
                    ],
                }
            ],
        },
        {
            "name": "empty_predictions",
            "samples": [
                {
                    "id": "s1",
                    "degradation": "dehazing",
                    "width": 64,
                    "height": 64,
                    "gt": [{"class_id": 0, "box": [10, 10, 30, 30], "mask_rect": [10, 10, 30, 30]}],
                    "pred": [],
                }
            ],
        },
        {
            "name": "duplicate_detection_penalty",
            "samples": [
                {
                    "id": "s1",
                    "degradation": "deraining",
                    "width": 64,
                    "height": 64,
                    "gt": [
                        {"class_id": 0, "box": [10, 10, 30, 30], "mask_rect": [10, 10, 30, 30]},
                        {"class_id": 0, "box": [36, 36, 56, 56], "mask_rect": [36, 36, 56, 56]},
                    ],
                    "pred": [
                        {"class_id": 0, "confidence": 0.95, "box": [10, 10, 30, 30], "mask_rect": [10, 10, 30, 30]},
                        # Duplicate high-confidence box on first GT -> must count as FP!
                        {"class_id": 0, "confidence": 0.90, "box": [10, 10, 30, 30], "mask_rect": [10, 10, 30, 30]},
                        {"class_id": 0, "confidence": 0.70, "box": [36, 36, 56, 56], "mask_rect": [36, 36, 56, 56]},
                    ],
                }
            ],
        },
        {
            "name": "multi_threshold_iou_sensitivity",
            "samples": [
                {
                    "id": "s1",
                    "degradation": "deblurring",
                    "width": 100,
                    "height": 100,
                    "gt": [
                        {"class_id": 0, "box": [10, 10, 30, 30], "mask_rect": [10, 10, 30, 30]},
                        {"class_id": 1, "box": [50, 50, 70, 70], "mask_rect": [50, 50, 70, 70]},
                    ],
                    "pred": [
                        # Shifted by 4px on 20x20 -> inter = 16*20=320, union=480 -> IoU = 0.6667 (passes 0.50..0.65, fails >= 0.70)
                        {"class_id": 0, "confidence": 0.92, "box": [14, 10, 34, 30], "mask_rect": [14, 10, 34, 30]},
                        # Shifted by 2px -> inter = 18*20=360, union=440 -> IoU = 0.8182 (passes 0.50..0.80, fails >= 0.85)
                        {"class_id": 1, "confidence": 0.85, "box": [52, 50, 72, 70], "mask_rect": [52, 50, 72, 70]},
                    ],
                },
                {
                    "id": "s2",
                    "degradation": "low_light",
                    "width": 100,
                    "height": 100,
                    "gt": [
                        {"class_id": 0, "box": [20, 20, 40, 40], "mask_rect": [20, 20, 40, 40]},
                    ],
                    "pred": [
                        # Shifted by 10px -> inter = 10*20=200, union=600 -> IoU = 0.3333 (fails all thresholds >= 0.50)
                        {"class_id": 0, "confidence": 0.80, "box": [30, 20, 50, 40], "mask_rect": [30, 20, 50, 40]},
                    ],
                },
            ],
        },
        {
            "name": "box_vs_mask_divergence",
            "samples": [
                {
                    "id": "s1",
                    "degradation": "denoising",
                    "width": 64,
                    "height": 64,
                    "gt": [
                        {"class_id": 0, "box": [10, 10, 50, 50], "mask_rect": [10, 10, 30, 50]},
                    ],
                    "pred": [
                        # Exact same box (Box IoU = 1.0), but mask covers right half instead of left half (Mask IoU = 0.0)!
                        {"class_id": 0, "confidence": 0.95, "box": [10, 10, 50, 50], "mask_rect": [30, 10, 50, 50]},
                    ],
                },
                {
                    "id": "s2",
                    "degradation": "dehazing",
                    "width": 64,
                    "height": 64,
                    "gt": [
                        {"class_id": 0, "box": [10, 10, 50, 50], "mask_rect": [10, 10, 40, 40]},
                    ],
                    "pred": [
                        # Exact same box (Box IoU = 1.0), mask overlaps 24x30 / (900+900-720) = 720/1080 = 0.6667
                        {"class_id": 0, "confidence": 0.90, "box": [10, 10, 50, 50], "mask_rect": [16, 10, 46, 40]},
                    ],
                },
            ],
        },
    ]


def main() -> None:
    scenarios = build_scenarios()
    out_scenarios = []
    print("=== Generating pycocotools Reference Fixtures ===")
    for sc in scenarios:
        bbox_metrics = eval_with_pycocotools(sc, "bbox")
        segm_metrics = eval_with_pycocotools(sc, "segm")
        print(
            f"  {sc['name']:32s} | BOX: @.5={bbox_metrics['map50']:.4f} @.5:.95={bbox_metrics['map50_95']:.4f} "
            f"| MASK: @.5={segm_metrics['map50']:.4f} @.5:.95={segm_metrics['map50_95']:.4f}"
        )
        out_scenarios.append(
            {
                **sc,
                "expected_box": bbox_metrics,
                "expected_mask": segm_metrics,
            }
        )

    FIXTURE_PATH.parent.mkdir(parents=True, exist_ok=True)
    FIXTURE_PATH.write_text(json.dumps({"scenarios": out_scenarios}, indent=2) + "\n", encoding="utf-8")
    print(f"[verify_map_evaluator] Wrote {FIXTURE_PATH}")


if __name__ == "__main__":
    main()
