"""Check all task embeddings on the same image against PyTorch."""
from pathlib import Path
import json
import sys
import numpy as np
from PIL import Image
import torch
import yaml
from skimage.metrics import structural_similarity
from ai_edge_litert.interpreter import Interpreter
ROOT = Path(__file__).resolve().parents[2]
REPO = ROOT / 'InstructIR'
sys.path.insert(0, str(REPO))
from models.instructir import create_model
c = yaml.safe_load((REPO / 'configs/eval5d.yml').read_text())['model']
model = create_model(c['in_ch'], c['width'], c['enc_blks'], c['middle_blk_num'], c['dec_blks'], c['textdim']).eval()
model.load_state_dict(torch.load(REPO / 'models/im_instructir-7d.pt', map_location='cpu', weights_only=True), strict=True)
torch.set_num_threads(4)
interpreter = Interpreter(model_path=str(ROOT / 'models/restoration/instructir-7d-fp32.tflite'), num_threads=4)
interpreter.allocate_tensors()
inputs, outputs = interpreter.get_input_details(), interpreter.get_output_details()
image = np.asarray(Image.open(ROOT / 'results/restoration/deraining_input.png').convert('RGB'), dtype=np.float32)[None] / 255
results = {}
for file in sorted((ROOT / 'models/restoration/embeddings').glob('*.bin')):
    embedding = np.frombuffer(file.read_bytes(), dtype='<f4').copy().reshape(1, 256)
    with torch.inference_mode():
        expected = model(torch.from_numpy(image).permute(0,3,1,2), torch.from_numpy(embedding)).permute(0,2,3,1).numpy()[0]
    interpreter.set_tensor(inputs[0]['index'], image)
    interpreter.set_tensor(inputs[1]['index'], embedding)
    interpreter.invoke()
    actual = interpreter.get_tensor(outputs[0]['index'])[0]
    diff = actual.astype(np.float64) - expected.astype(np.float64)
    mae = float(np.abs(diff).mean())
    mse = float((diff**2).mean())
    psnr = float(-10*np.log10(mse)) if mse else float('inf')
    ssim = float(structural_similarity(np.clip(expected,0,1),np.clip(actual,0,1),data_range=1,channel_axis=-1))
    results[file.stem] = {'mae': mae, 'psnr_db': psnr, 'ssim': ssim, 'passes': bool(mae <= 1e-4 and psnr >= 60 and ssim >= .999)}
    print(file.stem, results[file.stem], flush=True)
(ROOT / 'results/restoration/comparison_same_image.json').write_text(json.dumps(results, indent=2)+'\n')
