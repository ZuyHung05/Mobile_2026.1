"""Prepare a traceable YOLO evaluation dataset (5 degradations) with REAL human ground-truth
bounding boxes and instance segmentation masks.

IMPORTANT (per docs/TV2_YOLO_EVALUATION.md):
- NEVER uses clean-image YOLO predictions as ground truth.
- Mode A (default): downloads official COCO val2017 human annotations (instances_val2017.json)
  and selects a deterministic subset (default 3 images x 5 degradations = 15 images) with real
  polygon/RLE masks and boxes, synthesizes the 5 degradations, and writes a traceable manifest.json.
- Mode B (--manual-coco-json): imports manually annotated COCO-format JSON for original InstructIR
  paper test images (e.g. results/restoration/*_full_input.png) into a separate manifest without
  substituting the paper test set.

Usage (from repository root):
    .venv/Scripts/python.exe tools/yolo/prepare_eval_dataset.py --per-degradation 3
"""
from __future__ import annotations

import argparse
import json
import zipfile
from pathlib import Path
from typing import Any

import cv2
import numpy as np
import requests
from PIL import Image
from pycocotools import mask as mask_utils

ROOT = Path(__file__).resolve().parents[2]
CACHE_DIR = ROOT / ".cache" / "coco"
DEFAULT_OUT_DIR = ROOT / "datasets" / "yolo_eval_coco"
LABELS_PATH = ROOT / "models" / "yolo" / "coco_labels.txt"

DEGRADATIONS = ["denoising", "deraining", "dehazing", "deblurring", "low_light"]
COCO_ANN_ZIP_URL = "http://images.cocodataset.org/annotations/annotations_trainval2017.zip"
COCO_VAL_IMG_BASE = "http://images.cocodataset.org/val2017"


def load_yolo_labels() -> list[str]:
    if not LABELS_PATH.is_file():
        raise FileNotFoundError(f"Missing {LABELS_PATH}. Run tools/yolo/export_yolo.py first.")
    return [line.strip() for line in LABELS_PATH.read_text(encoding="utf-8").splitlines() if line.strip()]


def ensure_coco_val_json(explicit_path: Path | None) -> Path:
    if explicit_path is not None:
        if not explicit_path.is_file():
            raise FileNotFoundError(f"Specified COCO JSON not found: {explicit_path}")
        return explicit_path

    CACHE_DIR.mkdir(parents=True, exist_ok=True)
    json_path = CACHE_DIR / "instances_val2017.json"
    if json_path.is_file():
        return json_path

    zip_path = CACHE_DIR / "annotations_trainval2017.zip"
    if not zip_path.is_file():
        print(f"[prepare_eval_dataset] Downloading official COCO val2017 annotations -> {zip_path} ...")
        with requests.get(COCO_ANN_ZIP_URL, stream=True, timeout=120) as resp:
            resp.raise_for_status()
            with zip_path.open("wb") as f:
                for chunk in resp.iter_content(chunk_size=1024 * 1024):
                    if chunk:
                        f.write(chunk)

    print("[prepare_eval_dataset] Extracting annotations/instances_val2017.json ...")
    with zipfile.ZipFile(zip_path, "r") as zf:
        with zf.open("annotations/instances_val2017.json") as src, json_path.open("wb") as dst:
            dst.write(src.read())
    return json_path


def download_coco_image(file_name: str, dest: Path) -> None:
    if dest.is_file():
        return
    dest.parent.mkdir(parents=True, exist_ok=True)
    url = f"{COCO_VAL_IMG_BASE}/{file_name}"
    resp = requests.get(url, timeout=60)
    resp.raise_for_status()
    dest.write_bytes(resp.content)


