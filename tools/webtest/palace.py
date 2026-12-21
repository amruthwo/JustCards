# SPDX-License-Identifier: GPL-3.0-or-later
"""
Measures the web client's Palace (beating@1) and Fan Tan (sevens@1) tables at every screen size, with few and many
players, as PalaceSevensLayoutTest does for Android: every card placed and on screen, table cards face up over face
down in front of each seat, the three piles apart, your table cards above your hand; the four suit rows in rank order
with every index showing, clear of the seats, the pot and your hand. Then plays with real pointer events: a hand card
dragged onto a face-up card swaps them, Ready, a card selected and played; in Fan Tan a card played by tap and button.
Writes a screenshot per size to the output folder.

    ./gradlew :devhost:writeClasspath
    java -cp "$(cat devhost/build/classpath.txt)" io.github.amruthwo.justcards.devhost.MainKt 8090 &
    python3 tools/webtest/palace.py 8090 /tmp/shots

The games come from the gallery packs (tools/make-family-packs.py, tools/build-packs.sh).
"""
import json
import os
import sys
import time
import urllib.request

sys.path.insert(0, os.path.dirname(__file__))
from cdp import Browser  # noqa: E402

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8090
OUT = sys.argv[2] if len(sys.argv) > 2 else "/tmp/jc-palace"
BASE = f"http://127.0.0.1:{PORT}"
ASPECT = 1.4
DROP = 0.22
STEP = 0.34
RANKS = {"A": 1, "J": 11, "Q": 12, "K": 13}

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


def pack(name):
    path = os.path.join(os.path.dirname(__file__), "..", "..", "docs", "gallery", "packs", f"justcards.{name}-1.jcdx")
    return "pack:" + post("/dev/pack", open(path, "rb").read())


def wait(cond, timeout=20.0):
    end = time.time() + timeout
    while time.time() < end:
        s = state()
        if cond(s):
            return s
        time.sleep(0.2)
    return state()


def overlaps(a, b, m=0.5):
    return a["x"] + m < b["x"] + b["w"] and b["x"] + m < a["x"] + a["w"] and a["y"] + m < b["y"] + b["h"] and b["y"] + m < a["y"] + a["h"]


def on_screen(sl, w, h):
    return sl["x"] >= -2 and sl["y"] >= -2 and sl["x"] + sl["w"] <= w + 2 and sl["y"] + sl["w"] * ASPECT <= h + 2


def placed_all(s, slots, w, h, problems):
    for z in s["zones"]:
        mine = [sl for sl in slots if sl["zone"] == z["id"]]
        if len(mine) != len(z["cards"]):
            problems.append(f"{z['id']}: {len(mine)} of {len(z['cards'])} cards placed")
        for sl in mine:
            if sl["shown"] and not on_screen(sl, w, h):
                problems.append(f"a card in {z['id']} off screen")


def hand_top(L, me):
    ys = [sl["y"] for sl in L["slots"] if sl["zone"] == f"hand:{me}"]
    return min(ys) if ys else L["areas"]["hand"]["y"]


def check_palace(name, L, s):
    problems = []
    slots, a, w, h, me = L["slots"], L["areas"], L["w"], L["h"], L["me"]
    placed_all(s, slots, w, h, problems)
    for p in s["players"]:
        down = sorted([sl for sl in slots if sl["zone"] == f"down:{p['id']}"], key=lambda x: x["index"])
        up = sorted([sl for sl in slots if sl["zone"] == f"up:{p['id']}"], key=lambda x: x["index"])
        for u, d in zip(up, down):
            if abs(u["x"] - d["x"]) > 0.5 or abs((u["y"] - d["y"]) - d["w"] * ASPECT * DROP) > 1.5 or u["z"] <= d["z"]:
                problems.append("a face-up table card isn't over its face-down one")
        seat = a["seats"].get(p["id"])
        if p["id"] != me and seat:
            for sl in down + up:
                if sl["x"] < seat["x"] - 1 or sl["x"] + sl["w"] > seat["x"] + seat["w"] + 1 or sl["y"] + sl["w"] * ASPECT > seat["y"] + seat["h"] + 1:
                    problems.append(f"{p['name']}'s table cards outside their seat")
    piles = [a["deck"], a["discard"], a["piles"]["burned"]] if a.get("piles") else [a["deck"], a["discard"]]
    if not a.get("piles"):
        problems.append("no burned pile")
    for k, p in enumerate(piles):
        for q in piles[k + 1:]:
            if overlaps(p, q):
                problems.append("piles overlap")
        for pid, seat in a["seats"].items():
            if overlaps(p, seat):
                problems.append("a pile overlaps a seat")
    mine = a["extra"].get(f"up:{me}")
    my = None
    if mine:
        my = mine["h"] / (1 + DROP) / ASPECT
        for p in piles:
            if overlaps(p, mine):
                problems.append("my table cards overlap a pile")
        if mine["y"] + mine["h"] > hand_top(L, me) + 1:
            problems.append("my table cards run into my hand")
        # A phone's browser leaves the table little height (header, status, hint bubble, dock): 30 px is the floor.
        if my < 30:
            problems.append(f"my table cards {my:.0f}px wide")
    if a["cardW"] < 32:
        problems.append(f"pile cards {a['cardW']:.0f}px wide")
    return f"{name:20} {w}x{h}: piles {a['cardW']:.0f}px, my table cards {my and round(my) or '-'}px", problems


