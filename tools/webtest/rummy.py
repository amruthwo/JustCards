# SPDX-License-Identifier: GPL-3.0-or-later
"""
5-Star Rummy (rummy@1) in the web client, with real pointer events, on four screens: five colors and amber wild cards,
a meld made with Meld and outlined, cards that don't make one refused with a reason, a card added, Split, melds hidden
from everyone else, a meld made by dropping its cards on the table, going out, and a
last turn. Also that every card of the largest hand can be read. Takes about a minute;
a third argument picks screens ("upright,side"), to split it over two hosts.

    ./gradlew :web:bundle :devhost:writeClasspath && tools/build-packs.sh
    java -cp "$(cat devhost/build/classpath.txt)" io.github.amruthwo.justcards.devhost.MainKt 8092 &
    python3 tools/webtest/rummy.py 8092 /tmp/shots
"""
import json
import os
import sys
import time
import urllib.request

sys.path.insert(0, os.path.dirname(__file__))
from cdp import Browser  # noqa: E402

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8092
OUT = sys.argv[2] if len(sys.argv) > 2 else "/tmp/jc-rummy"
BASE = f"http://127.0.0.1:{PORT}"
PACK = os.path.join(os.path.dirname(__file__), "..", "..", "build", "packs", "five-star-rummy.jcdx")
fails = []


def post(path, body=b""):
    return urllib.request.urlopen(urllib.request.Request(BASE + path, data=body if isinstance(body, bytes) else body.encode(), method="POST")).read().decode()


def state():
    return json.loads(urllib.request.urlopen(BASE + "/dev/state").read().decode())


def check(ok, what):
    print(("ok    " if ok else "FAIL  ") + what)
    if not ok:
        fails.append(what)


def code(c):
    return "JK" if c["rank"] == "JK" else c["rank"] + c["suit"]


def deal(me, mine, others, drawn=True):
    """My turn with exactly the cards [mine]; everyone else gets [others]; the rest goes to the deck."""
    s = state()
    pool = [(code(c), int(i)) for i, c in s["cards"].items()]

    def take(t):
        k = next(i for i, (n, _) in enumerate(pool) if n == t)
        return pool.pop(k)[1]
    zones = {z["id"]: z for z in s["zones"]}
    hand = [take(t) for t in mine.split()]
    zones[f"hand:{me}"]["cards"] = [{"id": i, "up": False} for i in hand]
    for z in s["zones"]:
        if z["id"].startswith("hand:") and z["id"] != f"hand:{me}":
            z["cards"] = [{"id": take(t), "up": False} for t in others.split()]
    zones["discard"]["cards"] = [{"id": take("QH"), "up": True}]
    zones["table"]["cards"] = []
    zones["deck"]["cards"] = [{"id": i, "up": False} for _, i in pool]
    v = s["vars"]
    for k in [k for k in v if k.startswith("mine:") or k in ("took", "out", "lasts", "groups", "labels")]:
        v.pop(k)
    v["phase"] = "play" if drawn else "draw"
    s["turn"] = me
    post("/dev/load", json.dumps(s))
    time.sleep(0.7)
    return hand


def mine(me):
    return [[int(c) for c in m.split(",")] for m in state()["vars"].get(f"mine:{me}", "").split(";") if m]


def at(b, cid):
    """A place on card [cid] that nothing covers: near its left edge, where a fan leaves it free."""
    return b.eval(f"""(() => {{ const e = document.querySelector('[data-key="c{cid}"] .inner').getBoundingClientRect();
      for (const f of [0.2, 0.12, 0.35, 0.5, 0.8]) for (const g of [0.4, 0.2, 0.7]) {{ const x = e.left + e.width * f, y = e.top + e.height * g;
        if (document.elementFromPoint(x, y)?.closest('.card')?.dataset.key === 'c{cid}') return [x, y]; }} return null; }})()""")


def pick(b, ids):
    for i in ids:
        b.tap(*at(b, i))
        time.sleep(0.12)


def press(b, label):
    p = b.eval(f"""(() => {{ const e = [...document.querySelectorAll('button')].find((x) => x.offsetParent && x.textContent.trim().startsWith({json.dumps(label)}));
      if (!e) return null; const r = e.getBoundingClientRect(); return [r.left + r.width / 2, r.top + r.height / 2]; }})()""")
    if p is None:
        return False
    b.tap(*p)
    time.sleep(0.6)
    return True


