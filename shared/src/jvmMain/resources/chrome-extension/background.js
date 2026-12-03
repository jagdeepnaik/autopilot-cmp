// Links scroll-and-click pages to the local app. Reports page state and performs each requested
// text click once. Sagar Mein Yog automation uses a separate inventory/action channel below.
const BASE = "http://127.0.0.1:47613";
const STALE_MILLIS = 3000;
// The app holds a poll for up to 20 seconds. A request that outlives these never got an answer (the app
// hung, or the connection died while the computer slept): give up and ask again rather than wait forever.
const POLL_TIMEOUT_MILLIS = 30000;
const EVENT_TIMEOUT_MILLIS = 10000;
// Chrome runs this file as a service worker and loads the rest here. Firefox has no service workers for extensions:
// it loads the same files from the manifest's "background.scripts" list instead, so importScripts doesn't exist there.
if (typeof importScripts === "function") importScripts("course-automation-background.js", "dgs-elearning-background.js", "dgs-browser-clicks.js", "oceantg-background.js", "marinesamraj-background.js");

let command = null;
let polling = false;
// This browser profile's own id (1.19.0, owner request, 4 December 2026): kept in the profile's extension storage, so
// AutoPilot can run a routine in each Chrome profile and send each one its own commands.
let browserId = null;
const browserIdReady = (async () => {
  try {
    const stored = await chrome.storage.local.get('browserId');
    if (typeof stored.browserId === 'string' && /^[A-Za-z0-9-]{8,64}$/.test(stored.browserId)) return (browserId = stored.browserId);
    const created = typeof crypto.randomUUID === 'function' ? crypto.randomUUID()
      : Array.from(crypto.getRandomValues(new Uint8Array(16)), (byte) => byte.toString(16).padStart(2, '0')).join('');
    await chrome.storage.local.set({ browserId: created });
    return (browserId = created);
  } catch {
    return null; // Without storage the profile still works as the single, unnamed browser.
  }
})();
// Every event names the browser it came from.
const withBrowser = (event) => (browserId ? { ...event, browser: browserId } : event);
let lastPage = null; // what the app last heard about the page being scrolled
let handledTextRequest = 0; // the last "click the button with this text" request carried out
let textClickInFlight = false;
let handledFocusRequest = 0;
let scrollTab = null; // the tab a scroll and click run started in; it keeps running there in the background
let handledFrontRequest = 0;
const frames = new Map(); // "tabId:frameId" -> scroll, video and requested-text state

const sleep = (millis) => new Promise((resolve) => setTimeout(resolve, millis));

// fetch() with a deadline. AbortSignal.timeout is in every Chrome that runs this manifest.
function fetchApp(path, options, timeoutMillis) {
  const signal = typeof AbortSignal.timeout === "function" ? AbortSignal.timeout(timeoutMillis) : undefined;
  return fetch(`${BASE}${path}`, { ...options, signal });
}

async function pollApp() {
  if (polling) return;
  polling = true;
  await browserIdReady;
  let version = -1;
  for (;;) {
    try {
      const named = browserId ? `&browser=${encodeURIComponent(browserId)}` : '';
      const response = await fetchApp(`/state?after=${version}${named}`, {}, POLL_TIMEOUT_MILLIS);
      if (!response.ok) throw new Error(String(response.status));
      const body = await response.json();
      version = body.version;
      report({ type: "extensionVersion", version: chrome.runtime.getManifest().version });
      applyCommand(body.state);
    } catch {
      // App closed. Forget pending text requests before reconnecting.
      command = null;
      lastPage = null;
      handledTextRequest = 0;
      version = -1;
      await sleep(3000);
    }
  }
}

function applyCommand(next) {
  command = next;
  applySmyPageRequest(next);
  const focusRequest = Number(next?.focusBrowserRequest ?? 0);
  if (focusRequest > handledFocusRequest) {
    handledFocusRequest = focusRequest;
    focusChromeOnLinux();
  }
  if (!next || !next.autoRun) { lastPage = null; scrollTab = null; releaseAwakeTab("scroll"); }
  const frontRequest = Number(next?.frontRequest ?? 0);
  if (next?.autoRun && frontRequest > handledFrontRequest && scrollTab !== null) {
    handledFrontRequest = frontRequest;
    const tabId = scrollTab;
    bringTabToFront(tabId, "AutoPilot · Scroll and click", "Bringing the page to the front in 5 seconds to click.")
      .then(async (success) => { report({ type: "pageFront", request: frontRequest, success }); if (lastPage) reportPage({ ...lastPage, focused: await tabInFront(tabId) }); });
  }
  if (next && frontRequest < handledFrontRequest) handledFrontRequest = 0;
  // A restarted app counts its requests from the start again.
  if (next && (next.clickRequest ?? 0) < handledTextRequest) handledTextRequest = 0;
}