def check_sevens(name, L, s):
    problems = []
    slots, a, w, h, me = L["slots"], L["areas"], L["w"], L["h"], L["me"]
    placed_all(s, slots, w, h, problems)
    rows = [z for z in s["zones"] if z["id"].startswith("row:")]
    rects = [a["extra"][z["id"]] for z in rows]
    cw = rects[0]["h"] / ASPECT
    for z, r in zip(rows, rects):
        cards = sorted([(RANKS.get(s["cards"][str(sl["card"]["id"])]["rank"]) or int(s["cards"][str(sl["card"]["id"])]["rank"]), sl) for sl in slots if sl["zone"] == z["id"]], key=lambda x: x[0])
        for _, sl in cards:
            if sl["x"] < r["x"] - 0.5 or sl["x"] + sl["w"] > r["x"] + r["w"] + 0.5:
                problems.append(f"{z['id']}: a card outside its row")
        for (v1, p), (v2, q) in zip(cards, cards[1:]):
            if q["x"] <= p["x"] or q["z"] <= p["z"]:
                problems.append(f"{z['id']}: not in rank order")
            if (q["x"] - p["x"]) / (v2 - v1) < STEP * p["w"] - 0.5:
                problems.append(f"{z['id']}: an index hidden")
    for k, p in enumerate(rects):
        for q in rects[k + 1:]:
            if overlaps(p, q) and (q["y"] - p["y"]) < p["h"] * 0.55 - 0.5:
                problems.append("rows overlap too much")
        for seat in a["seats"].values():
            if overlaps(p, seat):
                problems.append("a row overlaps a seat")
        if overlaps(p, a["extra"]["pot"]):
            problems.append("the pot line overlaps a row")
        if any(sl["zone"] == f"hand:{me}" for sl in slots) and p["y"] + p["h"] > hand_top(L, me) + 1:
            problems.append("a row runs into my hand")
    if cw < 30:
        problems.append(f"row cards {cw:.0f}px wide")
    layout = ("2 x 2" if abs(rects[0]["y"] - rects[1]["y"]) < 0.5 else "4 rows") + (" overlapping" if any(q["y"] > p["y"] and q["y"] < p["y"] + p["h"] for p, q in zip(rects, rects[1:])) else "")
    return f"{name:20} {w}x{h}: {layout}, row cards {cw:.0f}px", problems


def measure(b, label, check, report, failures):
    s = state()
    for name, vw, vh in SCREENS:
        b.call("Emulation.setDeviceMetricsOverride", width=vw, height=vh, deviceScaleFactor=2, mobile=vw < 1000)
        time.sleep(0.6)
        L = b.eval("window.jcLayout && window.jcLayout()")
        line, problems = check(name, L, s)
        report.append(f"{label}: {line}")
        failures += [f"{label}, {name}: {p}" for p in dict.fromkeys(problems)]
        b.screenshot(os.path.join(OUT, f"{label.replace(' ', '-')}-{name.replace(' ', '-')}.png"))


def page_point(b, sl, fy=0.5, L=None):
    """A point on card [sl]: its middle, or with L, the middle of the strip the next card in its zone leaves showing."""
    box = b.eval("(() => { const r = document.getElementById('table').getBoundingClientRect(); return {x: r.left, y: r.top}; })()")
    shown = sl["w"]
    if L:
        nxt = [x["x"] for x in L["slots"] if x["zone"] == sl["zone"] and x["z"] > sl["z"] and x["x"] > sl["x"] and abs(x["y"] - sl["y"]) < sl["w"]]
        if nxt:
            shown = min(shown, min(nxt) - sl["x"])
    return box["x"] + sl["x"] + shown / 2, box["y"] + sl["y"] + sl["w"] * ASPECT * fy


def tap_button(b, text):
    r = b.eval(f"""(() => {{ const el = [...document.querySelectorAll('button')].find((x) => x.offsetParent && x.textContent.trim().startsWith({json.dumps(text)}));
        if (!el) return null; const r = el.getBoundingClientRect(); return {{x: r.left + r.width / 2, y: r.top + r.height / 2}}; }})()""")
    if r:
        b.tap(r["x"], r["y"])
    return r is not None


def slot_of(L, cid):
    return next(x for x in L["slots"] if x["card"].get("id") == cid)


