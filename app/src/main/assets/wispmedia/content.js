// Sends every playing video or audio to Wisp's own player.
// Direct files and streams (mp4, webm, mp3, m3u8, mpd) are handed over completely.
// Pages that build media in memory (blob or MediaSource) stay in the page and are controlled from Wisp's player.
(() => {
  let port;
  try { port = browser.runtime.connect({ name: "m" }); } catch (e) { return; }
  let active = null, timer = null;
  const send = (o) => { try { port.postMessage(o); } catch (e) {} };
  const mine = () => active !== null;
  const direct = (s) => /^https?:/i.test(s || "");
  const tiny = (v) => v.tagName === "VIDEO" && (v.clientWidth < 140 || v.clientHeight < 80) && v.muted;
  const kind = (v) => (v.tagName === "VIDEO" && v.videoWidth > 0 ? "video" : (v.tagName === "AUDIO" ? "audio" : "video"));

  function state(v, extra) {
    send(Object.assign({ t: "state", pos: v.currentTime, dur: isFinite(v.duration) ? v.duration : 0, paused: v.paused, ended: v.ended,
      rate: v.playbackRate, muted: v.muted, vol: v.volume, loop: v.loop, wait: v.readyState < 3 && !v.paused }, extra || {}));
  }
  let saved = null, st = null, lastV = null, coverTimer = null;
  let skip = false, fights = [];   // skip: this site keeps its own player
  function cover(v, on) {
    if (on && !saved) {
      saved = { css: v.getAttribute("style"), ctl: v.controls };
      v.controls = false;
      v.style.cssText = (saved.css || "") + ";position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;z-index:2147483647!important;background:#000!important;object-fit:contain!important;transform:none!important";
      st = document.createElement("style");
      st.textContent = "html,body{overflow:hidden!important}body>*:not(:has(video)):not(video){visibility:hidden!important}video{visibility:visible!important}";
      (document.head || document.documentElement).appendChild(st);
    } else if (!on && saved) {
      if (saved.css === null) v.removeAttribute("style"); else v.setAttribute("style", saved.css);
      v.controls = saved.ctl; saved = null; if (st) st.remove(); st = null;
    }
  }
  function attach(v) {
    if (active && active !== v) cover(active, false);
    active = v; lastV = v; coverTimer = setTimeout(() => { if (active === v) cover(v, true); }, 350); clearInterval(timer);
    send({ t: "attach", nosniff: !!v.__mirror, kind: kind(v), title: document.title, page: location.href, pos: isFinite(v.currentTime) && isFinite(v.duration) ? v.currentTime : 0, rate: v.playbackRate });
    timer = setInterval(() => { if (!active || !active.isConnected) { clearInterval(timer); cover(active, false); send({ t: "gone" }); active = null; return; } state(active); }, 500);
  }
  function take(v) {
    const src = v.currentSrc || v.src;
    v.__wisp = true; const pos = v.currentTime, rate = v.playbackRate; v.pause();
    send({ t: "open", src, kind: kind(v), title: document.title, page: location.href, poster: v.poster || "", pos, rate });
  }
  document.addEventListener("play", (e) => {
    const v = e.target;
    if (!(v instanceof HTMLMediaElement) || tiny(v) || skip) return;
    if (v.__wisp) {
      // A page that keeps restarting its own video is fighting the takeover: give it its player back.
      const now = Date.now(); fights = fights.filter((t) => now - t < 6000); fights.push(now);
      if (fights.length > 5) { fights = []; send({ t: "fight" }); return; }
      v.pause(); return;
    }
    const src = v.currentSrc || v.src || "";
    if (direct(src) && !/^blob:/i.test(src)) take(v); else attach(v);
  }, true);

  port.onMessage.addListener((m) => {
    if (m.c === "skip" || m.c === "unskip") {
      skip = m.c === "skip";
      if (skip) {
        clearTimeout(coverTimer); clearInterval(timer);
        if (active) { cover(active, false); active = null; }
        document.querySelectorAll("video,audio").forEach((x) => { if (x.__wisp) { x.__wisp = false; x.play().catch(() => {}); } });
      }
      return;
    }
    const forget = () => { document.querySelectorAll("video,audio").forEach((x) => { if (x.__wisp) x.__wisp = false; }); };
    if (m.c === "closed") { document.querySelectorAll("video,audio").forEach((x) => { if (x.__wisp && isFinite(m.t)) { try { x.currentTime = m.t; } catch (e) {} } }); return; }
    if (m.c === "take") { const v = active; clearTimeout(coverTimer); if (v) { clearInterval(timer); cover(v, false); v.__wisp = true; v.pause(); lastV = v; active = null; } return; }
    if (m.c === "mirror") { const v = lastV; if (v) { v.__wisp = false; v.__mirror = true; v.play().catch(() => {}); attach(v); } return; }
    if (!active) return; const v = active;
    switch (m.c) {
      case "play": v.play(); break;
      case "pause": v.pause(); break;
      case "seek": v.currentTime = m.t; break;
      case "rate": v.playbackRate = m.r; break;
      case "mute": v.muted = m.m; break;
      case "loop": v.loop = m.l; break;
      case "fit": v.style.setProperty("object-fit", m.f, "important"); break;
      case "detach": clearInterval(timer); cover(v, false); active = null; forget(); break;
    }
    state(v);
  });
})();
