# SPDX-License-Identifier: GPL-3.0-or-later
"""
Measures the web client's free-play table at every screen size, as FreePlayLayoutTest does for Android: everything on
screen, piles clear of each other, of your area, your hand and the seats, the grid the right size, piles beyond it in
the strip, cards big enough to read. Writes a screenshot per size to the output folder.

    ./gradlew :devhost:writeClasspath
    java -cp "$(cat devhost/build/classpath.txt)" io.github.amruthwo.justcards.devhost.MainKt 8090 &
    python3 tools/webtest/freeplay.py 8090 /tmp/shots
"""
import json
import os
import sys
import time
import urllib.request

sys.path.insert(0, os.path.dirname(__file__))
from cdp import Browser  # noqa: E402

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8090
OUT = sys.argv[2] if len(sys.argv) > 2 else "/tmp/jc-freeplay"
BASE = f"http://127.0.0.1:{PORT}"
ASPECT = 1.4

# Browser viewports (CSS px): the table is what is left after the page's bars.
SCREENS = [
    ("S24 upright", 412, 915), ("S24 on its side", 915, 412), ("S23 upright", 360, 780), ("small phone", 360, 640),
    ("tablet upright", 800, 1280), ("tablet on its side", 1280, 800), ("laptop", 1440, 900), ("table screen", 1920, 1080),
]


def post(path, body=""):
    req = urllib.request.Request(BASE + path, data=body.encode(), method="POST")
    return urllib.request.urlopen(req).read().decode()


def get(path):
    return urllib.request.urlopen(BASE + path).read().decode()


def act(a):
    r = post("/dev/act", json.dumps(a))
    if r != "ok":
        raise RuntimeError(f"{a}: {r}")


def setup(me, players):
    """Seven cards each from two decks; piles of every look; your area two rows deep; piles beyond a phone's grid."""
    s = json.loads(get("/dev/state"))
    # Exactly [players] at the table: the desk, you, and stand-ins (a run before may have left more).
    keep = {"host", me}
    s["players"] = [p for p in s["players"] if p["id"] in keep]
    s["zones"] = [z for z in s["zones"] if z["kind"] != "hand" or z.get("owner") in keep]
    have = [p["id"] for p in s["players"]]
    for i in range(len(have), players):
        pid = f"p{i + 1}"
        s["players"].append({"id": pid, "name": f"P{i + 1}", "emoji": "🙂", "color": i % 8 + 1})
        s["zones"].append({"id": f"hand:{pid}", "kind": "hand", "visibility": "owner", "layout": "fan", "owner": pid, "cards": []})
    post("/dev/load", json.dumps(s))
    post("/dev/new", "double")
    s = json.loads(get("/dev/state"))
    ids = [p["id"] for p in s["players"]]
    act({"type": "deal", "by": me, "from": "deck", "to": [f"hand:{p}" for p in ids], "count": 7})
    act({"type": "draw", "by": me, "from": "deck", "to": "spot:2,0", "count": 5})
    act({"type": "pile", "by": me, "zone": "spot:2,0", "look": "row"})
    act({"type": "draw", "by": me, "from": "deck", "to": "spot:5,1", "count": 6})
    act({"type": "pile", "by": me, "zone": "spot:5,1", "look": "column"})
    act({"type": "draw", "by": me, "from": "deck", "to": "spot:3,2", "count": 4, "up": False})
    act({"type": "draw", "by": me, "from": "deck", "to": "spot:7,2", "count": 2})
    act({"type": "draw", "by": me, "from": "deck", "to": "spot:9,3", "count": 1})
    act({"type": "draw", "by": me, "from": "deck", "to": "discard", "count": 3})
    s = json.loads(get("/dev/state"))
    hand = [c["id"] for c in next(z for z in s["zones"] if z["id"] == f"hand:{me}")["cards"]]
    act({"type": "move", "by": me, "cards": hand[:3], "to": f"area:{me}:0"})
    act({"type": "move", "by": me, "cards": hand[3:5], "to": f"area:{me}:1"})
    act({"type": "draw", "by": me, "from": "deck", "to": f"hand:{me}", "count": 5})
    other = next(p for p in ids if p not in (me, "host"))
    oh = [c["id"] for c in next(z for z in s["zones"] if z["id"] == f"hand:{other}")["cards"]]
    act({"type": "move", "by": other, "cards": oh[:3], "to": f"area:{other}:0"})


def overlaps(a, b, m=1):
    return a["x"] + m < b["x"] + b["w"] and b["x"] + m < a["x"] + a["w"] and a["y"] + m < b["y"] + b["h"] and b["y"] + m < a["y"] + a["h"]


