// Relays between pages and the app, and watches the network for real stream links.
const pages = new Set();
let active = null, native = null;
const found = new Map(); // tab id -> media links seen, newest last

// Connection mode, set by the app: tor = Orbot on 127.0.0.1:9050. Until the app has said, requests fail rather than leak.
let tor = null, proxyOk = false;
try {
  browser.proxy.onRequest.addListener(() => (tor === false ? { type: "direct" } :
    { type: "socks", host: "127.0.0.1", port: tor ? 9050 : 9, proxyDNS: true, failoverTimeout: 0 }), { urls: ["<all_urls>"] });
  proxyOk = true;
} catch (e) { proxyOk = false; }

function link() {
  if (native) return native;
  native = browser.runtime.connectNative("wisp");
  native.onMessage.addListener((m) => {
    if (m.c === "net") { tor = !!m.tor; return; }
    if (m.c === "closed") { pages.forEach((p) => { try { p.postMessage(m); } catch (e) {} }); return; }
    if (active) { try { active.postMessage(m); } catch (e) {} }
  });
  native.onDisconnect.addListener(() => { native = null; });
  native.postMessage({ t: "proxy", ok: proxyOk });
  return native;
}

// ---- stream sniffing: playlists (HLS), manifests (DASH) and whole files, never single chunks ----
const SEGMENT = /\.(ts|m4s|aac|cmfv|cmfa|vtt|srt|jpg|jpeg|png|gif|webp|svg|ico|woff2?)(\?|$)|videoplayback|\/seg(ment)?[-_]?\d|frag(ment)?[-_(]?\d|init\.mp4/i;
function header(d, name) {
  const h = (d.responseHeaders || []).find((x) => x.name.toLowerCase() === name);
  return h ? String(h.value || "").toLowerCase() : "";
}
browser.webRequest.onHeadersReceived.addListener((d) => {
  if (d.tabId < 0 || d.statusCode >= 400) return;
  const u = d.url, ct = header(d, "content-type");
  let kind = null;
  if (/\.m3u8(\?|$)/i.test(u) || /mpegurl/.test(ct)) kind = "hls";
  else if (/\.mpd(\?|$)/i.test(u) || /dash\+xml/.test(ct)) kind = "dash";
  else if ((/^(video|audio)\//.test(ct) && !/mp2t/.test(ct)) || /\.(mp4|webm|mkv|mp3|m4a|m4v|ogg|ogv|opus|flac|mov)(\?|$)/i.test(u)) {
    if (SEGMENT.test(u)) return;
    const total = (header(d, "content-range").split("/")[1] || header(d, "content-length"));
    if (+total > 0 && +total < 200000) return; // tiny pieces are not whole videos
    kind = "file";
  }
  if (!kind || (kind !== "file" && SEGMENT.test(u) && !/m3u8|mpd/i.test(u))) return;
  const list = found.get(d.tabId) || [];
  const i = list.findIndex((x) => x.url === u);
  if (i >= 0) list.splice(i, 1);
  list.push({ url: u, kind, t: Date.now() });
  if (list.length > 25) list.shift();
  found.set(d.tabId, list);
}, { urls: ["<all_urls>"], types: ["media", "xmlhttprequest", "other", "object"] }, ["responseHeaders"]);
browser.webRequest.onBeforeRequest.addListener((d) => { if (d.tabId >= 0) found.delete(d.tabId); },
  { urls: ["<all_urls>"], types: ["main_frame"] });

function best(tab) {
  const list = found.get(tab) || [];
  // A playlist or manifest carries every quality, so it wins over a single file; newest first.
  return [...list].reverse().find((x) => x.kind === "hls") || [...list].reverse().find((x) => x.kind === "dash") ||
    [...list].reverse().find((x) => x.kind === "file") || null;
}

browser.runtime.onConnect.addListener((p) => {
  pages.add(p);
  p.onMessage.addListener((m) => {
    if (m.t === "attach") {
      const tab = p.sender && p.sender.tab ? p.sender.tab.id : -1;
      const hit = m.nosniff ? null : best(tab);
      if (hit) {
        // Real stream found: the app plays it itself and the page's own player is silenced.
        active = p;
        p.postMessage({ c: "take" });
        try { link().postMessage({ t: "open", src: hit.url, hint: hit.kind, kind: m.kind, title: m.title, page: m.page, poster: "", pos: m.pos || 0, rate: m.rate || 1, sniffed: true }); } catch (e) {}
        return;
      }
    }
    if (m.t === "attach" || m.t === "open") active = p;
    if (p !== active && m.t !== "open") return;
    try { link().postMessage(m); } catch (e) {}
  });
  p.onDisconnect.addListener(() => { pages.delete(p); if (active === p) { active = null; try { link().postMessage({ t: "gone" }); } catch (e) {} } });
});

link();

// WebRTC can talk over UDP outside the proxy and show your real address; only proxied connections are allowed.
try { browser.privacy.network.webRTCIPHandlingPolicy.set({ value: "disable_non_proxied_udp" }); } catch (e) {}
