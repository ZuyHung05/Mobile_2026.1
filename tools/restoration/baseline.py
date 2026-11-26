"""Generate reproducible InstructIR 7D CPU reference outputs."""
import hashlib
import json
import os
from pathlib import Path
import sys

os.environ.setdefault('HF_HUB_OFFLINE', '1')
os.environ.setdefault('TOKENIZERS_PARALLELISM', 'false')
ROOT = Path(__file__).resolve().parents[2]
REPO = ROOT / 'InstructIR'
sys.path.insert(0, str(REPO))
import numpy as np
from PIL import Image
import torch
import yaml
from models.instructir import create_model
from text.models import LanguageModel, LMHead

CASES = {
    'denoising': ('images/gradio_demo_images/frog.png', 'can you remove the tiny dots in the image? it is very unpleasant'),
    'deraining': ('images/rain-020.png', 'I love this photo, could you remove the raindrops? please keep the content intact'),
    'dehazing': ('images/gradio_demo_images/city.jpg', 'I took this photo during a foggy day, can you improve it?'),
    'deblurring': ('images/gopro.png', 'I took this photo while I was running, can you stabilize the image? it is too blurry'),
    'low_light': ('images/lol_748.png', 'my image is too dark, I cannot see anything, can you fix it?'),
}

def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def main():
    torch.set_num_threads(min(4, os.cpu_count() or 1))
    cfg = yaml.safe_load((REPO / 'configs/eval5d.yml').read_text())
    c = cfg['model']
    model = create_model(c['in_ch'], c['width'], c['enc_blks'], c['middle_blk_num'], c['dec_blks'], c['textdim']).eval()
    model.load_state_dict(torch.load(REPO / 'models/im_instructir-7d.pt', map_location='cpu', weights_only=True), strict=True)
    head = LMHead(384, 256, 7).eval()
    head.load_state_dict(torch.load(REPO / 'models/lm_instructir-7d.pt', map_location='cpu', weights_only=True), strict=True)
    language = LanguageModel(cfg['llm']['model']).eval()
    (ROOT / 'models/restoration/embeddings').mkdir(parents=True, exist_ok=True)
    (ROOT / 'results/restoration').mkdir(parents=True, exist_ok=True)
    manifest = {'torch': torch.__version__, 'cases': {}}
    for name, (relative, prompt) in CASES.items():
        path = REPO / relative
        rgb = np.asarray(Image.open(path).convert('RGB'))
        padded = np.pad(rgb, ((0, max(0, 256-rgb.shape[0])), (0, max(0, 256-rgb.shape[1])), (0, 0)), mode='edge')
        y = (padded.shape[0]-256)//2
        x = (padded.shape[1]-256)//2
        patch = padded[y:y+256, x:x+256].copy()
        with torch.inference_mode():
            embedding, _ = head(language(prompt))
            vector = embedding.numpy().astype('<f4')
            embpath = ROOT / 'models/restoration/embeddings' / (name + '.bin')
            embpath.write_bytes(vector.tobytes())
            saved = np.frombuffer(embpath.read_bytes(), dtype='<f4').copy().reshape(1, 256)
            assert np.array_equal(vector, saved) and np.isfinite(saved).all()
            assert abs(np.linalg.norm(saved) - 1) < 1e-5
            tensor = torch.from_numpy(patch.astype(np.float32) / 255).permute(2,0,1).unsqueeze(0)
            direct = model(tensor, embedding)
            output = model(tensor, torch.from_numpy(saved))
            assert torch.equal(direct, output) and torch.isfinite(output).all()
            raw = output.squeeze(0).permute(1,2,0).numpy()
            full_tensor = torch.from_numpy(rgb.copy().astype(np.float32) / 255).permute(2, 0, 1).unsqueeze(0)
            full = model(full_tensor, torch.from_numpy(saved)).squeeze(0).permute(1, 2, 0).numpy()
            assert full.shape == rgb.shape and np.isfinite(full).all()
        np.save(ROOT / 'results/restoration' / (name + '_pytorch.npy'), raw)
        (ROOT / 'results/restoration' / (name + '_pytorch.f32')).write_bytes(raw.astype('<f4').tobytes())
        np.save(ROOT / 'results/restoration' / (name + '_full_pytorch.npy'), full)
        Image.fromarray(np.rint(np.clip(full, 0, 1) * 255).astype(np.uint8)).save(ROOT / 'results/restoration' / (name + '_full_pytorch.png'))
        Image.fromarray(patch).save(ROOT / 'results/restoration' / (name + '_input.png'))
        Image.fromarray(np.rint(np.clip(raw, 0, 1) * 255).astype(np.uint8)).save(ROOT / 'results/restoration' / (name + '_pytorch.png'))
        manifest['cases'][name] = {'image': relative, 'sha256': digest(path), 'size': list(rgb.shape[:2]), 'prompt': prompt, 'embedding_sha256': digest(embpath), 'embedding_norm': float(np.linalg.norm(saved)), 'patch_xy': [x, y], 'output_shape': list(raw.shape), 'finite': bool(np.isfinite(raw).all()), 'direct_equals_saved': True}
        print(name, manifest['cases'][name], flush=True)
    (ROOT / 'results/restoration/manifest.json').write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + '\n')

if __name__ == '__main__':
    main()