def check(name, L, seated, players, ring):
    problems = []
    a, slots, me, w, h = L["areas"], L["slots"], L["me"], L["w"], L["h"]
    g = a["grid"]
    cols, rows = (g["cols"], g["rows"])
    expect = ((10, 4) if w > h else (8, 3)) if ring else (6, 3) if (w < h and w < 600) else (8, 3)
    if (cols, rows) != expect:
        problems.append(f"grid {cols}x{rows}, expected {expect[0]}x{expect[1]}")
    hand = f"hand:{me}"
    hand_cards = []
    for s in slots:
        if not s["shown"]:
            continue
        below = s["w"] * ASPECT * 0.25 if s["zone"] == hand else 0
        if s["x"] < -2 or s["y"] < -2 or s["x"] + s["w"] > w + 2 or s["y"] + s["w"] * ASPECT > h + 2 + below:
            problems.append(f"card {s['key']} in {s['zone']} off screen")
        if s["zone"] == hand:
            hand_cards.append({"x": s["x"], "y": s["y"], "w": s["w"], "h": s["w"] * ASPECT})
    for zid, r in a["chips"].items():
        if r["x"] < -1 or r["y"] < -1 or r["x"] + r["w"] > w + 1 or r["y"] + r["h"] > h + 1:
            problems.append(f"handle of {zid} off screen")
    grid_piles = {k: v for k, v in a["extra"].items() if k in ("deck", "discard") or k.startswith("spot:")}
    rows_ = [v for k, v in a["extra"].items() if k.startswith(f"area:{me}:")] + ([a["newRow"]["r"]] if a.get("newRow") else [])
    hand_top = min([c["y"] for c in hand_cards], default=h)
    keys = sorted(grid_piles)
    for i, k1 in enumerate(keys):
        r1 = grid_piles[k1]
        for k2 in keys[i + 1:]:
            if overlaps(r1, grid_piles[k2]):
                problems.append(f"{k1} overlaps {k2}")
        for r2 in rows_:
            if overlaps(r1, r2):
                problems.append(f"{k1} overlaps your area")
        if r1["y"] + r1["h"] > hand_top + 1:
            problems.append(f"{k1} runs into your hand")
        for pid, seat in a["seats"].items():
            if overlaps(r1, seat):
                problems.append(f"{k1} overlaps {pid}'s seat")
    for r in rows_:
        if any(overlaps(c, r) for c in hand_cards):
            problems.append("your area runs into your hand")
        for pid, seat in a["seats"].items():
            if overlaps(r, seat):
                problems.append(f"your area overlaps {pid}'s seat")
    beyond = sum(1 for k in grid_piles if k.startswith("spot:") and (int(k[5:].split(",")[0]) >= cols or int(k.split(",")[1]) >= rows))
    if (beyond > 0) != bool(a.get("strip")):
        problems.append(f"strip shown: {bool(a.get('strip'))}, piles beyond: {beyond}")
    cw = a["cardW"]
    area_w = max([s["w"] for s in slots if s["zone"].startswith(f"area:{me}:")], default=0)
    crowded = len({round(s["y"]) for s in a["seats"].values()}) > 1 and not w > h * 1.15
    # A very short table (a 360 x 640 phone less the page's bars) or seven players on a short one: reported only.
    if not (h < 560 or (h < 680 and players > 4)):
        least = 32 if h < 640 else 34 if crowded else 40
        if cw < least:
            problems.append(f"grid cards {cw:.0f}px")
        if seated and area_w < (28 if h < 640 else 32):
            problems.append(f"area cards {area_w:.0f}px")
    line = f"{name:20} {'seated' if seated else 'table':7} {players} players: table {w}x{h}, grid {cols}x{rows}, cards {cw:.0f}px, area {area_w:.0f}px, strip {beyond if a.get('strip') else '-'}"
    return line, problems


def main():
    os.makedirs(OUT, exist_ok=True)
    report, failures = [], []
    for players in (4, 7):
        with Browser(412, 915) as b, Browser(1920, 1080) as screen:
            b.open(BASE + "/", local={"jcClient": "measure0001", "jcName": "Me"})
            b.wait_for("!!(window.jcView && window.jcView() && window.jcView().you)")
            me = b.eval("window.jcView().you")
            setup(me, players)
            screen.open(BASE + "/", local={"jcClient": "screen00001", "jcName": "Table", "jcTable": "1"})
            for (browser, seated) in ((b, True), (screen, False)):
                for name, vw, vh in SCREENS:
                    browser.call("Emulation.setDeviceMetricsOverride", width=vw, height=vh, deviceScaleFactor=2, mobile=vw < 1000)
                    time.sleep(0.6)
                    L = browser.eval("window.jcLayout && window.jcLayout()")
                    if not L or not L["areas"].get("grid"):
                        failures.append(f"{name}: no free-play layout")
                        continue
                    ring = not seated and L["w"] >= 600 and L["h"] >= 440
                    line, problems = check(name, L, seated, players, ring)
                    report.append(line)
                    failures += [f"{name}, {'seated' if seated else 'table'}, {players} players: {p}" for p in dict.fromkeys(problems)]
                    browser.screenshot(os.path.join(OUT, f"{players}p-{'seated' if seated else 'table'}-{name.replace(' ', '-')}.png"))
    print("\n".join(report))
    print("\n".join(failures) if failures else "All checks passed.")
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
