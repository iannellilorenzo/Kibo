"""Walks two builds of Kibo through the same screens on an emulator and shows what looks different.

    python tools/compare_screens.py

compares the working tree with the last release: it builds the first and downloads the second.
Only the keyboard's own window counts, so the app above it, its cursor and its version do not.
What the keys wrote and what a screen reader gets are compared too. Exit code: 0 when all is the
same, 1 when something differs (pictures in build/screens), 2 when the comparison could not run.
What differs is looked at again, up to twice and more slowly: it only counts if the two builds never
showed the same, as some things, like the third word a swipe offers, vary from one run to the next.
What the older build showed is kept in build/screens, so from the second run on only the newer one is walked through.

It only ever talks to an emulator: Kibo's settings there are replaced, then put back.
"""

import argparse
import functools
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

# A login and the password manager that fills it: see tools/form_app.
FORM = "com.iannox.kibo.form"
FORM_APP = ROOT / "tools" / "form_app"

# Every scene starts from these, so nothing depends on a first run. The emulator types in English.
BASE_PREFS = {"app_language": 1, "active_language_code": "EN", "shared_row_tip_shown": True,
              # Chosen before there was a button for the others: every tool that used to start on stays.
              "toolbar_items_v1": "emoji:1"}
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

    def touch(self, *steps):
        """Puts a finger on a spot, moves it there, or lifts it (None), for each (finger, spot).

        All at once: `input` only has one finger, and is slower than a hurried hand.
        """
        # The numbers of the kernel's multi-touch events: slot, tracking id, pressure, x and y.
        events = []
        for finger, spot in steps:
            events.append((47, finger))
            if spot is None:
                self.touching.discard(finger)
                events.append((57, -1))
            else:
                if finger not in self.touching:
                    self.touching.add(finger)
                    events += [(57, finger + 1), (58, 1024)]
                events += [(53, spot[0] * 32767 // self.width), (54, spot[1] * 32767 // self.height)]
            events.append(None)
        self.run("emu", "event", "send", *(f"3:{event[0]}:{event[1]}" if event else "0:0:0" for event in events))


# The button of the field to try Kibo in, in the languages of its settings.
TRY_KIBO = "Try Kibo", "Prova Kibo"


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
        self.last_screen = None

    # What a scene is made of.

    def launch(self, **prefs):
        """Opens Kibo's settings with these preferences."""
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
        self.sh(f"ime enable {IME}; ime set {IME}")
        self.start_settings()

    def start_settings(self):
        # After keys from a keyboard Android highlights what has the focus; a touch, here on the status bar, ends that.
        self.sh(f"input tap {self.emulator.width // 2} 5; am start -W -n {PACKAGE}/com.iannox.kibo.SettingsActivity")

    def open(self, **prefs):
        """Shows the keyboard with these preferences, under a text field, and finds its keys."""
        self.launch(**prefs)
        if self.landscape not in self.field:
            app = self._nodes(keyboard=False)[0]
            # A button opens the field; up to 0.105.0 it was always there.
            button = next((node for node in app if node["content-desc"] in TRY_KIBO), None)
            self.field[self.landscape] = self._center((button or self._text_field(app))["bounds"])
        for _ in range(3):
            self._wait("dumpsys window | grep mCurrentFocus", f"{PACKAGE}/")
            self.tap(self.field[self.landscape])
            # Not the window's own visibility: for a moment that still is the one of the build just closed.
            if self._wait("dumpsys window | grep 'type=ime frame'", "visible=true"):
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

    def open_form(self, field="username", **prefs):
        """Shows the keyboard with these preferences under a field of tools/form_app."""
        self.launch(**prefs)
        self.sh(f"am force-stop {FORM}; am start -W -n {FORM}/.FormActivity")
        self.tap(self._center(self.form()[field]["bounds"]))
        if not self._wait("dumpsys window | grep 'type=ime frame'", "visible=true"):
            raise Failure(f"{self.scene}: the keyboard did not show")
        # The offers go through three other processes before the keyboard has them.
        time.sleep(1.5)

    def form(self):
        """The fields of tools/form_app, by name."""
        app, _ = self._nodes(keyboard=False)
        return {
            node["content-desc"]: node
            for node in app
            if node["class"].endswith("EditText") and node["package"] == FORM
        }

    def find(self):
        """Finds the keys, and keeps nothing for the comparison: (the app's nodes, a line for each key)."""
        app, keyboard = self._nodes()
        self.keys = {}
        names = []
        for node in keyboard:
            label = node["content-desc"] or node["text"]
            if label:
                self.keys.setdefault(label, self._center(node["bounds"]))
                names.append(" | ".join((label, node["text"], node["bounds"], node["selected"], node["long-clickable"])))
        return app, names

    def open_empty_clipboard(self):
        """What the emulator's clipboard held, and how long ago it was copied, is no part of a comparison."""
        self.tap("Clipboard history")
        self.find()
        self.tap("Clear")

    def look(self, name):
        """Finds the keys by what a screen reader calls them. Keeps those names, and what was written."""
        app, names = self.find()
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

    def screen(self, name, hide=None):
        """Keeps the picture of the screen below the status bar, and says whether it is a new one.

        [hide] is the bounds of something to leave out.
        """
        picture = self._grab_page(hide)
        for _ in range(15 if self.patient else 0):
            before, picture = picture, self._grab_page(hide)
            if picture == before:
                break
        last, self.last_screen = self.last_screen, picture
        if picture == last:
            return False
        self.shots[self.scene, name] = picture[0], picture[1], zlib.compress(picture[2], 1)
        return True

    def scroll(self):
        """Half a screen down, with a mouse's wheel: a finger does not always leave the page at the same spot."""
        x, y = self._mouse()
        self.sh(f"input mouse scroll {x} {y} --axis VSCROLL,-6; sleep 0.2")

    def _mouse(self):
        # In the empty margin, where nothing lights up under the pointer.
        return 2, self.emulator.height // 2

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
                self.emulator.touch((step[0], step[1] and self._at(step[1])))
            else:
                time.sleep(step)

    def burst(self, *spots):
        """Taps that all reach the keyboard before it has dealt with the first."""
        self.emulator.touch(*(step for spot in spots for step in ((0, self._at(spot)), (0, None))))
        time.sleep(0.4)

    def glide(self, word):
        """[word] has to be one that comes with Kibo: another writes nothing."""
        points = [self._at(letter) for letter in word]
        path = [
            (0, (x + (to_x - x) * i // 6, y + (to_y - y) * i // 6))
            for (x, y), (to_x, to_y) in zip(points, points[1:]) for i in range(6)
        ]
        # Its trail takes a while to fade, and would show in the next picture.
        self.fingers(*path, (0, points[-1]), (0, None), 0.7)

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

    def labels(self):
        """What Kibo's settings show, by what a screen reader calls it: where each is."""
        nodes = self._nodes(keyboard=False)[0]
        return {node["content-desc"] or node["text"]: node["bounds"] for node in nodes if node["content-desc"] or node["text"]}

    @staticmethod
    def _corners(bounds):
        return tuple(map(int, re.findall(r"-?\d+", bounds)))

    @staticmethod
    def _center(bounds):
        left, top, right, bottom = Walk._corners(bounds)
        return (left + right) // 2, (top + bottom) // 2

    def _nodes(self, keyboard=True):
        """What is on screen: the nodes of Kibo's settings or of the login, then those of the keyboard."""
        for tried in range(8):
            time.sleep(0.5 if tried else 0)
            dump = self.sh("rm -f /sdcard/kibo.xml; uiautomator dump --windows /sdcard/kibo.xml 2>&1; cat /sdcard/kibo.xml 2>&1")
            app, keys = [], []
            for window in dump.split("<window ")[1:]:
                into = keys if 'type="TYPE_INPUT_METHOD"' in window.split(">")[0] else app
                # A key's own ">" is not escaped, so the attributes tell where a node ends. A value with
                # quotes in it comes between apostrophes.
                for node in re.findall(r"""<node ((?:[\w-]+=(?:"[^"]*"|'[^']*')\s*)+)""", window):
                    attributes = {
                        key: html.unescape(value[1:-1]) for key, value in re.findall(r"""([\w-]+)=("[^"]*"|'[^']*')""", node)
                    }
                    if attributes.get("package") in (PACKAGE, FORM):
                        into.append(attributes)
            # Now and then a dump comes without one of the windows.
            if app and (keys or not keyboard):
                return app, keys
        raise Failure(f"{self.scene}: the screen could not be read: {dump[:300]!r}")

    def _grab_page(self, hide):
        width, height, pixels = self._grab(whole=True)
        pixels = bytearray(pixels)
        above = self.emulator.height - height
        x, y = self._mouse()
        # The scroll bar at the edge and the mouse's pointer come and go in their own time.
        blanks = [(width - 16, 0, width, height), (0, y - above - 48, x + 46, y - above + 96)]
        if hide:
            left, top, right, bottom = self._corners(hide)
            blanks.append((left, top - above, right, bottom - above))
        for left, top, right, bottom in blanks:
            for y in range(top, bottom):
                pixels[(y * width + left) * 4:(y * width + right) * 4] = bytes((right - left) * 4)
        return width, height, bytes(pixels)

    def _grab(self, whole=False):
        """(width, height, RGBA rows) of the keyboard's window, or (0, 0, b"") while it is hidden."""
        window = "StatusBar" if whole else "InputMethod"
        raw = self.emulator.run(
            "exec-out", f"dumpsys window {window} | grep -E 'mViewVisibility|Frames:' | tr '\\n' ' '; echo; screencap"
        ).stdout
        state, _, image = raw.partition(b"\n")
        frame = re.search(rb" frame=\[(\d+),(\d+)\]\[(\d+),(\d+)\]", state)
        if not frame or b"mViewVisibility=0x0" not in state or len(image) < 16:
            return 0, 0, b""
        width, height = struct.unpack("<II", image[:8])
        rows = image[len(image) - width * height * 4:]
        # The status bar tells the time: what is below it is the same at every run.
        top = int(frame[4] if whole else frame[2])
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
    walk.glide("people")
    walk.shot("glided")
    walk.look("typed")
    walk.sh("input swipe {0} {1} {0} {1} 2500; sleep 0.2".format(*walk._at("Delete")))
    walk.shot("deleted")
    walk.tap("a", "b")
    walk.swipe("Space", "Symbols", 300)
    walk.tap("z")
    walk.look("cursor-moved")
    # A tool touched over a held letter acts after it: the y goes before the x.
    walk.fingers((0, "x"), (1, "Move cursor left"), (0, None), (1, None))
    walk.tap("y")
    walk.look("tool-over-a-letter")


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
    walk.open_empty_clipboard()
    walk.shot("clipboard")
    walk.tap("Clipboard history")
    walk.find()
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


def writing(walk):
    """What Kibo writes by itself, and how it is taken back."""
    walk.open()
    middle_word = walk.above("t", 247)
    walk.tap(*"teh", "Space")
    walk.look("corrected")
    walk.tap("Delete")
    walk.shot("undone")
    walk.look("undone")
    walk.tap("Space", *"wrld")
    walk.shot("suggested")
    walk.tap(middle_word)
    walk.shot("next-words")
    # The space after a picked word gives way to punctuation, and two spaces make a period.
    walk.tap(".", *"ok", "Space", "Space")
    walk.look("punctuated")
    walk.glide("the")
    walk.glide("people")
    walk.look("glided")
    walk.tap(middle_word)
    walk.look("other-reading")
    walk.tap("Delete")
    walk.look("glide-deleted")
    walk.shot("end")


def emoji(walk):
    walk.open()
    walk.tap("Emoji")
    walk.look("panel")
    walk.shot("panel")
    walk.tap("Food & drink")
    walk.shot("food")
    walk.look("food")
    walk.tap("Search emoji")
    walk.look("search")
    walk.tap(*"cat")
    walk.shot("results")
    walk.look("results")


def clipboard(walk):
    walk.open(toolbar_multi_row=True)
    walk.open_empty_clipboard()
    walk.look("empty")
    walk.shot("empty")
    walk.tap("Clipboard history")
    walk.look("back")
    walk.tap("h", "i", "Select all", "Copy", "Clipboard history")
    walk.look("copied")
    walk.shot("copied")
    walk.hold("hi", "held")
    walk.look("held")
    walk.tap("Pin")
    walk.shot("pinned")
    walk.tap("hi")
    walk.look("pasted")


def copied(walk):
    """A text just copied, in the suggestion bar, and Shift on selected text."""
    walk.open(toolbar_multi_row=True)
    walk.open_empty_clipboard()
    walk.tap("Clipboard history")
    walk.find()
    walk.tap(*"hi", "Select all", "Shift")
    walk.look("title case")
    walk.tap("Shift", "Copy")
    walk.look("offered")
    walk.shot("offered")
    walk.tap("Delete")
    walk.find()
    walk.tap("o" if "o" in walk.keys else "O")
    walk.shot("typed on")
    walk.tap("Select all")
    walk.tap("Copy")
    walk.find()
    offer = next((key for key in walk.keys if key.startswith("Paste ")), None)
    walk.tap("Delete", *filter(None, [offer]))
    walk.look("pasted")
    for name, theme in (("amoled", AMOLED), ("dark in one row", DARK)):
        walk.open(theme_mode=theme, toolbar_shared_row=theme == DARK)
        walk.shot(name)
    # Or the scene that comes next would be offered it too.
    walk.open(toolbar_multi_row=True)
    walk.open_empty_clipboard()


def incognito(walk):
    walk.open(toolbar_multi_row=True, incognito=True)
    walk.open_empty_clipboard()
    walk.tap("Clipboard history")
    walk.find()
    walk.tap(*"hi", "Select all", "Copy")
    walk.shot("on")
    walk.tap("Clipboard history")
    walk.look("copied")
    walk.shot("copied")
    walk.tap("Clipboard history")
    walk.find()
    # Not kept, and still there to paste.
    walk.tap("o", "Paste")
    walk.look("pasted")


def autofill(walk):
    """What a password manager offers, in the suggestion bar."""
    kept = walk.sh("settings get secure autofill_service").strip()
    walk.emulator.install(form_apk())
    try:
        walk.sh(f"settings put secure autofill_service {FORM}/.FormFiller")
        walk.open_form(theme_mode=LIGHT)
        walk.find()
        # Another app draws the offers, so no screen reader dump tells where they are.
        in_bar = walk.above("Emoji", 107)
        walk.shot("offers")
        walk.swipe((walk.emulator.width - 200, in_bar[1]), (100, in_bar[1]), 300)
        walk.shot("scrolled")
        walk.tap("h", "e")
        walk.shot("typed on")
        walk.tap("Delete", "Delete")
        time.sleep(1)
        walk.shot("erased")
        walk.tap(in_bar)
        time.sleep(0.5)
        walk.texts[walk.scene, "form"] = "\n".join(f"{name}: {node['text']}" for name, node in walk.form().items())
        walk.shot("filled")
        for name, prefs in (
            ("amoled", {"theme_mode": AMOLED}),
            ("dark in one row", {"theme_mode": DARK, "toolbar_shared_row": True}),
            ("switched off", {"theme_mode": LIGHT, "inline_autofill": False}),
            ("incognito there", {"theme_mode": LIGHT, "inline_autofill": False, "incognito_apps": FORM}),
        ):
            walk.open_form(**prefs)
            walk.shot(name)
    finally:
        walk.sh("settings delete secure autofill_service" if kept in ("null", "") else f"settings put secure autofill_service {kept}")
        walk.emulator.run("uninstall", FORM)


def quick(walk):
    """Taps that overlap, or come before what the last one did is on screen."""
    walk.open(toolbar_multi_row=True)
    letters = walk.keys
    walk.tap("Symbols")
    walk.find()
    five, back = walk.keys["5"], walk.keys["Letters"]
    walk.tap("Letters")
    walk.keys = letters
    walk.burst("Symbols", five)
    walk.burst(back, "x")
    walk.fingers((0, "Symbols"), (1, five), (0, None), (1, None), 0.4)
    walk.burst(back, "y")
    walk.look("pages")
    walk.keys = letters
    walk.burst("Select all", "Delete", "z")
    walk.look("tool-then-keys")
    walk.keys = letters
    walk.burst("Select all", "Delete")
    walk.tap(*"hel")
    walk.find()
    word = next((key for key in ("help", "hello", "held", "hell") if key in walk.keys), None)
    if word:
        walk.fingers((0, "Space"), (1, word), (0, None), (1, None), 0.4)
    walk.look("word-over-a-held-space")


def restarting(walk):
    """Typing in a field that its app starts over at every letter."""
    walk.emulator.install(form_apk())
    try:
        walk.open_form("restarting", toolbar_multi_row=True)
        walk.find()
        for finger, letter in enumerate("domani"):
            walk.emulator.touch((finger % 2, walk.keys[letter]), *([((finger + 1) % 2, None)] if finger else []))
        walk.fingers((1, None), 0.4)
        walk.tap("Space", "Symbols")
        walk.find()
        walk.tap("5", "5")
        walk.look("symbols")
        walk.texts[walk.scene, "field"] = walk.form()["restarting"]["text"]
        walk.find()
        walk.tap("Undo")
        walk.texts[walk.scene, "undone"] = walk.form()["restarting"]["text"]
    finally:
        walk.emulator.run("uninstall", FORM)


def originals(walk):
    """The word typed before a correction, offered back where a tap opens the keyboard again."""
    walk.emulator.install(form_apk())
    try:
        walk.open_form(toolbar_multi_row=True)
        walk.find()
        walk.tap(*"teh", "Space", *"cat", "Space")
        time.sleep(0.4)
        walk.sh("input keyevent BACK")
        walk._wait("dumpsys window | grep 'type=ime frame'", "visible=false")
        # Gone for the window manager, it still slides away: a tap in that time may not bring it back.
        time.sleep(0.6)
        left, top, _, bottom = map(int, re.findall(r"\d+", walk.form()["username"]["bounds"]))
        # Beside the first letter, where the field's padding ends.
        walk.tap((left + 45, (top + bottom) // 2))
        walk._wait("dumpsys window | grep 'type=ime frame'", "visible=true")
        time.sleep(0.6)
        walk.look("offered")
        walk.find()
        if "Restore teh" in walk.keys:
            walk.tap("Restore teh")
        walk.texts[walk.scene, "field"] = walk.form()["username"]["text"]
        walk.open_form("untold", toolbar_multi_row=True)
        walk.find()
        walk.tap(*"teh", "Space", *"cat", "Space")
        time.sleep(0.4)
        walk.sh("input keyevent MOVE_HOME DPAD_RIGHT")
        time.sleep(0.6)
        walk.look("offered-with-the-cursor-untold")
    finally:
        walk.emulator.run("uninstall", FORM)


VERSION = re.compile(r"v\d")


def settings(walk):
    """Every page from top to bottom, a page's menu, the search, and what a first run shows."""
    walk.launch(theme_mode=LIGHT)
    done = set()
    badge = None
    for part in ("top", "bottom"):
        labels = walk.labels()
        # The two builds need not be of the same version.
        version = next((bounds for label, bounds in labels.items() if VERSION.match(label)), None)
        badge = badge or version
        walk.screen(f"home-{part}", hide=version)
        for label, bounds in labels.items():
            page, summary, _ = label.partition(": ")
            if not summary or page in done:
                continue
            done.add(page)
            walk.tap(walk._center(bounds))
            for screen in range(1, 10):
                if not walk.screen(f"{page}-{screen}"):
                    break
                walk.scroll()
            walk.sh("input keyevent BACK; sleep 0.2")
        walk.scroll()
    walk.texts[walk.scene, "pages"] = "\n".join(sorted(done))

    walk.launch(theme_mode=LIGHT)
    labels = walk.labels()
    walk.tap(walk._center(next(bounds for label, bounds in labels.items() if label.startswith("Appearance"))))
    walk.tap(walk._center(walk.labels()["Appearance & Theme options"]))
    walk.screen("menu")
    walk.sh("input keyevent BACK; sleep 0.2; input keyevent BACK; sleep 0.2")
    walk.tap(walk._center(labels["Search settings"]))
    walk.sh("input text undo; sleep 0.3")
    walk.texts[walk.scene, "found"] = "\n".join(label for label in walk.labels() if not VERSION.match(label))

    walk.sh(f"am force-stop {PACKAGE}; ime disable {IME}")
    walk.start_settings()
    walk.sh("sleep 0.5")
    walk.screen("first-run", hide=badge)


SCENES = {
    scene.__name__.replace("_", "-"): scene
    for scene in (
        letters, pages, gestures, writing, amoled, shared_row, one_handed, landscape, emoji, clipboard, copied, incognito, autofill,
        quick, restarting, originals, settings
    )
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


def gradle(*args):
    gradlew = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    # The project of tools/form_app has no local.properties to find the SDK with.
    sdk = Path(sdk_tool("platform-tools", "adb")).parent.parent
    done = subprocess.run(
        [str(gradlew), *args, "assembleDebug", "-q", "--console=plain"], cwd=ROOT, env={**os.environ, "ANDROID_HOME": str(sdk)}
    )
    if done.returncode:
        raise Failure("the build failed")


def build():
    print("building the working tree")
    gradle()
    return BUILT_APK


@functools.cache
def form_apk():
    print("building tools/form_app")
    gradle("-p", str(FORM_APP))
    return ROOT / "build" / "form_app" / "outputs" / "apk" / "debug" / "form_app-debug.apk"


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


def differing(looks):
    """The scene and name of each picture and text that was not the same in both builds at any look."""
    def seen(key, builds):
        return [part[key] for build in builds for part in build if key in part]

    olds, news = zip(*looks)
    keys = dict.fromkeys(key for build in olds + news for part in build for key in part)
    return [key for key in keys if not any(before in seen(key, news) for before in seen(key, olds))]


def compare(emulator, old_apk, new_apk, scenes):
    old = walk_through_once(emulator, old_apk, scenes)
    new = walk_through(emulator, new_apk, scenes)
    count = len(old[0]) + len(old[1])
    looks = [(old, new)]
    found = differing(looks)
    for look in ("second", "third"):
        if not found:
            break
        again = [scene for scene in scenes if any(key[0] == scene for key in found)]
        names = ", ".join(f"{scene} {name}" for scene, name in found)
        print(f"{len(found)} differ, so a {look} look: {names}")
        old = walk_through(emulator, old_apk, again, patient=True)
        new = walk_through(emulator, new_apk, again, patient=True)
        looks.append((old, new))
        found = differing(looks)
    for scene, name in found:
        key = scene, name
        before, after = ({**pictures, **texts}.get(key) for pictures, texts in (old, new))
        if before is None or after is None:
            what = f"only in the {'newer' if before is None else 'older'} build"
        elif isinstance(before, str):
            what = text_difference(before, after)
        else:
            what = picture_difference(f"{scene}-{name}", before, after)
        print(f"  {scene}, {name}: {what}")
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
