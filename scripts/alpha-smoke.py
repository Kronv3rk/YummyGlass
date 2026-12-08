"""Install-time smoke test for the non-debuggable personal alpha on an isolated AVD."""

import json
import os
import re
import subprocess
import time
import urllib.request
import xml.etree.ElementTree as ET

PACKAGE = "dev.yummyglass.app.alpha"
UI_PATH = "/data/local/tmp/yammi-alpha-smoke.xml"


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=30, encoding="utf-8", errors="replace")


def tree():
    adb("shell", "rm", "-f", UI_PATH)
    adb("shell", "uiautomator", "dump", UI_PATH)
    return ET.fromstring(adb("shell", "cat", UI_PATH))


def labels(root):
    return [node.get("text", "") for node in root.iter("node") if node.get("text")]


def wait_for(description, predicate, timeout=50):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            root = tree()
        except (ET.ParseError, subprocess.SubprocessError):
            time.sleep(1)
            continue
        value = predicate(root)
        if value is not None and value is not False:
            return value
        time.sleep(1)
    raise AssertionError(f"Timed out: {description}")


def tap(node):
    bounds = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    if bounds is None:
        raise AssertionError("UI element has no valid bounds")
    x1, y1, x2, y2 = map(int, bounds.groups())
    assert x2 > x1 and y2 > y1, "UI element has empty bounds"
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def enabled_text(root, value):
    return next((node for node in root.iter("node") if node.get("text") == value
                 and node.get("enabled") == "true"), None)


def current_feed():
    token = os.environ["YUMMY_APPLICATION_TOKEN"].strip()
    assert token, "Application identifier is missing"
    request = urllib.request.Request("https://api.yani.tv/feed", headers={
        "X-Application": token, "Lang": "ru", "Accept": "application/json"})
    with urllib.request.build_opener(NoRedirect()).open(request, timeout=20) as response:
        data = response.read(4 * 1024 * 1024 + 1)
    assert len(data) <= 4 * 1024 * 1024, "Feed response too large"
    videos = json.loads(data)["response"]["new_videos"]
    titles = {item["title"].strip() for item in videos if isinstance(item, dict)
              and isinstance(item.get("title"), str) and item["title"].strip()}
    assert titles, "Live feed has no titles"
    return titles


def live_row(root, titles):
    if "Последнее добавленное" not in labels(root) or "Демо-каталог" in labels(root):
        return None
    for node in root.iter("node"):
        if node.get("package") != PACKAGE or node.get("clickable") != "true" or node.get("enabled") != "true":
            continue
        text = labels(node)
        if any(line in titles for value in text for line in value.splitlines()):
            return node
    return None


def player_ready(root):
    text = labels(root)
    return (any(node.get("package") == PACKAGE and node.get("class") == "android.webkit.WebView"
                for node in root.iter("node"))
            and "Повторить" in text and not any(value.startswith(("Загрузка плеера", "Не удалось загрузить плеер", "Работа плеера прервана", "Плеер источника недоступен")) for value in text))


def main():
    assert adb("shell", "getprop", "ro.kernel.qemu").strip() == "1", "Only a test emulator is allowed"
    titles = current_feed()
    result = adb("shell", "am", "start", "-W", "-n", PACKAGE + "/dev.yummyglass.app.MainActivity")
    assert "Status: ok" in result, "Alpha activity did not start"
    row = wait_for("live feed row in alpha", lambda root: live_row(root, titles))
    print("Alpha live feed: passed", flush=True)
    tap(row)
    wait_for("episode directory", lambda root: "Серии" in labels(root))
    print("Alpha episode navigation: passed", flush=True)
    watch = wait_for("embedded watch button", lambda root: enabled_text(root, "Смотреть в приложении"))
    tap(watch)
    wait_for("embedded WebView and player controls", player_ready)
    print("Alpha embedded page: opened (video advancement not measured)", flush=True)
    adb("shell", "input", "keyevent", "4")
    wait_for("return to episode directory", lambda root: "Серии" in labels(root))
    print("Alpha return navigation: passed", flush=True)


if __name__ == "__main__":
    main()
