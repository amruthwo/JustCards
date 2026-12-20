# SPDX-License-Identifier: GPL-3.0-or-later
"""
Measures the web client's Say What? table at every screen size, as BlanksLayoutTest does for Android: everything on
screen, the prompt, the answers and your hand clear of each other and of the seats, and the words on the cards big
enough to read (their font size in CSS px, measured from the drawn cards). Three moments: answers coming in, the
judge choosing, the round scored. Writes a screenshot per size and moment to the output folder.

    ./gradlew :devhost:writeClasspath
    java -cp "$(cat devhost/build/classpath.txt)" io.github.amruthwo.justcards.devhost.MainKt 8090 &
    python3 tools/webtest/blanks.py 8090 /tmp/shots

The game comes from the gallery pack docs/gallery/packs/justcards.say-what-1.jcdx (tools/make-say-what.py).
"""
import json
import os
import sys
import time
import urllib.request

sys.path.insert(0, os.path.dirname(__file__))
from cdp import Browser  # noqa: E402

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8090
OUT = sys.argv[2] if len(sys.argv) > 2 else "/tmp/jc-blanks"
BASE = f"http://127.0.0.1:{PORT}"
ASPECT = 1.4

SCREENS = [
    ("S24 upright", 412, 915), ("S24 on its side", 915, 412), ("S23 upright", 360, 780), ("small phone", 360, 640),
    ("tablet upright", 800, 1280), ("tablet on its side", 1280, 800), ("laptop", 1440, 900), ("table screen", 1920, 1080),
]


def post(path, body=""):
    req = urllib.request.Request(BASE + path, data=body.encode(), method="POST")
    return urllib.request.urlopen(req).read().decode()


def state():
    return json.loads(urllib.request.urlopen(BASE + "/dev/state").read().decode())


def act(a):
    r = post("/dev/act", json.dumps(a))
    if r != "ok":
        raise RuntimeError(f"{a}: {r}")


def zone(s, zid):
    return next((z for z in s["zones"] if z["id"] == zid), None)


def blanks_in(s):
    import re
    c = s["cards"][str(zone(s, "prompt")["cards"][0]["id"])]
    return c.get("pick") or max(1, min(3, len(re.findall("_{3,}", c["text"]))))


def play_all(s, who):
    for p in who:
        hand = [c["id"] for c in zone(s, f"hand:{p}")["cards"]]
        act({"type": "move", "by": p, "cards": hand[:blanks_in(s)], "to": f"played:{p}"})
        s = state()
    return s


def say_what():
    """Loads the Say What? gallery pack into the devhost; its game id."""
    path = os.path.join(os.path.dirname(__file__), "..", "..", "docs", "gallery", "packs", "justcards.say-what-1.jcdx")
    req = urllib.request.Request(BASE + "/dev/pack", data=open(path, "rb").read(), method="POST")
    return "pack:" + urllib.request.urlopen(req).read().decode()


def setup(me, players, two):
    """[players] at the table with you not judging; [two] asks for a Pick 2 prompt."""
    game = say_what()
    s = state()
    keep = {"host", me}
    s["players"] = [p for p in s["players"] if p["id"] in keep]
    s["zones"] = [z for z in s["zones"] if z["kind"] != "hand" or z.get("owner") in keep]
    for i in range(len(s["players"]), players):
        pid = f"p{i + 1}"
        s["players"].append({"id": pid, "name": f"Player {i + 1}", "emoji": "🙂", "color": i % 8 + 1})
        s["zones"].append({"id": f"hand:{pid}", "kind": "hand", "visibility": "owner", "layout": "fan", "owner": pid, "cards": []})
    post("/dev/load", json.dumps(s))
    base = state()
    for seed in range(1, 400):
        post("/dev/load", json.dumps(base))
        post("/dev/game", f"{game} {seed} all")
        s = state()
        if s["vars"]["judge"] != me and (blanks_in(s) == 2) == two:
            return s
    raise RuntimeError("no seed fits")


def overlaps(a, b, m=1):
    return a["x"] + m < b["x"] + b["w"] and b["x"] + m < a["x"] + a["w"] and a["y"] + m < b["y"] + b["h"] and b["y"] + m < a["y"] + a["h"]


FONT_JS = """(() => {
  const out = {};
  for (const el of document.querySelectorAll('#cards .card')) {
    const t = el.querySelector('.front text');
    if (!t) continue;
    const m = /scale\\(([0-9.]+)\\)/.exec(el.style.transform);
    const scale = m ? Number(m[1]) : 1;
    out[el.dataset.key] = Number(t.getAttribute('font-size')) * el.offsetWidth * scale / 250;
  }
  return out;
})()"""


