"""Build the hand-authored v1 fixture. See README for pinned input files."""
import io
import json
import sys
from hashlib import sha256
from pathlib import Path

import mapbox_vector_tile
import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy.ndimage import distance_transform_edt

HERE = Path(__file__).resolve().parent
ROOT = HERE / "src/main/assets/pilot-v1"
INPUT = Path(sys.argv[1])
LABELS = ["वन", "नगर", "Park", "Town"]
files = {}


def write(path, data):
    output = ROOT / path
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(data)
    files[path] = sha256(data).hexdigest()


def varint(value):
    result = bytearray()
    while value > 127:
        result.append((value & 127) | 128)
        value >>= 7
    return bytes(result + bytes([value]))


def field(tag, value):
    if isinstance(value, bytes):
        return varint(tag * 8 + 2) + varint(len(value)) + value
    return varint(tag * 8) + varint(value)


def zigzag(value):
    return value * 2 if value >= 0 else -value * 2 - 1


def glyph(font, char):
    # MapLibre glyphs use a 24 px em, a 3 px border and signed bearing fields.
    left, top, right, bottom = font.getbbox(char, anchor="ls")
    w, h = right - left, bottom - top
    image = Image.new("L", (w + 6, h + 6))
    ImageDraw.Draw(image).text((3 - left, 3 - top), char, font=font, fill=255, anchor="ls")
    mask = np.asarray(image) >= 128
    distance = distance_transform_edt(mask) - distance_transform_edt(~mask)
    sdf = np.clip(192 + 32 * (distance - np.sign(distance) * .5), 0, 255).astype("uint8")
    return (field(1, ord(char)) + field(2, sdf.tobytes()) + field(3, w) + field(4, h)
            + field(5, zigzag(left)) + field(6, zigzag(-top))
            + field(7, round(font.getlength(char))))


def glyph_range(name, digest, start):
    source = INPUT / (name + ".ttf")
    if sha256(source.read_bytes()).hexdigest() != digest:
        raise ValueError(f"Unexpected source font: {name}")
    font = ImageFont.truetype(source, 24, layout_engine=ImageFont.Layout.BASIC)
    span = f"{start}-{start + 255}"
    stack = field(1, b"Pilot") + field(2, span.encode())
    for char in sorted(set("".join(LABELS))):
        if start <= ord(char) < start + 256:
            stack += field(3, glyph(font, char))
    write(f"fonts/Pilot/{span}.pbf", field(1, stack))
    write(name + "-OFL.txt", (INPUT / (name + ".txt")).read_bytes())


def tile(dx, dy):
    # The four tiles meet at (11707, 6832). Draw inside the central half of each.
    x, y = 4096 * (1 - dx), 4096 * (1 - dy)
    sx, sy = 2 * dx - 1, 2 * dy - 1
    edge = [x + sx * 2048, y + sy * 2048]
    block = [[x, y], [edge[0], y], edge, [x, edge[1]], [x, y]]
    def line(*points):
        return [[x + sx * a, y + sy * b] for a, b in points]

    road = [line((0, 0), (2048, 0)), line((0, 0), (0, 2048)),
            line((0, 420), (340, 420), (420, 340), (420, 0)),
            line((420, 340), (1240, 340), (1400, 500), (1400, 2048)),
            line((340, 420), (340, 1300), (0, 1300)),
            line((340, 1300), (1160, 1300), (1400, 1060)),
            line((1400, 820), (1700, 820), (2048, 1160))]
    green = [line((540, 540), (1200, 540), (1200, 970), (1030, 1140), (540, 1140), (540, 540))]
    label = [x + sx * 740, y + sy * 820]
    layers = []
    for name, kind, coords, props in [
        ("blocks", "Polygon", [block], {"shade": (dx + dy) % 2}),
        ("parks", "Polygon", green, {}),
        ("roads", "MultiLineString", road, {}),
        ("places", "Point", label, {"name": LABELS[dy * 2 + dx]}),
    ]:
        feature = {"geometry": {"type": kind, "coordinates": coords}, "properties": props}
        layers.append({"name": name, "features": [feature]})
    write(f"tiles/14/{11706 + dx}/{6831 + dy}.pbf",
          mapbox_vector_tile.encode(layers, default_options={"y_coord_down": True}))


def sprite(scale):
    size = 24 * scale
    image = Image.new("RGBA", (size, size))
    draw = ImageDraw.Draw(image)
    for inset, color in [(1, "#ffffff"), (3, "#1354ad"), (9, "#ffffff")]:
        a = inset * scale
        draw.ellipse((a, a, size - a - 1, size - a - 1), fill=color)
    stem = "marker" if scale == 1 else "marker@2x"
    buf = io.BytesIO()
    image.save(buf, format="PNG")
    write(stem + ".png", buf.getvalue())
    write(stem + ".json", json.dumps({"stop": {
        "x": 0, "y": 0, "width": size, "height": size, "pixelRatio": scale,
    }}).encode())


glyph_range("NotoSans", "bfb7bb691513f12e734dc346c03a03f784912432d7e3fa8e56efcf906fe86b3d", 0)
glyph_range("NotoSansDevanagari", "14ec4af41f27482216d1c2229f417ff9b1425e1babb014e57d1d40d03229853e", 2304)
for i in range(2):
    sprite(i + 1)
    for j in range(2):
        tile(i, j)
write("LICENSE.txt", (HERE.parents[3] / "LICENSE").read_bytes())
files["style.json"] = sha256((ROOT / "style.json").read_bytes()).hexdigest()
(ROOT / "inventory.sha256").write_text("".join(f"{digest}  {key}\n" for key, digest in sorted(files.items())))
