"""Compare serialized TFLite CPU output with PyTorch references."""
from pathlib import Path
import json
import numpy as np
from PIL import Image
from skimage.metrics import structural_similarity
from ai_edge_litert.interpreter import Interpreter

ROOT = Path(__file__).resolve().parents[2]
manifest = json.loads((ROOT / 'results/restoration/manifest.json').read_text())
interpreter = Interpreter(model_path=str(ROOT / 'models/restoration/instructir-7d-fp32.tflite'), num_threads=4)
interpreter.allocate_tensors()
inputs = interpreter.get_input_details()
outputs = interpreter.get_output_details()
results = {}
for name in manifest['cases']:
    image = np.asarray(Image.open(ROOT / 'results/restoration' / (name + '_input.png')).convert('RGB'), dtype=np.float32)[None] / 255
    embedding = np.frombuffer((ROOT / 'models/restoration/embeddings' / (name + '.bin')).read_bytes(), dtype='<f4').reshape(1, 256)
    interpreter.set_tensor(inputs[0]['index'], image)
    interpreter.set_tensor(inputs[1]['index'], embedding)
    interpreter.invoke()
    actual = interpreter.get_tensor(outputs[0]['index'])[0]
    expected = np.load(ROOT / 'results/restoration' / (name + '_pytorch.npy'))
    difference = actual.astype(np.float64) - expected.astype(np.float64)
    mae = float(np.mean(np.abs(difference)))
    mse = float(np.mean(difference ** 2))
    psnr = float(-10 * np.log10(mse)) if mse else float('inf')
    ssim = float(structural_similarity(np.clip(expected, 0, 1), np.clip(actual, 0, 1), data_range=1, channel_axis=-1))
    results[name] = {'mae': mae, 'psnr_db': psnr, 'ssim': ssim, 'max_abs': float(np.abs(difference).max()), 'passes': bool(mae <= 1e-4 and psnr >= 60 and ssim >= .999)}
    np.save(ROOT / 'results/restoration' / (name + '_tflite.npy'), actual)
    Image.fromarray(np.rint(np.clip(actual, 0, 1) * 255).astype(np.uint8)).save(ROOT / 'results/restoration' / (name + '_tflite.png'))
    Image.fromarray(np.rint(np.clip(np.abs(difference) * 100, 0, 1) * 255).astype(np.uint8)).save(ROOT / 'results/restoration' / (name + '_difference_x100.png'))
    print(name, results[name], flush=True)
(ROOT / 'results/restoration/comparison.json').write_text(json.dumps(results, indent=2) + '\n')