def check(name, L, fonts, moment, seated):
    problems = []
    a, slots, me, w, h = L["areas"], L["slots"], L["me"], L["w"], L["h"]
    rect = lambda s: {"x": s["x"], "y": s["y"], "w": s["w"], "h": s["w"] * ASPECT}
    hand = [rect(s) for s in slots if s["zone"] == f"hand:{me}"]
    mid = [(s["zone"], rect(s)) for s in slots if s["zone"] == "prompt" or s["zone"].startswith("group:") or s["zone"].startswith("played:")]
    for s in slots:
        r = rect(s)
        below = r["h"] * 0.55 if s["zone"] == f"hand:{me}" and moment != "play" else 0
        if r["x"] < -2 or r["y"] < -2 or r["x"] + r["w"] > w + 2 or r["y"] + r["h"] > h + 2 + below:
            problems.append(f"card in {s['zone']} off screen")
    if moment == "play":
        for i, c1 in enumerate(hand):
            for c2 in hand[i + 1:]:
                if overlaps(c1, c2):
                    problems.append("hand cards overlap")
    for i, (z1, r1) in enumerate(mid):
        for z2, r2 in mid[i + 1:]:
            if z1 != z2 and overlaps(r1, r2):
                problems.append(f"{z1} overlaps {z2}")
        if any(overlaps(r1, c) for c in hand):
            problems.append(f"{z1} runs into your hand")
        for pid, seat in a["seats"].items():
            if overlaps(r1, seat):
                problems.append(f"{z1} overlaps {pid}'s seat")
    for pid, seat in a["seats"].items():
        if any(overlaps(seat, c) for c in hand):
            problems.append(f"your hand overlaps {pid}'s seat")
    by_zone = {}
    for s in slots:
        f = fonts.get(s["key"])
        if f:
            key = "hand" if s["zone"] == f"hand:{me}" else "prompt" if s["zone"] == "prompt" else "answers"
            by_zone.setdefault(key, []).append(f)
    least = {k: min(v) for k, v in by_zone.items()}
    small = h < 680
    # Many answers of two cards each (eight players on a Pick 2) on a phone: smaller, and a tap on one reads it out
    # in the hint bubble. Reported against a lower floor.
    crowded = moment == "judge" and len([s for s in slots if s["zone"].startswith("group:")]) >= 12 and w < 760
    need = {"play": {"hand": 8.5 if small else 10, "prompt": 11},
            "judge": {"answers": (6.5 if small else 8) if crowded else 9 if small else 10.5, "prompt": 9}}.get(moment, {})
    for k, n in need.items():
        if k == "hand" and not seated:
            continue
        if k in least and least[k] < n:
            problems.append(f"{k} words {least[k]:.1f}px (want {n})")
    hw = max([c["w"] for c in hand], default=0)
    line = f"{name:20} {moment:6} table {w}x{h}: hand {hw:.0f}px, words " + ", ".join(f"{k} {v:.1f}px" for k, v in sorted(least.items()))
    return line, problems


def main():
    os.makedirs(OUT, exist_ok=True)
    report, failures = [], []
    for players, two in ((5, False), (9, True)):
        with Browser(412, 915) as b, Browser(1920, 1080) as screen:
            b.open(BASE + "/", local={"jcClient": "measure0001", "jcName": "Me"})
            b.wait_for("!!(window.jcView && window.jcView() && window.jcView().you)")
            me = b.eval("window.jcView().you")
            s = setup(me, players, two)
            screen.open(BASE + "/", local={"jcClient": "screen00001", "jcName": "Table", "jcTable": "1"})
            judge = s["vars"]["judge"]
            others = [p["id"] for p in s["players"] if p["id"] not in (judge, me)]
            for moment in ("play", "judge", "scored"):
                if moment == "play":
                    s = play_all(s, others[: len(others) // 2])
                elif moment == "judge":
                    s = play_all(s, others[len(others) // 2:] + [me])
                    act({"type": "choose", "by": judge, "choice": "go"})
                else:
                    act({"type": "choose", "by": judge, "choice": "winner", "value": "2"})
                for browser, seated in ((b, True), (screen, False)):
                    for name, vw, vh in SCREENS:
                        browser.call("Emulation.setDeviceMetricsOverride", width=vw, height=vh, deviceScaleFactor=2, mobile=vw < 1000)
                        time.sleep(0.7)
                        L = browser.eval("window.jcLayout && window.jcLayout()")
                        if not L or "prompt" not in L["areas"]["extra"]:
                            failures.append(f"{name}: no Say What? layout")
                            continue
                        fonts = browser.eval(FONT_JS)
                        line, problems = check(name, L, fonts, moment, seated)
                        report.append(f"{players}p {'seated' if seated else 'table '} {line}")
                        failures += [f"{name}, {'seated' if seated else 'table'}, {players} players, {moment}: {p}" for p in dict.fromkeys(problems)]
                        browser.screenshot(os.path.join(OUT, f"{players}p-{moment}-{'seated' if seated else 'table'}-{name.replace(' ', '-')}.png"))
    print("\n".join(report))
    print("\n".join(failures) if failures else "All checks passed.")
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
