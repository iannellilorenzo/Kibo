"""Walks two builds of Kibo through the same screens on an emulator and shows what looks different.

    python tools/compare_screens.py

compares the working tree with the last release: it builds the first and downloads the second.
Only the keyboard's own window counts, so the app above it, its cursor and its version do not.
What the keys wrote and what a screen reader gets are compared too. Exit code: 0 when all is the
same, 1 when something differs (pictures in build/screens), 2 when the comparison could not run.
What differs is looked at a second time, more slowly, before it counts. What the older build showed
is kept in build/screens, so from the second run on only the newer one is walked through.

It only ever talks to an emulator: Kibo's settings there are replaced, then put back.
"""

import argparse
import hashlib
import html
import os
import pickle
import re
import shutil
import struct
import subprocess
import sys
import time
import traceback
import urllib.request
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "build" / "screens"
BUILT_APK = ROOT / "app" / "build" / "outputs" / "apk" / "debug" / "app-debug.apk"

PACKAGE = "com.iannox.kibo.debug"
IME = f"{PACKAGE}/com.iannox.kibo.KiboImeService"
PREFS_DIR = f"/data/user_de/0/{PACKAGE}/shared_prefs"
PREFS = f"{PREFS_DIR}/kibo_prefs.xml"

# Every scene starts from these, so nothing depends on a first run. The emulator types in English.
BASE_PREFS = {"app_language": 1, "active_language_code": "EN", "shared_row_tip_shown": True}
DARK, AMOLED, LIGHT, DYNAMIC = range(4)

# Without animations a screen is ready as soon as it stops changing.
SETTINGS = {
    ("global", "window_animation_scale"): "0",
    ("global", "transition_animation_scale"): "0",
    ("global", "animator_duration_scale"): "0",
    ("secure", "show_ime_with_hard_keyboard"): "1",
    ("system", "accelerometer_rotation"): "0",
    ("system", "user_rotation"): "0",
}


class Failure(Exception):
    """The comparison could not run: says nothing about the two builds."""


