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
  function attach(v) {
    active = v; clearInterval(timer);
    send({ t: "attach", kind: kind(v), title: document.title, page: location.href });
    timer = setInterval(() => { if (!active || !active.isConnected) { clearInterval(timer); send({ t: "gone" }); active = null; return; } state(active); }, 500);
  }
  function take(v) {
    const src = v.currentSrc || v.src;
    v.__wisp = true; const pos = v.currentTime, rate = v.playbackRate; v.pause();
    send({ t: "open", src, kind: kind(v), title: document.title, page: location.href, poster: v.poster || "", pos, rate });
  }
  document.addEventListener("play", (e) => {
    const v = e.target;
    if (!(v instanceof HTMLMediaElement) || tiny(v)) return;
    if (v.__wisp) { v.pause(); return; }
    const src = v.currentSrc || v.src || "";
    if (direct(src) && !/^blob:/i.test(src)) take(v); else attach(v);
  }, true);

  port.onMessage.addListener((m) => {
    const forget = () => { document.querySelectorAll("video,audio").forEach((x) => { if (x.__wisp) x.__wisp = false; }); };
    if (m.c === "closed") { document.querySelectorAll("video,audio").forEach((x) => { if (x.__wisp && isFinite(m.t)) { try { x.currentTime = m.t; } catch (e) {} } }); return; }
    if (!active) return; const v = active;
    switch (m.c) {
      case "play": v.play(); break;
      case "pause": v.pause(); break;
      case "seek": v.currentTime = m.t; break;
      case "rate": v.playbackRate = m.r; break;
      case "mute": v.muted = m.m; break;
      case "loop": v.loop = m.l; break;
      case "fs": try { v.requestFullscreen(); } catch (e) {} break;
      case "detach": clearInterval(timer); active = null; forget(); break;
    }
    state(v);
  });
})();
