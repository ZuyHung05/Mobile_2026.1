"""Export a fixed-size RGB and dynamic instruction-embedding model."""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
REPO = ROOT / 'InstructIR'
sys.path.insert(0, str(REPO))
import torch
import yaml
import litert_torch
from models.instructir import create_model

class ImageModel(torch.nn.Module):
    def __init__(self, model):
        super().__init__()
        self.model = model

    def forward(self, image, embedding):
        return self.model(image.permute(0, 3, 1, 2), embedding).permute(0, 2, 3, 1)

def main():
    c = yaml.safe_load((REPO / 'configs/eval5d.yml').read_text())['model']
    model = create_model(c['in_ch'], c['width'], c['enc_blks'], c['middle_blk_num'], c['dec_blks'], c['textdim']).eval()
    model.load_state_dict(torch.load(REPO / 'models/im_instructir-7d.pt', weights_only=True, map_location='cpu'), strict=True)
    model = ImageModel(model).eval()
    example = (torch.zeros(1, 256, 256, 3), torch.zeros(1, 256))
    with torch.inference_mode():
        edge = litert_torch.convert(model, example)
    edge.export(str(ROOT / 'models/restoration/instructir-7d-fp32.tflite'))

if __name__ == '__main__':
    main()
