// When a page starts a video or audio file, hand it to the app's own player.
(() => {
  const taken = new WeakMap(); // element -> address the app is playing
  const refused = new WeakSet(); // the app could not play these; let the page keep them

  function release(message) {
    for (const el of document.querySelectorAll("video,audio")) {
      if (!taken.has(el)) continue;
      taken.delete(el);
      el.style.visibility = "";
      el.muted = false;
      if (message.resume) { refused.add(el); el.currentTime = message.time || 0; el.play().catch(() => {}); }
      else if (typeof message.time === "number") el.currentTime = message.time;
    }
  }

  try {
    const port = browser.runtime.connect({ name: "page" });
    port.onMessage.addListener(message => { if (message && message.cmd === "release") release(message); });
  } catch (e) { /* no link to the app */ }

  document.addEventListener("play", async event => {
    const el = event.target;
    if (!(el instanceof HTMLMediaElement) || refused.has(el)) return;
    const src = el.currentSrc;
    // Files with a plain address go to the app's player; streams built in the page (blob:) are controlled by the app instead.
    if (!/^https?:/i.test(src)) return;
    let answer;
    try {
      answer = await browser.runtime.sendMessage({ type: "media", src, time: el.currentTime, video: el.tagName === "VIDEO",
        title: document.title || src, page: location.href });
    } catch (e) { return; }
    if (answer && answer.ok) {
      taken.set(el, src);
      el.pause();
      el.muted = true;
      el.style.visibility = "hidden";
    }
  }, true);
})();