// Linux window managers restrict cross-application focus requests. Ask Chrome itself to
// activate its browser window, which works through the desktop's normal app integration.
async function focusChromeOnLinux() {
  try {
    const platform = await chrome.runtime.getPlatformInfo();
    if (platform.os !== "linux") return;
    const target = await chrome.windows.getLastFocused();
    if (target.id === undefined) {
      report({ type: "browserFocus", success: false });
      return;
    }
    await chrome.windows.update(target.id, { focused: true });
    await sleep(150);
    const focused = await chrome.windows.getLastFocused();
    report({ type: "browserFocus", success: focused.focused === true });
  } catch {
    report({ type: "browserFocus", success: false });
  }
}

// Routines run in a background tab (owner request, 3 December 2026). Each routine binds the tab it starts in; while it
// runs, the worker wakes that tab every second (Chrome slows a hidden tab's own timers to once a minute) and keeps
// Chrome from discarding it. key -> { tabId, type }.
const awakeTabs = new Map();
let awakeTimer = null;
let awakeInFlight = new Set();
function keepTabAwake(key, tabId, type) {
  const current = awakeTabs.get(key);
  if (current?.tabId === tabId && current.type === type) return;
  if (current) releaseAwakeTab(key);
  awakeTabs.set(key, { tabId, type });
  try { chrome.tabs.update(tabId, { autoDiscardable: false })?.catch?.(() => {}); } catch {}
  if (awakeTimer === null) awakeTimer = setInterval(wakeAwakeTabs, 1000);
}
function releaseAwakeTab(key) {
  const current = awakeTabs.get(key);
  if (!current) return;
  awakeTabs.delete(key);
  if (![...awakeTabs.values()].some((entry) => entry.tabId === current.tabId)) {
    try { chrome.tabs.update(current.tabId, { autoDiscardable: true })?.catch?.(() => {}); } catch {}
  }
  if (awakeTabs.size === 0 && awakeTimer !== null) { clearInterval(awakeTimer); awakeTimer = null; }
}
function wakeAwakeTabs() {
  for (const [key, { tabId, type }] of awakeTabs) {
    if (awakeInFlight.has(key)) continue; // A busy tab answers late; don't pile up wake-ups.
    awakeInFlight.add(key);
    // Every frame of the tab: a routine's page or player can sit in an iframe.
    Promise.race([chrome.tabs.sendMessage(tabId, { type }), sleep(5000)])
      .catch(() => {}).finally(() => awakeInFlight.delete(key));
  }
}
chrome.tabs.onRemoved?.addListener((tabId) => {
  for (const [key, entry] of [...awakeTabs]) if (entry.tabId === tabId) releaseAwakeTab(key);
});

// The selected tab of the window Chrome last focused, and Chrome in front: a mouse click at a screen spot lands there.
async function tabInFront(tabId) {
  try {
    const tab = await chrome.tabs.get(tabId);
    if (!tab.active) return false;
    const window = await chrome.windows.getLastFocused();
    return window.focused === true && window.id === tab.windowId && window.state !== 'minimized';
  } catch { return false; }
}

// Brings a routine's tab to the front after a 5-second notice (the screen-spot click of scroll and click).
async function bringTabToFront(tabId, title, message) {
  const id = `autopilot-front-${tabId}`;
  try { chrome.notifications?.create(id, { type: 'basic', iconUrl: 'icon-128.png', title, message, priority: 2 }, () => void chrome.runtime.lastError); } catch {}
  await sleep(5000);
  try { chrome.notifications?.clear(id, () => void chrome.runtime.lastError); } catch {}
  try {
    const tab = await chrome.tabs.update(tabId, { active: true });
    const window = await chrome.windows.get(tab.windowId);
    await chrome.windows.update(tab.windowId, window.state === 'minimized' ? { state: 'normal', focused: true } : { focused: true });
    return true;
  } catch { return false; }
}

async function activeTabId() {
  const [tab] = await chrome.tabs.query({ active: true, lastFocusedWindow: true });
  return tab ? tab.id : null;
}

function frameEntries(tabId) {
  const now = Date.now();
  return [...frames.values()].filter((f) => f.tabId === tabId && now - f.at < STALE_MILLIS);
}

// A video in any frame holds up the whole page: it may well sit in an iframe of its own.
function videoState(tabId) {
  const states = frameEntries(tabId).map((f) => f.video);
  if (states.includes("playing")) return "playing";
  return states.includes("needsPlay") ? "needsPlay" : "none";
}

function scrollerFrame(tabId) {
  const scrollable = frameEntries(tabId).filter((f) => f.area > 0);
  scrollable.sort((a, b) => b.area - a.area || a.frameId - b.frameId);
  return scrollable[0] || null;
}

function report(event) {
  fetchApp("/event", { method: "POST", headers: { "Content-Type": "text/plain" }, body: JSON.stringify(withBrowser(event)) }, EVENT_TIMEOUT_MILLIS).catch(() => {});
}

function reportPage(page) {
  lastPage = page;
  report({ type: "page", ...page });
}

function hash(text) {
  let value = 0;
  for (let i = 0; i < text.length; i++) value = (value * 31 + text.charCodeAt(i)) | 0;
  return value;
}

// Every frame counts: a page can keep its content in an iframe while the top frame never changes.
function pageSignature(tabId) {
  const contents = frameEntries(tabId).filter((f) => f.content).sort((a, b) => a.frameId - b.frameId);
  return String(hash(contents.map((f) => `${f.frameId}=${f.content}`).join("|")));
}

