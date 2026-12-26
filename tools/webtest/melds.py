# SPDX-License-Identifier: GPL-3.0-or-later
"""
Dragging cards onto melds in Ladder Rummy, and the magnifying glass, with real pointer events: a queen dropped on
anyone's queens, a card dropped on the wrong end of a run, two selected cards dropped together, a goal laid down by
dropping its cards on the open table, a card that doesn't fit (refused, stays in hand), a discard; then the lens
shown while held, over the right card, moving no card or jumping, and gone when let go; then ten people's melds, folded,
on four screens: held open, slid from one to the next, and dropped on. Takes about 40 seconds.

    ./gradlew :web:bundle :devhost:writeClasspath
    java -cp "$(cat devhost/build/classpath.txt)" io.github.amruthwo.justcards.devhost.MainKt 8091 &
    python3 tools/webtest/melds.py 8091 /tmp/shots
"""
import json
import os
import sys
import time
import urllib.request

sys.path.insert(0, os.path.dirname(__file__))
from cdp import Browser  # noqa: E402

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8091
OUT = sys.argv[2] if len(sys.argv) > 2 else "/tmp/jc-melds"
BASE = f"http://127.0.0.1:{PORT}"
fails = []


def post(path, body=""):
    return urllib.request.urlopen(urllib.request.Request(BASE + path, data=body.encode(), method="POST")).read().decode()


def state():
    return json.loads(urllib.request.urlopen(BASE + "/dev/state").read().decode())


def card(rank, suit, deck=0):
    """The id of a card in Ladder Rummy's two decks: rank 1 to 13, suit in "SHCD"."""
    return deck * 54 + "SHCD".index(suit) * 13 + rank - 1


def check(ok, what):
    print(("ok    " if ok else "FAIL  ") + what)
    if not ok:
        fails.append(what)


def short(kind, m):
    """The short name the host gives a meld without jokers (LadderRummy.label)."""
    n = [c % 54 % 13 for c in m]
    names = ["A", *map(str, range(2, 11)), "J", "Q", "K"]
    return f"{names[n[0]]} ×{len(m)}" if kind == "s" else f"{names[min(n)]}–{names[max(n)]}"


def center(b, i):
    """The middle of meld [i]'s button."""
    return b.eval(f"(() => {{ const r = document.querySelectorAll('.meld')[{i}].getBoundingClientRect(); return [r.left + r.width / 2, r.top + r.height / 2]; }})()")


def table(me, hand, melds, down=True):
    """My turn, after drawing, with [hand] and [melds] ("s"/"r", cards) on the table; the rest in the deck."""
    s = state()
    used = set(hand) | {c for _, m in melds for c in m}
    rest = [int(i) for i in s["cards"] if int(i) not in used]
    zones = {z["id"]: z for z in s["zones"]}
    zones[f"hand:{me}"]["cards"] = [{"id": i, "up": False} for i in hand]
    for z in s["zones"]:
        if z["id"].startswith("hand:") and z["id"] != f"hand:{me}":
            z["cards"] = [{"id": rest.pop(), "up": False} for _ in range(8)]
    zones["discard"]["cards"] = [{"id": rest.pop(), "up": True}]
    zones["deck"]["cards"] = [{"id": i, "up": False} for i in rest]
    zones["table"]["cards"] = [{"id": i, "up": True} for _, m in melds for i in m]
    v = s["vars"]
    v.update({"phase": "play", f"rung:{me}": "1"})
    for k in ("took", "down", "melds", "groups", "labels"):
        v.pop(k, None)
    if melds:
        v["melds"] = ";".join(f"{k}:{','.join(map(str, m))}" for k, m in melds)
        v["groups"] = ",".join(str(len(m)) for _, m in melds)
        v["labels"] = ";".join(short(k, m) for k, m in melds)
    if down:
        v["down"] = me
    s["turn"] = me
    post("/dev/load", json.dumps(s))
    time.sleep(0.8)


def melds():
    m = state()["vars"].get("melds", "")
    return [sorted(int(x) for x in p.split(":")[1].split(",")) for p in m.split(";") if p]


