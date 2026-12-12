// SPDX-License-Identifier: GPL-3.0-or-later
// Phase 0 spike: measures connection behaviour and browser abilities, and reports everything to the host.
(function () {
  "use strict";
  var $ = function (id) { return document.getElementById(id); };
  var now = function () { return Date.now(); };

  // ------------------------------------------------------------------ identity
  function randId() { return Math.random().toString(36).slice(2, 10) + now().toString(36); }
  function guessName() {
    var ua = navigator.userAgent, n = "Browser";
    if (/iPhone/.test(ua)) n = "iPhone"; else if (/iPad/.test(ua) || (/Macintosh/.test(ua) && navigator.maxTouchPoints > 1)) n = "iPad";
    else if (/Android/.test(ua)) n = "Android"; else if (/Macintosh/.test(ua)) n = "Mac"; else if (/Windows/.test(ua)) n = "Windows";
    else if (/Linux/.test(ua)) n = "Linux";
    return n + " " + Math.floor(10 + Math.random() * 90);
  }
  var store = (function () { try { localStorage.setItem("t", "1"); return localStorage; } catch (e) { return {}; } })();
  var clientId = store.jcId || (store.jcId = randId());
  var name = store.jcName || (store.jcName = guessName());
  $("name").value = name;
  $("name").addEventListener("change", function () { name = store.jcName = $("name").value.trim() || name; reconnectNow("name changed"); });

  var standalone = (window.matchMedia && matchMedia("(display-mode: standalone)").matches) || navigator.standalone === true;

  // ------------------------------------------------------------------ report
  var report = {
    client: clientId, name: name, ua: navigator.userAgent, url: location.href, standalone: standalone,
    secure: window.isSecureContext, loadedAt: now(), features: {}, manual: {}, auto: {},
    connection: { connects: 0, disconnects: 0, gapsMs: [], reconnectAfterVisibleMs: [], hiddenSpansMs: [],
      ticksMissed: 0, deadSocketsAfterVisible: 0, rttLastMs: null, rttAvgMs: null, buzzesReceived: 0 },
    events: []
  };
  var sendTimer = null;
  function queueSend() { clearTimeout(sendTimer); sendTimer = setTimeout(sendReport, 1000); }
  function payload() { report.name = name; report.notes = $("notes").value; report.sentAt = now(); return JSON.stringify(report); }
  function sendReport() {
    try { fetch("/report", { method: "POST", body: payload(), headers: { "Content-Type": "application/json" }, keepalive: true }).catch(function () {}); } catch (e) {}
  }
  function beaconReport() { try { navigator.sendBeacon && navigator.sendBeacon("/report", payload()); } catch (e) {} }
  $("notes").addEventListener("change", queueSend);

  function log(msg, toHost) {
    var t = new Date();
    report.events.push({ t: now(), msg: msg });
    if (report.events.length > 300) report.events.shift();
    var d = document.createElement("div");
    d.textContent = t.toTimeString().slice(0, 8) + "  " + msg;
    $("log").insertBefore(d, $("log").firstChild);
    if (toHost && ws && ws.readyState === 1) ws.send(JSON.stringify({ t: "event", what: msg }));
    queueSend();
  }

  // ------------------------------------------------------------------ feature detection
  (function features() {
    var f = report.features;
    function has(fn) { try { return !!fn(); } catch (e) { return false; } }
    f.secureContext = window.isSecureContext;
    f.standalone = standalone;
    f.serviceWorker = "serviceWorker" in navigator;
    f.wakeLock = "wakeLock" in navigator;
    f.vibrate = "vibrate" in navigator;
    f.deviceMotion = typeof DeviceMotionEvent !== "undefined";
    f.motionPermissionApi = has(function () { return typeof DeviceMotionEvent.requestPermission === "function"; });
    f.audioContext = !!(window.AudioContext || window.webkitAudioContext);
    f.audioSession = "audioSession" in navigator;
    f.fullscreen = !!(document.documentElement.requestFullscreen || document.documentElement.webkitRequestFullscreen);
    f.share = "share" in navigator;
    f.clipboard = !!navigator.clipboard;
    f.randomUUID = has(function () { return crypto.randomUUID; });
    f.cryptoSubtle = has(function () { return crypto.subtle; });
    f.notifications = "Notification" in window;
    f.localStorage = store === window.localStorage;
    f.indexedDB = "indexedDB" in window;
    f.broadcastChannel = "BroadcastChannel" in window;
    f.orientationLock = has(function () { return screen.orientation && screen.orientation.lock; });
    f.pointerCoarse = has(function () { return matchMedia("(pointer: coarse)").matches; });
    f.reducedMotion = has(function () { return matchMedia("(prefers-reduced-motion: reduce)").matches; });
    f.screen = screen.width + "x" + screen.height + " @" + (window.devicePixelRatio || 1);
    f.viewport = innerWidth + "x" + innerHeight;
    f.maxTouchPoints = navigator.maxTouchPoints || 0;
    $("flags").textContent = (standalone ? "standalone · " : "in browser · ") + (f.secureContext ? "secure context" : "NOT secure context") +
      " · wake lock " + (f.wakeLock ? "yes" : "no") + " · service worker " + (f.serviceWorker ? "yes" : "no") + " · vibrate " + (f.vibrate ? "yes" : "no");
    if (standalone) report.auto.launchedStandalone = now();
  })();

  // ------------------------------------------------------------------ WebSocket with fast reconnect
  var ws = null, attempt = 0, retryTimer = null, pingTimer = null, pingId = 0, lastPong = 0, lastSeq = 0;
  var takenOver = false;
  $("conn").addEventListener("click", function () { if (takenOver) { takenOver = false; reconnectNow("taken back"); } });
  var lastCloseAt = 0, visibleAt = 0, hiddenAt = 0, rttSum = 0, rttN = 0, connectStartedAt = 0;

  function setConn(text, cls) { var c = $("conn"); c.textContent = text; c.className = "pill " + (cls || ""); }

  function connect(why) {
    clearTimeout(retryTimer);
    if (ws && ws.readyState === 1) return;
    if (ws && ws.readyState === 0 && now() - connectStartedAt < 3000) return;
    if (ws && ws.readyState === 0) { log("abandoning a socket stuck connecting for " + (now() - connectStartedAt) + " ms"); var stuck = ws; ws = null; try { stuck.close(); } catch (e) {} }
    connectStartedAt = now();
    setConn("connecting…");
    var proto = location.protocol === "https:" ? "wss://" : "ws://";
    var sock;
    try {
      sock = new WebSocket(proto + location.host + "/ws?client=" + encodeURIComponent(clientId) + "&name=" + encodeURIComponent(name));
    } catch (e) { log("WebSocket failed to open: " + e.message); scheduleRetry(); return; }
    ws = sock;
    // Give up on a connection attempt that hasn't opened in 3 s and try again.
    setTimeout(function () { if (ws === sock && sock.readyState === 0) { log("connect timed out"); ws = null; try { sock.close(); } catch (e) {} scheduleRetry(); } }, 3000);
    sock.onopen = function () {
      if (ws !== sock) return;
      attempt = 0; lastPong = now();
      var c = report.connection; c.connects++;
      var msg = "connected in " + (now() - connectStartedAt) + " ms (" + why + ")";
      if (lastCloseAt) { var gap = now() - lastCloseAt; c.gapsMs.push(gap); msg += ", offline " + (gap / 1000).toFixed(1) + " s"; }
      if (visibleAt) { var r = now() - visibleAt; c.reconnectAfterVisibleMs.push(r); msg += ", " + r + " ms after page became visible"; visibleAt = 0; }
      log(msg, true);
      setConn(standalone ? "connected · standalone" : "connected", "ok");
      clearInterval(pingTimer);
      pingTimer = setInterval(ping, 1000);
      ping();
      render();
    };
    sock.onmessage = function (e) {
      if (ws !== sock) return;
      var m; try { m = JSON.parse(e.data); } catch (x) { return; }
      if (m.t === "pong") {
        lastPong = now();
        var rtt = Math.round(performance.now() - m.ts);
        rttSum += rtt; rttN++;
        report.connection.rttLastMs = rtt; report.connection.rttAvgMs = Math.round(rttSum / rttN);
        if (m.id % 5 === 0) sock.send(JSON.stringify({ t: "rtt", ms: rtt }));
        render();
      } else if (m.t === "tick") {
        if (lastSeq && m.seq > lastSeq + 1) report.connection.ticksMissed += m.seq - lastSeq - 1;
        lastSeq = m.seq;
      } else if (m.t === "buzz") {
        report.connection.buzzesReceived++;
        log("buzz received (" + (document.hidden ? "page hidden" : "page visible") + ")", true);
        yourTurn();
      } else if (m.t === "hello") {
        report.auto.host = m.host;
      }
    };
    sock.onclose = function (e) {
      if (ws !== sock) return;
      ws = null; clearInterval(pingTimer);
      lastCloseAt = now(); report.connection.disconnects++;
      log("disconnected (code " + e.code + ")");
      if (e.code === 4000) {
        lastCloseAt = 0; takenOver = true;
        setConn("open in another tab or window. Tap to use it here", "bad");
        log("this seat was opened in another tab or window; not reconnecting");
        render(); return;
      }
      setConn("offline, retrying…", "bad");
      scheduleRetry();
      render();
    };
    sock.onerror = function () {};
  }

  function scheduleRetry() {
    clearTimeout(retryTimer);
    var delay = Math.min(250 * Math.pow(2, attempt++), 3000);
    retryTimer = setTimeout(function () { connect("retry"); }, delay);
  }

  function ping() {
    if (!ws || ws.readyState !== 1) return;
    // A socket that stopped answering (common right after unlocking an iPhone) is dropped and replaced.
    if (document.hidden) return;
    if (now() - lastPong > 4000) { log("no answer for 4 s, replacing socket"); reconnectNow("dead socket"); return; }
    ws.send(JSON.stringify({ t: "ping", id: ++pingId, ts: performance.now() }));
  }

  function reconnectNow(why) {
    attempt = 0;
    if (ws) {
      var old = ws; ws = null; clearInterval(pingTimer);
      if (old.readyState === 1) { lastCloseAt = lastPong || now(); report.connection.disconnects++; }
      try { old.close(); } catch (e) {}
    }
    connect(why);
  }

  function onVisible(src) {
    if (hiddenAt) { var span = now() - hiddenAt; report.connection.hiddenSpansMs.push(span); log("visible again after " + (span / 1000).toFixed(1) + " s (" + src + ")"); hiddenAt = 0; }
    visibleAt = now();
    if (takenOver) return;
    if (!ws || ws.readyState !== 1) { attempt = 0; if (ws) { try { ws.close(); } catch (e) {} ws = null; } connect("became visible"); return; }
    // The socket may look open but be dead: ping now and give it 1.5 s.
    var before = lastPong;
    ws.send(JSON.stringify({ t: "ping", id: ++pingId, ts: performance.now() }));
    setTimeout(function () {
      if (lastPong === before && ws) { report.connection.deadSocketsAfterVisible++; log("socket was dead after becoming visible"); reconnectNow("dead after visible"); }
      else if (visibleAt) { report.connection.reconnectAfterVisibleMs.push(0); visibleAt = 0; }
    }, 1500);
  }
  document.addEventListener("visibilitychange", function () {
    if (document.hidden) { hiddenAt = now(); log("page hidden"); beaconReport(); } else onVisible("visibilitychange");
  });
  window.addEventListener("pageshow", function (e) { if (e.persisted) { log("restored from back-forward cache"); onVisible("pageshow"); } });
  window.addEventListener("pagehide", function () { beaconReport(); });
  window.addEventListener("online", function () { log("browser says online"); reconnectNow("online"); });
  window.addEventListener("offline", function () { log("browser says offline"); });
  document.addEventListener("freeze", function () { log("page frozen"); });
  document.addEventListener("resume", function () { log("page resumed"); });

  function fmtList(a) { return a.length ? a.slice(-5).map(function (x) { return (x / 1000).toFixed(1); }).join(", ") + " s" : "-"; }
  function render() {
    var c = report.connection;
    var rows = [
      ["Connects / disconnects", c.connects + " / " + c.disconnects],
      ["Round trip (last / avg)", (c.rttLastMs == null ? "-" : c.rttLastMs + " ms") + " / " + (c.rttAvgMs == null ? "-" : c.rttAvgMs + " ms")],
      ["Recent offline gaps", fmtList(c.gapsMs)],
      ["Back online after visible", fmtList(c.reconnectAfterVisibleMs)],
      ["Dead sockets after unlock", String(c.deadSocketsAfterVisible)],
      ["Host messages missed", String(c.ticksMissed)],
      ["Buzzes received", String(c.buzzesReceived)]
    ];
    $("connTable").innerHTML = rows.map(function (r) { return "<tr><td>" + r[0] + "</td><td>" + r[1] + "</td></tr>"; }).join("");
  }
  render();
  connect("page load");

  // ------------------------------------------------------------------ room code
  var urlCode = new URLSearchParams(location.search).get("code");
  if (urlCode) $("code").value = urlCode;
  $("codeBtn").onclick = function () {
    var entered = $("code").value.trim();
    fetch("/info").then(function (r) { return r.json(); }).then(function (info) {
      var ok = info.code === entered;
      $("codeResult").textContent = ok ? "Code matches the game on " + info.model + "." : "That code doesn't match this host.";
      report.auto.codeCheck = ok;
      queueSend();
    }).catch(function (e) { $("codeResult").textContent = "Couldn't reach the host: " + e.message; });
  };

  // ------------------------------------------------------------------ manual tests
  function setResult(key, value, note) {
    report.manual[key] = { result: value, note: note || null, at: now() };
    var el = document.querySelector('.test[data-key="' + key + '"]');
    if (el) el.querySelectorAll("button.res").forEach(function (b) { b.classList.toggle("on", b.dataset.v === value); });
    queueSend();
  }
  function autoNote(key, text) {
    report.auto[key] = text;
    var el = document.querySelector('.test[data-key="' + key + '"]');
    if (!el) return;
    var n = el.querySelector(".auto");
    if (!n) { n = document.createElement("div"); n.className = "auto"; el.appendChild(n); }
    n.textContent = text;
    queueSend();
  }
  document.querySelectorAll(".test").forEach(function (el) {
    ["yes", "no"].forEach(function (v) {
      var b = document.createElement("button");
      b.className = "res " + v; b.dataset.v = v; b.textContent = v === "yes" ? "Worked" : "Didn't";
      b.onclick = function () { setResult(el.dataset.key, v); };
      el.appendChild(b);
    });
  });

  var actx = null;
  function audio() {
    var AC = window.AudioContext || window.webkitAudioContext;
    if (!actx && AC) actx = new AC();
    if (actx && actx.state === "suspended") actx.resume();
    return actx;
  }
  function beep(freq, dur) {
    var a = audio(); if (!a) return false;
    var o = a.createOscillator(), g = a.createGain();
    o.type = "triangle"; o.frequency.value = freq || 880;
    g.gain.setValueAtTime(0.0001, a.currentTime);
    g.gain.exponentialRampToValueAtTime(0.4, a.currentTime + 0.02);
    g.gain.exponentialRampToValueAtTime(0.0001, a.currentTime + (dur || 0.25));
    o.connect(g); g.connect(a.destination); o.start(); o.stop(a.currentTime + (dur || 0.25) + 0.05);
    return true;
  }
  function wavDataUrl() {
    var rate = 22050, n = rate * 0.3, buf = new ArrayBuffer(44 + n * 2), v = new DataView(buf);
    function s(o, t) { for (var i = 0; i < t.length; i++) v.setUint8(o + i, t.charCodeAt(i)); }
    s(0, "RIFF"); v.setUint32(4, 36 + n * 2, true); s(8, "WAVEfmt "); v.setUint32(16, 16, true); v.setUint16(20, 1, true);
    v.setUint16(22, 1, true); v.setUint32(24, rate, true); v.setUint32(28, rate * 2, true); v.setUint16(32, 2, true);
    v.setUint16(34, 16, true); s(36, "data"); v.setUint32(40, n * 2, true);
    for (var i = 0; i < n; i++) v.setInt16(44 + i * 2, Math.sin(i / rate * 2 * Math.PI * 660) * 12000 * (1 - i / n), true);
    var bin = "", bytes = new Uint8Array(buf);
    for (var j = 0; j < bytes.length; j++) bin += String.fromCharCode(bytes[j]);
    return "data:audio/wav;base64," + btoa(bin);
  }
  var wavEl = null;

  var shakes = 0, lastShake = 0, motionEvents = 0, lastMag = null;
  function onMotion(e) {
    motionEvents++;
    var a = e.accelerationIncludingGravity || e.acceleration;
    if (!a || a.x == null) return;
    var mag = Math.sqrt(a.x * a.x + a.y * a.y + a.z * a.z);
    if (motionEvents % 10 === 0) $("motionOut").textContent = "x " + a.x.toFixed(1) + " y " + a.y.toFixed(1) + " z " + a.z.toFixed(1);
    if (lastMag !== null && Math.abs(mag - lastMag) > 12 && now() - lastShake > 600) {
      lastShake = now(); shakes++; $("shakes").textContent = shakes;
      autoNote("shake_gesture", shakes + " shakes detected"); beep(520, 0.12);
    }
    lastMag = mag;
    if (motionEvents === 1) autoNote("motion", "motion events arriving");
  }

  var wakeSentinel = null;
  var actions = {
    beep: function () { autoNote("sound_webaudio", beep() ? "played (no error)" : "no Web Audio"); },
    beepSession: function () {
      if (!("audioSession" in navigator)) { autoNote("sound_audiosession", "navigator.audioSession not available"); return; }
      try { navigator.audioSession.type = "playback"; autoNote("sound_audiosession", "audioSession.type = playback set"); } catch (e) { autoNote("sound_audiosession", "error: " + e.message); }
      beep(990);
    },
    audioEl: function () {
      if (!wavEl) wavEl = new Audio(wavDataUrl());
      wavEl.currentTime = 0;
      var p = wavEl.play();
      if (p && p.then) p.then(function () { autoNote("sound_audio_element", "play() resolved"); }, function (e) { autoNote("sound_audio_element", "play() rejected: " + e.message); });
    },
    vibrate: function () {
      if (!navigator.vibrate) { autoNote("vibrate", "navigator.vibrate not available"); return; }
      autoNote("vibrate", "vibrate() returned " + navigator.vibrate([80, 60, 160]));
    },
    motion: function () {
      function listen() { window.addEventListener("devicemotion", onMotion); autoNote("motion", "listening…"); setTimeout(function () { if (!motionEvents) autoNote("motion", "no motion events after 3 s"); }, 3000); }
      if (typeof DeviceMotionEvent === "undefined") { autoNote("motion", "DeviceMotionEvent not available"); return; }
      if (typeof DeviceMotionEvent.requestPermission === "function") {
        DeviceMotionEvent.requestPermission().then(function (r) { autoNote("motion", "permission: " + r); if (r === "granted") listen(); },
          function (e) { autoNote("motion", "requestPermission error: " + e.message); });
      } else listen();
    },
    wakeLock: function () {
      if (!("wakeLock" in navigator)) { autoNote("wakelock_api", "navigator.wakeLock not available"); return; }
      navigator.wakeLock.request("screen").then(function (s) {
        wakeSentinel = s; autoNote("wakelock_api", "granted");
        s.addEventListener("release", function () { log("wake lock released"); });
      }, function (e) { autoNote("wakelock_api", "refused: " + e.name + " " + e.message); });
    },
    wakeVideo: function () {
      var v = $("wakeVid"), p = v.play();
      if (p && p.then) p.then(function () { autoNote("wakelock_video", "video playing"); }, function (e) { autoNote("wakelock_video", "play() rejected: " + e.message); });
    },
    yourTurn: function () { yourTurn(); },
    fullscreen: function () {
      var el = document.documentElement, fn = el.requestFullscreen || el.webkitRequestFullscreen;
      if (!fn) { autoNote("fullscreen", "not available"); return; }
      try {
        var p = fn.call(el);
        if (p && p.then) p.then(function () { autoNote("fullscreen", "entered"); }, function (e) { autoNote("fullscreen", "refused: " + e.message); });
      } catch (e) { autoNote("fullscreen", "error: " + e.message); }
    }
  };
  document.querySelectorAll("[data-run]").forEach(function (b) { b.onclick = function () { actions[b.dataset.run](); }; });
  $("hapticSwitch").addEventListener("change", function () { autoNote("ios_switch_haptic", "switch toggled"); });

  // Re-take the wake lock when the page comes back (browsers drop it when hidden).
  document.addEventListener("visibilitychange", function () { if (!document.hidden && wakeSentinel) actions.wakeLock(); });

  function yourTurn() {
    document.body.classList.remove("turn"); void document.body.offsetWidth; document.body.classList.add("turn");
    beep(660, 0.12); setTimeout(function () { beep(880, 0.18); }, 140);
    if (navigator.vibrate) navigator.vibrate([60, 40, 120]);
  }

  $("pagesLink").href = "https://amruthwo.github.io/JustCards/pages-test/?host=" + encodeURIComponent(location.host);
  window.addEventListener("error", function (e) { log("JS error: " + e.message); });
  log("page loaded" + (standalone ? " (standalone)" : ""));
})();
