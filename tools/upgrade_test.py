"""Exercise an in-place update on a fresh Android emulator in GitHub Actions."""
import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PACKAGE = "app.jiujian"


def adb(*args):
    return subprocess.check_output(
        ["adb", *map(str, args)], timeout=100, text=True, errors="replace"
    )


def find(label, *, partial=False):
    deadline = time.monotonic() + 45
    while time.monotonic() < deadline:
        try:
            adb("shell", "uiautomator", "dump", "/sdcard/check.xml")
            root = ET.fromstring(adb("exec-out", "cat", "/sdcard/check.xml"))
        except (subprocess.CalledProcessError, ET.ParseError):
            time.sleep(0.5)
            continue
        for node in root.iter("node"):
            if node.get("package") != PACKAGE or node.get("enabled") != "true":
                continue
            text = node.get("text", "")
            if label in (text, node.get("content-desc"), node.get("class")) or (
                partial and label in text
            ):
                return tuple(map(int, re.findall(r"-?\d+", node.get("bounds"))))
        time.sleep(0.4)
    raise RuntimeError(f"Timed out waiting for {label!r}")


def tap(label, *, partial=False):
    left, top, right, bottom = find(label, partial=partial)
    adb("shell", "input", "tap", (left + right) // 2, (top + bottom) // 2)


def install(path, *, replace=False):
    print(f"Installing {path.name}", flush=True)
    args = ["install", "-r"] if replace else ["install"]
    if "Success" not in adb(*args, path):
        raise RuntimeError(f"Install failed for {path.name}")
    launch()


def launch():
    adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")


def verify_contact():
    tap("人脉")
    tap("Mira", partial=True)
    find("上次通话", partial=True)
    find("记录互动")


def main():
    if os.getenv("GITHUB_ACTIONS") != "true" or adb("shell", "getprop", "ro.kernel.qemu").strip() != "1":
        raise RuntimeError("Run only on a disposable GitHub Actions emulator")
    if PACKAGE in adb("shell", "pm", "list", "packages", PACKAGE):
        raise RuntimeError("Expected a fresh emulator")
    work = Path(os.environ["RUNNER_TEMP"])
    adb("shell", "wm", "size", "1080x2520")
    adb("shell", "wm", "density", "340")
    install(work / "baseline.apk")
    tap("添加第一位联系人")
    tap("android.widget.EditText")
    time.sleep(0.8)
    adb("shell", "input", "text", "Mira")
    find("Mira", partial=True)
    tap("保存")
    tap("记录互动")
    tap("通话")
    tap("保存")
    find("上次通话", partial=True)

    adb("shell", "am", "force-stop", PACKAGE)
    install(work / "candidate.apk", replace=True)
    verify_contact()
    adb("shell", "am", "force-stop", PACKAGE)
    launch()
    verify_contact()
    print("Contact and call retained after upgrade and cold start")


if __name__ == "__main__":
    main()