def hand(me):
    return [c["id"] for c in next(z for z in state()["zones"] if z["id"] == f"hand:{me}")["cards"]]


def at(b, cid, fx=0.15, fy=0.35):
    """A page point on card [cid] (by default its corner, which the next card in a fan leaves showing)."""
    return b.eval(f"""(() => {{ const r = document.getElementById('table').getBoundingClientRect();
        const s = window.jcLayout().slots.find((x) => x.card.id === {cid}); return [r.left + s.x + s.w * {fx}, r.top + s.y + s.w * 1.4 * {fy}]; }})()""")


def drop(b, cid, x, y, shot=None):
    """Drags [cid] so that its center lands on (x, y)."""
    x0, y0 = at(b, cid)
    cx, cy = at(b, cid, 0.5, 0.5)
    tx, ty = x + x0 - cx, y + y0 - cy
    b.mouse("mousePressed", x0, y0)
    for i in range(1, 9):
        b.mouse("mouseMoved", x0 + (tx - x0) * i / 8, y0 + (ty - y0) * i / 8)
        time.sleep(0.015)
    lit = b.eval("document.querySelectorAll('#cards .card.target').length")
    if shot:
        b.screenshot(os.path.join(OUT, shot))
    b.mouse("mouseReleased", tx, ty)
    time.sleep(0.6)
    return lit


