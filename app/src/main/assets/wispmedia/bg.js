// Passes media from pages to the app's player and the app's replies back to pages.
const pages = new Set();
browser.runtime.onConnect.addListener(port => {
  pages.add(port);
  port.onDisconnect.addListener(() => pages.delete(port));
});
browser.runtime.onMessage.addListener(message => browser.runtime.sendNativeMessage("wisp", message));

// The app talks back (for example "the player was closed") over a native port.
try {
  const app = browser.runtime.connectNative("wisp");
  app.onMessage.addListener(message => pages.forEach(port => { try { port.postMessage(message); } catch (e) { pages.delete(port); } }));
} catch (e) { /* the app still plays media; pages just are not told when the player closes */ }
