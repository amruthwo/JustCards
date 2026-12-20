# SPDX-License-Identifier: GPL-3.0-or-later
"""
Measures the web client's pyramid (pairs@1) at every screen size, as PyramidLayoutTest does for Android: every card on
screen, the rows half a card apart and the cards of a row side by side, the piles clear of the pyramid, cards at
least 40 px wide. Then plays with real pointer events: a king comes off with a tap, a pair with two taps, a pair by
dragging one card onto the other, and a tap on the stock turns a card. Writes a screenshot per size to the output folder.

    ./gradlew :devhost:writeClasspath
    java -cp "$(cat devhost/build/classpath.txt)" io.github.amruthwo.justcards.devhost.MainKt 8090 &
    python3 tools/webtest/pyramid.py 8090 /tmp/shots

The game comes from the gallery pack docs/gallery/packs/justcards.pyramid-1.jcdx (tools/make-solitaire-packs.py).
"""
import json
import os
import sys
import time
import urllib.request

sys.path.insert(0, os.path.dirname(__file__))
from cdp import Browser  # noqa: E402

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8090
OUT = sys.argv[2] if len(sys.argv) > 2 else "/tmp/jc-pyramid"
BASE = f"http://127.0.0.1:{PORT}"
ASPECT = 1.4
STEP = 0.5

SCREENS = [
    ("S24 upright", 412, 915), ("S24 on its side", 915, 412), ("S23 upright", 360, 780), ("small phone", 360, 640),
    ("tablet upright", 800, 1280), ("tablet on its side", 1280, 800), ("laptop", 1440, 900), ("table screen", 1920, 1080),
]


def post(path, body=b""):
    req = urllib.request.Request(BASE + path, data=body if isinstance(body, bytes) else body.encode(), method="POST")
    return urllib.request.urlopen(req).read().decode()


def state():
    return json.loads(urllib.request.urlopen(BASE + "/dev/state").read().decode())


def zone(s, zid):
    return next((z for z in s["zones"] if z["id"] == zid), None)


def value(s, cid):
    r = s["cards"][str(cid)]["rank"]
    return {"A": 1, "J": 11, "Q": 12, "K": 13}.get(r) or int(r)


def setup(me, seed):
    path = os.path.join(os.path.dirname(__file__), "..", "..", "docs", "gallery", "packs", "justcards.pyramid-1.jcdx")
    game = "pack:" + post("/dev/pack", open(path, "rb").read())
    s = state()
    s["players"] = [{"id": me, "name": "Me", "emoji": "🙂", "color": 1}]
    s["zones"] = [z for z in s["zones"] if z["kind"] != "hand"] + [{"id": f"hand:{me}", "kind": "hand", "visibility": "owner", "layout": "fan", "owner": me, "cards": []}]
    post("/dev/load", json.dumps(s))
    post("/dev/game", f"{game} {seed} all")
    return state()


def overlaps(a, b, m=0.5):
    return a["x"] + m < b["x"] + b["w"] and b["x"] + m < a["x"] + a["w"] and a["y"] + m < b["y"] + b["h"] and b["y"] + m < a["y"] + a["h"]


def check(name, L, s):
    problems = []
    slots, a, w, h = L["slots"], L["areas"], L["w"], L["h"]
    by_id = {sl["card"].get("id"): sl for sl in slots}
    cw = a["cardW"]
    ch = cw * ASPECT
    # Every card of each pile placed (face-down stock cards have no id in the view), and on screen.
    for zid in ("pyramid", "deck", "discard", "out"):
        n = len(zone(s, zid)["cards"])
        placed = [sl for sl in slots if sl["zone"] == zid]
        if len(placed) != n:
            problems.append(f"{zid}: {len(placed)} of {n} cards placed")
        for sl in placed:
            if sl["x"] < -2 or sl["y"] < -2 or sl["x"] + sl["w"] > w + 2 or sl["y"] + ch > h + 2:
                problems.append(f"a card in {zid} off screen")
    grid = [int(x) for x in s["vars"]["grid"].split(",")]
    left = {c["id"] for c in zone(s, "pyramid")["cards"]}
    i, ys = 0, {}
    for r in range(7):
        row = [by_id[c] for c in grid[i:i + r + 1] if c in left]
        i += r + 1
        for sl in row:
            ys.setdefault(r, sl["y"])
            if abs(sl["y"] - ys[r]) > 0.5:
                problems.append(f"row {r} not level")
        for p, q in zip(row, row[1:]):
            if p["x"] + p["w"] >= q["x"]:
                problems.append(f"row {r} cards touch")
    rows = sorted(ys)
    for r1, r2 in zip(rows, rows[1:]):
        if abs((ys[r2] - ys[r1]) - (r2 - r1) * STEP * ch) > 0.5:
            problems.append(f"rows {r1} and {r2} not half a card apart")
    piles = [a["deck"], a["discard"], a["extra"]["out"]]
    for p in piles:
        if overlaps(p, a["table"]):
            problems.append("a pile overlaps the pyramid")
    for k, p in enumerate(piles):
        for q in piles[k + 1:]:
            if overlaps(p, q):
                problems.append("piles overlap")
    if cw < 40:
        problems.append(f"cards {cw:.0f}px wide")
    return f"{name:20} table {w}x{h}: cards {cw:.0f}px, pyramid {a['table']['w']:.0f}x{a['table']['h']:.0f}", problems


