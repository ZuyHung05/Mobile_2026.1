"""Compare full-image PyTorch, tiled PyTorch and tiled LiteRT CPU outputs."""
import json
from pathlib import Path
import sys
import numpy as np
from PIL import Image
from skimage.metrics import structural_similarity
import torch
import yaml
from ai_edge_litert.interpreter import Interpreter

ROOT = Path(__file__).resolve().parents[2]
REPO = ROOT / 'InstructIR'
sys.path.insert(0, str(REPO))
from models.instructir import create_model

PATCH = 256
STRIDE = 224

def positions(length):
    if length <= PATCH:
        return [0]
    result = [0]
    while result[-1] + PATCH < length:
        result.append(min(result[-1] + STRIDE, length - PATCH))
    return result

def axis_weights(origins, index):
    x = np.arange(PATCH)
    weights = np.ones(PATCH, dtype=np.float32)
    if index > 0:
        overlap = origins[index - 1] + PATCH - origins[index]
        weights[:overlap] *= (x[:overlap] + 1) / (overlap + 1)
    if index + 1 < len(origins):
        overlap = origins[index] + PATCH - origins[index + 1]
        weights[-overlap:] *= (PATCH - x[-overlap:]) / (overlap + 1)
    return weights

def metrics(reference, actual):
    difference = actual.astype(np.float64) - reference.astype(np.float64)
    mse = np.mean(difference ** 2)
    return {'mae': float(np.abs(difference).mean()), 'psnr_db': float(-10 * np.log10(mse)) if mse else None,
            'ssim': float(structural_similarity(np.clip(reference, 0, 1), np.clip(actual, 0, 1), data_range=1, channel_axis=-1)),
            'max_abs': float(np.abs(difference).max())}

def main():
    torch.set_num_threads(4)
    cfg = yaml.safe_load((REPO / 'configs/eval5d.yml').read_text())['model']
    model = create_model(cfg['in_ch'], cfg['width'], cfg['enc_blks'], cfg['middle_blk_num'], cfg['dec_blks'], cfg['textdim']).eval()
    model.load_state_dict(torch.load(REPO / 'models/im_instructir-7d.pt', map_location='cpu', weights_only=True), strict=True)
    interpreter = Interpreter(model_path=str(ROOT / 'models/restoration/instructir-7d-fp32.tflite'), num_threads=4)
    interpreter.allocate_tensors()
    input_details = interpreter.get_input_details()
    output_index = interpreter.get_output_details()[0]['index']
    manifest = json.loads((ROOT / 'results/restoration/manifest.json').read_text())
    report = {}
    for task, case in manifest['cases'].items():
        image = np.asarray(Image.open(REPO / case['image']).convert('RGB'), dtype=np.float32) / 255
        height, width = image.shape[:2]
        padded = np.pad(image, ((0, max(0, PATCH-height)), (0, max(0, PATCH-width)), (0, 0)), mode='edge')
        ys, xs = positions(height), positions(width)
        weights = np.zeros((height, width), dtype=np.float32)
        torch_sum = np.zeros_like(image)
        lite_sum = np.zeros_like(image)
        embedding = np.frombuffer((ROOT / 'models/restoration/embeddings' / (task + '.bin')).read_bytes(), dtype='<f4').copy().reshape(1, 256)
        for yi, y in enumerate(ys):
            for xi, x in enumerate(xs):
                tile = padded[y:y+PATCH, x:x+PATCH][None].copy()
                with torch.inference_mode():
                    expected = model(torch.from_numpy(tile).permute(0, 3, 1, 2), torch.from_numpy(embedding)).permute(0, 2, 3, 1).numpy()[0]
                interpreter.set_tensor(input_details[0]['index'], tile)
                interpreter.set_tensor(input_details[1]['index'], embedding)
                interpreter.invoke()
                actual = interpreter.get_tensor(output_index)[0]
                h, w = min(PATCH, height-y), min(PATCH, width-x)
                weight = (axis_weights(ys, yi)[:h, None] * axis_weights(xs, xi)[None, :w]).astype(np.float32)
                weights[y:y+h, x:x+w] += weight
                torch_sum[y:y+h, x:x+w] += expected[:h, :w] * weight[..., None]
                lite_sum[y:y+h, x:x+w] += actual[:h, :w] * weight[..., None]
        if not np.all(weights > 0):
            raise AssertionError('Uncovered pixel')
        torch_tiled = torch_sum / weights[..., None]
        lite_tiled = lite_sum / weights[..., None]
        full = np.load(ROOT / 'results/restoration' / (task + '_full_pytorch.npy'))
        report[task] = {'patches': len(xs)*len(ys), 'tiled_pytorch_vs_litert': metrics(torch_tiled, lite_tiled),
                        'full_vs_tiled_pytorch': metrics(full, torch_tiled)}
        for name, output in [('tiled_pytorch', torch_tiled), ('tiled_litert', lite_tiled)]:
            np.save(ROOT / 'results/restoration' / f'{task}_{name}.npy', output)
            if name == 'tiled_pytorch':
                (ROOT / 'results/restoration' / f'{task}_{name}.f32').write_bytes(output.astype('<f4').tobytes())
            Image.fromarray(np.rint(np.clip(output, 0, 1)*255).astype(np.uint8)).save(ROOT / 'results/restoration' / f'{task}_{name}.png')
        Image.fromarray(np.rint(image * 255).astype(np.uint8)).save(ROOT / 'results/restoration' / f'{task}_full_input.png')
        print(task, report[task], flush=True)
        (ROOT / 'results/restoration/tiled_comparison.json').write_text(json.dumps(report, indent=2) + '\n')

if __name__ == '__main__':
    main()
