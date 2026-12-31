import hashlib
from pathlib import Path
import struct
import urllib.request
import zlib

base = Path(__file__).resolve().parents[1] / "build/manga-components"
archive = "https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.28.0/onnxruntime-android-1.28.0.aar"
import sys
catalog = ""
if "--mlkit" in sys.argv:
    catalog = "mlkit-"
    archive = "https://dl.google.com/dl/android/maven2/com/google/mlkit/text-recognition-bundled-common/17.0.0/text-recognition-bundled-common-17.0.0.aar"
for abi, machine in (("arm64-v8a",183), ("armeabi-v7a",40), ("x86_64",62), ("x86",3)):
    for line in (base / f"assets/manga-vision/{catalog}{abi}.ranges").read_text().splitlines():
        name, offset, count, digest, prefix = line.split()
        start, end = int(offset)+4, int(offset)+int(count)-1
        req = urllib.request.Request(archive, headers={"Range":f"bytes={start}-{end}", "Accept-Encoding":"identity"})
        with urllib.request.urlopen(req, timeout=35) as resp:
            if resp.status != 206 or not resp.headers["Content-Range"].startswith(f"bytes {start}-{end}/"):
                raise ValueError("Range rejected")
            data = bytes.fromhex(prefix) + resp.read(int(count))
        if hashlib.sha256(data).hexdigest() != digest:
            raise ValueError("Compressed range mismatch")
        raw = zlib.decompress(data, -15)
        if raw != (base / "public" / abi / name).read_bytes() or raw[:4] != b"\x7fELF" or struct.unpack_from("<H", raw, 18)[0] != machine:
            raise ValueError("Unexpected native library")
        wide = raw[4] == 2
        ph = struct.unpack_from("<Q" if wide else "<I",raw,32 if wide else 28)[0]
        size, num = struct.unpack_from("<HH",raw,54 if wide else 42)
        loads = []
        for i in range(num):
            pos = ph + size*i
            if struct.unpack_from("<I",raw,pos)[0] == 1:
                loads.append(struct.unpack_from("<Q" if wide else "<I",raw,pos+size-(8 if wide else 4))[0])
        if not loads or wide and min(loads) < 16384:
            raise ValueError("Incompatible ELF LOAD segments")
        print(abi,name,len(data),len(raw),min(loads),flush=True)
