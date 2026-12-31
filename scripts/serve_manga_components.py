"""Serve only the component lab files to adb reverse, with byte-range support."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import re

PUBLIC = Path(__file__).resolve().parents[1] / "build/manga-components/public"


class Components(BaseHTTPRequestHandler):
    def do_GET(self):
        if not re.fullmatch(
            r"/(test-models/(det[.]onnx|rec[.]onnx|keys[.]yml|model[.]onnx)|detector-v4-s_int8\.onnx|(x86(_64)?|arm64-v8a|armeabi-v7a)/(libonnxruntime(4j_jni)?|libmlkit_google_ocr_pipeline)\.so)",
            self.path,
        ):
            return self.send_error(404)
        path = PUBLIC / self.path[1:]
        if not path.is_file() or not path.resolve().is_relative_to(PUBLIC.resolve()):
            return self.send_error(404)
        length = path.stat().st_size
        match = re.fullmatch(r"bytes=(\d+)-", self.headers.get("Range", ""))
        start = int(match[1]) if match else 0
        if start >= length:
            return self.send_error(416)
        self.send_response(206 if match else 200)
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(length - start))
        self.send_header("Content-Type", "application/octet-stream")
        if match:
            self.send_header("Content-Range", f"bytes {start}-{length - 1}/{length}")
        self.end_headers()
        try:
            with path.open("rb") as source:
                source.seek(start)
                while data := source.read(65536):
                    self.wfile.write(data)
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
            pass


if __name__ == "__main__":
    with ThreadingHTTPServer(("127.0.0.1", 18963), Components) as server:
        server.serve_forever()
