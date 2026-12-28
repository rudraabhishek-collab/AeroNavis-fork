"""Exercise #23 and #24 together against a disposable loopback-only TLS origin."""

import hashlib
import http.client
import io
import os
import ssl
import subprocess
import sys
import tempfile
import threading
import unittest
import zipfile
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

HERE = Path(__file__).resolve().parent
ANDROID = HERE.parents[1] / "android"
LIBS = ANDROID / "core/storage/transfer/build/pack-delivery"
REGION = "in-del-pragati-v1"
CUT = 731
sys.path.insert(0, str(HERE.parent / "pack-builder"))
from pack_builder import TestHmacSigner, build_deterministic_pack  # noqa: E402
from test_pack_builder import _create_synthetic_inputs  # noqa: E402


def digest(data):
    return hashlib.sha256(data).hexdigest()


def snapshot(directory):
    return {
        p.relative_to(directory): digest(p.read_bytes())
        for p in directory.rglob("*")
        if p.is_file()
    }


def fixture(root, release, key, *, schema="1.0.0", wrong=False):
    inputs = root / "inputs"
    metadata = _create_synthetic_inputs(inputs)
    metadata.update(version=f"v{release}", release_sequence=release)
    secret = b"wrong" if wrong else f"fixture-{key}".encode()
    signer = TestHmacSigner(key, secret)
    pack = build_deterministic_pack(inputs, root / f"v{release}", metadata, signer)
    if schema != "1.0.0":
        # Keep a valid signature so the reader must reach the schema check.
        manifest = pack / "manifest.json"
        raw = manifest.read_bytes().replace(
            b'"schema_version":"1.0.0"', f'"schema_version":"{schema}"'.encode()
        )
        manifest.write_bytes(raw)
        (pack / "manifest.sig").write_text(signer.sign(raw) + "\n", encoding="ascii")
    stream = io.BytesIO()
    with zipfile.ZipFile(stream, "w") as archive:
        for file in sorted(pack.rglob("*")):
            if file.is_file():
                archive.writestr(
                    zipfile.ZipInfo(file.relative_to(pack).as_posix()), file.read_bytes()
                )
    data = stream.getvalue()
    prefix = f"/packs/{REGION}/v{release}/"
    print(f"v{release} {key} {len(data)} bytes sha256={digest(data)}")
    return {
        prefix + "pack.zip": data,
        **{prefix + name: (pack / name).read_bytes() for name in ("manifest.json", "manifest.sig")},
    }