// Only the frame being scrolled speaks for the page; the top frame does when nothing scrolls.
async function reportPageFrom(tabId, frameId, scroller, reading, video) {
  if (!reading || frameId !== (scroller ? scroller.frameId : 0)) return;
  const progress = `${reading.scrollPosition ?? 0}|${frameEntries(tabId).sort((a,b) => a.frameId-b.frameId).map(f => `${f.frameId}:${f.mediaPosition ?? ""}`).join("|")}`;
  // Player state of the first frame with a watched video (run log only).
  const videoDetail = frameEntries(tabId).sort((a, b) => a.frameId - b.frameId).find((f) => f.videoDetail)?.videoDetail ?? null;
  // "focused": a mouse click at the picked spot would land on this page. Scrolling and videos don't need it.
  const page = { progress, focused: await tabInFront(tabId), atBottom: reading.atBottom, signature: pageSignature(tabId), video, videoDetail };
  if (JSON.stringify(page) !== JSON.stringify(lastPage)) reportPage(page);
}

async function onTick(message, sender) {
  const tabId = sender.tab?.id;
  const frameId = sender.frameId ?? 0;
  if (!command || !command.enabled || tabId === undefined) return { enabled: false };
  if (command.autoRun) {
    // A run binds the tab it starts in, then keeps going there while you work elsewhere.
    if (scrollTab === null && tabId === (await activeTabId())) scrollTab = tabId;
    if (tabId !== scrollTab) return { enabled: false };
    keepTabAwake("scroll", tabId, "scrollWake");
  } else if (tabId !== (await activeTabId())) return { enabled: false };
  frames.set(`${tabId}:${frameId}`, {
    tabId, frameId, area: message.area, video: message.video, videoDetail: message.videoDetail ?? null,
    content: message.reading?.content, mediaPosition: message.reading?.mediaPosition, textRank: message.textRank ?? null, at: Date.now(),
  });
  clickTextIfFound(tabId);
  const scroller = scrollerFrame(tabId);
  const video = command.autoRun ? videoState(tabId) : "none";
  if (command.autoRun) await reportPageFrom(tabId, frameId, scroller, message.reading, video);
  return {
    enabled: true,
    scrolling: command.scrolling && scroller?.frameId === frameId && video === "none",
    autoRun: !!command.autoRun,
    watchVideos: !!command.watchVideos,
    pixelsPerSecond: command.pixelsPerSecond,
    clickText: pendingText(),
  };
}

// The button text the app wants clicked now, during a scroll and click run.
function pendingText() {
  if (!command?.autoRun || !command.clickText || (command.clickRequest ?? 0) <= handledTextRequest) return null;
  return command.clickText;
}

// Clicks the best match for the requested text, once per request, in whichever frame holds it.
function clickTextIfFound(tabId) {
  const text = pendingText();
  if (!text || textClickInFlight) return;
  const matches = frameEntries(tabId).filter((f) => f.textRank !== null);
  matches.sort((a, b) => a.textRank - b.textRank || a.frameId - b.frameId);
  const frame = matches[0];
  if (!frame) return;
  const request = command.clickRequest;
  textClickInFlight = true;
  chrome.tabs.sendMessage(tabId, { type: "clickText", text }, { frameId: frame.frameId })
    .then((result) => {
      if (!result?.clicked || request <= handledTextRequest) return;
      handledTextRequest = request;
      report({ type: "textClicked", request, label: result.clicked });
    })
    .catch(() => {})
    .finally(() => { textClickInFlight = false; });
}

chrome.runtime.onMessage.addListener((message, sender, respond) => {
  if (message.type === "tick") {
    onTick(message, sender).then(respond, () => respond({ enabled: false }));
    return true;
  }
  return false;
});

// Pages report only every so often, and the app must hear at once when Chrome leaves the front.
async function reportFront() {
  if (!lastPage) return;
  const focused = scrollTab !== null ? await tabInFront(scrollTab) : (await chrome.windows.getLastFocused()).focused === true;
  if (lastPage && focused !== lastPage.focused) reportPage({ ...lastPage, focused });
}
chrome.windows.onFocusChanged.addListener(() => { reportFront().catch(() => {}); });
chrome.tabs.onActivated?.addListener(() => { reportFront().catch(() => {}); });

// Chrome stops an idle worker after about 30 seconds, and a waiting fetch doesn't count as activity.
// Any extension API call does, so this keeps the link to the app alive between key presses.
setInterval(() => {
  chrome.runtime.getPlatformInfo(() => {});
  report({ type: "extensionVersion", version: chrome.runtime.getManifest().version });
}, 20000);

// If Chrome stops this worker anyway, the alarm brings it back so the app link recovers.
chrome.alarms.create("keep-link", { periodInMinutes: 1 });
chrome.alarms.onAlarm.addListener(pollApp);
chrome.runtime.onStartup.addListener(pollApp);
chrome.runtime.onInstalled.addListener(pollApp);
pollApp();
