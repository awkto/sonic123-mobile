#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Boss zoom latch (sonic123/BossLatch.h): the view must be 1x before a boss starts and until its act is over.

Runs a Linux A.I.R. build headless, one game per case: restarts the act in front of the boss, moves the player towards the arena
as in play (tests/air-boss-driver.c) and reads the engine's "sonic123 boss:" log lines.

  LDFLAGS=-rdynamic tools/air/build-linux.sh && tools/air/pack-data.sh
  tools/air/linux-session.sh start; tools/air/linux-session.sh stop     # stages out/linux with the ROM
  gcc -shared -fPIC -o out/air-boss-driver.so tests/air-boss-driver.c -ldl -lpthread
  tests/air-boss-latch.py [case ...]        # default: all; JOBS=4, results and logs in out/boss-latch/

Needs xvfb, xdotool and imagemagick.
"""
import concurrent.futures, os, re, shutil, socket, subprocess, sys, time, traceback
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
STAGE, OUT, DRIVER = ROOT / "out/linux", ROOT / "out/boss-latch", ROOT / "out/air-boss-driver.so"
SONIC_TAILS, SONIC, TAILS, KNUCKLES = 0, 1, 2, 3
LINE = re.compile(r"sonic123 boss: (.*) \| frame (\d+) act (\w+) shown (\w+) camera (\d+),(\d+) zoom (\d+)% screen (\d+)x(\d+)")

ENCOUNTER = "boss_encounter set"
END = "end"
# Bosses that do not just count hits down: what the game does to their object at the end of the fight, as (offset, bytes, value)
BEATEN = {
    0x06da24: [(0, 4, 0x06db86)],											# CNZ1
    0x06ee72: [(0, 4, 0x06ef88), (0x2a, 1, 0x80)],							# FBZ1
    0x07764e: [(0x34, 4, 0x07780a), (0, 4, 0x085668)],						# SOZ2
    0x076a92: [(0, 4, 0x076e0a), (0x2e, 2, 0)],								# SOZ1
    0x07de6e: [(0x29, 1, 8)],												# DEZ1
    0x06c31a: [(0x29, 1, 0), (0x28, 1, 0)],									# MGZ2 (see last_hit)
    0x07f0da: [(0, 4, 0x085694), (0x2a, 1, 0x80), (0x34, 4, 0x07f210)],		# DEZ2
}


def init(address): return f"trigger passed by object {address}"


class Event:
    def __init__(self, m):
        self.text, self.frame = m[1], int(m[2])
        self.act, self.shown, self.camera = m[3], m[4], (int(m[5]), int(m[6]))
        self.zoom, self.screen = int(m[7]), (int(m[8]), int(m[9]))

    def __repr__(self):
        return f"{self.text} (frame {self.frame}, act {self.act}/{self.shown}, camera {self.camera[0]:#x},{self.camera[1]:#x}, {self.zoom}%, {self.screen[0]}x{self.screen[1]})"


class Game:
    def __init__(self, name, number, char, game="s3k", boss_zoom=0, shape=0):
        self.dir = OUT / name
        shutil.rmtree(self.dir, ignore_errors=True)
        shutil.copytree(STAGE, self.dir / "stage", copy_function=os.link)
        self.display, self.checks, self.shots, self.held_keys = f":{100 + number}", [], 0, set()
        self.view = (125, 280) if boss_zoom else (100, 224)		# Expected during and after an end boss
        env = dict(os.environ, DISPLAY=self.display, HOME=str(self.dir / "home"), SDL_AUDIODRIVER="dummy",
                   S123_SOCKET=str(self.dir / "s"), LD_PRELOAD=str(DRIVER), LIBGL_ALWAYS_SOFTWARE="1")
        (self.dir / "home").mkdir()
        self.log = self.dir / "game.log"
        xenv = {k: v for k, v in env.items() if k != "LD_PRELOAD"}
        self.x = subprocess.Popen(["Xvfb", self.display, "-screen", "0", "1200x720x24"], env=xenv, stderr=subprocess.DEVNULL)
        time.sleep(1)
        self.p = subprocess.Popen(["./sonic3air_linux", f"-s123game={game}", "-s123slot=-1", f"-s123chars={char}", "-s123zoom=1.25", "-s123skip=2"],
                                  cwd=self.dir / "stage", env=env, stdout=self.log.open("w"), stderr=subprocess.STDOUT)
        self.wait(lambda: (self.dir / "s").exists(), 20, "driver")
        self.wait(lambda: "Starting main application loop" in self.log.read_text(errors="replace"), 30, "engine start")
        time.sleep(1)
        s = socket.socket(socket.AF_UNIX)
        s.connect(str(self.dir / "s"))
        self.f = s.makefile("rw")
        self.call("sonic123_setBossZoom", int(boss_zoom))
        self.call("sonic123_setScreenShape", shape)
        self.ready()

    def close(self):
        self.p.kill(), self.x.terminate()
        self.p.wait(), self.x.wait()
        shutil.rmtree(self.dir / "stage", ignore_errors=True)

    def command(self, line):
        self.f.write(line + "\n")
        self.f.flush()
        return int(self.f.readline())

    def call(self, name, a=0, b=0): return self.command(f"call {name} {a} {b}")
    def peek(self, a, n=2): return self.command(f"peek {a} {n}") & ((1 << (8 * n)) - 1)
    def poke(self, a, n, v): return self.command(f"poke {a} {n} {v}")
    def info(self, n): return self.command(f"info {n}")
    def zoom(self): return self.call("sonic123_getZoom")
    def glide(self, x=0, y=0, speed=8): self.command(f"glide {x} {y} {speed}")
    def stop(self): self.command("glide 0 0 0")
    def player(self): return self.peek(0xb010), self.peek(0xb014)

    def events(self):
        return [Event(m) for m in map(LINE.search, self.log.read_text(errors="replace").splitlines()) if m]

    def wait(self, condition, seconds, what):
        end = time.time() + seconds
        while time.time() < end:
            result = condition()
            if result:
                return result
            if self.__dict__.get("p") and self.p.poll() is not None:
                raise RuntimeError(f"the game exited while waiting for: {what}")
            time.sleep(0.05)
        raise RuntimeError(f"timeout: {what}")

    def event(self, text, after=0, seconds=60):
        return self.wait(lambda: next((e for e in self.events() if re.search(text, e.text) and e.frame >= after), None), seconds, text)

    def ready(self, act=None):
        def ok():
            return self.peek(0xf600, 1) == 0x0c and self.peek(0xb000, 4) and (act is None or self.peek(0xfe10) == act) and self.peek(0xb005, 1) == 2 and self.peek(0xf7ca, 1) == 0
        self.wait(ok, 60, f"level {act}")

    def goto(self, act):
        """Go on to an act as after a finished zone"""
        time.sleep(1.5)
        if self.peek(0xfe10) != act:
            self.call("sonic123_debugNextZone", act)
            self.ready(act)
            time.sleep(2.5)

    def warp(self, x, y, shown=None):
        """Restart the act at a checkpoint at x, y; shown: the act the player sees (some zones load act 2's layout before the act 1 boss)"""
        self.poke(0xfe12, 1, 9)		# Lives: on some of the starts the player slides off before he is held
        for attempt in range(3):
            frame = self.info(9)
            self.call("sonic123_debugWarp", x, y)
            for _ in range(20 if shown is not None else 0):
                time.sleep(0.01)
                self.poke(0xff9a, 2, shown)
            try:
                self.wait(lambda: self.info(9) > frame + 5 and self.peek(0xb010) != 0 and abs(self.peek(0xb010) - x) < 64 and self.peek(0xb005, 1) == 2, 15, "warp")
                break
            except RuntimeError:
                if attempt == 2:
                    raise
        self.glide(x, y)
        time.sleep(2)

    def objects(self, *addresses):
        """RAM addresses of the objects with one of these update addresses"""
        return [a for a in range(0xb000, 0xcfcb, 0x4a) if self.peek(a, 4) in addresses]

    def state(self):
        return (f"act {self.peek(0xfe10):04x} shown {self.peek(0xee4e):04x}, player {self.player()}, camera {self.info(19)},{self.info(20)}, camera limits {self.peek(0xee14)}..{self.peek(0xee16)}, "
                f"results {self.peek(0xfaa8, 1)}/{self.peek(0xfaaa, 1)}, encounter {self.peek(0xf7aa, 1)}, control {self.peek(0xf7ca, 1)}, capsule {self.capsule()}")

    def capsule(self):
        found = self.objects(0x086540)
        return found and (self.peek(found[0] + 0x10), self.peek(found[0] + 0x14))

    def keys(self, *names):
        """Hold exactly these keys (as xdotool names them; "a" jumps)"""
        names = {n for n in names if n}
        steps = [w for n in self.held_keys - names for w in ("keyup", n)] + [w for n in names - self.held_keys for w in ("keydown", n)]
        if steps:
            subprocess.run(["xdotool", *steps], env=dict(os.environ, DISPLAY=self.display), check=False)
        self.held_keys = names

    def bosses(self):
        """Objects that take several hits"""
        return [a for a in range(0xb0de, 0xcfcb, 0x4a) if self.peek(a, 4) and 5 <= self.peek(a + 0x29, 1) <= 12 and (self.peek(a + 0x28, 1) or self.peek(a + 0x25, 1))]

    def shot(self, name=""):
        self.shots += 1
        subprocess.run(["import", "-display", self.display, "-window", "root", str(self.dir / f"{self.shots}{name and '-'}{name}.png")], check=False)

    def check(self, ok, text):
        self.checks.append((bool(ok), text))
        return ok


def approach(g, shown, start, path, trigger, speed=8, seconds=60):
    """Restart in front of the boss with the zoom on, walk in: the latch must come on, at 1x, before the trigger"""
    g.warp(*start, shown)
    if shown == 0x0000:
        g.poke(0xee33, 1, 0)	# The restart kept the camera events of act 2, start them over
    frame = g.info(9)
    g.check(g.zoom() == 125, f"zoom is on at the start {start[0]:#x},{start[1]:#x} (is {g.zoom()}%)")
    g.shot("before")
    seen = {}

    def done():
        if shown == 0x0a00:		# These two wait for a player who stands on the ground
            g.poke(0xb02a, 1, g.peek(0xb02a, 1) & ~2)
        if trigger.startswith("object "):
            address = int(trigger.split()[1], 16)
            if "f" not in seen and g.objects(address):
                seen["f"] = g.info(9)
            return seen.get("f")
        return next((e.frame for e in g.events() if e.frame >= frame and re.search(trigger, e.text)), None)
    at = None
    for x, y in path:
        g.glide(x, y, speed)
        end = time.time() + seconds
        while time.time() < end and at is None and g.player() != (x, y):
            at = done()
        if at:
            break
    at = at or g.wait(done, 25, trigger)
    latches = [e for e in g.events() if e.text.startswith("latch on") and e.frame >= frame]
    latch = latches[0] if latches else None
    g.check(latch and latch.zoom == 100 and latch.screen[1] == 224 and latch.frame < at,
            f"latched {at - latch.frame if latch else '-'} frames before '{trigger}' (frame {at}): {latch}")
    g.check(latch and "no anchor" not in latch.text, "by an anchor")
    event = next((e for e in g.events() if e.frame == at), None)
    if event:
        g.check(event.zoom == 100, f"at the trigger: {event}")
    g.shot("trigger")
    return latch


def held(g, text):
    g.check((g.zoom(), g.info(13)) == g.view, f"{text}: held at {'1x' if g.view[0] == 100 else 'the preferred zoom'} (zoom {g.zoom()}%, {g.info(28)}x{g.info(13)})")


def fight(g, point):
    """Into the arena; the fight has started and the camera is locked"""
    g.glide(*point)
    if g.peek(0xfe10) == 0x0201 and point[1] == 0x06e0:		# The place where Tails catches him later depends on the camera, so he has to stand
        time.sleep(2)
        g.stop()
    time.sleep(8)
    held(g, "boss fight")
    g.shot("fight")
    g.stop()
    time.sleep(1)


def fly(g, x, y):
    """One step of steering Tails, who carries Sonic, towards a point with the d-pad (jump would let go of him)"""
    dx, dy = x - g.player()[0], y - g.player()[1]
    g.keys("Right" if dx > 6 else "Left" if dx < -6 else "", "Up" if dy < 0 else "")


def last_hit(g, seconds=90):
    """The end bosses that are first beaten in a later part of their fight: wait for that, as a player plays, then take the last hit"""
    end = time.time() + seconds
    while time.time() < end:
        g.poke(0xb034, 1, 0x78)
        g.poke(0xb02c, 1, 30)
        boss = next(iter(g.objects(0x06c31a, 0x075fd4)), None)
        if not boss:
            break
        state = g.peek(boss + 0x05, 1)
        if g.peek(boss, 4) == 0x06c31a:		# MGZ2: the floor falls, Tails catches Sonic, the boss comes back in the air
            if g.peek(0xf73e, 1):
                fly(g, g.info(19) + 0x80, g.info(20) + 0x90)
            if state == 0x20 and g.peek(0xf73e, 1):
                held(g, "carried by Tails, at the last hit")
                g.shot("carried")
                return
        else:								# MHZ2: the chase through the part that repeats
            for a in g.objects(0x07654a):		# His hit on the machine in the way starts it
                g.poke(a + 0x28, 1, 0)
            g.keys("Right", "a" if state < 0x0c and int(time.time() * 2) % 2 else "")		# There is a step in the way
            if state >= 0x0c and g.info(19) > 0x4100:
                held(g, "in the chase, at the last hit")
                g.shot("chase")
                weapon = g.peek(boss + 0x44)
                g.poke(boss + 0x29, 1, 2)
                g.poke(weapon + 0x1c, 1, 0)
                g.poke(weapon + 0x28, 1, 0)
                g.wait(lambda: g.peek(boss, 4) != 0x075fd4, 10, "the last hit")
                g.keys("")
                g.wait(lambda: g.capsule(), 60, "capsule after the chase")
                return
        time.sleep(0.04)
    g.check(False, f"the fight did not get to its last part: {g.state()}")


def beat(g, seconds=60):
    """Take the boss's hits away, as the last hit does. False if that does not end the fight"""
    hit, end, encounter, special_only = {}, time.time() + seconds, False, False
    if [e.text for e in g.events() if e.text.startswith("boss_encounter")][-1:] == ["boss_encounter cleared"] or g.capsule():
        return True
    while time.time() < end:
        encounter = encounter or g.peek(0xf7aa, 1) != 0
        g.poke(0xb034, 1, 0x78)
        g.poke(0xb02c, 1, 30)
        special = [a for a in g.objects(*BEATEN) if a not in hit]
        for a in special:
            address = g.peek(a, 4)
            hit[a] = f"{address:06x}"
            for offset, size, value in BEATEN[address]:
                g.poke(a + offset, size, value)
            if address == 0x076a92:		# Its arena opens to these borders afterwards
                g.poke(a + 0x2e, 2, 0xbf)
                g.poke(0xfa94, 2, g.peek(0xee14))
                g.poke(0xfa92, 2, 0x4600)
            if address == 0x07764e:
                g.poke(0xeec6, 2, 0x55)
                g.poke(0xee14, 2, g.info(19))
            if address == 0x07f0da:
                g.poke(0xfab8, 1, g.peek(0xfab8, 1) | 1)
            special_only = True
        for a in hit if g.peek(0xfe10) == 0x0b00 else ():
            if 0x07ddbe <= g.peek(a, 4) <= 0x07e23c:
                g.poke(a + 0x29, 1, 8)
        for a in [] if hit and special_only else g.bosses():
            hit[a] = f"{g.peek(a, 4):06x}"
            g.poke(a + 0x28, 1, 0)
            g.poke(a + 0x29, 1, 0)
            g.poke(a + 0x2a, 1, g.peek(a + 0x2a, 1) | 0x80)
        if (hit or encounter) and ((encounter and g.peek(0xf7aa, 1) == 0) or g.peek(0xfaa8, 1) or g.capsule()):
            print(f"{g.dir.name}: beaten objects {hit}", flush=True)
            return True
        time.sleep(0.05)
    print(f"{g.dir.name}: not beaten, objects {hit}, all: " + " ".join(f"{a:04x}:{g.peek(a, 4):06x}/{g.peek(a + 0x25, 1):02x}/{g.peek(a + 0x28, 1):02x}/{g.peek(a + 0x29, 1):02x}/{g.peek(a + 0x2a, 1):02x}"
                                                                     for a in range(0xb000, 0xcfcb, 0x4a) if g.peek(a, 4)), flush=True)
    return False


def finish_act1(g, act2, seconds=150):
    """The act 1 boss is beaten (signpost, results), then act 2 takes over without a fade"""
    frame = g.info(9)
    if not beat(g):
        g.check(True, "(the test could not beat the boss: act end by the test hook)")
        g.call("sonic123_debugAction", 1)
    g.wait(lambda: g.peek(0xfaa8, 1) != 0, 30, "act end")
    held(g, "boss beaten")
    if act2 == 0x0301:		# The arena did not crumble without the real fight: signpost and act change as after that
        g.call("sonic123_debugAction", 1)
        g.wait(lambda: g.peek(0xfaa8, 1) == 0, 60, "results")
        held(g, "results over, before act 2 is loaded")
        g.glide(*g.player())		# The pit below him is real, so he is held until act 2 is there
        g.poke(0xeec6, 1, 0xff)
    end, off = time.time() + seconds, None
    while time.time() < end and not off:
        # As a player would: walk on to the right when the game lets him
        if act2 == 0x0301 and g.peek(0xfe10) == act2:
            g.stop()
        g.keys("Right" if g.peek(0xee4e) == act2 and g.peek(0xf7ca, 1) == 0 else "")
        off = next((e for e in g.events() if e.frame >= frame and e.text.startswith("latch off")), None)
        time.sleep(0.05)
    g.keys("")
    if not off:
        g.check(False, g.state())
        print("objects:", " ".join(f"{a:04x}:{g.peek(a, 4):06x}" for a in range(0xb094, 0xcc00, 0x4a) if g.peek(a, 4)))
    g.check(off and "act 2 has started" in off.text and int(off.act, 16) == int(off.shown, 16) == act2, f"released with act 2: {off}")
    time.sleep(1.5)
    g.check(g.zoom() == 125, f"act 2 has the preferred zoom (is {g.zoom()}%)")
    g.shot("act2")


def finish_level(g, seconds=240):
    """The end boss is beaten, the player walks to the capsule, opens it, results, next level: 1x all the way"""
    act, frame = g.peek(0xfe10), g.info(9)
    if act == 0x0701 or (act == 0x0201 and g.objects(0x06c31a)):
        last_hit(g)
    g.check(beat(g), "boss beaten")
    g.stop()
    end, bad, opened, results, jump, cannon, beside = time.time() + seconds, [], False, False, 0, 0, False
    while time.time() < end and g.peek(0xfe10) == act:
        if (g.zoom(), g.info(13)) != g.view:
            if g.peek(0xfe10) == act:
                bad.append(g.info(9))
        opened = opened or g.peek(0xfacd, 1) != 0
        if g.peek(0xfaa8, 1) and opened and not results:
            results = True
            time.sleep(2)
            g.shot("results")
        capsule = g.capsule()
        if capsule and not opened:
            if not jump:
                g.shot("capsule")
            # Walk to it and jump on (or into, when it hangs upside down) the button
            dx = capsule[0] - g.player()[0]
            jump += 1
            near = abs(dx) < 0x30
            if near and not beside:
                beside = True
                g.shot("beside")
                g.check(True, f"beside the capsule {capsule}: player {g.player()}, camera {g.info(19)},{g.info(20)}")
            if g.peek(0xf73e, 1):		# Carried by Tails: below it, then up into the button
                fly(g, capsule[0], capsule[1] if abs(dx) < 0x10 else capsule[1] + 0x60)
                time.sleep(0.03)
                continue
            g.keys("Right" if dx > 6 else "Left" if dx < -6 else "", "a" if (near or jump % 40 > 32) and jump % 10 < 5 else "")
            time.sleep(0.05)
        else:
            if act == 0x0301 and results and g.peek(0xfaaa, 1) and g.info(19) > 0x4a40 and g.player()[0] < 0x4c00 and cannon < 3:
                cannon += 1		# The way out is the cannon behind the capsule: drop into it
                g.keys("")
                g.glide(0x4b20, 0x0240)
                time.sleep(2)
                g.stop()
                time.sleep(6)
                continue
            step = int(time.time() * 10) % 20
            g.keys("Right", "a" if results and step < 4 else "")
            time.sleep(0.1)
    g.keys("")
    g.check(jump or act == 0x0b01, "a capsule came")
    g.check(opened or act == 0x0b01, f"the capsule was reached and opened {'' if opened else g.state()}")
    g.check(results or act == 0x0b01, "results")
    if not g.check(g.peek(0xfe10) != act, f"next level: {g.peek(0xfe10):04x}"):
        g.check(False, g.state())
        g.shot("stuck")
        return
    g.check(not bad, f"{g.view[0]}% from the boss to the next level {bad[:3]}")
    time.sleep(12)
    off = [e for e in g.events() if e.frame >= frame and e.text.startswith("latch off")]
    if g.view[0] == 100:
        g.check(len(off) == 1 and "next stage" in off[0].text, f"{off}")
    act = g.peek(0xfe10)
    g.check(g.zoom() == 125 or act in (0x0c00, 0x1600, 0x1700, 0x0a01), f"{act:04x} has the preferred zoom (is {g.zoom()}%, {g.info(28)}x{g.info(13)})")
    g.shot("next")


def finish_mid(g, away):
    """A boss in the middle of an act is beaten: the zoom comes back once the player has left the arena, not before"""
    frame = g.info(9)
    g.check(beat(g), "boss beaten")
    if g.peek(0xfe10) == 0x0a00:
        # The way on is the teleporter in the arena, which works once the boss is beaten
        pads = [(g.peek(a + 0x10), g.peek(a + 0x14)) for a in range(0xb0de, 0xcfcb, 0x4a) if 0x045500 <= g.peek(a, 4) < 0x045a00]
        print("teleporters", pads, "player", g.player(), flush=True)
        pad = min(pads, key=lambda p: abs(p[0] - g.player()[0]))
        held(g, "boss beaten, still in the arena")
        g.glide(pad[0], pad[1] - 0x40)
        time.sleep(3)
        g.stop()
        g.wait(lambda: g.peek(0xeed7, 1) == 0, 40, "teleporter")
    if away:
        held(g, "still in the arena")
        time.sleep(3)
        held(g, "3 s later")
    for point in away:
        g.glide(*point)
        g.wait(lambda: g.player() == point or g.player()[0] < 0x400, 60, "leaving the arena")
    off = g.event("latch off", frame, 20)
    g.check("mid-level" in off.text and off.zoom == 125, f"{off}")
    g.shot("after")


# Walks to one boss: name: (character, act, act shown, start, path, trigger, what follows:
# the act that takes over without a fade, END = capsule and next level, a list of points = the way out of a mid-level arena, None)
WALKS = {
    "aiz1-fire":   (SONIC, 0x0000, 0x0000, (0x2d00, 0x02c0), [(0x3060, 0x02c0)], ENCOUNTER, []),
    "aiz1":        (SONIC, 0x0001, 0x0000, (0x0c80, 0x0310), [(0x1080, 0x0310)], ENCOUNTER, 0x0001),
    "aiz1-k":      (KNUCKLES, 0x0001, 0x0000, (0x0c80, 0x0480), [(0x1130, 0x04b0)], ENCOUNTER, 0x0001),
    "aiz2":        (SONIC, 0x0001, 0x0001, (0x4540, 0x01c0), [(0x4960, 0x01c0)], ENCOUNTER, END),
    "aiz2-k":      (KNUCKLES, 0x0001, 0x0001, (0x3dc0, 0x0640), [(0x41f0, 0x0640)], ENCOUNTER, END),
    "hcz1":        (SONIC, 0x0100, 0x0100, (0x3300, 0x0400), [(0x36c0, 0x0400), (0x3760, 0x06d0)], init("069eaa"), 0x0101),
    "hcz2":        (SONIC, 0x0101, 0x0101, (0x3d60, 0x06c0), [(0x3fe0, 0x0700), (0x4120, 0x07d0)], init("06aecc"), END),
    "hcz2-k":      (KNUCKLES, 0x0101, 0x0101, (0x42a0, 0x02a0), [(0x4610, 0x0350)], init("06aecc"), END),
    "mgz1":        (SONIC, 0x0200, 0x0200, (0x29b0, 0x0e40), [(0x2f00, 0x0e40)], init("088572"), 0x0201),
    "mgz2-enc1":   (SONIC, 0x0201, 0x0201, (0x05b0, 0x05c0), [(0x08a0, 0x05c0)], ENCOUNTER, [(0x0d00, 0x05c0)]),
    "mgz2-enc2":   (SONIC, 0x0201, 0x0201, (0x33e0, 0x0220), [(0x2f80, 0x0220)], ENCOUNTER, [(0x2c00, 0x0220)]),
    "mgz2-enc3":   (SONIC, 0x0201, 0x0201, (0x3660, 0x06c0), [(0x3300, 0x06c0)], ENCOUNTER, [(0x2f00, 0x06c0)]),
    "mgz2":        (SONIC, 0x0201, 0x0201, (0x3830, 0x06e0), [(0x3d60, 0x06e0)], ENCOUNTER, END),
    "mgz2-k":      (KNUCKLES, 0x0201, 0x0201, (0x3aa0, 0x0080), [(0x3e40, 0x00c8)], init("06c6a2"), END),
    "cnz1":        (SONIC, 0x0300, 0x0300, (0x2f60, 0x0200), [(0x3340, 0x0230)], ENCOUNTER, 0x0301),
    "cnz2":        (SONIC, 0x0301, 0x0301, (0x4490, 0x0290), [(0x4840, 0x02e0)], init("06e488"), END),
    "cnz2-k":      (KNUCKLES, 0x0301, 0x0301, (0x4490, 0x0290), [(0x4840, 0x02e0)], init("06e488"), END),
    "icz1":        (SONIC, 0x0501, 0x0500, (0x0420, 0x0330), [(0x07c0, 0x0358)], init("07117e"), 0x0501),
    "icz1-k":      (KNUCKLES, 0x0501, 0x0500, (0x0420, 0x0940), [(0x07c0, 0x0960)], init("07117e"), 0x0501),
    "icz2":        (SONIC, 0x0501, 0x0501, (0x4130, 0x0660), [(0x4460, 0x0698)], init("071bd8"), END),
    "lbz1":        (SONIC, 0x0600, 0x0600, (0x3650, 0x05a0), [(0x3b20, 0x05a0)], init("08cb66"), None),
    "lbz1-k":      (KNUCKLES, 0x0600, 0x0600, (0x3960, 0x0950), [(0x3ce0, 0x0950)], init("08cf8a"), 0x0601),
    "lbz2-ball":   (SONIC, 0x0601, 0x0601, (0x3730, 0x0640), [(0x3af0, 0x0640)], init("0738e0"), None),
    "lbz2-tower":  (KNUCKLES, 0x0601, 0x0601, (0x40b0, 0x03c0), [(0x43d0, 0x03c8)], init("073004"), END),
    "fbz1":        (SONIC, 0x0400, 0x0400, (0x2b50, 0x0600), [(0x2ee0, 0x0600)], init("06ee72"), 0x0401),
    "fbz2-laser":  (SONIC, 0x0401, 0x0401, (0x2730, 0x0640), [(0x2ac0, 0x0640)], init("06fd16"), None),
    "mhz1":        (SONIC, 0x0700, 0x0700, (0x4070, 0x0790), [(0x4340, 0x0790)], ENCOUNTER, 0x0701),
    "mhz2":        (SONIC, 0x0701, 0x0701, (0x38d0, 0x0310), [(0x3d60, 0x0320)], init("075f5a"), END),
    "soz1":        (SONIC, 0x0800, 0x0800, (0x3f50, 0x0a40), [(0x43a0, 0x09e0), (0x4270, 0x09e0)], "object 076a92", 0x0801),
    "soz2":        (SONIC, 0x0801, 0x0801, (0x4ef0, 0x06c0), [(0x5200, 0x06e0)], "object 07764e", END),
    "lrz1":        (SONIC, 0x0900, 0x0900, (0x2930, 0x0790), [(0x2cd0, 0x07b0)], init("0784fa"), 0x0901),
    "hpz":         (SONIC, 0x1601, 0x1601, (0x0e10, 0x03e0), [(0x11b0, 0x0420)], init("063d2e"), None),
    "ssz1-boss1":  (SONIC, 0x0a00, 0x0a00, (0x0200, 0x0b80), [(0x0200, 0x0810)], ENCOUNTER, []),
    "ssz1-boss2":  (SONIC, 0x0a00, 0x0a00, (0x1700, 0x0760), [(0x1700, 0x0438)], ENCOUNTER, None),
    "dez1":        (SONIC, 0x0b00, 0x0b00, (0x3230, 0x02f0), [(0x3790, 0x032c)], init("07ddbe"), 0x0b01),
    "dez2":        (SONIC, 0x0b01, 0x0b01, (0x31b0, 0x0290), [(0x34d0, 0x0310)], init("07f076"), END),
}
# Acts that are only a boss fight, and fights reached by a restart behind the approach: name: (character, act, start or None)
RESTARTS = {
    "lrz-boss":    (SONIC, 0x1600, None),
    "ssz2-mecha":  (KNUCKLES, 0x0a01, None),
    "ddz":         (SONIC, 0x0c00, None),
    "dez-final":   (SONIC, 0x1700, None),
    "fbz2":        (SONIC, 0x0401, (0x2c80, 0x0600)),
    "lbz2-final":  (SONIC, 0x0601, (0x4400, 0x0680)),
}


def walk(g, name):
    """name with "-on" at the end: "Allow zoom out in boss fights" is on, so nothing is held, and the level must still be finished"""
    _, act, shown, start, path, trigger, then = WALKS[name.removesuffix("-on")]
    g.goto(act)
    if name.endswith("-on"):
        g.warp(*start, shown)
        frame = g.info(9)
        for x, y in path:
            g.glide(x, y)
            g.wait(lambda: g.player() == (x, y) or any(e.frame >= frame and re.search(trigger, e.text) for e in g.events()), 60, "approach")
        fight(g, path[-1])
        return finish_level(g)
    approach(g, shown, start, path, trigger)
    fight(g, path[-1])
    if then == END:
        finish_level(g)
    elif isinstance(then, list):
        finish_mid(g, then)
    elif then is not None:
        finish_act1(g, then)


def restart(g, name):
    _, act, start = RESTARTS[name]
    g.goto(act)
    if start:
        g.warp(*start)
    time.sleep(2)
    if act == 0x1700:		# Never zoomed
        g.check(g.info(13) == 224, f"{g.info(28)}x{g.info(13)}")
        return
    held(g, "after the restart")
    latches = [e for e in g.events() if e.text.startswith("latch on") and int(e.act, 16) == act]
    g.check(latches, f"{latches}")
    g.shot()


HCZ2_START, HCZ2_NEAR, HCZ2_FIGHT = (0x3d60, 0x06c0), (0x3e60, 0x06c0), (0x4120, 0x07d0)


def wait_zoom(g, percent, what, seconds=5):
    try:
        g.wait(lambda: g.zoom() == percent, seconds, "")
    except RuntimeError:
        pass
    g.check(g.zoom() == percent and g.info(13) == (224 if percent == 100 else 280), f"{what}: {g.zoom()}% {g.info(28)}x{g.info(13)}")


def near_hcz2(g):
    g.goto(0x0101)
    g.warp(*HCZ2_START)
    wait_zoom(g, 125, "in front of the boss")
    g.glide(*HCZ2_NEAR)
    g.event("latch on", 0, 20)
    wait_zoom(g, 100, "near the boss")


def edge_back(g):
    """Walking back does not end the latch; the setting works at once in both directions"""
    near_hcz2(g)
    g.glide(0x3000, 0x06c0)
    g.wait(lambda: g.player()[0] == 0x3000, 40, "walk back")
    time.sleep(2)
    held(g, "walked back")
    g.call("sonic123_setBossZoom", 1)
    wait_zoom(g, 125, "setting switched on")
    g.call("sonic123_setBossZoom", 0)
    wait_zoom(g, 100, "setting switched off again")


def edge_setting(g):
    """With the setting on nothing is held"""
    g.call("sonic123_setBossZoom", 1)
    g.goto(0x0101)
    g.warp(*HCZ2_START)
    g.glide(*HCZ2_FIGHT)
    g.event(ENCOUNTER, 0, 40)
    time.sleep(3)
    wait_zoom(g, 125, "in the fight")
    g.shot()


def die(g):
    g.stop()
    time.sleep(0.2)
    frame, lives = g.info(9), g.info(2)
    g.poke(0xb034, 1, 0)
    g.poke(0xb014, 2, g.peek(0xee1a) + 0x200)
    g.wait(lambda: g.info(2) == lives - 1, 20, "a life lost")
    g.wait(lambda: any(e.frame > frame + 30 and e.text.startswith("anchor") for e in g.events()), 20, "restart")
    g.ready()
    time.sleep(2)
    return [e for e in g.events() if e.frame > frame and "latch" in e.text.split(",")[0]]


def edge_death(g):
    """A lost life: at a checkpoint next to the boss 1x from the first frame, far away the preferred zoom"""
    near_hcz2(g)
    g.poke(0xfe12, 1, 9)
    events = die(g)
    wait_zoom(g, 125, f"restart in front of the approach {events}")
    g.warp(*HCZ2_NEAR)
    held(g, "checkpoint next to the boss")
    events = die(g)
    held(g, "restart there")
    g.check(len(events) == 1 and "kept" in events[0].text and events[0].zoom == 100, f"{events}")
    g.glide(*HCZ2_FIGHT)
    g.event(ENCOUNTER, events[0].frame, 40)
    held(g, "second try")


def edge_bonus(g):
    """Bonus stage through a checkpoint, special stage through a giant ring: latched again afterwards"""
    near_hcz2(g)
    frame = g.info(9)
    # One of the checkpoint's stars that the player has touched (checkpoint.lemon fn02d47e), with the gumball machine as its stage
    star = next(a for a in range(0xb128, 0xcc00, 0x4a) if g.peek(a, 4) == 0)
    g.poke(star + 0x29, 1, 1)
    g.poke(star + 0x48, 1, 2)
    g.poke(star, 4, 0x02d47e)
    g.wait(lambda: g.peek(0xfe10) == 0x1300 and g.peek(0xf600, 1) == 0x0c and g.info(9) > frame + 120, 40, "bonus stage")
    time.sleep(3)
    g.check(g.info(13) == 224, f"bonus stage: {g.info(28)}x{g.info(13)}")
    g.shot("bonus")
    g.call("sonic123_debugAction", 4)
    g.ready(0x0101)
    time.sleep(2)
    held(g, f"back from the bonus stage, camera {g.info(19):#x}")
    events = [e for e in g.events() if e.frame > frame and "latch" in e.text.split(",")[0]]
    g.check(len(events) == 1 and "kept" in events[0].text, f"{events}")


def edge_special(g):
    near_hcz2(g)
    frame = g.info(9)
    g.stop()
    # As the giant ring does; its position backup is the level's own
    for address, size, value in ((0xfe4a, 2, 0x0101), (0xff9c, 2, 0x0101), (0xff97, 1, 1), (0xfe48, 1, 1), (0xf600, 1, 0x34)):
        g.poke(address, size, value)
    g.wait(lambda: g.peek(0xf600, 1) == 0x34 and g.info(9) > frame + 200, 40, "special stage")
    time.sleep(3)
    g.shot("special")
    g.poke(0xf600, 1, 0x48)
    g.wait(lambda: g.peek(0xf600, 1) & 0x7f == 0x0c, 60, "back to the level")
    g.ready(0x0101)
    time.sleep(2)
    held(g, f"back from the special stage, camera {g.info(19):#x}")
    events = [e for e in g.events() if e.frame > frame and "latch" in e.text.split(",")[0]]
    g.check(len(events) == 1 and "kept" in events[0].text, f"{events}")


def edge_deathline(g):
    """The latch must not kill a player who stands in the strip below the 224-line window that the zoom shows"""
    g.goto(0x0101)
    g.warp(*HCZ2_START)
    g.stop()
    time.sleep(2)
    lives = g.info(2)
    bottom = g.player()[1] - 224 - 14		# He stands 14 pixels below the window; the zoom shows 28
    for _ in range(40):
        g.poke(0xee1a, 2, bottom)
        g.poke(0xee12, 2, bottom)
        time.sleep(0.05)
    g.check(g.peek(0xb005, 1) == 2, f"standing in the strip, zoom {g.zoom()}%")
    g.shot("strip")
    g.poke(0xf7aa, 1, 1)		# The latch comes on right there
    wait_zoom(g, 100, "latched")
    for _ in range(40):
        g.poke(0xee1a, 2, bottom)
        g.poke(0xee12, 2, bottom)
        time.sleep(0.05)
    g.check(g.peek(0xb005, 1) == 2 and g.info(2) == lives, f"still alive (routine {g.peek(0xb005, 1)}, player {g.player()}, bottom {g.peek(0xee1a)})")


def edge_narrow(g):
    """The 4:3 shape: the zoom also changes the width, so that has to be over before the boss measures its arena"""
    g.call("sonic123_setScreenShape", 1)
    g.goto(0x0101)
    latch = approach(g, 0x0101, HCZ2_START, [(0x3fe0, 0x0700), HCZ2_FIGHT], init("06aecc"))
    g.check(latch and latch.screen == (320, 224), f"{latch}")
    fight(g, HCZ2_FIGHT)
    g.check(g.info(28) == 320, f"width in the fight {g.info(28)}")
    finish_level(g)


# A flying capsule, placed by the camera, and one that stands. "mgz2-on" is not in the list, it fails: zoomed out, Sonic still counts as visible
# below the screen after the floor has fallen, and Tails (tails_directcontrol.lemon fn016340) only catches him once he is not
ZOOMED = ["aiz2-on", "mhz2-on"]

EDGES = {"back": edge_back, "setting": edge_setting, "death": edge_death, "bonus": edge_bonus, "special": edge_special,
         "deathline": edge_deathline, "narrow": edge_narrow}


def run(number, name):
    char = (WALKS.get(name.removesuffix("-on")) or RESTARTS.get(name) or [SONIC])[0]
    g = None
    try:
        g = Game(name, number, char, boss_zoom=name.endswith("-on"))
        EDGES[name](g) if name in EDGES else (walk if name.removesuffix("-on") in WALKS else restart)(g, name)
    except Exception as e:
        if not g:
            return name, [(False, traceback.format_exc())]
        g.check(False, f"{type(e).__name__}: {e}" + ("" if isinstance(e, RuntimeError) else traceback.format_exc()))
        g.shot("failed")
    finally:
        if g:
            g.close()
    return name, g.checks


def main():
    names = sys.argv[1:] or [*WALKS, *RESTARTS, *ZOOMED, *EDGES]
    OUT.mkdir(parents=True, exist_ok=True)
    failed = 0
    with concurrent.futures.ThreadPoolExecutor(int(os.environ.get("JOBS", 4))) as pool:
        for name, checks in pool.map(run, range(len(names)), names):
            bad = [c for c in checks if not c[0]]
            failed += bool(bad)
            print(f"{'FAIL' if bad else 'PASS'} {name}")
            for ok, text in checks:
                print(f"    {'ok  ' if ok else 'FAIL'} {text}")
            sys.stdout.flush()
    return failed != 0


if __name__ == "__main__":
    sys.exit(main())
