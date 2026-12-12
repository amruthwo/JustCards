# SPDX-License-Identifier: GPL-3.0-or-later
"""
A tiny Chrome DevTools Protocol driver for testing the web client headlessly: each Browser is its own Chromium
with its own profile, so several can play as different guests. Needs Chromium and python `websockets`.

    from cdp import Browser
    with Browser(width=412, height=860) as b:
        b.open("http://127.0.0.1:8080/", local={"jcClient": "alice00001", "jcName": "Alice"})
        print(b.eval("document.title"))
        b.screenshot("/tmp/alice.png")
"""
import asyncio
import base64
import json
import os
import shutil
import socket
import subprocess
import tempfile
import time
import urllib.request

import websockets


def _free_port():
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


class Browser:
    def __init__(self, width=412, height=860, mobile=True, binary=None):
        self.port = _free_port()
        self.profile = tempfile.mkdtemp(prefix="jc-cdp-")
        self.width, self.height, self.mobile = width, height, mobile
        exe = binary or shutil.which("chromium-browser") or shutil.which("chromium") or "chromium"
        self.proc = subprocess.Popen(
            [exe, "--headless=new", "--no-sandbox", "--disable-gpu", f"--remote-debugging-port={self.port}",
             f"--user-data-dir={self.profile}", f"--window-size={width},{height}", "about:blank"],
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        self.loop = asyncio.new_event_loop()
        self.ws = None
        self.seq = 0
        self._connect()

    # ------------------------------------------------------------------ plumbing
    def _connect(self):
        for _ in range(100):
            try:
                tabs = json.load(urllib.request.urlopen(f"http://127.0.0.1:{self.port}/json"))
                page = next(t for t in tabs if t.get("type") == "page")
                self.ws = self.loop.run_until_complete(websockets.connect(page["webSocketDebuggerUrl"], max_size=50_000_000))
                break
            except Exception:
                time.sleep(0.1)
        else:
            raise RuntimeError("Chromium did not start")
        if self.mobile:
            self.call("Emulation.setDeviceMetricsOverride", width=self.width, height=self.height, deviceScaleFactor=2, mobile=True)
            self.call("Emulation.setTouchEmulationEnabled", enabled=True)

    def call(self, method, **params):
        async def go():
            self.seq += 1
            me = self.seq
            await self.ws.send(json.dumps({"id": me, "method": method, "params": params}))
            while True:
                msg = json.loads(await self.ws.recv())
                if msg.get("id") == me:
                    if "error" in msg:
                        raise RuntimeError(f"{method}: {msg['error']}")
                    return msg.get("result", {})
        return self.loop.run_until_complete(go())

    # ------------------------------------------------------------------ helpers
    def eval(self, js):
        r = self.call("Runtime.evaluate", expression=js, returnByValue=True, awaitPromise=True)
        if "exceptionDetails" in r:
            raise RuntimeError(r["exceptionDetails"].get("exception", {}).get("description", str(r["exceptionDetails"])))
        return r.get("result", {}).get("value")

    def open(self, url, local=None, wait=2.0):
        """Loads [url]; with [local], sets those localStorage keys first and reloads (the client reads them at start)."""
        self.call("Page.navigate", url=url)
        time.sleep(0.8)
        if local:
            for k, v in local.items():
                self.eval(f"localStorage.setItem({json.dumps(k)}, {json.dumps(v)})")
            self.call("Page.reload")
        time.sleep(wait)

    def wait_for(self, js, timeout=8.0):
        end = time.time() + timeout
        while time.time() < end:
            if self.eval(js):
                return True
            time.sleep(0.1)
        raise TimeoutError(js)

    def screenshot(self, path):
        data = self.call("Page.captureScreenshot", format="png")["data"]
        with open(path, "wb") as f:
            f.write(base64.b64decode(data))

    def touch(self, kind, x, y):
        pts = [] if kind == "touchEnd" else [{"x": x, "y": y}]
        self.call("Input.dispatchTouchEvent", type=kind, touchPoints=pts)

    def mouse(self, kind, x, y):
        self.call("Input.dispatchMouseEvent", type=kind, x=x, y=y, button="left", clickCount=1, pointerType="mouse")

    def tap(self, x, y):
        self.mouse("mousePressed", x, y)
        self.mouse("mouseReleased", x, y)

    def drag(self, x0, y0, x1, y1, steps=12):
        self.mouse("mousePressed", x0, y0)
        for i in range(1, steps + 1):
            self.mouse("mouseMoved", x0 + (x1 - x0) * i / steps, y0 + (y1 - y0) * i / steps)
            time.sleep(0.02)
        self.mouse("mouseReleased", x1, y1)

    def close(self):
        try:
            if self.ws:
                self.loop.run_until_complete(self.ws.close())
        except Exception:
            pass
        self.proc.terminate()
        try:
            self.proc.wait(5)
        except Exception:
            self.proc.kill()
        shutil.rmtree(self.profile, ignore_errors=True)

    def __enter__(self):
        return self

    def __exit__(self, *a):
        self.close()