def centre(b, L, cid):
    """The page point at the middle of the visible top half of card [cid] (the part no lower row covers)."""
    sl = next(x for x in L["slots"] if x["card"].get("id") == cid)
    box = b.eval("(() => { const r = document.getElementById('table').getBoundingClientRect(); return {x: r.left, y: r.top}; })()")
    return box["x"] + sl["x"] + sl["w"] / 2, box["y"] + sl["y"] + sl["w"] * ASPECT * 0.25


def free(s):
    grid = [int(x) for x in s["vars"]["grid"].split(",")]
    left = {c["id"] for c in zone(s, "pyramid")["cards"]}
    out, i = [], 0
    for r in range(7):
        for k in range(r + 1):
            if grid[i] in left and (r == 6 or (grid[i + r + 1] not in left and grid[i + r + 2] not in left)):
                out.append(grid[i])
            i += 1
    return out


def play(b, failures):
    """Taps and drags with real pointer events on the S24 upright."""
    b.call("Emulation.setDeviceMetricsOverride", width=412, height=915, deviceScaleFactor=2, mobile=True)
    me = b.eval("window.jcView().you")
    # A deal whose bottom row holds a king and a pair.
    for seed in range(1, 300):
        s = setup(me, seed)
        f = free(s)
        kings = [c for c in f if value(s, c) == 13]
        pairs = [(x, y) for x in f for y in f if x < y and value(s, x) + value(s, y) == 13]
        if kings and len(pairs) >= 2 and len({c for p in pairs[:2] for c in p}) == 4:
            break
    else:
        failures.append("no deal with a king and two pairs showing")
        return
    time.sleep(0.8)
    L = b.eval("window.jcLayout()")
    b.tap(*centre(b, L, kings[0]))
    time.sleep(0.6)
    s = state()
    if kings[0] not in [c["id"] for c in zone(s, "out")["cards"]]:
        failures.append("tapping a free king didn't take it off")
    x, y = pairs[0]
    L = b.eval("window.jcLayout()")
    b.tap(*centre(b, L, x))
    time.sleep(0.4)
    L = b.eval("window.jcLayout()")
    b.tap(*centre(b, L, y))
    time.sleep(0.6)
    s = state()
    if not {x, y} <= {c["id"] for c in zone(s, "out")["cards"]}:
        failures.append("tapping one card then its partner didn't take the pair off")
    x, y = pairs[1]
    L = b.eval("window.jcLayout()")
    b.drag(*centre(b, L, x), *centre(b, L, y))
    time.sleep(0.6)
    s = state()
    if not {x, y} <= {c["id"] for c in zone(s, "out")["cards"]}:
        failures.append("dragging a card onto its partner didn't take the pair off")
    before = len(zone(s, "discard")["cards"])
    L = b.eval("window.jcLayout()")
    stock = zone(s, "deck")["cards"][-1]["id"]
    if not any(value(s, stock) + value(s, c) == 13 for c in free(s)) and value(s, stock) != 13:
        b.tap(*centre(b, L, stock))
        time.sleep(0.6)
        if len(zone(state(), "discard")["cards"]) != before + 1:
            failures.append("tapping the stock didn't turn a card")
    b.screenshot(os.path.join(OUT, "played-S24-upright.png"))


def main():
    os.makedirs(OUT, exist_ok=True)
    report, failures = [], []
    with Browser(412, 915) as b:
        b.open(BASE + "/", local={"jcClient": "measure0001", "jcName": "Me"})
        b.wait_for("!!(window.jcView && window.jcView() && window.jcView().you)")
        me = b.eval("window.jcView().you")
        s = setup(me, 5)
        for name, vw, vh in SCREENS:
            b.call("Emulation.setDeviceMetricsOverride", width=vw, height=vh, deviceScaleFactor=2, mobile=vw < 1000)
            time.sleep(0.7)
            L = b.eval("window.jcLayout && window.jcLayout()")
            if not L or "out" not in L["areas"]["extra"]:
                failures.append(f"{name}: no pyramid layout")
                continue
            line, problems = check(name, L, s)
            report.append(line)
            failures += [f"{name}: {p}" for p in dict.fromkeys(problems)]
            b.screenshot(os.path.join(OUT, f"pyramid-{name.replace(' ', '-')}.png"))
        play(b, failures)
    print("\n".join(report))
    print("\n".join(failures) if failures else "All checks passed.")
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
