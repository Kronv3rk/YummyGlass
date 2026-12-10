"""Verify a genuine signed APK update through the UI of an isolated emulator."""

import importlib.util
import pathlib
import re
import sys
import time

spec = importlib.util.spec_from_file_location("alpha_smoke", pathlib.Path(__file__).with_name("alpha-smoke.py"))
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)
adb, tree, labels, wait_for, tap = smoke.adb, smoke.tree, smoke.labels, smoke.wait_for, smoke.tap


def launch():
    adb("shell", "am", "force-stop", smoke.PACKAGE)
    result = adb("shell", "am", "start", "-W", "-n", smoke.PACKAGE + "/dev.yummyglass.app.MainActivity")
    assert "Status: ok" in result, "Alpha activity did not start"


def button(value):
    return wait_for(value, lambda root: smoke.enabled_text(root, value))


def scroll_to(value):
    for _ in range(12):
        root = tree()
        found = smoke.enabled_text(root, value)
        if found is not None:
            return found
        nodes = [n for n in root.iter("node") if n.get("scrollable") == "true" and n.get("package") == smoke.PACKAGE]
        if nodes:
            coords = re.findall(r"\d+", nodes[0].get("bounds", ""))
            if len(coords) == 4:
                x1, y1, x2, y2 = map(int, coords)
                x = (x1 + x2) // 2
                adb("shell", "input", "swipe", str(x), str(y1 + (y2-y1)*4//5), str(x), str(y1 + (y2-y1)//5), "350")
        else:
            time.sleep(1)
    raise AssertionError(f"Cannot find {value} in detail")


def row_title(row, titles):
    return next(line for value in labels(row) for line in value.splitlines() if line in titles)


def saved_row(root, title):
    if "На этом устройстве" not in labels(root):
        return None
    for node in root.iter("node"):
        if node.get("package") != smoke.PACKAGE or node.get("clickable") != "true":
            continue
        text = [line for value in labels(node) for line in value.splitlines()]
        if title in text and any(re.fullmatch(r"Смотрю · 1(?: из \d+)? серий", line) for line in text):
            return node
    return None


def verify_library(title):
    tap(button("Мои аниме"))
    wait_for("saved title and watched episode count", lambda root: saved_row(root, title))


def main():
    assert len(sys.argv) == 3, "Expected previous and current APK paths"
    assert adb("shell", "getprop", "ro.kernel.qemu").strip() == "1", "Only a test emulator is allowed"
    assert not adb("shell", "pm", "list", "packages", smoke.PACKAGE).strip(), "Test requires a clean emulator"
    assert "Success" in adb("install", sys.argv[1]), "Previous APK installation failed"
    launch()
    titles = smoke.current_feed()
    row = wait_for("previous alpha live feed", lambda root: smoke.live_row(root, titles))
    title = row_title(row, titles)
    tap(row)
    wait_for("episode directory", lambda root: "Серии" in labels(root))
    tap(button("Назад"))
    tap(scroll_to("Добавить в мои аниме"))
    tap(button("Смотрю"))
    tap(scroll_to("+"))
    wait_for("progress updated", lambda root: any(re.match(r"^Просмотрено: 1(?: / \d+)?$", value) for value in labels(root)))
    tap(button("Назад"))
    verify_library(title)
    print("Previous alpha: saved a library entry and watched count", flush=True)
    adb("shell", "am", "force-stop", smoke.PACKAGE)
    assert "Success" in adb("install", "-r", sys.argv[2]), "In-place update failed"
    launch()
    verify_library(title)
    print("Signed update: preserved library entry and watched count", flush=True)
    tap(button("Назад"))
    smoke.verify_navigation(smoke.current_feed())
    adb("shell", "am", "force-stop", smoke.PACKAGE)


if __name__ == "__main__":
    main()
