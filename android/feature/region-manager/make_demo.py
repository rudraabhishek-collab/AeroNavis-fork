"""Rebuild deterministic, test-only labelled packs from the #24 synthetic pilot."""
import hashlib
import hmac
import json
from pathlib import Path
from zipfile import ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parent


def encode(value):
    return (json.dumps(value, sort_keys=True, separators=(",", ":")) + "\n").encode()


def build(sequence):
    with ZipFile(ROOT / "../../core/storage/transfer/src/test/resources/pilot.zip") as pilot:
        files = {name: pilot.read(name) for name in pilot.namelist()}
    manifest = json.loads(files["manifest.json"])
    manifest.update(version=f"pilot-{sequence}", release_sequence=sequence,
                    source_date=f"2026-12-{23+sequence}", signing_key_id="local-demo")
    # Normalized coordinates on a 1000 x 600 synthetic plane. No external map data.
    tiles = []
    for i, name in enumerate(["North Garden", "Station", "Pragati Maidan", "Market"]):
        x, y = (i % 2) * 500, (i // 2) * 300
        roads = [[[x+j, y], [x+j-45, y+300]] for j in (80, 182, 285, 410)]
        roads += [[[x, y+j], [x+500, y+j]] for j in (55, 155, 245)]
        tile = {"label": name, "position": [x+240, y+139],
                    "park": [x+55, y+62, x+216, y+147], "roads": roads}
        tiles.append({"bounds": [x, y, x+500, y+300], "content": encode(tile).decode()})
    data = json.loads(files["tiles/region_tiles.json"])
    data.update(language="English", tiles=tiles,
                arterial=[[0, 430], [225, 300], [520, 300], [820, 0]],
                water=[[640, 0], [626, 105], [544, 300], [590, 494], [750, 600]])
    files["tiles/region_tiles.json"] = encode(data)
    files["ATTRIBUTION.txt"] += b"Synthetic map: AeroNavis (MIT)"
    for asset in manifest["assets"].values():
        raw = files[asset["path"]]
        asset.update(bytes=len(raw), sha256=hashlib.sha256(raw).hexdigest())
    manifest["expanded_size_bytes"] = sum(a["bytes"] for a in manifest["assets"].values())
    raw = encode(manifest)
    files["manifest.json"] = raw
    files["manifest.sig"] = hmac.new(b"synthetic-fixture-only", raw, "sha256").hexdigest().encode()
    target = ROOT / "demo" / f"pilot-{sequence}.zip"
    target.parent.mkdir(exist_ok=True)
    with ZipFile(target, "w") as out:
        for name, content in sorted(files.items()):
            out.writestr(ZipInfo(name), content)
    print(target.name, target.stat().st_size, manifest["expanded_size_bytes"],
          hashlib.sha256(raw).hexdigest(), files["manifest.sig"].decode())


if __name__ == "__main__":
    for version in (1, 2):
        build(version)