class Origin(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_GET(self):
        server = self.server
        requested = self.headers.get("Range")
        server.requests.append((self.path, requested))
        if server.mode == "down":
            self.send_error(503)
            return
        if self.path not in server.assets:
            self.send_error(404)
            return
        data = server.assets[self.path]
        if server.mode == "replace":
            # Fault injection: a bad cache serves a different prefix at the same URL.
            data = b"!" * CUT + data[CUT:]
        tag = '"' + digest(data) + '"'
        if self.headers.get("If-None-Match") == tag:
            self.send_response(304)
            self.send_header("ETag", tag)
            self.end_headers()
            return
        if requested and requested != f"bytes={CUT}-":
            self.send_error(416)
            return
        start = CUT if requested else 0
        self.send_response(206 if requested else 200)
        if requested:
            self.send_header("Content-Range", f"bytes {start}-{len(data) - 1}/{len(data)}")
        self.send_header("Content-Length", str(len(data) - start))
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("ETag", tag)
        self.send_header("Cache-Control", "public, max-age=31536000, immutable")
        self.end_headers()
        end = CUT if server.mode in ("cut", "replace") else len(data)
        self.wfile.write(data[start:end])


class Delivery(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.active = self.root / "installed"
        self.assets = {}
        for release, key in [(1, "old"), (2, "old"), (3, "new"), (4, "new"), (5, "new")]:
            self.assets.update(
                fixture(
                    self.root,
                    release,
                    key,
                    wrong=release == 4,
                    schema="0.9.0" if release == 5 else "1.0.0",
                )
            )
        subprocess.run(
            [
                "javac",
                "--release",
                "17",
                "-cp",
                str(LIBS / "*"),
                "-d",
                ".",
                str(HERE / "TransferProbe.java"),
            ],
            cwd=self.root,
            check=True,
        )
        subprocess.run(
            [
                "openssl",
                "req",
                "-x509",
                "-newkey",
                "rsa:2048",
                "-nodes",
                "-days",
                "1",
                "-keyout",
                "origin.key",
                "-out",
                "origin.crt",
                "-subj",
                "/CN=127.0.0.1",
                "-addext",
                "subjectAltName=IP:127.0.0.1",
            ],
            cwd=self.root,
            check=True,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
        )
        self.origin = ThreadingHTTPServer(("127.0.0.1", 0), Origin)
        self.addCleanup(self.origin.server_close)
        self.origin.assets = self.assets
        self.origin.requests = []
        self.origin.mode = "ok"
        tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        tls.load_cert_chain(self.root / "origin.crt", self.root / "origin.key")
        self.origin.socket = tls.wrap_socket(self.origin.socket, server_side=True)
        self.port = self.origin.server_port

    def attempt(
        self, slot, release, expected, *, mode="ok", floor=1, keys="old,new", ranges=(None,)
    ):
        url = f"/packs/{REGION}/v{release}/pack.zip"
        data = self.assets[url]
        local = mode == "local"
        if local:
            (self.root / "import.zip").write_bytes(data)
        self.origin.mode = mode
        self.origin.requests.clear()
        result = subprocess.run(
            [
                "java",
                "-cp",
                os.pathsep.join([".", str(LIBS / "*")]),
                "TransferProbe",
                slot,
                f"v{release}",
                str(len(data)),
                str(floor),
                keys,
                str(0 if local else self.port),
                "import.zip" if local else url,
            ],
            cwd=self.root,
            check=True,
            text=True,
            stdout=subprocess.PIPE,
            timeout=45,
        )
        self.assertEqual(result.stdout.strip(), expected)
        self.assertEqual(self.origin.requests, [] if local else [(url, r) for r in ranges])
        work = self.root / slot / REGION / f"v{release}"
        staged = work / "verified"
        self.assertFalse((work / "unpack").exists())
        partial = expected == "INTERRUPTED"
        self.assertEqual((work / "checkpoint").exists(), partial)
        if partial:
            saved = (work / "checkpoint").read_bytes()
            self.assertEqual(int.from_bytes(saved[:8], "big"), len(data))
            self.assertEqual(int.from_bytes(saved[8:16], "big"), CUT)
            self.assertTrue(saved[18:])
        self.assertEqual((work / "archive.part").exists(), partial)
        if partial:
            prefix = b"!" * CUT if mode == "replace" else data[:CUT]
            self.assertEqual((work / "archive.part").read_bytes(), prefix)
        self.assertEqual(staged.exists(), expected.startswith("STAGED"))
        if staged.exists():
            self.assertEqual(snapshot(staged), snapshot(self.root / f"v{release}"))
        if not local:
            self.assertEqual(snapshot(self.active), self.pin)
        print(slot, mode, result.stdout.strip(), self.origin.requests)
        return staged

    def offline(self):
        subprocess.run(
            [sys.executable, "-I", str(HERE / "offline.py"), str(self.active)], check=True
        )

    def test_recovery(self):
        installed = self.attempt("initial", 1, "STAGED 1", mode="local", floor=0, keys="old")
        installed.rename(self.active)  # Simulated #31 handoff, never replace this pinned snapshot.
        self.pin = snapshot(self.active)
        self.offline()
        thread = threading.Thread(target=self.origin.serve_forever, daemon=True)
        thread.start()
        try:
            self.check_manifest()
            self.attempt("resume", 2, "INTERRUPTED", mode="cut")
            self.attempt("resume", 2, "STAGED 2", ranges=("bytes=731-",))
            self.attempt("rotate", 3, "INTERRUPTED", mode="replace")
            self.attempt("rotate", 3, "STAGED 3", ranges=("bytes=731-", None))
            self.attempt("stale", 1, "RELEASE", floor=2)
            self.attempt("retired", 2, "SIGNATURE", keys="new")
            self.attempt("wrong", 4, "SIGNATURE")
            self.attempt("schema", 5, "INCOMPATIBLE")
            self.attempt("retry", 3, "INTERRUPTED", mode="cut")
            self.attempt("retry", 3, "RESPONSE", mode="down", ranges=("bytes=731-",))
            self.offline()
            self.attempt("retry", 3, "STAGED 3", keys="new")
            self.attempt("unreachable", 3, "INTERRUPTED", mode="cut")
        finally:
            self.origin.shutdown()
            thread.join()
        self.origin.server_close()
        self.attempt("unreachable", 3, "INTERRUPTED", ranges=())
        self.offline()

    def check_manifest(self):
        context = ssl.create_default_context(cafile=str(self.root / "origin.crt"))
        conn = http.client.HTTPSConnection("127.0.0.1", self.port, context=context, timeout=5)
        self.addCleanup(conn.close)
        for name in ("manifest.json", "manifest.sig"):
            url = f"/packs/{REGION}/v3/{name}"
            conn.request("GET", url)
            response = conn.getresponse()
            self.assertEqual(response.status, 200)
            raw = response.read()
            self.assertEqual(raw, self.assets[url])
            tag = response.getheader("ETag")
            self.assertEqual(tag, '"' + digest(raw) + '"')
            self.assertIn("immutable", response.getheader("Cache-Control"))
            conn.request("GET", url, headers={"If-None-Match": tag})
            cached = conn.getresponse()
            self.assertEqual(cached.status, 304)
            self.assertEqual(cached.read(), b"")


if __name__ == "__main__":
    subprocess.run(
        ["./gradlew", "--configure-on-demand", ":core:storage:transfer:preparePackDelivery"],
        cwd=ANDROID,
        check=True,
    )
    unittest.main()