def apply_degradation(img_rgb: np.ndarray, degradation: str, rng: np.random.Generator) -> np.ndarray:
    x = img_rgb.astype(np.float32) / 255.0
    h, w, _ = x.shape

    if degradation == "denoising":
        # Standard additive Gaussian noise (sigma = 25/255)
        noise = rng.normal(0.0, 25.0 / 255.0, size=x.shape).astype(np.float32)
        y = np.clip(x + noise, 0.0, 1.0)
    elif degradation == "deraining":
        # Synthetic rain streaks + slight atmospheric contrast drop
        streaks = np.zeros((h, w), dtype=np.float32)
        num_drops = max(350, (h * w) // 550)
        xs = rng.integers(0, w, size=num_drops)
        ys = rng.integers(0, h, size=num_drops)
        for rx, ry in zip(xs, ys):
            length = int(rng.integers(14, 34))
            dx = int(round(length * 0.25))
            cv2.line(streaks, (int(rx), int(ry)), (int(rx + dx), int(ry + length)), 1.0, thickness=1)
        streaks = cv2.GaussianBlur(streaks, (3, 3), 0.7)
        veil = 0.88 * x + 0.12 * 0.75
        y = np.clip(veil + streaks[..., None] * 0.45, 0.0, 1.0)
    elif degradation == "dehazing":
        # Atmospheric scattering haze I = J*t + A*(1 - t)
        yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
        depth = 0.35 + 0.55 * (1.0 - yy / max(h - 1, 1)) + 0.10 * np.sin(xx / max(w, 1) * np.pi)
        t = np.exp(-1.45 * depth)[..., None]
        atmosphere = np.array([0.88, 0.90, 0.92], dtype=np.float32)
        y = np.clip(x * t + atmosphere * (1.0 - t), 0.0, 1.0)
    elif degradation == "deblurring":
        # Directional motion blur kernel (15x15)
        ksize = 15
        kernel = np.zeros((ksize, ksize), dtype=np.float32)
        for i in range(ksize):
            kernel[i, i] = 1.0
        kernel /= kernel.sum()
        y = cv2.filter2D(x, -1, kernel)
        y = np.clip(y, 0.0, 1.0)
    elif degradation == "low_light":
        # Non-linear darkening + subtle low-light sensor noise
        dark = np.power(np.clip(x, 0.0, 1.0), 2.6) * 0.32
        noise = rng.normal(0.0, 0.015, size=x.shape).astype(np.float32)
        y = np.clip(dark + noise, 0.0, 1.0)
    else:
        raise ValueError(f"Unknown degradation: {degradation}")

    return (y * 255.0 + 0.5).astype(np.uint8)


def decode_coco_segmentation(seg: Any, height: int, width: int) -> np.ndarray:
    if isinstance(seg, list):
        rles = mask_utils.frPyObjects(seg, height, width)
        rle = mask_utils.merge(rles)
    elif isinstance(seg, dict) and isinstance(seg.get("counts"), list):
        rle = mask_utils.frPyObjects(seg, height, width)
    else:
        rle = seg
    return mask_utils.decode(rle).astype(np.uint8)


def save_binary_alpha_mask(mask_hw: np.ndarray, out_path: Path) -> None:
    out_path.parent.mkdir(parents=True, exist_ok=True)
    h, w = mask_hw.shape
    rgba = np.zeros((h, w, 4), dtype=np.uint8)
    fg = mask_hw > 0
    rgba[fg, 0] = 255
    rgba[fg, 1] = 255
    rgba[fg, 2] = 255
    rgba[fg, 3] = 255
    Image.fromarray(rgba, mode="RGBA").save(out_path)


def build_coco_category_map(categories: list[dict[str, Any]], yolo_labels: list[str]) -> dict[int, int]:
    name_to_yolo = {name: idx for idx, name in enumerate(yolo_labels)}
    mapping: dict[int, int] = {}
    for cat in categories:
        name = str(cat["name"]).strip()
        if name in name_to_yolo:
            mapping[int(cat["id"])] = name_to_yolo[name]
    return mapping


def main() -> None:
    parser = argparse.ArgumentParser(description="Prepare COCO val2017 GT evaluation dataset for TV2.")
    parser.add_argument("--coco-json", type=Path, default=None, help="Path to instances_val2017.json (or manual COCO JSON).")
    parser.add_argument("--images-dir", type=Path, default=None, help="Optional local image directory (disables COCO download).")
    parser.add_argument("--out-dir", type=Path, default=DEFAULT_OUT_DIR)
    parser.add_argument("--per-degradation", type=int, default=3, help="Number of images per degradation (total = 5 * N).")
    parser.add_argument("--seed", type=int, default=42)
    args = parser.parse_args()

    yolo_labels = load_yolo_labels()
    coco_json_path = ensure_coco_val_json(args.coco_json)
    coco = json.loads(coco_json_path.read_text(encoding="utf-8"))
    cat_map = build_coco_category_map(coco["categories"], yolo_labels)

    anns_by_img: dict[int, list[dict[str, Any]]] = {}
    for ann in coco["annotations"]:
        if ann.get("iscrowd", 0) != 0:
            continue
        if int(ann["category_id"]) not in cat_map:
            continue
        if not ann.get("segmentation"):
            continue
        anns_by_img.setdefault(int(ann["image_id"]), []).append(ann)

    # Filter candidate images with 2..8 clear non-crowd instances and reasonable size
    candidates = []
    for img_info in coco["images"]:
        iid = int(img_info["id"])
        anns = anns_by_img.get(iid, [])
        w, h = int(img_info["width"]), int(img_info["height"])
        if 2 <= len(anns) <= 8 and 320 <= w <= 640 and 240 <= h <= 640:
            # Prefer images where objects aren't microscopic
            if all(a["bbox"][2] >= 24 and a["bbox"][3] >= 24 for a in anns):
                candidates.append(img_info)

    candidates.sort(key=lambda x: int(x["id"]))
    needed = args.per_degradation * len(DEGRADATIONS)
    if len(candidates) < needed:
        raise RuntimeError(f"Only found {len(candidates)} qualifying COCO images, need {needed}.")

    rng = np.random.default_rng(args.seed)
    chosen_indices = sorted(rng.choice(len(candidates), size=needed, replace=False).tolist())
    chosen = [candidates[i] for i in chosen_indices]

    out_dir = args.out_dir
    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / "after").mkdir(parents=True, exist_ok=True)

    manifest_samples: list[dict[str, Any]] = []
    for idx, img_info in enumerate(chosen):
        degradation = DEGRADATIONS[idx // args.per_degradation]
        coco_id = int(img_info["id"])
        file_name = str(img_info["file_name"])
        sample_id = f"{degradation}_{idx % args.per_degradation + 1:02d}_coco{coco_id}"

        clean_rel = f"clean/{sample_id}.png"
        before_rel = f"before/{sample_id}.png"
        after_rel = f"after/{sample_id}.png"

        if args.images_dir is not None:
            src_img_path = args.images_dir / file_name
        else:
            src_img_path = CACHE_DIR / "val2017" / file_name
            download_coco_image(file_name, src_img_path)

        img_rgb = np.array(Image.open(src_img_path).convert("RGB"))
        h, w = img_rgb.shape[:2]

        clean_abs = out_dir / clean_rel
        clean_abs.parent.mkdir(parents=True, exist_ok=True)
        Image.fromarray(img_rgb).save(clean_abs)

        degraded_rgb = apply_degradation(img_rgb, degradation, rng)
        before_abs = out_dir / before_rel
        before_abs.parent.mkdir(parents=True, exist_ok=True)
        Image.fromarray(degraded_rgb).save(before_abs)

        gt_boxes = []
        gt_masks = []
        for ann_i, ann in enumerate(anns_by_img[coco_id]):
            yolo_cls = cat_map[int(ann["category_id"])]
            bx, by, bw, bh = [float(v) for v in ann["bbox"]]
            x1 = max(0.0, min(float(w), bx))
            y1 = max(0.0, min(float(h), by))
            x2 = max(0.0, min(float(w), bx + bw))
            y2 = max(0.0, min(float(h), by + bh))
            if x2 <= x1 or y2 <= y1:
                continue

            mask_hw = decode_coco_segmentation(ann["segmentation"], h, w)
            if mask_hw.sum() == 0:
                continue

            mask_rel = f"gt_masks/{sample_id}_{ann_i:02d}_cls{yolo_cls}.png"
            save_binary_alpha_mask(mask_hw, out_dir / mask_rel)
            gt_boxes.append(
                {
                    "class_id": yolo_cls,
                    "label": yolo_labels[yolo_cls],
                    "box": [round(x1, 2), round(y1, 2), round(x2, 2), round(y2, 2)],
                }
            )
            gt_masks.append(
                {
                    "class_id": yolo_cls,
                    "label": yolo_labels[yolo_cls],
                    "mask_path": mask_rel,
                }
            )

        manifest_samples.append(
            {
                "id": sample_id,
                "source_dataset": "COCO-val2017-human-gt",
                "source_image_id": coco_id,
                "source_file_name": file_name,
                "degradation": degradation,
                "width": w,
                "height": h,
                "clean_path": clean_rel,
                "before_path": before_rel,
                "after_path": after_rel,
                "ground_truth_boxes": gt_boxes,
                "ground_truth_masks": gt_masks,
            }
        )

    manifest = {
        "schema_version": 1,
        "dataset_type": "supplementary_coco_val2017_degraded",
        "note": (
            "Human-annotated COCO val2017 ground-truth boxes & masks with controlled synthetic degradations. "
            "Supplement for mAP evaluation; does not replace original InstructIR paper test images."
        ),
        "seed": args.seed,
        "num_samples": len(manifest_samples),
        "degradations": DEGRADATIONS,
        "labels_file": "models/yolo/coco_labels.txt",
        "samples": manifest_samples,
    }
    manifest_path = out_dir / "manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"[prepare_eval_dataset] Created {len(manifest_samples)} samples -> {manifest_path}")


if __name__ == "__main__":
    main()
