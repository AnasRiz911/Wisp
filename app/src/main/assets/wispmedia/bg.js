// Relays between pages and the app: pages -> app over one native port, app -> the page that has media.
const pages = new Set();
let active = null, native = null;
function link() {
  if (native) return native;
  native = browser.runtime.connectNative("wisp");
  native.onMessage.addListener((m) => {
    if (m.c === "closed") { pages.forEach((p) => { try { p.postMessage(m); } catch (e) {} }); return; }
    if (active) { try { active.postMessage(m); } catch (e) {} }
  });
  native.onDisconnect.addListener(() => { native = null; });
  return native;
}
browser.runtime.onConnect.addListener((p) => {
  pages.add(p);
  p.onMessage.addListener((m) => {
    if (m.t === "attach" || m.t === "open") active = p;
    if (p !== active && m.t !== "open") return;
    try { link().postMessage(m); } catch (e) {}
  });
  p.onDisconnect.addListener(() => { pages.delete(p); if (active === p) { active = null; try { link().postMessage({ t: "gone" }); } catch (e) {} } });
});
