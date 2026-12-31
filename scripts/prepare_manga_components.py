from pathlib import Path
import hashlib
import shutil
import zipfile
import os
import struct

# Offline, pinned inputs only. Serve just the public directory over adb reverse.
root = Path(__file__).resolve().parents[1]
out = root / "build/manga-components"
assets = out / "assets/manga-vision"
public = out / "public"
assets.mkdir(parents=True, exist_ok=True)
public.mkdir(parents=True, exist_ok=True)
source = root / "app/src/comic/assets/manga-vision"
for notice in source.glob("*.txt"):
    shutil.copyfile(notice, assets / notice.name)
model = source / "detector-v4-s_int8.onnx"
if hashlib.sha256(model.read_bytes()).hexdigest() != "5fe9e4f576e49d4e7e8b0e029d6d3cdc252abd4694113e1cae120e62c931ea79":
    raise ValueError("Unexpected detector")
shutil.copyfile(model, public / model.name)
cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
folder = cache / "caches/modules-2/files-2.1/com.microsoft.onnxruntime/onnxruntime-android/1.28.0"
aar = next(folder.glob("*/onnxruntime-android-1.28.0.aar"))
if hashlib.sha256(aar.read_bytes()).hexdigest() != "f351a0638696f54b35184290dbc001d66daae17281ad0b548d2c70347d53b8a9":
    raise ValueError("Unexpected ONNX Runtime 1.28.0 AAR")


def prepare_native(aar, libraries, prefix=""):
    with zipfile.ZipFile(aar) as archive, aar.open("rb") as raw:
        for abi in ("arm64-v8a", "armeabi-v7a", "x86_64", "x86"):
            dest = public / abi
            dest.mkdir(exist_ok=True)
            entries = []
            ranges = []
            for lib in libraries:
                info = archive.getinfo(f"jni/{abi}/{lib}")
                if info.compress_type != zipfile.ZIP_DEFLATED:
                    raise ValueError("Expected DEFLATE")
                raw.seek(info.header_offset + 26)
                name_size, extra_size = struct.unpack("<HH", raw.read(4))
                start = raw.tell() + name_size + extra_size
                raw.seek(start)
                compressed = raw.read(info.compress_size)
                ranges.append(f"{lib} {start} {len(compressed)} {hashlib.sha256(compressed).hexdigest()} {compressed[:4].hex()}")
                data = archive.read(info)
                (dest / lib).write_bytes(data)
                entries.append(f"{lib} {len(data)} {hashlib.sha256(data).hexdigest()}")
            (assets / f"{prefix}{abi}.ranges").write_text("\n".join(ranges), encoding="ascii")
            (assets / f"{prefix}{abi}.txt").write_text("\n".join(entries), encoding="ascii")


prepare_native(aar, ("libonnxruntime.so", "libonnxruntime4j_jni.so"))
folder = cache / "caches/modules-2/files-2.1/com.google.mlkit/text-recognition-bundled-common/17.0.0"
aar = next(folder.glob("*/text-recognition-bundled-common-17.0.0.aar"))
if hashlib.sha256(aar.read_bytes()).hexdigest() != "fb1d4e26d69125659b6f5a94f03cce145544b0116807d04333335a9775636e05":
    raise ValueError("Unexpected ML Kit AAR")
prepare_native(aar, ("libmlkit_google_ocr_pipeline.so",), "mlkit-")
print(public)

# Optional local mirrors let instrumentation exercise the app downloaders without
# external connectivity on the device. No model goes into the APK.
if __name__ == "__main__":
    import sys
    if "--test-models" in sys.argv:
        from urllib.request import urlopen

        base = "https://huggingface.co/PaddlePaddle/PP-OCRv6_tiny_"
        det = base + "det_onnx/resolve/2ba1506c0380b8f0b03dd142459aac66d4421f6c/"
        rec = base + "rec_onnx/resolve/2612ab37152ae0a677521bae4e1e3d4fb4cf7c30/"
        migan = "https://huggingface.co/andraniksargsyan/migan/resolve/1538c135034b8cfe7a8472f34d09c8a5a45b17a7/"
        fixture = public / "test-models"
        fixture.mkdir(exist_ok=True)
        for name, url, size, digest in [
            ("det.onnx", det + "inference.onnx", 1780590, "193bab7a04fca699a6c82e6abb5b81bdb28177f0abd4062552b04908dafb19f8"),
            ("rec.onnx", rec + "inference.onnx", 4462639, "9ef676d6ed3c88256a2d92c640c44f25b0c40947e111b14b8be8f594091563e6"),
            ("keys.yml", rec + "inference.yml", 55571, "66170210bad538e83fff3c4a3867e547d6bf20b50d64b20347c4b913f3034ea1"),
            ("model.onnx", migan + "migan_pipeline_v2.onnx", 28079181, "6f1f3530a1a2324b19752018ce756088b07973cda8d7d890034ace5c8a48c40b"),
        ]:
            target = fixture / name
            if target.is_file() and hashlib.sha256(target.read_bytes()).hexdigest() == digest:
                continue
            with urlopen(url, timeout=60) as remote:
                payload = remote.read(size + 1)
            if len(payload) != size or hashlib.sha256(payload).hexdigest() != digest:
                raise ValueError(f"Unexpected test model: {name}")
            target.write_bytes(payload)
