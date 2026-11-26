"""Create and verify a local TV1 Android handoff archive."""
from hashlib import sha256
import json
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

root = Path(__file__).resolve().parent
output = root / 'delivery' / 'TV1_HANDOFF.zip'
archive_paths = {}
for name in ['HANDOFF.md', 'ANDROID_SETUP.md', 'REAL_DEVICE_TEST.md', 'MODEL_CONVERSION_REPORT.md',
             'instructir-7d-fp32.tflite', 'baseline.py', 'export.py', 'compare.py',
             'compare_embeddings.py', 'compare_tiled.py', 'requirements-lock.txt', 'build_handoff.py']:
    archive_paths[f'TV1/{name}'] = root / name
for folder in ['embeddings', 'results', 'android']:
    for path in (root / folder).rglob('*'):
        if path.is_file() and not any(part in {'build', '.gradle', '.venv', '__pycache__'} for part in path.relative_to(root).parts):
            archive_paths['TV1/' + path.relative_to(root).as_posix()] = path
archive_paths['TV1/artifacts/restoration-engine-debug.aar'] = root / 'android/restoration-engine/build/outputs/aar/restoration-engine-debug.aar'
archive_paths['TV1/artifacts/TV1-demo-debug.apk'] = root / 'android/demo-app/app/build/outputs/apk/debug/app-debug.apk'
archive_paths['TV1/THIRD_PARTY_LICENSES/InstructIR-LICENSE'] = root.parent / 'InstructIR/LICENSE'
missing = [str(path) for path in archive_paths.values() if not path.is_file()]
if missing:
    raise SystemExit('Missing handoff inputs: ' + ', '.join(missing))
output.parent.mkdir(exist_ok=True)
checksums = {}
with ZipFile(output, 'w', compression=ZIP_DEFLATED, compresslevel=4, allowZip64=True) as archive:
    for name, path in sorted(archive_paths.items()):
        archive.write(path, name)
        with path.open('rb') as stream:
            checksums[name] = sha256(stream.read()).hexdigest()
    archive.writestr('TV1/SHA256SUMS.json', json.dumps(checksums, indent=2, ensure_ascii=False) + '\n')
with ZipFile(output) as archive:
    if archive.testzip() is not None:
        raise SystemExit('Archive CRC verification failed')
    for name, digest in checksums.items():
        with archive.open(name) as stream:
            actual = sha256(stream.read()).hexdigest()
        if actual != digest:
            raise SystemExit('Archive SHA-256 mismatch: ' + name)
with output.open('rb') as stream:
    digest = sha256(stream.read()).hexdigest()
(output.parent / 'TV1_HANDOFF.zip.sha256').write_text(f'{digest}  {output.name}\n')
print(f'Created and verified {output} ({len(checksums)} files)')
print(f'SHA-256 {digest}')
