# SPDX-License-Identifier: GPL-3.0-or-later
"""
Checks "Add to Play solo" end to end with real pointer events: in House of Cards on the website a gallery game is
added to Play solo, the Play solo button opens the game list, the pack game is in it and starts, a move is played;
then the page is reloaded with the network off and the game carries on from the pack kept in the browser
(web/src/solo-packs.ts). Also checks Remove, and that an iPhone sees no Download button.

    python3 -m http.server 8077 -d docs &
    python3 tools/webtest/solo-packs.py 8077 /tmp/shots
"""
import json
import os
import sys
import time

sys.path.insert(0, os.path.dirname(__file__))
from cdp import Browser  # noqa: E402

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8077
OUT = sys.argv[2] if len(sys.argv) > 2 else "/tmp/jc-solo-packs"
BASE = f"http://127.0.0.1:{PORT}"


def centre(b, js):
    """The middle of the element [js] finds, or None."""
    return b.eval(f"(() => {{ const el = {js}; if (!el) return null; el.scrollIntoView({{block: 'center'}}); const r = el.getBoundingClientRect(); return [r.left + r.width / 2, r.top + r.height / 2]; }})()")


def by_text(sel, text):
    return f"[...document.querySelectorAll({json.dumps(sel)})].find((e) => e.offsetParent && e.textContent.trim().startsWith({json.dumps(text)}))"


def tap(b, js, what, failures):
    p = centre(b, js)
    if not p:
        failures.append(f"no {what}")
        return False
    b.tap(*p)
    return True


def main():
    os.makedirs(OUT, exist_ok=True)
    failures = []
    with Browser(412, 915) as b:
        b.open(BASE + "/gallery/", local={"jcName": "Me", "jcClient": "solotest01", "jcSoloPacks": "[]", "jcSolo": ""})
        b.eval("localStorage.removeItem('jcSolo')")
        b.wait_for("document.querySelectorAll('.store-tile').length > 0")
        tap(b, "document.querySelector('.store-tile[data-id=\"justcards.palace\"]')", "Palace tile", failures)
        time.sleep(0.5)
        if b.eval("!!document.querySelector('#details a[download]')") is not True:
            failures.append("no Download for Android in the details")
        tap(b, by_text("#details button", "Add to Play solo"), "Add to Play solo button", failures)
        time.sleep(0.4)
        if "justcards.palace" not in json.loads(b.eval("localStorage.getItem('jcSoloPacks')") or "[]"):
            failures.append("Add to Play solo didn't keep the pack")
        b.screenshot(os.path.join(OUT, "gallery-added.png"))
        tap(b, by_text("#details a", "Play solo"), "Play solo button", failures)
        try:
            b.wait_for(by_text("#soloGames button", "Palace") + " !== undefined", 15)
        except TimeoutError:
            failures.append("Palace isn't in Play solo's list")
        b.screenshot(os.path.join(OUT, "solo-list.png"))
        tap(b, by_text("#soloGames button", "Palace"), "Palace in the list", failures)
        time.sleep(1.5)
        g = b.eval("window.jcView() && window.jcView().game && window.jcView().game.id") or ""
        if not g.startswith("pack:"):
            failures.append(f"Palace didn't start (game {g!r})")
        # A move: Ready (the swap phase).
        tap(b, by_text("button", "Ready"), "Ready button", failures)
        time.sleep(1.5)
        phase = b.eval("window.jcView().game.vars.phase")
        if phase != "play":
            failures.append(f"Ready didn't start play (phase {phase!r})")
        b.screenshot(os.path.join(OUT, "solo-palace.png"))
        # Offline: the game carries on from the pack kept in the browser.
        b.call("Network.enable")
        b.call("Network.emulateNetworkConditions", offline=True, latency=0, downloadThroughput=-1, uploadThroughput=-1)
        b.call("Page.reload")
        time.sleep(3)
        g2 = b.eval("window.jcView && window.jcView() && window.jcView().game && window.jcView().game.id") or ""
        if g2 != g:
            failures.append(f"offline reload didn't carry on with Palace (game {g2!r})")
        b.screenshot(os.path.join(OUT, "solo-offline.png"))
        b.call("Network.emulateNetworkConditions", offline=False, latency=0, downloadThroughput=-1, uploadThroughput=-1)
        # Remove: the pack is forgotten next time Play solo opens.
        b.open(BASE + "/gallery/")
        b.wait_for("document.querySelectorAll('.store-tile').length > 0")
        tap(b, "document.querySelector('.store-tile[data-id=\"justcards.palace\"]')", "Palace tile", failures)
        time.sleep(0.5)
        tap(b, by_text("#details button", "Remove from Play solo"), "Remove button", failures)
        time.sleep(0.3)
        b.eval("localStorage.removeItem('jcSolo')")
        b.open(BASE + "/play/")
        time.sleep(2)
        if b.eval(by_text("#soloGames button", "Palace") + " !== undefined"):
            failures.append("Palace still in Play solo after Remove")
        kept = b.eval("new Promise((ok) => { const r = indexedDB.open('jc-solo', 1); r.onsuccess = () => { const q = r.result.transaction('packs').objectStore('packs').getAllKeys(); q.onsuccess = () => ok(q.result); }; r.onerror = () => ok(null); })")
        if kept:
            failures.append(f"packs still kept after Remove: {kept}")
        # An iPhone: no Download button.
        b.call("Emulation.setUserAgentOverride", userAgent="Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1")
        b.open(BASE + "/gallery/")
        b.wait_for("document.querySelectorAll('.store-tile').length > 0")
        tap(b, "document.querySelector('.store-tile[data-id=\"justcards.palace\"]')", "Palace tile", failures)
        time.sleep(0.5)
        if b.eval("!!document.querySelector('#details a[download]')"):
            failures.append("an iPhone still gets a Download button")
        if not b.eval(by_text("#details button", "Add to Play solo") + " !== undefined"):
            failures.append("an iPhone gets no Add to Play solo button")
        b.screenshot(os.path.join(OUT, "gallery-iphone.png"))
    print("\n".join(failures) if failures else "All checks passed.")
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