def main():
    os.makedirs(OUT, exist_ok=True)
    with Browser(412, 915) as b:
        b.open(BASE + "/", local={"jcClient": "melds00001", "jcName": "Me"})
        b.wait_for("!!(window.jcView && window.jcView() && window.jcView().you)")
        me = b.eval("window.jcView().you")
        post("/dev/game", "ladder-rummy 3 5")
        time.sleep(0.5)
        queens = [card(12, "S"), card(12, "H"), card(12, "D")]
        run = [card(5, "S"), card(6, "H"), card(7, "C"), card(8, "D")]
        fives = [card(5, "H", 1), card(5, "C", 1), card(5, "D", 1)]
        q, nine, ten, four, two = card(12, "C"), card(9, "S"), card(10, "S"), card(4, "S"), card(2, "S")
        mine = [q, nine, ten, four, two, card(13, "H")]
        on = [("s", queens), ("r", run), ("s", fives)]

        table(me, mine, on)
        lit = drop(b, q, *at(b, queens[1], 0.5, 0.5), shot="queen-over-queens.png")
        check(lit == 3, f"the queens light up under the queen ({lit} cards lit)")
        check(q in melds()[0] and q not in hand(me), "a queen dropped on the queens joins them")
        check(b.eval("document.querySelectorAll('#cards .card.target').length") == 0, "nothing stays lit")

        table(me, mine, on)
        drop(b, four, *at(b, run[3], 0.6, 0.6))
        check(four in melds()[1], "a 4 dropped on the 8 end of 5 6 7 8 goes on the other end")

        table(me, mine, on)
        for c in (nine, ten):
            b.tap(*at(b, c))
            time.sleep(0.2)
        drop(b, ten, *at(b, run[0], 0.3, 0.5))
        check({nine, ten} <= set(melds()[1]), "a selected 9 and 10 go on the run together")
        check(b.eval("document.querySelectorAll('#cards .card.selected').length") == 0, "nothing stays selected")

        table(me, mine, on)
        before = melds()
        drop(b, two, *at(b, queens[1], 0.5, 0.5))
        check(melds() == before and two in hand(me), "a 2 dropped on the queens is refused and stays in hand")

        table(me, mine, on)
        d = b.eval("(() => { const r = document.getElementById('table').getBoundingClientRect(), d = window.jcLayout().areas.discard; return [r.left + d.x + d.w / 2, r.top + d.y + d.h / 2]; })()")
        drop(b, two, *d)
        check(two not in hand(me) and melds() == before, "a card dropped on the discard pile is discarded")

        goal = queens + fives
        table(me, goal + [two], [], down=False)
        for c in goal:
            b.tap(*at(b, c))
            time.sleep(0.12)
        t = b.eval("(() => { const r = document.getElementById('table').getBoundingClientRect(), d = window.jcLayout().areas.table; return [r.left + d.x + d.w / 2, r.top + d.y + d.h / 2]; })()")
        drop(b, queens[0], *t)
        check(sorted(map(len, melds())) == [3, 3], "the selected goal dropped on the open table is laid down")

        # The magnifying glass, on each kind of screen.
        for name, w, h in (("upright", 412, 915), ("small", 360, 640), ("side", 915, 412), ("laptop", 1440, 900)):
            b.call("Emulation.setDeviceMetricsOverride", width=w, height=h, deviceScaleFactor=2, mobile=w < 1000)
            table(me, mine, on)
            gx, gy = b.eval("(() => { const r = document.getElementById('lensBtn').getBoundingClientRect(); return [r.left + r.width / 2, r.top + r.height / 2]; })()")
            was = state()["zones"]
            for part, cid in (("meld", run[1]), ("hand", nine)):
                x, y = at(b, cid)
                b.mouse("mousePressed", gx, gy)
                for i in range(1, 7):
                    b.mouse("mouseMoved", gx + (x - gx) * i / 6, gy + (y - gy) * i / 6)
                time.sleep(0.15)
                b.screenshot(os.path.join(OUT, f"lens-{name}-{part}.png"))
                r = b.eval(f"""(() => {{ const l = document.getElementById('lens').getBoundingClientRect();
                    const c = document.querySelector('#lens .card[data-key="c{cid}"]').getBoundingClientRect(), o = document.querySelector('#cards .card[data-key="c{cid}"]').getBoundingClientRect();
                    const mx = l.left + l.width / 2, my = l.top + l.height / 2;
                    return {{ inside: l.left >= 0 && l.top >= 0 && l.right <= innerWidth && l.bottom <= innerHeight,
                      clear: !({x} > l.left && {x} < l.right && {y} > l.top && {y} < l.bottom),
                      centered: mx >= c.left - 2 && mx <= c.right + 2 && my >= c.top - 2 && my <= c.bottom + 2, zoom: c.width / o.width }}; }})()""")
                check(r["inside"] and r["clear"] and r["centered"] and abs(r["zoom"] - 2.2) < 0.1, f"lens, {name}, over the {part}: {r}")
                b.mouse("mouseReleased", x, y)
                time.sleep(0.1)
                check(b.eval("document.getElementById('lens').hidden"), f"lens, {name}: gone when let go")
            check(state()["zones"] == was, f"lens, {name}: no card moved")
            # Slowly to the top left corner region: the lens glides, never hops, and is above the finger on the way.
            b.mouse("mousePressed", gx, gy)
            steps, worst, last, above = 60, 0, None, True
            tx, ty = w * 0.3, 20
            for i in range(steps + 1):
                x, y = gx + (tx - gx) * i / steps, gy + (ty - gy) * i / steps
                b.mouse("mouseMoved", x, y)
                r = b.eval("(() => { const l = document.getElementById('lens').getBoundingClientRect(); return [l.left + l.width / 2, l.top + l.height / 2, l.bottom]; })()")
                if y > 245:
                    above = above and r[2] < y
                if last:
                    worst = max(worst, ((r[0] - last[0]) ** 2 + (r[1] - last[1]) ** 2) ** 0.5 / max(1, (((tx - gx) / steps) ** 2 + ((ty - gy) / steps) ** 2) ** 0.5))
                last = r
            b.mouse("mouseReleased", tx, ty)
            check(worst < 9 and above, f"lens, {name}: glides (at most {worst:.1f} times the finger's speed), above the finger where it fits")

        # Ten people, twelve melds: folded, each with its short name.
        post("/dev/game", "ladder-rummy 3 10")
        time.sleep(0.5)
        check(len(state()["cards"]) == 162 and len(state()["players"]) == 10, "ten people get three decks")
        many = [("s", [card(r, s, r % 2) for s in "SHD"]) for r in range(1, 9)] + [("r", [card(r + i, "SHCD"[(i + r // 2) % 4], 2) for i in range(5)]) for r in (2, 4, 6, 8)]
        used = {c for _, m in many for c in m}
        extra = next(c for c in (card(3, "C", d) for d in range(3)) if c not in used)
        hand2 = [extra] + [c for c in (card(r, "C", 0) for r in (9, 11, 12, 13)) if c not in used]
        for name, w, h in (("upright", 412, 915), ("small", 360, 640), ("side", 915, 412), ("tablet", 800, 1280)):
            b.call("Emulation.setDeviceMetricsOverride", width=w, height=h, deviceScaleFactor=2, mobile=w < 1000)
            table(me, hand2, many)
            info = b.eval("""(() => { const l = window.jcLayout(), t = l.slots.filter((s) => s.zone === 'table' && s.shown);
                const p = [...document.querySelectorAll('.meld span')].map((s) => { const r = s.getBoundingClientRect(); return [r.left, r.top, r.right, r.bottom]; });
                const hit = p.some((a, i) => p.some((c, k) => k < i && a[0] < c[2] && c[0] < a[2] && a[1] < c[3] && c[1] < a[3]));
                return { w: t[0].w, shown: t.length, labels: [...document.querySelectorAll('.meld')].map((m) => m.textContent), hit, off: p.some((a) => a[0] < 0 || a[2] > innerWidth) }; })()""")
            b.screenshot(os.path.join(OUT, f"ten-{name}.png"))
            folded = any(info["labels"])
            check(info["w"] >= 28 and not info["hit"] and not info["off"], f"ten people, {name}: cards {info['w']:.0f}px, {info['shown']} shown, {'folded' if folded else 'open'}, labels clear of each other")
            seats = b.eval("[...document.querySelectorAll('.seat')].map((s) => { const r = s.getBoundingClientRect(), c = s.querySelector('b')?.getBoundingClientRect(); return [s.textContent, r.left >= 0 && r.right <= innerWidth && (!c || c.right <= r.right + 0.5)]; })")
            check(len(seats) == 9 and all("8" in t and ok for t, ok in seats), f"ten people, {name}: every seat shows its card count: {seats[0][0]!r}" if name != "tablet" else "ten people, tablet: nine seats") if name != "tablet" else None
            was = state()["zones"]
            x, y = center(b, 9)
            b.mouse("mousePressed", x, y)
            time.sleep(0.3)
            r = b.eval("(() => { const p = document.getElementById('peek'), r = p.getBoundingClientRect(); return { n: p.children.length, w: p.firstElementChild?.getBoundingClientRect().width, inside: r.left >= 0 && r.right <= innerWidth && r.top >= 0, clear: !(%f > r.left && %f < r.right && %f > r.top && %f < r.bottom), hidden: p.hidden }; })()" % (x, x, y, y))
            b.screenshot(os.path.join(OUT, f"ten-{name}-held.png"))
            check(not r["hidden"] and r["n"] == 5 and r["inside"] and r["clear"] and r["w"] >= 50, f"ten people, {name}: a held run opens with its five cards: {r}")
            b.mouse("mouseReleased", x, y)
            b.tap(x, y)
            check(b.eval("document.getElementById('peek').hidden"), f"ten people, {name}: a quick tap leaves nothing open")
            b.mouse("mousePressed", x, y)
            x2, y2 = center(b, 2)
            b.mouse("mouseMoved", x2, y2)
            time.sleep(0.1)
            check(b.eval("document.getElementById('peek').children.length") == 3, f"ten people, {name}: sliding onto a set opens that one")
            b.mouse("mouseReleased", x2, y2)
            check(b.eval("document.getElementById('peek').hidden") and state()["zones"] == was, f"ten people, {name}: let go, it closes and nothing moved")
        drop(b, extra, *center(b, 2))
        check(extra in melds()[2], "a 3 dropped on the folded threes joins them")
    print("All checks passed." if not fails else f"{len(fails)} failed.")
    sys.exit(1 if fails else 0)


if __name__ == "__main__":
    main()
