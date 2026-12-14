"""Export official Ultralytics YOLOv8n (Detection) and YOLOv8n-seg (Instance Segmentation)
to TFLite FP32 (640x640 NHWC) and write models/yolo/coco_labels.txt + model_spec.json.

Usage (from repository root):
    .venv/Scripts/python.exe tools/yolo/export_yolo.py
"""
from __future__ import annotations

import hashlib
import json
import os
import platform
import shutil
import tempfile
from pathlib import Path
from typing import Any

import numpy as np
import tensorflow as tf
import ultralytics
from ultralytics import YOLO

ROOT = Path(__file__).resolve().parents[2]
MODELS_DIR = ROOT / "models" / "yolo"
WEIGHTS_CACHE = ROOT / ".cache" / "yolo_weights"
IMG_SIZE = 640

MODELS = [
    {
        "key": "detection",
        "name": "YOLOv8n",
        "weights": "yolov8n.pt",
        "source_url": "https://github.com/ultralytics/assets/releases/download/v8.3.0/yolov8n.pt",
        "output_file": "yolov8n-fp32.tflite",
    },
    {
        "key": "segmentation",
        "name": "YOLOv8n-seg",
        "weights": "yolov8n-seg.pt",
        "source_url": "https://github.com/ultralytics/assets/releases/download/v8.3.0/yolov8n-seg.pt",
        "output_file": "yolov8n-seg-fp32.tflite",
    },
]


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def inspect_tflite(tflite_path: Path) -> dict[str, Any]:
    interpreter = tf.lite.Interpreter(model_path=str(tflite_path))
    interpreter.allocate_tensors()

    inputs = []
    for d in interpreter.get_input_details():
        inputs.append(
            {
                "index": int(d["index"]),
                "name": str(d["name"]),
                "shape": [int(x) for x in d["shape"]],
                "dtype": str(np.dtype(d["dtype"])),
            }
        )

    # Probe with a dummy zero/mid-gray image to determine whether box coordinates are
    # normalized [0, 1] or pixel [0, IMG_SIZE] in this exported TFLite graph.
    in_detail = interpreter.get_input_details()[0]
    dummy = np.full(in_detail["shape"], 0.5, dtype=in_detail["dtype"])
    interpreter.set_tensor(in_detail["index"], dummy)
    interpreter.invoke()

    outputs = []
    box_coord_scale = "unknown"
    for d in interpreter.get_output_details():
        arr = interpreter.get_tensor(d["index"])
        shape = [int(x) for x in d["shape"]]
        outputs.append(
            {
                "index": int(d["index"]),
                "name": str(d["name"]),
                "shape": shape,
                "dtype": str(np.dtype(d["dtype"])),
            }
        )
        # Detection/Seg prediction tensor has shape [1, 84, 8400] or [1, 116, 8400]
        if len(shape) == 3 and shape[0] == 1 and shape[1] in (84, 116):
            max_xywh = float(np.max(np.abs(arr[0, :4, :])))
            box_coord_scale = "normalized_0_1" if max_xywh <= 2.0 else "pixels_0_640"

    return {
        "inputs": inputs,
        "outputs": outputs,
        "box_coord_scale": box_coord_scale,
    }


def export_one(entry: dict[str, str]) -> tuple[dict[str, Any], list[str]]:
    WEIGHTS_CACHE.mkdir(parents=True, exist_ok=True)
    MODELS_DIR.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory(prefix=f"yolo_export_{entry['key']}_") as tmp_dir:
        tmp = Path(tmp_dir)
        weights_src = WEIGHTS_CACHE / entry["weights"]
        model = YOLO(str(weights_src) if weights_src.exists() else entry["weights"])

        # Copy downloaded weights into local ignored cache if Ultralytics put it in CWD
        cwd_pt = Path.cwd() / entry["weights"]
        if cwd_pt.exists() and not weights_src.exists():
            shutil.move(str(cwd_pt), str(weights_src))
            model = YOLO(str(weights_src))

        names_dict = model.names
        labels = [str(names_dict[i]) for i in range(len(names_dict))]

        # Export inside temp dir (and chdir there) so Ultralytics never drops stray files in repo root.
        tmp_pt = tmp / entry["weights"]
        shutil.copy2(weights_src, tmp_pt)
        prev_cwd = Path.cwd()
        os.chdir(tmp)
        try:
            export_model = YOLO(str(tmp_pt))
            exported = export_model.export(
                format="tflite",
                imgsz=IMG_SIZE,
                half=False,
                int8=False,
                nms=False,
            )
        finally:
            os.chdir(prev_cwd)
        exported_path = Path(str(exported))
        if not exported_path.is_file():
            # Ultralytics places float32 tflite inside *_saved_model/
            candidates = sorted(tmp.rglob("*float32.tflite"))
            if not candidates:
                candidates = sorted(tmp.rglob("*.tflite"))
            if not candidates:
                raise FileNotFoundError(f"TFLite export produced no .tflite file for {entry['name']}")
            exported_path = candidates[0]

        target_path = MODELS_DIR / entry["output_file"]
        shutil.copy2(exported_path, target_path)

    tensor_info = inspect_tflite(target_path)
    spec = {
        "name": entry["name"],
        "weights_file": entry["weights"],
        "source_url": entry["source_url"],
        "tflite_file": f"models/yolo/{entry['output_file']}",
        "asset_path": f"yolo/{entry['output_file']}",
        "file_size_bytes": target_path.stat().st_size,
        "sha256": sha256_file(target_path),
        "input_size": IMG_SIZE,
        "input_layout": "NHWC",
        "input_range": [0.0, 1.0],
        "letterbox_pad_value": 114,
        "num_classes": len(labels),
        **tensor_info,
    }
    return spec, labels


def main() -> None:
    MODELS_DIR.mkdir(parents=True, exist_ok=True)
    specs: dict[str, Any] = {}
    labels_out: list[str] | None = None

    for entry in MODELS:
        print(f"[export_yolo] Exporting {entry['name']} ({entry['weights']}) -> {entry['output_file']} ...")
        spec, labels = export_one(entry)
        specs[entry["key"]] = spec
        if labels_out is None:
            labels_out = labels
        elif labels_out != labels:
            raise ValueError("Detection and Segmentation class labels do not match!")
        print(
            f"[export_yolo] Done {entry['output_file']}: "
            f"{spec['file_size_bytes'] / (1024 * 1024):.2f} MB | "
            f"sha256={spec['sha256'][:16]}... | "
            f"box_coord_scale={spec['box_coord_scale']} | "
            f"outputs={[o['shape'] for o in spec['outputs']]}"
        )

    assert labels_out is not None
    labels_path = MODELS_DIR / "coco_labels.txt"
    labels_path.write_text("\n".join(labels_out) + "\n", encoding="utf-8")

    full_spec = {
        "schema_version": 1,
        "labels_file": "models/yolo/coco_labels.txt",
        "labels_asset_path": "yolo/coco_labels.txt",
        "num_classes": len(labels_out),
        "default_thresholds": {
            "conf_threshold": 0.25,
            "iou_threshold": 0.45,
            "mask_threshold": 0.50,
            "max_detections": 100,
        },
        "export_environment": {
            "python": platform.python_version(),
            "ultralytics": ultralytics.__version__,
            "tensorflow": tf.__version__,
        },
        "models": specs,
    }
    spec_path = MODELS_DIR / "model_spec.json"
    spec_path.write_text(json.dumps(full_spec, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"[export_yolo] Wrote {labels_path} ({len(labels_out)} classes) and {spec_path}")


if __name__ == "__main__":
    main()