def sdk_tool(folder, name):
    exe = name + (".exe" if os.name == "nt" else "")
    places = [os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT")]
    local = ROOT / "local.properties"
    if local.is_file():
        found = re.search(r"^sdk\.dir=(.*)$", local.read_text(encoding="utf-8"), re.M)
        if found:
            places.insert(0, re.sub(r"\\(.)", r"\1", found[1].strip()))
    if os.environ.get("LOCALAPPDATA"):
        places.append(os.path.join(os.environ["LOCALAPPDATA"], "Android", "Sdk"))
    for place in filter(None, places):
        tool = Path(place) / folder / exe
        if tool.is_file():
            return str(tool)
    raise Failure(f"{exe} not found: set ANDROID_HOME or sdk.dir in local.properties")


class Emulator:
    def __init__(self):
        self.adb = sdk_tool("platform-tools", "adb")
        self.process = None
        self.serial = None
        self.width = self.height = 0
        self.touching = set()

    def connect(self):
        """Takes the emulator that is running, or starts one."""
        self.serial = self._running()
        if not self.serial:
            self._start()
        size = re.findall(r"(\d+)x(\d+)", self.sh("wm size"))
        if not size:
            raise Failure("the emulator does not answer")
        self.width, self.height = map(int, size[-1])

    def _running(self):
        listed = subprocess.run([self.adb, "devices"], capture_output=True, text=True).stdout
        found = re.search(r"^(emulator-\d+)\s+device$", listed, re.M)
        return found[1] if found else None

    def _start(self):
        emulator = sdk_tool("emulator", "emulator")
        avds = subprocess.run([emulator, "-list-avds"], capture_output=True, text=True).stdout.split()
        if not avds:
            raise Failure("no emulator: create one in Android Studio's Device Manager")
        print(f"starting the emulator {avds[0]}")
        self.process = subprocess.Popen(
            # Its own size stands in for a skin that may be missing on this computer.
            [emulator, "-avd", avds[0], "-skin", "1080x2340", "-no-window", "-no-audio", "-no-boot-anim", "-no-snapshot-save"],
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        )
        for _ in range(180):
            if self.process.poll() is not None:
                raise Failure(f"the emulator {avds[0]} did not start")
            self.serial = self._running()
            if self.serial and self.sh("getprop sys.boot_completed").strip() == "1":
                return
            time.sleep(1)
        raise Failure(f"the emulator {avds[0]} did not finish starting")

    def stop(self):
        """Closes the emulator, unless it was already running."""
        if not self.process or self.process.poll() is not None:
            return
        if self.serial:
            self.run("emu", "kill")
        else:
            self.process.terminate()

    def run(self, *args, **options):
        try:
            return subprocess.run([self.adb, "-s", self.serial, *args], capture_output=True, timeout=90, **options)
        except subprocess.TimeoutExpired as error:
            raise Failure(f"the emulator stopped answering to {args[0]}") from error

    def sh(self, command, data=None):
        return self.run("shell", command, input=data).stdout.decode("utf-8", "replace")

    def install(self, apk):
        done = self.run("install", "-r", "-d", str(apk))
        output = (done.stdout + done.stderr).decode("utf-8", "replace")
        if "Success" not in output:
            raise Failure(f"{apk} did not install: {output.strip()}")
        version = re.search(r"versionName=(\S+)", self.sh(f"dumpsys package {PACKAGE}"))
        return version[1] if version else "?"

    def touch(self, finger, spot):
        """Puts [finger] on [spot], moves it there, or lifts it (None). `input` only has one finger."""
        events = [(47, finger)]
        if spot is None:
            self.touching.discard(finger)
            events.append((57, -1))
        else:
            if finger not in self.touching:
                self.touching.add(finger)
                events += [(57, finger + 1), (58, 1024)]
            events += [(53, spot[0] * 32767 // self.width), (54, spot[1] * 32767 // self.height)]
        # The numbers of the kernel's multi-touch events: slot, tracking id, pressure, x and y.
        self.run("emu", "event", "send", *(f"3:{code}:{value}" for code, value in events), "0:0:0")


class Walk:
    """One build going through the scenes. Keeps what it saw in [shots] and [texts], by scene and name."""

    def __init__(self, emulator, patient):
        self.emulator = emulator
        self.patient = patient
        self.sh = emulator.sh
        self.shots = {}
        self.texts = {}
        self.scene = ""
        self.keys = {}
        self.known_keys = {}
        self.field = {}
        self.landscape = False

    # What a scene is made of.

    def open(self, **prefs):
        """Shows the keyboard with these preferences, under a text field, and finds its keys."""
        lines = []
        for key, value in {**BASE_PREFS, **prefs}.items():
            if isinstance(value, bool):
                lines.append(f'<boolean name="{key}" value="{str(value).lower()}" />')
            elif isinstance(value, int):
                lines.append(f'<int name="{key}" value="{value}" />')
            else:
                lines.append(f'<string name="{key}">{html.escape(value)}</string>')
        xml = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n" + "\n".join(lines) + "\n</map>\n"
        self.sh(f"am force-stop {PACKAGE}")
        self.sh(f"run-as {PACKAGE} sh -c 'mkdir -p {PREFS_DIR}; cat > {PREFS}'", xml.encode())
        self.sh(f"ime enable {IME}; ime set {IME}; am start -W -n {PACKAGE}/com.iannox.kibo.SettingsActivity")
        if self.landscape not in self.field:
            self.field[self.landscape] = self._center(self._text_field(self._nodes(keyboard=False)[0]))
        for _ in range(3):
            self._wait("dumpsys window | grep mCurrentFocus", f"{PACKAGE}/")
            self.tap(self.field[self.landscape])
            if self._wait("dumpsys window InputMethod | grep mViewVisibility", "mViewVisibility=0x0"):
                break
        else:
            raise Failure(f"{self.scene}: the keyboard did not show")
        # Reading the screen takes two seconds, so the keys of a keyboard already seen are remembered.
        layout = self.landscape, tuple(sorted(prefs.items()))
        if layout in self.known_keys:
            self.keys = self.known_keys[layout]
            # The dictionaries load as the keyboard starts, and the words shown come from them.
            time.sleep(0.8)
        else:
            self.look("start")
            self.known_keys[layout] = self.keys

    def look(self, name):
        """Finds the keys by what a screen reader calls them. Keeps those names, and what was written."""
        app, keyboard = self._nodes()
        self.keys = {}
        names = []
        for node in keyboard:
            label = node["content-desc"] or node["text"]
            if label:
                self.keys.setdefault(label, self._center(node))
                names.append(" | ".join((label, node["text"], node["bounds"], node["selected"], node["long-clickable"])))
        self.texts[self.scene, f"{name}: keys"] = "\n".join(names)
        field = self._text_field(app)
        self.texts[self.scene, f"{name}: written"] = "" if field["text"] == field["hint"] else field["text"]

    def shot(self, name):
        """Keeps the keyboard's picture; a [patient] walk waits for it to stop changing."""
        picture = self._grab()
        for _ in range(15 if self.patient else 0):
            before, picture = picture, self._grab()
            if picture == before:
                break
        self.shots[self.scene, name] = picture[0], picture[1], zlib.compress(picture[2], 1)

    def tap(self, *spots):
        self.sh("; ".join("input tap {} {}".format(*self._at(spot)) for spot in spots))
        # A page of another height moves the window: a touch in that instant would land beside its key.
        time.sleep(0.2)

    def hold(self, spot, name, *then):
        """Pictures a finger held on [spot], after sliding it to each point of [then]."""
        points = [self._at(spot), *then]
        moves = "; ".join([f"input motionevent MOVE {x} {y}" for x, y in then] + ["sleep 0.2"])
        self.sh("input motionevent DOWN {} {}; sleep 0.6; ".format(*points[0]) + moves)
        self.shot(name)
        self.sh("input motionevent UP {} {}".format(*points[-1]))

    def swipe(self, start, end, ms):
        self.sh("input swipe {} {} {} {} {}; sleep 0.2".format(*self._at(start), *self._at(end), ms))

    def fingers(self, *steps):
        """Several fingers at once: (finger, spot), (finger, None) to lift it, or seconds to wait."""
        for step in steps:
            if isinstance(step, tuple):
                self.emulator.touch(step[0], step[1] and self._at(step[1]))
            else:
                time.sleep(step)

    def glide(self, word):
        points = [self._at(letter) for letter in word]
        path = [
            (0, (x + (to_x - x) * i // 6, y + (to_y - y) * i // 6))
            for (x, y), (to_x, to_y) in zip(points, points[1:]) for i in range(6)
        ]
        self.fingers(*path, (0, points[-1]), (0, None), 0.2)

    def above(self, spot, dy):
        x, y = self._at(spot)
        return x, y - dy

    def rotate(self, landscape):
        self.landscape = landscape
        self.sh(f"settings put system user_rotation {int(landscape)}")
        wanted = "ROTATION_90" if landscape else "ROTATION_0"
        if not self._wait("dumpsys window displays | grep -m1 mCurrentRotation", wanted):
            raise Failure("the emulator did not rotate")

    # How it reads the screen.

    def _wait(self, command, wanted):
        """Whether [command] says [wanted] within three seconds."""
        for _ in range(30):
            if wanted in self.sh(command):
                return True
            time.sleep(0.06)
        return False

    def _at(self, spot):
        if not isinstance(spot, str):
            return spot
        if spot not in self.keys:
            raise Failure(f"{self.scene}: no key called {spot!r} among {sorted(self.keys)}")
        return self.keys[spot]

    def _text_field(self, nodes):
        fields = [node for node in nodes if node["class"].endswith("EditText")]
        if not fields:
            raise Failure(f"{self.scene}: Kibo's settings did not open")
        # Under the search field, at the bottom of the screen.
        return fields[-1]

    @staticmethod
    def _center(node):
        left, top, right, bottom = map(int, re.findall(r"-?\d+", node["bounds"]))
        return (left + right) // 2, (top + bottom) // 2

    def _nodes(self, keyboard=True):
        """What is on screen: the nodes of Kibo's settings, then those of the keyboard."""
        for _ in range(4):
            dump = self.sh("rm -f /sdcard/kibo.xml; uiautomator dump --windows /sdcard/kibo.xml >/dev/null; cat /sdcard/kibo.xml")
            app, keys = [], []
            for window in dump.split("<window ")[1:]:
                into = keys if 'type="TYPE_INPUT_METHOD"' in window.split(">")[0] else app
                # A key's own ">" is not escaped, so the attributes tell where a node ends.
                for node in re.findall(r'<node ((?:[\w-]+="[^"]*"\s*)+)', window):
                    attributes = {key: html.unescape(value) for key, value in re.findall(r'([\w-]+)="([^"]*)"', node)}
                    if attributes.get("package") == PACKAGE:
                        into.append(attributes)
            # Now and then a dump comes without one of the windows.
            if app and (keys or not keyboard):
                return app, keys
        raise Failure(f"{self.scene}: the screen could not be read")

    def _grab(self):
        """(width, height, RGBA rows) of the keyboard's window, or (0, 0, b"") while it is hidden."""
        raw = self.emulator.run(
            "exec-out", "dumpsys window InputMethod | grep -E 'mViewVisibility|Frames:' | tr '\\n' ' '; echo; screencap"
        ).stdout
        state, _, image = raw.partition(b"\n")
        frame = re.search(rb" frame=\[(\d+),(\d+)\]\[(\d+),(\d+)\]", state)
        if not frame or b"mViewVisibility=0x0" not in state or len(image) < 16:
            return 0, 0, b""
        width, height = struct.unpack("<II", image[:8])
        rows = image[len(image) - width * height * 4:]
        top = int(frame[2])
        return width, height - top, rows[top * width * 4:]


# What each build is walked through.


def letters(walk):
    walk.open()
    walk.shot("start")
    walk.tap(*"helo")
    walk.shot("words")
    walk.hold("h", "preview")
    walk.hold("e", "accents")
    walk.hold("o", "accents-picked", walk.above("i", 60), walk.above("u", 60))
    walk.tap("Shift")
    walk.shot("shift")
    walk.tap("h", "Shift", "Shift")
    walk.shot("caps")
    walk.tap("x", "Shift", "Space")
    walk.look("end")


def pages(walk):
    walk.open()
    walk.tap("Symbols")
    walk.shot("symbols")
    walk.look("symbols")
    walk.tap("More symbols")
    walk.shot("more-symbols")
    walk.look("more-symbols")
    walk.tap("Letters")
    # The key to the symbols sits where the one to the letters was.
    walk.hold("Letters", "numpad-held")
    walk.tap(walk.above("Letters", 300))
    walk.look("numpad")
    walk.tap("Letters")
    walk.shot("back")


def gestures(walk):
    walk.open()
    # Each thumb lands before the other lifts, as in fast typing.
    walk.fingers((0, "c"), (1, "i"), (0, None), (0, "a"), (1, None), (1, "o"), (0, None), (0, "Space"), (1, None), (0, None))
    # An accent held open is written when the other thumb takes over.
    walk.fingers((0, "e"), 0.7, (1, "Space"), (0, None), (1, None))
    walk.swipe("q", walk.above("q", 170), 120)
    walk.tap("Space")
    walk.glide("hello")
    walk.shot("glided")
    walk.look("typed")
    walk.sh("input swipe {0} {1} {0} {1} 2500; sleep 0.2".format(*walk._at("Delete")))
    walk.shot("deleted")
    walk.tap("a", "b")
    walk.swipe("Space", "Symbols", 300)
    walk.tap("z")
    walk.look("cursor-moved")


def amoled(walk):
    walk.open(
        theme_mode=AMOLED, key_borders=True, key_hints=True, number_row=True, toolbar_multi_row=True,
        emoji_key_placement=2, key_corner_radius_dp=16, key_gap_dp=10, key_label_scale_pct=120,
    )
    walk.shot("start")
    walk.tap("Shift")
    walk.shot("shift")
    walk.tap("Emoji")
    walk.shot("emoji")


def shared_row(walk):
    walk.open(theme_mode=LIGHT, toolbar_shared_row=True)
    walk.shot("tools")
    walk.tap("Clipboard history")
    walk.shot("clipboard")
    walk.tap("Clipboard history")
    walk.tap(*"helo")
    walk.shot("words")
    walk.look("words")
    walk.tap("Show tools")
    walk.shot("tools-over-words")
    walk.tap("i")
    walk.shot("words-back")


def one_handed(walk):
    walk.open(theme_mode=DARK, one_handed=True, key_borders=True)
    walk.shot("start")
    walk.tap("One-handed mode")
    walk.shot("full-width")


def landscape(walk):
    walk.rotate(True)
    try:
        walk.open(theme_mode=LIGHT)
        walk.shot("split")
    finally:
        walk.rotate(False)


SCENES = {
    scene.__name__.replace("_", "-"): scene
    for scene in (letters, pages, gestures, amoled, shared_row, one_handed, landscape)
}


# Which builds, and how they differ.


def released_apk():
    """The last release's debug build, kept so that it is downloaded once."""
    remote = subprocess.run(["git", "remote", "get-url", "origin"], cwd=ROOT, capture_output=True, text=True).stdout
    repo = re.search(r"github\.com[:/](.+?)(?:\.git)?\s*$", remote)
    if not repo:
        raise Failure("origin is not on GitHub: name the older build with --old")
    try:
        with urllib.request.urlopen(f"https://github.com/{repo[1]}/releases/latest", timeout=30) as page:
            tag = page.url.rsplit("/", 1)[1]
        apk = OUT / f"{tag}.apk"
        if not apk.is_file():
            print(f"downloading {tag}")
            with urllib.request.urlopen(f"https://github.com/{repo[1]}/releases/download/{tag}/app-debug.apk", timeout=120) as file:
                content = file.read()
            write_whole(apk, content)
    except OSError as error:
        raise Failure(f"the last release could not be downloaded ({error}): name an older build with --old") from error
    return apk


def write_whole(path, content):
    """Leaves no half-written file for the next run to trust."""
    unfinished = path.with_suffix(".part")
    unfinished.write_bytes(content)
    unfinished.replace(path)


def build():
    print("building the working tree")
    gradlew = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    done = subprocess.run([str(gradlew), "assembleDebug", "-q", "--console=plain"], cwd=ROOT)
    if done.returncode:
        raise Failure("the build failed")
    return BUILT_APK


def png(path, width, rows):
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    header = struct.pack(">IIBBBBB", width, len(rows), 8, 6, 0, 0, 0)
    pixels = zlib.compress(b"".join(b"\0" + row for row in rows), 6)
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", pixels) + chunk(b"IEND", b""))


def picture_difference(name, old, new):
    """What changed between two pictures, or None. Leaves them side by side, the changed part in red."""
    if old == new:
        return None
    old, new = ((*picture[:2], zlib.decompress(picture[2])) for picture in (old, new))
    width = max(old[0], new[0])
    height = max(old[1], new[1])
    red, blank = b"\xff\x00\x00\xff", b"\x80\x80\x80\xff"

    def row(picture, y):
        # Lined up at the bottom, where the keys are: a keyboard one row taller differs only there.
        at = y - (height - picture[1])
        line = picture[2][at * picture[0] * 4:(at + 1) * picture[0] * 4] if at >= 0 else b""
        return line + blank * (width - len(line) // 4)

    rows, changed = [], []
    for y in range(height):
        a, b = row(old, y), row(new, y)
        marks = blank * width
        if a != b:
            columns = [x for x in range(width) if a[x * 4:x * 4 + 4] != b[x * 4:x * 4 + 4]]
            changed.append((y, columns[0], columns[-1], len(columns)))
            line = bytearray(marks)
            for x in columns:
                line[x * 4:x * 4 + 4] = red
            marks = bytes(line)
        rows.append(a + b + marks)
    path = OUT / f"{name}.png"
    png(path, width * 3, rows)
    left, right = min(c[1] for c in changed), max(c[2] for c in changed)
    pixels = sum(c[3] for c in changed)
    return f"{pixels} pixels, rows {changed[0][0]}-{changed[-1][0]}, columns {left}-{right}: {path}"


def text_difference(old, new):
    if old == new:
        return None
    before, after = old.split("\n"), new.split("\n")
    gone = [f"      - {line}" for line in before if line not in after]
    come = [f"      + {line}" for line in after if line not in before]
    return "\n" + "\n".join(gone + come or ["      the same lines in another order"])


def walk_through(emulator, apk, scenes, patient=False):
    """(pictures, texts) of the build in [apk]."""
    started = time.time()
    version = emulator.install(apk)
    walk = Walk(emulator, patient)
    for walk.scene in scenes:
        emulator.sh("logcat -b crash -c")
        SCENES[walk.scene](walk)
        crash = emulator.sh("logcat -b crash -d")
        walk.texts[walk.scene, "crash"] = crash if PACKAGE in crash else ""
    print(f"{version}: {len(walk.shots)} pictures and {len(walk.texts)} texts in {time.time() - started:.0f} s")
    return walk.shots, walk.texts


def walk_through_once(emulator, apk, scenes):
    """The same, or what an earlier run saw of this very build, walked the same way on this device."""
    device = emulator.sh("getprop ro.build.fingerprint; wm size; wm density").encode()
    digest = hashlib.sha256(device + Path(__file__).read_bytes() + Path(apk).read_bytes()).digest()
    kept = OUT / "older-build.pickle"
    known, seen = pickle.loads(kept.read_bytes()) if kept.is_file() else (None, None)
    if known != digest:
        seen = {}, {}
    missing = [scene for scene in scenes if (scene, "crash") not in seen[1]]
    if missing:
        for part, new in zip(seen, walk_through(emulator, apk, missing)):
            part.update(new)
        write_whole(kept, pickle.dumps((digest, seen)))
    return tuple({key: value for key, value in part.items() if key[0] in scenes} for part in seen)


def differing(old, new):
    """The scene and name of each picture and text that is not the same in both."""
    return [key for before, after in zip(old, new) for key in before if before[key] != after[key]]


def compare(emulator, old_apk, new_apk, scenes):
    old = walk_through_once(emulator, old_apk, scenes)
    new = walk_through(emulator, new_apk, scenes)
    count = len(old[0]) + len(old[1])
    found = differing(old, new)
    if found:
        again = [scene for scene in scenes if any(key[0] == scene for key in found)]
        print(f"{len(found)} differ: a second look at {', '.join(again)}")
        old = walk_through(emulator, old_apk, again, patient=True)
        new = walk_through(emulator, new_apk, again, patient=True)
        found = differing(old, new)
    for scene, name in found:
        key = scene, name
        if key in old[0]:
            print(f"  {scene}, {name}: {picture_difference(f'{scene}-{name}', old[0][key], new[0][key])}")
        else:
            print(f"  {scene}, {name}: {text_difference(old[1][key], new[1][key])}")
    print(f"{count - len(found)} the same, {len(found)} different")
    return 1 if found else 0


def with_borrowed(emulator, work):
    """Runs [work] with the emulator set up for it, then gives back its settings and its keyboard.

    A Kibo that was already there keeps its own settings, but stays at the last build compared.
    """
    sh = emulator.sh
    kept = {setting: sh("settings get {} {}".format(*setting)).strip() for setting in SETTINGS}
    # Not through `ime`: it would leave Kibo on the list of keyboards.
    for name in ("enabled_input_methods", "default_input_method"):
        kept["secure", name] = sh(f"settings get secure {name}").strip()
    had_kibo = PACKAGE in sh(f"pm list packages {PACKAGE}")
    kept_prefs = emulator.run("exec-out", f"run-as {PACKAGE} cat {PREFS}").stdout if had_kibo else b""
    try:
        for (space, name), value in SETTINGS.items():
            sh(f"settings put {space} {name} {value}")
        return work()
    finally:
        if had_kibo:
            sh(f"am force-stop {PACKAGE}")
            if kept_prefs.startswith(b"<?xml"):
                sh(f"run-as {PACKAGE} sh -c 'cat > {PREFS}'", kept_prefs)
            else:
                sh(f"run-as {PACKAGE} rm -f {PREFS}")
        else:
            emulator.run("uninstall", PACKAGE)
        for (space, name), value in kept.items():
            sh(f"settings delete {space} {name}" if value == "null" else f"settings put {space} {name} '{value}'")
        sh("rm -f /sdcard/kibo.xml")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--old", type=Path, help="debug APK to compare with (default: the last release's)")
    parser.add_argument("--new", type=Path, help="debug APK to check (default: built from the working tree)")
    parser.add_argument("--only", nargs="+", choices=SCENES, default=list(SCENES), metavar="SCENE", help=", ".join(SCENES))
    options = parser.parse_args()
    if hasattr(sys.stdout, "reconfigure"):
        # Key names hold characters the Windows console's own encoding lacks.
        sys.stdout.reconfigure(encoding="utf-8", errors="replace", line_buffering=True)
    emulator = None
    try:
        OUT.mkdir(parents=True, exist_ok=True)
        for picture in OUT.glob("*.png"):
            picture.unlink()
        for apk in filter(None, (options.old, options.new)):
            if not apk.is_file():
                raise Failure(f"{apk} does not exist")
        old = options.old or released_apk()
        # Copied: a build while the comparison runs would replace the file.
        new = shutil.copy(options.new or build(), OUT / "new.apk")
        emulator = Emulator()
        emulator.connect()
        return with_borrowed(emulator, lambda: compare(emulator, old, new, options.only))
    except Failure as failure:
        print(f"could not compare: {failure}")
        return 2
    except Exception:
        # Python's own exit code for this is 1, which here means a difference.
        traceback.print_exc()
        return 2
    finally:
        if emulator:
            emulator.stop()


if __name__ == "__main__":
    sys.exit(main())
