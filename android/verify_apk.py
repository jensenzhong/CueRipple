"""Check the model manifest and arm64 libraries in a CueRipple APK, entirely offline."""
from pathlib import Path
from zipfile import ZipFile, ZIP_STORED
from hashlib import sha256
import struct
import sys

ROOT = Path(__file__).resolve().parent
DESKTOP = ROOT.parent / "windows"
sys.path.insert(0, str(DESKTOP))
from download_models import MODELS

STREAMING = [model for model in MODELS if model[2].startswith("models/streaming-zh/")]


def check(apk: Path) -> None:
    with ZipFile(apk) as package:
        table = package.read("assets/pinyin-map.js")
        if table != (DESKTOP / "web/static/pinyin-map.js").read_bytes():
            raise ValueError("Unexpected pinyin table")
        models = [p for p in package.namelist() if p.startswith("assets/models/") and not p.endswith("/")]
        if len(STREAMING) != 4 or sorted(models) != sorted("assets/" + m[2] for m in STREAMING):
            raise ValueError(f"Unexpected offline model set: {models}")
        for _, _, name, size, expected in STREAMING:
            info = package.getinfo("assets/" + name)
            if name.endswith(".onnx") and info.compress_type != ZIP_STORED:
                raise ValueError("Compressed ONNX model: " + name)
            digest = sha256()
            with package.open(info) as entry:
                for data in iter(lambda: entry.read(1024 * 1024), b""):
                    digest.update(data)
            if info.file_size != size or digest.hexdigest() != expected:
                raise ValueError("Model mismatch: " + name)
            print("OK", name)
        libs = [p for p in package.namelist() if p.startswith("lib/") and p.endswith(".so")]
        for lib in ("libsherpa-onnx-jni.so", "libonnxruntime.so"):
            if "lib/arm64-v8a/" + lib not in libs:
                raise ValueError("Missing speech library: " + lib)
        for path in libs:
            raw = package.read(path)
            if not path.startswith("lib/arm64-v8a/") or raw[:6] != b"\x7fELF\x02\x01" or struct.unpack_from("<H", raw, 18)[0] != 183:
                raise ValueError("Unexpected ABI: " + path)
            phoff = struct.unpack_from("<Q", raw, 32)[0]
            stride, count = struct.unpack_from("<HH", raw, 54)
            for i in range(count):
                ptr = phoff + stride * i
                if struct.unpack_from("<I", raw, ptr)[0] == 1 and struct.unpack_from("<Q", raw, ptr+48)[0] < 16384:
                    raise ValueError("Insufficient segment alignment: " + path)
        print("OK pinyin table and", len(libs), "arm64 libraries")
        print("APK bytes:", apk.stat().st_size, "DEX bytes:", sum(
            info.file_size for info in package.infolist() if info.filename.endswith(".dex")
        ))


if __name__ == "__main__":
    check(Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "app/build/outputs/apk/preview/app-preview.apk")
