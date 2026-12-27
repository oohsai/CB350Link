"""Drives the app in an Android emulator against the simulated meter and checks what the LCD shows.

Usage: ride.py <apk> <test apk> <output folder>     Needs adb, a running emulator and `pip install "bumble[android]"`.
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ElementTree
from pathlib import Path

PACKAGE = "io.github.oohsai.cb350link"
apk, test_apk, out = sys.argv[1], sys.argv[2], Path(sys.argv[3])
out.mkdir(parents=True, exist_ok=True)
log = out / "meter.log"


def adb(*args):
    return subprocess.run(["adb", *args], check=True, capture_output=True, text=True, timeout=60).stdout


def find(*names):
    """The centre of the first element whose text or description is one of the names."""
    try:
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        tree = ElementTree.fromstring(adb("exec-out", "cat", "/sdcard/ui.xml"))
    except (subprocess.CalledProcessError, ElementTree.ParseError):
        return None
    for node in tree.iter("node"):
        if {node.get("text"), node.get("content-desc")} & set(names):
            left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
            if bottom > top:
                return (left + right) // 2, (top + bottom) // 2
    return None


def tap(*names, timeout=20):
    deadline = time.time() + timeout
    while time.time() < deadline:
        if spot := find(*names):
            adb("shell", "input", "tap", *map(str, spot))
            return True
        time.sleep(0.5)
    return False


def screenshot(name):
    (out / f"{name}.png").write_bytes(
        subprocess.run(["adb", "exec-out", "screencap", "-p"], check=True, capture_output=True, timeout=60).stdout)


def expect(what, pattern, since, timeout=25):
    """Waits until the meter prints the pattern after the given position in its log."""
    deadline = time.time() + timeout
    while time.time() < deadline:
        if re.search(pattern, log.read_text()[since:], re.MULTILINE):
            print("PASS", what, flush=True)
            return
        time.sleep(0.2)
    screenshot("failure")
    raise SystemExit(f"FAIL {what}: no {pattern!r} in:\n{log.read_text()[since:]}")


def here():
    return len(log.read_text())


def turns(*args):
    """Runs TurnPoster, which stands in for Google Maps."""
    answer = adb("shell", "am", "instrument", "-w", *args, f"{PACKAGE}.test/{PACKAGE}.TurnPoster")
    assert re.search("answer=(checked|posted)", answer), answer
    return answer


adb("install", "-r", "-g", apk)
adb("install", "-r", "-g", test_apk)
print("PASS the arrows of Google Maps:", turns(), flush=True)
adb("shell", "cmd", "notification", "allow_listener", f"{PACKAGE}/{PACKAGE}.NotificationWatcher")
with log.open("w") as output:
    meter = subprocess.Popen(
        [sys.executable, Path(__file__).with_name("meter.py")],
        stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT, text=True)


def press(code):
    meter.stdin.write(f"{code}\n")
    meter.stdin.flush()


try:
    expect("the meter advertises", "^meter: advertising", 0)
    adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")
    assert tap("Find my bike"), "no Find my bike button"
    assert tap("HONDA BTU 2040", timeout=30), "the app did not find the meter"
    for _ in range(20):
        if "meter: phone mode" in log.read_text():
            break
        tap("Pair", "PAIR", "Pair & connect", timeout=2)
    expect("the app pairs", "^meter: paired", 0)
    expect("the meter follows the phone clock", "^meter: follows the phone clock", 0)
    expect("all ten buttons are registered", r"^meter: buttons registered: \[1, 2, 3, 4, 5, 6, 7, 8, 9, 10\]", 0)
    expect("the meter is in phone mode", "^meter: phone mode", 0)
    tap("Connected to the meter", timeout=5)
    screenshot("connected")

    mark = here()
    assert tap("My digits")
    expect("own digits", r"^LCD: 3:50 ", mark)

    # Android can deliver the boot message late, while the app is already connected.
    adb("shell", "su", "0", "am", "broadcast", "-a", "android.intent.action.BOOT_COMPLETED", "-p", PACKAGE)
    time.sleep(3)
    assert " close()" not in adb("logcat", "-d", "-s", "BluetoothGattServer"), "the app opened its link twice"
    print("PASS a late boot message does not reopen the link", flush=True)

    date = adb("shell", "date", "+%m:%d").strip().lstrip("0")
    mark = here()
    assert tap("Date")
    expect(f"the date ({date})", rf"^LCD: {date} ", mark)

    adb("emu", "power", "capacity", "100")
    mark = here()
    assert tap("Battery")
    expect("full phone battery", r"^LCD: 10:00 ", mark)
    screenshot("battery")
    mark = here()
    adb("emu", "power", "capacity", "87")
    expect("the digits follow the phone battery", r"^LCD: 8:07 ", mark, timeout=60)

    mark = here()
    press(3)
    expect("the left button changes the digits", r"^LCD: 3:50 ", mark)

    # Scroll at the left edge, because the number picker is in the middle.
    adb("shell", "input", "swipe", "100", "1500", "100", "700", "400")
    time.sleep(1)
    mark = here()
    assert tap("Music: On")
    expect("the music icon turns on", r"^LCD: \S+ \[music\]", mark)
    mark = here()
    assert tap("Calls: Blink")
    expect("the phone icon blinks", r"\[phone music\]\n(.*\n)*?LCD: \S+ \[music\]\n(.*\n)*?LCD: \S+ \[phone music\]", mark)
    screenshot("icons")

    mark = here()
    press(0)
    expect("the ignition goes off", "^meter: disconnected", mark)
    expect("the app reconnects and restores the display", r"meter: phone mode\n(.*\n)*LCD: 3:50 \[(phone )?music\]", mark, timeout=60)

    adb("shell", "input", "swipe", "100", "700", "100", "2000", "200")
    time.sleep(1)
    mark = here()
    assert tap("Battery")
    expect("the digits still change after the reconnection", r"^LCD: 8:07 ", mark)
    screenshot("app")

    mark = here()
    assert tap("Disconnect")
    expect("disconnecting turns the icons off", r"^LCD: \S+ \[\]", mark)
    now = adb("shell", "date", "+%I:%M").strip().lstrip("0")
    expect(f"disconnecting restores the real time ({now})", rf"^LCD: {now} ", mark)
    expect("the app lets go of the meter", "^meter: disconnected", mark)
    screenshot("disconnected")

    mark = here()
    assert tap("Connect"), "no Connect button after a disconnection"
    expect("the app connects again", r"meter: phone mode\n(.*\n)*LCD: 8:07 \[(phone )?music\]", mark, timeout=60)
    mark = here()
    assert tap("Date")
    expect("the digits still change", rf"^LCD: {date} ", mark)

    for arrow, digits in ("turn_normal_left", "3:51"), ("turn_normal_right", "3:50"), ("u_turn_left", "3:55"):
        mark = here()
        turns("--no-restart", "-e", "arrow", arrow, "-e", "title", "'350 m · MG Road'")
        expect(f"{arrow} in 350 m is {digits}", rf"^LCD: {digits} \[.*navigation", mark)
        screenshot(arrow)
    assert PACKAGE not in adb("logcat", "-d", "-s", "AndroidRuntime:E"), "the app crashed"
    print("PASS the app did not crash", flush=True)
finally:
    meter.kill()
    (out / "logcat.txt").write_text(adb("logcat", "-d"))
