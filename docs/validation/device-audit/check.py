"""Redacted review of source declarations and the desktop control inventory."""
import csv
import re
import subprocess
import xml.etree.ElementTree as ET
from pathlib import Path

HERE = Path(__file__).resolve().parent
ANDROID = HERE.parents[2] / "android"
OUTPUT = HERE / "build"
OUTPUT.mkdir(exist_ok=True)


def luminance(hex_value):
    def linear(value):
        x = int(value, 16) / 255
        return x / 12.92 if x <= 0.04045 else ((x + 0.055) / 1.055) ** 2.4

    r, g, b = (linear(hex_value[i:i + 2]) for i in (0, 2, 4))
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def contrast():
    # Each pair references opaque foreground/background tokens in the audited source.
    samples = {
        "DrivingScreen.kt": [
            ("instruction", "FFFFFF", "0F172A", 4.5),
            ("distance", "93C5FD", "0F172A", 3),
            ("reliable", "166534", "FFFFFF", 4.5),
            ("weak or estimated", "92400E", "FFFFFF", 4.5),
            ("pause and Stop", "B91C1C", "FFFFFF", 4.5),
            ("credits", "0F172A", "F8FAFC", 4.5),
            ("live route on casing", "1D4ED8", "FFFFFF", 3),
            ("paused route on casing", "475569", "FFFFFF", 3),
        ],
        "PreviewScreen.kt": [
            ("offline banner", "00675F", "DFF0EE", 4.5),
            ("Start guidance", "162F42", "F5F8FA", 4.5),
            ("warning", "90400D", "FFEBD9", 4.5),
            ("secondary", "455F70", "F5F8FA", 4.5),
        ],
        "RegionScreen.kt": [
            ("import", "00675F", "F5F8FA", 4.5),
            ("secondary", "455F70", "F5F8FA", 4.5),
            ("warning", "90400D", "FFEBD9", 4.5),
        ],
    }
    with (OUTPUT / "theme.csv").open() as source:
        samples["Material light"] = [
            (label, fg, bg, 3 if label == "outline" else 4.5)
            for label, fg, bg in csv.reader(source)
        ]
    with (OUTPUT / "contrast.csv").open("w", newline="") as report:
        writer = csv.writer(report, lineterminator="\n")
        writer.writerow(["source", "use", "fg", "bg", "ratio", "minimum", "result"])
        for filename, pairs in samples.items():
            source = None
            if filename != "Material light":
                source = next(ANDROID.glob(f"feature/*/src/ui/**/{filename}")).read_text().upper()
            for label, fg, bg, minimum in pairs:
                for token in (fg, bg):
                    if source and token != "FFFFFF" and f"0XFF{token}" not in source:
                        raise ValueError(f"Recheck {filename} palette for {label}")
                low, high = sorted((luminance(fg), luminance(bg)))
                ratio = (high + 0.05) / (low + 0.05)
                writer.writerow([filename, label, fg, bg, f"{ratio:.2f}", minimum,
                                 "PASS" if ratio >= minimum else "FAIL"])


def declarations():
    app = ANDROID / "app/src"
    ns = "{http://schemas.android.com/apk/res/android}"
    manifest = ET.parse(app / "main/AndroidManifest.xml")
    application = manifest.find("application")
    for key, expected in (("allowBackup", "false"), ("fullBackupContent", "false"),
                          ("dataExtractionRules", "@xml/data_extraction_rules")):
        if application.get(ns + key) != expected:
            raise ValueError(f"Review backup setting {key}")
    rules = ET.parse(app / "main/res/xml/data_extraction_rules.xml")
    domains = {"root", "file", "database", "sharedpref", "external", "device_root", "device_file", "device_database", "device_sharedpref"}
    for section in ("cloud-backup", "device-transfer"):
        covered = {x.get("domain") for x in rules.findall(section + "/exclude") if x.get("path") == "."}
        if domains - covered:
            raise ValueError(f"Missing whole-domain exclusions in {section}")
        print(section, "whole-domain exclusions", len(covered))
    for variant in ("main", "debug"):
        xml = ET.parse(app / variant / "AndroidManifest.xml")
        permissions = {e.get(ns + "name") for e in xml.findall("uses-permission")}
        print(variant, "declares INTERNET", "android.permission.INTERNET" in permissions)
    pattern = re.compile(r"android\.util\.Log|\bLog\.[vdiwe]\(|printStackTrace\(|\bprintln\(|crashlytics|sentry|bugsnag", re.IGNORECASE)
    tracked = subprocess.check_output(["git", "ls-files", "-z"], cwd=ANDROID).decode("utf-8")
    files = [ANDROID / p for p in map(Path, tracked.split("\0")) if
             (p.name == "build.gradle.kts" or
              (p.suffix in {".kt", ".java"} and re.search(r"/src/(main|debug|ui)/", p.as_posix())))]
    print("Source and Gradle files scanned", len(files), "logging or crash indicator files",
          sum(bool(pattern.search(p.read_text())) for p in files))


def inventory():
    with (OUTPUT / "controls.csv").open() as source:
        rows = list(csv.DictReader(source))
    print("Observations", len(rows), "unnamed", sum(row["control"] == "(unnamed)" for row in rows))
    print("Hidden or callback count != 1", sum(row["visible"] != "true" or row["callback"] != "1" for row in rows))
    print("Touch bounds under 48 dp", sum(min(int(row["touchWidthDp"]), int(row["touchHeightDp"])) < 48 for row in rows))


if __name__ == "__main__":
    contrast()
    declarations()
    inventory()
