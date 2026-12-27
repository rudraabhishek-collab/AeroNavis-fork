"""Run only on a disposable emulator. Clears the isolated lab's app data."""
import re
import subprocess
import time
from pathlib import Path
from xml.etree import ElementTree

PACKAGE = "org.aeronavis.renderer"
OUTPUT = Path(__file__).parent / "build/device"


def adb(*args):
    return subprocess.check_output(["adb", *args], timeout=30)


def shell(*args):
    return adb("shell", *args).decode().strip()


def launch(missing=False):
    shell("am", "force-stop", PACKAGE)
    if shell("pm", "clear", PACKAGE) != "Success":
        raise RuntimeError("Lab data was not cleared")
    shell("am", "start", "-W", "-n", PACKAGE + "/.RendererActivity",
          "--ez", "omitHindi", str(missing).lower())


def inspect(name, missing=False):
    for _ in range(12):
        raw = shell("uiautomator", "dump", "/dev/tty")
        if "<hierarchy" not in raw or "</hierarchy>" not in raw:
            continue
        root = ElementTree.fromstring(raw[raw.index("<hierarchy"):raw.index("</hierarchy>") + len("</hierarchy>")])
        nodes = {n.get("text"): n.get("bounds") for n in root.iter("node")
                 if n.get("package") == PACKAGE and n.get("text")}
        text = " ".join(nodes)
        if "Synthetic map (MIT)" not in text:
            continue
        if missing:
            if "Incomplete pack · fonts/Pilot/2304-2559.pbf" not in text:
                continue
        else:
            if not re.search(r"HTTP: 0\b", text) or not re.search(r"First label: \d+ ms", text):
                continue
            if not re.search(r"[1-9]\d* labels · [1-9]\d* markers", text):
                continue
            if not re.search(r"Peak RSS: +\d+ kB", text):
                continue
        (OUTPUT / (name + ".txt")).write_text(text + "\n")
        (OUTPUT / (name + ".png")).write_bytes(adb("exec-out", "screencap", "-p"))
        return nodes
    raise RuntimeError("Required evidence absent for " + name)


def main():
    if shell("getprop", "ro.kernel.qemu") != "1":
        raise RuntimeError("Use a dedicated Android emulator")
    if shell("settings", "get", "global", "airplane_mode_on") != "1":
        raise RuntimeError("Enable airplane mode first")
    if shell("settings", "get", "global", "wifi_on") == "1":
        raise RuntimeError("Turn Wi-Fi off first")
    if "android.permission.INTERNET" in shell("dumpsys", "package", PACKAGE):
        raise RuntimeError("The experiment must have no Internet permission")
    OUTPUT.mkdir(exist_ok=True, parents=True)
    launch()
    inspect("initial")
    launch()
    nodes = inspect("cold")
    for name in ("West", "East", "Reset"):
        x, y, right, bottom = map(int, re.findall(r"\d+", nodes[name]))
        shell("input", "tap", str((x + right) // 2), str((y + bottom) // 2))
        time.sleep(1)
        nodes = inspect(name)
    launch(missing=True)
    inspect("missing", missing=True)


if __name__ == "__main__":
    main()
