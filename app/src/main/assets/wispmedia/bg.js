// Relays between pages and the app, and watches the network for real stream links.
const pages = new Set();
let active = null, native = null;
const found = new Map();   // tab id -> media links seen, newest last
const sent = new Map();    // request id -> the headers the page's own request carried
const skipHosts = new Set(); // sites where the page keeps its own player (this session only)
let capture = true;        // false = every page keeps its own player

// Connection mode, set by the app: tor = Orbot on 127.0.0.1:9050. Until the app has said, requests fail rather than leak.
let tor = null, proxyOk = false;
try {
  browser.proxy.onRequest.addListener(() => (tor === false ? { type: "direct" } :
    { type: "socks", host: "127.0.0.1", port: tor ? 9050 : 9, proxyDNS: true, failoverTimeout: 0 }), { urls: ["<all_urls>"] });
  proxyOk = true;
} catch (e) { proxyOk = false; }

function hostOf(u) { try { return new URL(u).hostname; } catch (e) { return ""; } }
function skipped(p) {
  if (!capture) return true;
  const hs = [hostOf(p.sender && p.sender.tab && p.sender.tab.url), hostOf(p.sender && p.sender.url)];
  return hs.some((h) => h && [...skipHosts].some((s) => h === s || h.endsWith("." + s)));
}
function refresh() { pages.forEach((p) => { try { p.postMessage({ c: skipped(p) ? "skip" : "unskip" }); } catch (e) {} }); }

function link() {
  if (native) return native;
  native = browser.runtime.connectNative("wisp");
  native.onMessage.addListener((m) => {
    if (m.c === "net") { tor = !!m.tor; return; }
    if (m.c === "capture") { capture = !!m.on; refresh(); return; }
    if (m.c === "skip") { if (m.host) skipHosts.add(m.host); refresh(); return; }
    if (m.c === "closed") { pages.forEach((p) => { try { p.postMessage(m); } catch (e) {} }); return; }
    if (active) { try { active.postMessage(m); } catch (e) {} }
  });
  native.onDisconnect.addListener(() => { native = null; });
  native.postMessage({ t: "proxy", ok: proxyOk });
  return native;
}

// ---- stream sniffing: playlists (HLS), manifests (DASH) and whole files, never single chunks ----
const SEGMENT = /\.(ts|m4s|aac|cmfv|cmfa|vtt|srt|jpg|jpeg|png|gif|webp|svg|ico|woff2?)(\?|$)|videoplayback|\/seg(ment)?[-_]?\d|frag(ment)?[-_(]?\d|init\.mp4/i;
const KEEP = /^(user-agent|referer|origin|cookie|authorization|accept-language|x-[\w-]+)$/i;
const TYPES = ["media", "xmlhttprequest", "other", "object"];
function header(d, name) {
  const h = (d.responseHeaders || []).find((x) => x.name.toLowerCase() === name);
  return h ? String(h.value || "").toLowerCase() : "";
}
// Remember what the page asked with (agent, referer, tokens) so the player can ask the same way and be let in.
browser.webRequest.onSendHeaders.addListener((d) => {
  if (d.tabId < 0) return;
  const h = {};
  (d.requestHeaders || []).forEach((x) => { if (KEEP.test(x.name)) h[x.name] = String(x.value || ""); });
  sent.set(d.requestId, h);
  if (sent.size > 400) sent.delete(sent.keys().next().value);
}, { urls: ["<all_urls>"], types: TYPES }, ["requestHeaders"]);

browser.webRequest.onHeadersReceived.addListener((d) => {
  if (d.tabId < 0 || d.statusCode >= 400) return;
  const u = d.url, ct = header(d, "content-type");
  const total = +(header(d, "content-range").split("/")[1] || header(d, "content-length")) || 0;
  let kind = null;
  if (/\.m3u8(\?|$)/i.test(u) || /mpegurl/.test(ct)) kind = "hls";
  else if (/\.mpd(\?|$)/i.test(u) || /dash\+xml/.test(ct)) kind = "dash";
  else if ((/^(video|audio)\//.test(ct) && !/mp2t/.test(ct)) || /\.(mp4|webm|mkv|mp3|m4a|m4v|ogg|ogv|opus|flac|mov)(\?|$)/i.test(u) ||
    (d.type === "media" && /octet-stream|binary/.test(ct))) {
    if (SEGMENT.test(u)) return;
    if (total > 0 && total < 200000) return; // tiny pieces are not whole videos
    kind = "file";
  }
  if (!kind || (kind !== "file" && SEGMENT.test(u) && !/m3u8|mpd/i.test(u))) return;
  const list = found.get(d.tabId) || [];
  const i = list.findIndex((x) => x.url === u);
  if (i >= 0) list.splice(i, 1);
  list.push({ url: u, kind, t: Date.now(), size: total, hdr: sent.get(d.requestId) || {} });
  if (list.length > 25) list.shift();
  found.set(d.tabId, list);
}, { urls: ["<all_urls>"], types: TYPES }, ["responseHeaders"]);
browser.webRequest.onBeforeRequest.addListener((d) => { if (d.tabId >= 0) found.delete(d.tabId); },
  { urls: ["<all_urls>"], types: ["main_frame"] });

// Everything worth trying, best first: playlists and manifests carry every quality, so they win over a single file.
function ranked(tab) {
  const list = [...(found.get(tab) || [])].reverse();
  const files = list.filter((x) => x.kind === "file").sort((a, b) => b.size - a.size);
  return [...list.filter((x) => x.kind === "hls"), ...list.filter((x) => x.kind === "dash"), ...files].slice(0, 8)
    .map((x) => ({ url: x.url, kind: x.kind, size: x.size, hdr: x.hdr }));
}

browser.runtime.onConnect.addListener((p) => {
  pages.add(p);
  try { p.postMessage({ c: skipped(p) ? "skip" : "unskip" }); } catch (e) {}
  p.onMessage.addListener((m) => {
    if (m.t === "fight") { try { link().postMessage({ t: "fight", host: hostOf(p.sender && p.sender.tab && p.sender.tab.url) }); } catch (e) {} return; }
    if ((m.t === "attach" || m.t === "open") && skipped(p)) { try { p.postMessage({ c: "skip" }); } catch (e) {} return; }
    if (m.t === "attach") {
      const tab = p.sender && p.sender.tab ? p.sender.tab.id : -1;
      const all = ranked(tab), cands = m.nosniff ? [] : all;
      m.cands = all; // even when the page's own player is used, what was found can still be saved
      if (cands.length) {
        // Real streams found: the app plays one itself and the page's own player is silenced.
        active = p;
        p.postMessage({ c: "take" });
        try { link().postMessage({ t: "open", src: cands[0].url, hint: cands[0].kind, cands, kind: m.kind, title: m.title, page: m.page, poster: "", pos: m.pos || 0, rate: m.rate || 1, sniffed: true }); } catch (e) {}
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
