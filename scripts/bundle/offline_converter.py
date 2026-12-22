import base64
from contextlib import contextmanager
import io
import json
import os
from pathlib import Path
import socket
import sys
import tempfile
import threading
import urllib.request


def offline(event, args):
    if event == "socket.connect":
        address = args[1]
        if isinstance(address, tuple) and address[0] not in ("127.0.0.1", "::1"):
            raise RuntimeError(f"offline converter attempted a network connection: {address[0]}")
    if event == "socket.getaddrinfo" and args[0] not in ("127.0.0.1", "::1", None):
        raise RuntimeError("offline converter attempted DNS")


@contextmanager
def service(app):
    import uvicorn

    ready = threading.Event()

    class Server(uvicorn.Server):
        async def startup(self, sockets=None):
            await super().startup(sockets=sockets)
            ready.set()

    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        server = Server(uvicorn.Config(app, lifespan="off", log_level="warning"))
        thread = threading.Thread(target=server.run, kwargs={"sockets": [listener]}, daemon=True)
        thread.start()
        try:
            if not ready.wait(60):
                raise RuntimeError("converter did not start in 60 seconds")
            yield f"http://127.0.0.1:{listener.getsockname()[1]}"
        finally:
            server.should_exit = True
            thread.join(30)
            if thread.is_alive():
                raise RuntimeError("converter did not stop in 30 seconds")


def post(base, route, data, name, fields=None):
    boundary = "histmersion-offline-proof"
    body = bytearray()
    for key, value in (fields or {}).items():
        body.extend(f'--{boundary}\r\nContent-Disposition: form-data; name="{key}"\r\n\r\n{value}\r\n'.encode())
    body.extend(f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{name}"\r\n'
                'Content-Type: application/octet-stream\r\n\r\n'.encode())
    body.extend(data)
    body.extend(f"\r\n--{boundary}--\r\n".encode())
    request = urllib.request.Request(base + route, data=body,
                                    headers={"Content-Type": f"multipart/form-data; boundary={boundary}"})
    with urllib.request.urlopen(request, timeout=600) as response:
        return json.load(response)


def main(home):
    os.environ.update(DOCLING_ARTIFACTS_PATH=str(home / "models"), HF_HUB_OFFLINE="1",
                      TRANSFORMERS_OFFLINE="1", HF_HUB_DISABLE_TELEMETRY="1", DO_NOT_TRACK="1")
    sys.addaudithook(offline)
    sys.path.insert(0, str(home))
    with tempfile.TemporaryDirectory() as cache:
        os.environ.update(HF_HOME=cache, XDG_CACHE_HOME=cache, TORCH_HOME=cache)
        import app
        import pymupdf
        from PIL import Image

        with pymupdf.open() as pdf:
            page = pdf.new_page()
            page.insert_text((72, 72), "Histmersion offline converter proof. Ancient places and periods.", fontsize=18)
            text = pdf.tobytes()
            pixels = page.get_pixmap(matrix=pymupdf.Matrix(2, 2))
        with pymupdf.open() as scanned:
            scanned.new_page().insert_image(pymupdf.Rect(0, 0, 595, 842), stream=pixels.tobytes("png"))
            scan = scanned.tobytes()
        image = io.BytesIO()
        Image.new("RGB", (640, 320), "white").save(image, format="PNG")
        with service(app.app) as base:
            with urllib.request.urlopen(base + "/health", timeout=60) as response:
                health = json.load(response)
            assert health["status"] == "ok" and health["docling"], health
            inspected = post(base, "/inspect", scan, "scan.pdf")
            assert inspected == {"pages": 1, "scanned": 1}, inspected
            converted = post(base, "/convert", text, "text.pdf")
            assert converted["pages"] == 1 and "Histmersion" in converted["markdown"], converted
            quality = post(base, "/convert", scan, "scan.pdf", {"force_quality": "true"})
            assert quality["pages"] == 1 and "histmersion" in quality["markdown"].lower(), quality
            thumb = post(base, "/thumbnail", image.getvalue(), "image.png", {"max_px": "160"})
            assert (thumb["width"], thumb["height"]) == (160, 80), thumb
            with Image.open(io.BytesIO(base64.b64decode(thumb["base64"]))) as output:
                assert output.size == (160, 80)
    print("offline converter: relocated standalone Python, docling OCR, pymupdf4llm, inspect, thumbnail, health passed")


if __name__ == "__main__":
    main(Path(sys.argv[1]).resolve())