def run(name, w, h):
    with Browser(w, h) as b:
        b.open(BASE + "/", local={"jcClient": f"rummy{name}0001", "jcName": "Me", "jcHints": "1"})
        b.wait_for("typeof jcView === 'function' && jcView()?.you")
        me = b.eval("jcView().you")
        print("      " + post("/dev/game", f"{b.game} 7 3"))
        time.sleep(1)
        shot = lambda t: b.screenshot(f"{OUT}/{name}-{t}.png")
        check(b.eval("jcView().game.vars.suits") == "five", f"{name}: the game is on")
        # Court figures in their suit's color, and the pictures really there.
        c = deal(me, "JD QC KT KS", "4S 6H KD")
        art = b.eval(f"""(async () => {{ const out = []; for (const i of {c}) {{
          const h = document.querySelector('[data-key="c' + i + '"]').innerHTML.match(/courts\\/(\\w+)\\.svg/)?.[1]; out.push(h + ' ' + (await fetch('courts/' + h + '.svg')).status); }}
          return out.join(', '); }})()""")
        check(art == "JD4 200, QC4 200, KT 200, KS 200", f"{name}: court figures match their suits: {art}")
        shot("courts")
        # The suit symbols in the hint and on the buttons have the suit's color, readable on what's behind them.
        look = b.eval("""[...document.querySelectorAll('#hint .suit, #bar .suit')].map((e) => e.textContent[0] + ' ' + e.style.color).join('; ')""")
        plain = b.eval("""['hint', 'bar'].some((i) => { const w = document.createTreeWalker(document.getElementById(i), 4);
          while (w.nextNode()) if (/[♠♥♦♣]/.test(w.currentNode.data) && !w.currentNode.parentElement.closest('.suit')) return true; return false; })""")
        check("rgb" in look and not plain, f"{name}: suit symbols colored: {look}")
        # Round one: 3s are wild. A four-card hand after drawing.
        c = deal(me, "7T 8T 9T 3D", "4S 6H KD")
        look = b.eval(f"""(() => {{ const f = (i) => document.querySelector('[data-key="c' + i + '"]');
          return [f({c[0]}).innerHTML.toLowerCase().includes('#6b2c91') || f({c[0]}).innerHTML.toLowerCase().includes('#c39bee'), f({c[3]}).classList.contains('wild'), f({c[0]}).classList.contains('wild'),
            f({c[3]}).innerHTML.toLowerCase().includes('#1452b8') || f({c[3]}).innerHTML.toLowerCase().includes('#6fa4f2')]; }})()""")
        check(look == [True, True, False, True], f"{name}: stars purple, diamonds blue, only the 3 is wild: {look}")
        pick(b, c[:3])
        check(press(b, "Meld") and mine(me) == [c[:3]], f"{name}: the run is melded: {mine(me)}")
        check(b.eval("document.querySelectorAll('.card.melded').length") == 3, f"{name}: and outlined")
        check(len([z for z in state()["zones"] if z["id"] == "table"][0]["cards"]) == 0, f"{name}: still in hand")
        shot("melded")
        pick(b, [c[3]])
        check(press(b, "Add to the run") and len(mine(me)[0]) == 4, f"{name}: the wild 3 is added to it")
        pick(b, [c[1]])
        check(press(b, "Split") and mine(me) == [], f"{name}: and split")
        # The largest hand: 14 cards after drawing, kings wild.
        s = state()
        s["vars"].update({"round": "11", "wild": "K"})
        post("/dev/load", json.dumps(s))
        # Wild cards, and only they, are amber, in a light and a dark theme.
        for th, star in (("classic", "#6b2c91"), ("midnight", "#6b2c91"), ("deluxe", "#c39bee")):
            b.eval(f"localStorage.setItem('jcTheme', '{th}')")
            b.eval("location.reload()")
            time.sleep(1.2)
            b.wait_for("typeof jcView === 'function' && jcView()?.you")
            c = deal(me, "3S KS 5S JK 5C KD 9T KT JT 7H 7S 7T QC KC", "4H 6H 8H 9H")
            gold = [b.eval(f"document.querySelector('[data-key=\"c{i}\"] .front').innerHTML.toLowerCase().includes('#ffbe4d')") for i in c]
            check([k for k, g in enumerate(gold) if g] == [1, 3, 5, 7, 13], f"{name}: only the wild cards are amber, {th}: {gold}")
            check(b.eval(f"document.querySelector('[data-key=\"c{c[6]}\"] .front').innerHTML.toLowerCase().includes('{star}')"), f"{name}: suit colors fit the cards, {th}")
            shot("wilds-" + th)
        b.eval("localStorage.setItem('jcTheme', 'classic')")
        b.eval("location.reload()")
        time.sleep(1.2)
        b.wait_for("typeof jcView === 'function' && jcView()?.you")
        c = deal(me, "3S 4S 5S 5H 5C 5D 9T 10T JT 7H 7S 7T QC KC", "4H 6H 8H 9H")
        free = [i for i in c if at(b, i) is None]
        check(not free, f"{name}: all 14 cards can be reached")
        off = b.eval("[...document.querySelectorAll('.card')].filter((e) => { const r = e.querySelector('.inner').getBoundingClientRect(); return r.left < -2 || r.right > innerWidth + 2 || r.bottom > innerHeight + 2; }).length")
        check(off == 0, f"{name}: none of them off the screen")
        pick(b, [c[0], c[3], c[9]])
        press(b, "Meld")
        check(mine(me) == [] and "don't make" in b.eval("document.body.innerText"), f"{name}: cards that don't go together are refused, with the reason")
        b.eval("document.querySelectorAll('.card.selected').length") and pick(b, [c[0], c[3], c[9]])
        for ids in (c[:3], c[3:6], c[6:9], c[9:12]):
            pick(b, ids)
            press(b, "Meld")
        check(sorted(map(sorted, mine(me))) == sorted(map(sorted, (c[:3], c[3:6], c[6:9], c[9:12]))), f"{name}: four melds made: {mine(me)}")
        order = [x["id"] for z in state()["zones"] if z["id"] == f"hand:{me}" for x in z["cards"]]
        check(all(sorted(order.index(i) for i in m) == list(range(min(order.index(i) for i in m), min(order.index(i) for i in m) + 3)) for m in mine(me)), f"{name}: each together in the hand")
        shot("hand14")
        others = [p["id"] for p in state()["players"] if p["id"] != me]
        # QC and the wild king are left over: adding the king leaves only the queen, so now I can go out.
        pick(b, [c[13]])
        check(press(b, "Add to"), f"{name}: the king added")
        check(press(b, "Go out"), f"{name}: Go out is offered")
        s = state()
        check(s["vars"].get("out") == me and len([z for z in s["zones"] if z["id"] == "table"][0]["cards"]) == 13, f"{name}: out, with 13 cards on the table")
        check(set(s["vars"].get("lasts", "").split(",")) <= set(others) and s["vars"].get("lasts"), f"{name}: the others get a last turn")
        time.sleep(0.4)
        # Before the picture: the computer players soon finish their last turns, and the table is cleared.
        check(b.eval("document.querySelectorAll('#chips .meld').length") == 4, f"{name}: four melds to hold open")
        shot("out")
        # A last turn of my own, melding by dropping the cards on the open table.
        s["vars"].update({"round": "3", "wild": "5"})
        post("/dev/load", json.dumps(s))
        c = deal(me, "9S 9H 9T 4C 6D QS", "4H 6H 8H 9D")
        s = state()
        s["vars"].update({"out": others[0], "lasts": me})
        post("/dev/load", json.dumps(s))
        time.sleep(0.5)
        pick(b, c[:3])
        x, y = at(b, c[1])
        b.drag(x, y, w * 0.5, h * (0.6 if w < h else 0.45))
        time.sleep(0.7)
        check(mine(me) == [c[:3]] or sorted(sum(mine(me), [])) == sorted(c[:3]), f"{name}: dropped on the table, they make a meld in hand: {mine(me)}")
        b.eval("document.querySelectorAll('.card.selected').length") and pick(b, [i for i in c if b.eval(f"document.querySelector('[data-key=\"c{i}\"]').classList.contains('selected')")])
        pick(b, [c[5]])
        check(press(b, "Discard"), f"{name}: discard")
        s = state()
        check(s["vars"]["phase"] == "scored" and s["scores"][me] == 10, f"{name}: the round ends and 4 and 6 count: {s['vars'].get('result')} {s['scores'][me]}")
        shot("scored")
        # A game with the ordinary deck keeps its symbols as they are, unless four colors are chosen.
        post("/dev/game", "crazy-eights 7 3")
        time.sleep(0.8)
        both = [b.eval("""(() => { const t = ['hint', 'bar', 'gameStatus'].map((i) => document.getElementById(i)); return [t.some((e) => /[♠♥♦♣]/.test(e.innerText)), t.some((e) => e.querySelector('.suit'))]; })()""")]
        b.eval("(() => { const e = document.getElementById('fourColor'); e.checked = true; e.onchange(); })()")
        both.append(b.eval("['hint', 'bar', 'gameStatus'].some((i) => document.getElementById(i).querySelector('.suit'))"))
        b.eval("(() => { const e = document.getElementById('fourColor'); e.checked = false; e.onchange(); })()")
        both.append(b.eval("!!document.querySelector('#hint .suit, #bar .suit, #gameStatus .suit')"))
        check(both == [[True, False], True, False], f"{name}: red and black symbols stay in other games, unless four colors are on: {both}")


os.makedirs(OUT, exist_ok=True)
Browser.game = "pack:" + post("/dev/pack", open(PACK, "rb").read())
only = sys.argv[3].split(",") if len(sys.argv) > 3 else None
for n, sw, sh in (("upright", 412, 860), ("small", 360, 640), ("side", 915, 412), ("tablet", 1280, 800)):
    if only is None or n in only:
        run(n, sw, sh)
print("All checks passed." if not fails else f"{len(fails)} failed")
if __name__ == "__main__":
    sys.exit(1 if fails else 0)