def play_palace(b, me, failures):
    b.call("Emulation.setDeviceMetricsOverride", width=412, height=915, deviceScaleFactor=2, mobile=True)
    post("/dev/game", f"{pack('palace')} 11 3")
    s = wait(lambda s: s["vars"].get("phase") == "swap")
    time.sleep(0.8)
    L = b.eval("window.jcLayout()")
    h0 = zone(s, f"hand:{me}")["cards"][0]["id"]
    u1 = zone(s, f"up:{me}")["cards"][1]["id"]
    b.drag(*page_point(b, slot_of(L, h0), 0.5, L), *page_point(b, slot_of(L, u1), 0.6))
    time.sleep(0.6)
    s = state()
    if zone(s, f"up:{me}")["cards"][1]["id"] != h0 or u1 not in [c["id"] for c in zone(s, f"hand:{me}")["cards"]]:
        failures.append("Palace: dragging a hand card onto a face-up card didn't swap them")
    if not tap_button(b, "Ready"):
        failures.append("Palace: no Ready button")
    s = wait(lambda s: s["vars"].get("phase") == "play" and s.get("turn") == me)
    if s.get("turn") != me:
        failures.append("Palace: never my turn")
        return
    time.sleep(0.8)
    view = b.eval("window.jcView()")
    opts = [o for o in view["game"]["options"] if o["label"] == "Play" and o.get("enabled", True)]
    if not opts:
        failures.append("Palace: nothing to play on my turn (seed)")
        return
    ids = opts[0]["cards"]
    L = b.eval("window.jcLayout()")
    before = len(zone(s, "discard")["cards"]) + len(zone(s, "burned")["cards"])
    for cid in ids:
        b.tap(*page_point(b, slot_of(L, cid), 0.3, L))
        time.sleep(0.3)
        L = b.eval("window.jcLayout()")
    if not tap_button(b, "Play"):
        failures.append("Palace: no Play button for the selected cards")
    time.sleep(0.8)
    s = state()
    if len(zone(s, "discard")["cards"]) + len(zone(s, "burned")["cards"]) < before + len(ids):
        failures.append(f"Palace: selecting {len(ids)} card(s) and tapping Play didn't play them")
    b.screenshot(os.path.join(OUT, "palace-played-S24-upright.png"))


def play_fan_tan(b, me, failures):
    b.call("Emulation.setDeviceMetricsOverride", width=412, height=915, deviceScaleFactor=2, mobile=True)
    for seed in range(1, 40):
        post("/dev/game", f"{pack('fan-tan')} {seed} 4")
        s = wait(lambda s: s.get("turn") == me, 15)
        view = b.eval("window.jcView()")
        time.sleep(0.6)
        view = b.eval("window.jcView()")
        opts = [o for o in view["game"]["options"] if o["label"] == "Play" and o.get("enabled", True)]
        if opts:
            break
    else:
        failures.append("Fan Tan: no deal where I could play")
        return
    cid = opts[0]["cards"][0]
    rows = sum(len(z["cards"]) for z in s["zones"] if z["id"].startswith("row:"))
    L = b.eval("window.jcLayout()")
    b.tap(*page_point(b, slot_of(L, cid), 0.3, L))
    time.sleep(0.3)
    if not tap_button(b, "Play"):
        failures.append("Fan Tan: no Play button")
    time.sleep(0.8)
    s = state()
    if sum(len(z["cards"]) for z in s["zones"] if z["id"].startswith("row:")) < rows + 1:
        failures.append("Fan Tan: tapping a card and Play didn't put it on a row")
    b.screenshot(os.path.join(OUT, "fan-tan-played-S24-upright.png"))


def main():
    os.makedirs(OUT, exist_ok=True)
    report, failures = [], []
    with Browser(412, 915) as b:
        b.open(BASE + "/", local={"jcClient": "measure0002", "jcName": "Me"})
        b.wait_for("!!(window.jcView && window.jcView() && window.jcView().you)")
        me = b.eval("window.jcView().you")
        palace, fan = pack("palace"), pack("fan-tan")
        for n in (2, 5):
            post("/dev/game", f"{palace} 7 {n}")
            wait(lambda s: s["vars"].get("phase") == "swap")
            measure(b, f"Palace {n} swap", check_palace, report, failures)
            post("/dev/act", json.dumps({"type": "choose", "by": me, "choice": "ready"}))
            wait(lambda s: s["vars"].get("phase") == "play" and s.get("turn") == me)
            measure(b, f"Palace {n} play", check_palace, report, failures)
        for n in (3, 8):
            post("/dev/game", f"{fan} 5 {n}")
            wait(lambda s: s.get("turn") == me)
            measure(b, f"Fan Tan {n}", check_sevens, report, failures)
        play_palace(b, me, failures)
        play_fan_tan(b, me, failures)
    print("\n".join(report))
    print("\n".join(failures) if failures else "All checks passed.")
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
