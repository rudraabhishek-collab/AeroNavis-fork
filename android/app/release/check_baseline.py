"""Check built APK contents against the current baseline-only release decision."""

import sys
from pathlib import Path
from zipfile import ZipFile


def verify_apk(path: Path) -> None:
    with ZipFile(path) as apk:
        names = apk.namelist()
        if "AndroidManifest.xml" not in names or "classes.dex" not in names:
            raise ValueError("Expected an Android application APK")
        for item in apk.infolist():
            name = item.filename.lower()
            if item.is_dir():
                continue
            if name.endswith((".tflite", ".onnx", ".pt", ".pth")):
                raise ValueError(f"Unapproved model: {name}")
            if name.startswith(("assets/", "res/raw/")):
                with apk.open(item) as asset:
                    if asset.read(8)[4:] == b"TFL3":
                        raise ValueError(f"Unapproved LiteRT asset: {name}")


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit("Supply one or more APK paths")
    for arg in sys.argv[1:]:
        verify_apk(Path(arg))
        print(f"Baseline-only APK check passed: {arg}")
