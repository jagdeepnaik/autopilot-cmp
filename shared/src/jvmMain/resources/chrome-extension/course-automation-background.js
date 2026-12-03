// Additive protocol: uses the same local connection, without changing the existing tick/click path.
let courseTab = null;
let courseSession = null;
let courseSnapshotSequence = 0;
const courseDocuments = new Map();
let courseTop = null;
let handledSmyPageRequest = 0;
let smyDiscoveryTimer = null;
let handledSmyReloadRequest = 0;
let smyWakeTimer = null;
const smyInjectedAt = new Map(); // tabId -> when the course script was last injected
const SMY_ORIGIN = 'https://sagarmeinyog.com';
// The app's reload request is a timestamp. A worker that restarts mid-run must not replay an old one.
const SMY_RELOAD_FRESH_MILLIS = 15000;
const SMY_WAKE_MILLIS = 1000;
const SMY_INJECT_RETRY_MILLIS = 10000;

async function courseAuthorization(sender) {
  const current = command?.enabled ? command.courseAutomation : null;
  if (!current) { courseSession = null; courseTab = null; courseTop = null; courseDocuments.clear(); return null; }
  if (courseSession !== current.session) {
    courseSession = current.session; courseTab = null; courseTop = null; courseDocuments.clear();
  }
  const tab = sender.tab;
  if (!tab) return null;
  // Once the run has found its course tab it follows that tab wherever it is, in front or not (owner decision,
  // 3 December 2026); only answering needs it in front (see gateCourseAction). Before that, only the selected tab.
  if (courseTab !== null ? tab.id !== courseTab : tab.id !== await activeTabId()) return null;
  // MessageSender.url is available without adding the broad tabs permission.
  if ((sender.frameId ?? 0) === 0) {
    let url;
    try { url = new URL(sender.url); } catch { return null; }
    if (url.origin !== 'https://sagarmeinyog.com' || !/^\/dashboard(?:\/|$)/.test(url.pathname)) {
      courseTop = null;
      return null;
    }
    // On client-side navigation Chrome can keep MessageSender.url at the URL where the script
    // first loaded. Preserve the path reported by that same document's inventory instead.
    const document = sender.documentId || sender.url;
    const path = courseTop?.tab === tab.id && courseTop.document === document ? courseTop.path : url.pathname;
    courseTop = { tab: tab.id, document, path, at: Date.now() };
  }
  if (!courseTop || courseTop.tab !== tab.id || Date.now() - courseTop.at > 3500) return null;
  if (courseTab !== null && courseTab !== tab.id) return null;
  if (courseTab === null) keepSmyTabAwake(tab.id);
  courseTab = tab.id;
  return { ...current, path: courseTop.path };
}

async function courseReport(event) {
  const response = await fetchApp('/event', { method: 'POST', headers: { 'Content-Type': 'text/plain' }, body: JSON.stringify(withBrowser(event)) }, EVENT_TIMEOUT_MILLIS);
  if (!response.ok) throw new Error('Course report refused');
}

function stopSmyDiscovery() {
  if (smyDiscoveryTimer !== null) clearInterval(smyDiscoveryTimer);
  smyDiscoveryTimer = null;
}

async function discoverSmyPage(request) {
  const current = command?.enabled ? command.courseAutomation : null;
  if (!current || current.findSmyPageRequest !== request) {
    stopSmyDiscovery();
    return false;
  }
  try {
    const tabs = await chrome.tabs.query({ url: 'https://sagarmeinyog.com/dashboard/*' });
    const tab = tabs.find(candidate => candidate.active) || tabs[0];
    if (!tab || tab.id === undefined || tab.windowId === undefined) return false;
    await chrome.tabs.update(tab.id, { active: true });
    await chrome.windows.update(tab.windowId, { focused: true });
    if (command?.courseAutomation?.session !== current.session) return false;
    courseSession = current.session;
    courseTab = tab.id;
    keepSmyTabAwake(tab.id);
    courseTop = null;
    courseDocuments.clear();
    stopSmyDiscovery();
    await courseReport({ type: 'smyPageFound', session: current.session, success: true });
    return true;
  } catch {
    return false;
  }
}

// A short code (letters only) saying why something failed; anything else is dropped.
function problemCode(value) {
  return typeof value === 'string' && /^[A-Za-z]{1,40}$/.test(value) ? value : null;
}

function isSmyTab(tab) {
  try { return !!tab && new URL(tab.url).origin === SMY_ORIGIN; } catch { return false; }
}

// The course tab this run is bound to, or else the active Sagar Mein Yog tab.
async function smyTab() {
  if (courseTab !== null) {
    try { const tab = await chrome.tabs.get(courseTab); if (isSmyTab(tab)) return tab; } catch {}
  }
  const tabs = await chrome.tabs.query({ url: `${SMY_ORIGIN}/*` });
  return tabs.find(tab => tab.active && isSmyTab(tab)) || tabs.find(isSmyTab) || null;
}

// Puts the course script back into a tab whose copy is gone (the extension was reloaded or updated,
// which cuts off the scripts already in open tabs). Without it only a page refresh brought it back.
async function injectCourseScript(tabId, session) {
  const last = smyInjectedAt.get(tabId) ?? 0;
  if (Date.now() - last < SMY_INJECT_RETRY_MILLIS || !chrome.scripting?.executeScript) return;
  smyInjectedAt.set(tabId, Date.now());
  let success = false, problem = null;
  try {
    await chrome.scripting.executeScript({ target: { tabId, allFrames: true }, files: ['course-automation.js'] });
    success = true;
  } catch {
    // Another site's frame (a video player) can refuse; the page itself is what matters.
    try { await chrome.scripting.executeScript({ target: { tabId }, files: ['course-automation.js'] }); success = true; }
    catch { problem = 'injectFailed'; }
  }
  if (session) courseReport({ type: 'smyScriptInjected', session, success, problem }).catch(() => {});
}

// While a run is on, the worker wakes the course tab every second, in front or in the background. Chrome slows a
// hidden or covered tab's own timers to once a minute, which made runs look hung; a message isn't slowed. A tab that
// doesn't answer has lost its script, so it gets a new copy. These calls also keep this worker alive.
let smyWakeInFlight = false;
async function wakeSmyTab() {
  const course = command?.enabled ? command.courseAutomation : null;
  if (!course) { stopSmyWake(); return; }
  if (smyWakeInFlight) return; // A busy tab answers late; don't pile up wake-ups.
  smyWakeInFlight = true;
  try {
    const tab = await smyTab();
    if (!tab || tab.id === undefined || tab.status !== 'complete') return;
    try {
      // A frozen tab may never answer; give up on this wake-up after 5 seconds.
      let timer;
      await Promise.race([chrome.tabs.sendMessage(tab.id, { type: 'courseWake' }),
        new Promise(resolve => { timer = setTimeout(resolve, 5000); })]).finally(() => clearTimeout(timer));
    } catch (error) {
      if (/Receiving end does not exist/i.test(String(error?.message ?? error))) await injectCourseScript(tab.id, course.session);
    }
  } catch {} finally { smyWakeInFlight = false; }
}

function stopSmyWake() {
  if (smyWakeTimer !== null) clearInterval(smyWakeTimer);
  smyWakeTimer = null;
}

// The app asks for this when a run has made no progress for a while: what the user used to do by hand.
async function reloadSmyPage(course, request) {
  let success = false, problem = null;
  try {
    const tab = await smyTab();
    if (!tab || tab.id === undefined) problem = 'noTab';
    // Only the run's own course tab, in front or in the background; never another Sagar Mein Yog tab.
    else if (courseTab === null || tab.id !== courseTab) problem = 'inactiveTab';
    else {
      courseTop = null;
      courseDocuments.clear();
      await chrome.tabs.reload(tab.id);
      success = true;
    }
  } catch { problem = 'reloadFailed'; }
  if (command?.courseAutomation?.session !== course.session) return;
  try { await courseReport({ type: 'smyPageReloaded', session: course.session, request, success, problem }); } catch {}
}

function applySmyReloadRequest(course) {
  const request = Number(course.reloadPageRequest ?? 0);
  if (!request || request <= handledSmyReloadRequest) return;
  handledSmyReloadRequest = request;
  if (Math.abs(Date.now() - request) > SMY_RELOAD_FRESH_MILLIS) return;
  reloadSmyPage(course, request);
}

function applySmyPageRequest(next) {
  const course = next?.enabled ? next.courseAutomation : null;
  if (!course) { stopSmyDiscovery(); stopSmyWake(); resetSmyFront(); releaseSmyTab(); return; }
  if (smyFront && smyFront.session !== course.session) resetSmyFront();
  if (smyWakeTimer === null) smyWakeTimer = setInterval(wakeSmyTab, SMY_WAKE_MILLIS);
  applySmyReloadRequest(course);
  const request = Number(course.findSmyPageRequest ?? 0);
  if (request <= handledSmyPageRequest) return;
  handledSmyPageRequest = request;
  stopSmyDiscovery();
  discoverSmyPage(request).then(found => {
    if (found || !command?.enabled || command.courseAutomation?.findSmyPageRequest !== request) return;
    smyDiscoveryTimer = setInterval(() => { discoverSmyPage(request); }, 1500);
  });
}

// ---- In front only for answering (owner decision, 3 December 2026) ----
// Everything else runs with the course tab in the background. Before a quiz or assessment answer the user gets a
// 5-second notice, then the tab and its window come to the front, and answering starts only once they are. If the
// user switches away while answering, the tab is brought back once more; after that the run waits for the user.
const SMY_FRONT_KINDS = new Set(['assessmentStart', 'assessmentAnswer', 'assessmentNext', 'assessmentSubmit', 'assessmentConfirmSubmit', 'assessmentRetry']);
const SMY_FRONT_NOTICE_MILLIS = 5000;
const SMY_MAX_ANSWER_BRINGS = 2; // when answering starts, and once more after the user switches away
const SMY_HIDDEN_PLAY_MILLIS = 10000; // a video that won't start while hidden is brought to the front once
const SMY_PLAY_GAP_MILLIS = 6000; // no play request for this long: a later one is a new attempt
const SMY_NOTICE_ID = 'autopilot-smy-front';
let smyFront = null; // { session, tabId, reason, phase: 'counting' | 'bringing' | 'waiting', timer }
let smyAnswerBrings = 0;
let smyHiddenPlay = null; // { element, since, lastSeen, brought }
let smyAwakeTab = null;

const smySleep = (millis) => new Promise(resolve => setTimeout(resolve, millis));

// Chrome's Memory Saver must not put the course tab to sleep while it runs in the background.
function keepSmyTabAwake(tabId) {
  if (smyAwakeTab === tabId) return;
  releaseSmyTab();
  smyAwakeTab = tabId;
  try { chrome.tabs.update(tabId, { autoDiscardable: false })?.catch?.(() => {}); } catch {}
}

function releaseSmyTab() {
  if (smyAwakeTab === null) return;
  try { chrome.tabs.update(smyAwakeTab, { autoDiscardable: true })?.catch?.(() => {}); } catch {}
  smyAwakeTab = null;
}

// The selected tab of a window that isn't minimised and that Chrome last focused. Chrome itself needn't be the
// focused app: on Linux the AutoPilot window takes focus while it shows live status.
async function smyTabInFront(tab) {
  if (!tab || !tab.active) return false;
  try {
    const window = await chrome.windows.get(tab.windowId);
    if (window.state === 'minimized') return false;
    const last = await chrome.windows.getLastFocused();
    return last.id === tab.windowId;
  } catch { return false; }
}

function smyNotice(message) {
  try {
    chrome.notifications?.create(SMY_NOTICE_ID, { type: 'basic', iconUrl: 'icon-128.png', title: 'AutoPilot · Sagar Mein Yog', message, priority: 2 }, () => void chrome.runtime.lastError);
  } catch {}
}

function clearSmyNotice() {
  try { chrome.notifications?.clear(SMY_NOTICE_ID, () => void chrome.runtime.lastError); } catch {}
}

function resetSmyFront() {
  if (smyFront?.timer) clearTimeout(smyFront.timer);
  if (smyFront) clearSmyNotice();
  smyFront = null;
  smyAnswerBrings = 0;
  smyHiddenPlay = null;
}

function requestSmyFront(session, tabId, reason) {
  if (smyFront && smyFront.session === session) return; // already counting down, bringing or waiting
  if (reason === 'answer' && smyAnswerBrings >= SMY_MAX_ANSWER_BRINGS) {
    smyFront = { session, tabId, reason, phase: 'waiting', timer: null };
    smyNotice('Bring the Sagar Mein Yog tab to the front to continue answering.');
    courseReport({ type: 'smyFrontWaiting', session, reason }).catch(() => {});
    return;
  }
  smyFront = { session, tabId, reason, phase: 'counting', timer: setTimeout(() => bringSmyToFront(session), SMY_FRONT_NOTICE_MILLIS) };
  smyNotice(reason === 'answer'
    ? 'Bringing the course to the front in 5 seconds to answer the quiz or assessment.'
    : 'Bringing the course to the front in 5 seconds to start the video.');
  courseReport({ type: 'smyFrontSoon', session, reason }).catch(() => {});
}

async function bringSmyToFront(session) {
  const pending = smyFront;
  if (!pending || pending.session !== session || command?.courseAutomation?.session !== session) return;
  pending.phase = 'bringing';
  pending.timer = null;
  if (pending.reason === 'answer') smyAnswerBrings++;
  let success = false;
  try {
    const tab = await chrome.tabs.get(pending.tabId);
    const window = await chrome.windows.get(tab.windowId);
    await chrome.tabs.update(tab.id, { active: true });
    await chrome.windows.update(tab.windowId, window.state === 'minimized' ? { state: 'normal', focused: true } : { focused: true });
    await smySleep(300);
    success = await smyTabInFront(await chrome.tabs.get(tab.id));
  } catch {}
  if (smyFront !== pending) return; // stopped or replaced meanwhile
  if (success) { smyFront = null; clearSmyNotice(); }
  else {
    pending.phase = 'waiting';
    smyNotice('Couldn’t bring the course to the front. Click its Chrome window to continue.');
  }
  courseReport({ type: 'smyFront', session, reason: pending.reason, success, problem: success ? null : 'notInFront' }).catch(() => {});
}

// The tab is in front (brought there, or by the user): anything pending is settled.
function settleSmyFront(session) {
  if (!smyFront || smyFront.session !== session || smyFront.phase === 'bringing') return;
  if (smyFront.timer) clearTimeout(smyFront.timer);
  const { reason } = smyFront;
  smyFront = null;
  clearSmyNotice();
  courseReport({ type: 'smyFront', session, reason, success: true, problem: null }).catch(() => {});
}

// Returns the action the page may carry out now, or null while the tab has to come to the front first.
async function gateCourseAction(course, tabId) {
  const action = course.action;
  let tab = null;
  try { tab = await chrome.tabs.get(tabId); } catch {}
  const front = await smyTabInFront(tab);
  if (front) settleSmyFront(course.session);
  if (!action) return null;
  if (SMY_FRONT_KINDS.has(action.kind)) {
    // Routines in several browsers (1.19.0): an ungraded chapter quiz goes ahead in the background, and only the browser
    // holding the assessment turn may come to the front. An older app sends neither field.
    if (action.practice === true && course.practiceInBackground === true) return action;
    if (course.frontAllowed === false) return null;
    if (front) return action;
    requestSmyFront(course.session, tabId, 'answer');
    return null;
  }
  // Any other step ends the answering stretch; a leftover answer wait no longer applies.
  smyAnswerBrings = 0;
  if (smyFront && smyFront.session === course.session && smyFront.reason === 'answer' && smyFront.phase !== 'bringing') {
    if (smyFront.timer) clearTimeout(smyFront.timer);
    smyFront = null;
    clearSmyNotice();
  }
  if (action.kind === 'play') {
    const now = Date.now();
    if (front) smyHiddenPlay = null;
    else if (!smyHiddenPlay || smyHiddenPlay.element !== action.element) smyHiddenPlay = { element: action.element, since: now, lastSeen: now, brought: false };
    else {
      if (now - smyHiddenPlay.lastSeen > SMY_PLAY_GAP_MILLIS) smyHiddenPlay.since = now;
      smyHiddenPlay.lastSeen = now;
      if (!smyHiddenPlay.brought && course.frontAllowed !== false && now - smyHiddenPlay.since >= SMY_HIDDEN_PLAY_MILLIS) {
        smyHiddenPlay.brought = true;
        requestSmyFront(course.session, tabId, 'video');
      }
    }
  }
  return action;
}

chrome.runtime.onMessage.addListener((message, sender, respond) => {
  if (!['courseHello', 'courseInventory', 'courseAction'].includes(message.type)) return false;
  (async () => {
    const authorized = await courseAuthorization(sender);
    if (!authorized) return null;
    const frame = sender.frameId ?? 0;
    if (message.type === 'courseHello') return { session: authorized.session };
    if (message.session && message.session !== authorized.session) return null;
    if (message.type === 'courseAction') {
      const action = authorized.action;
      if (action && action.request === message.request && action.document === message.document && courseDocuments.get(frame) === message.document) {
        await courseReport({ type: 'courseAction', session: authorized.session, request: message.request, success: message.success === true, problem: problemCode(message.problem) });
      }
      return null;
    }
    const snapshot = message.snapshot;
    if (!snapshot || snapshot.session !== authorized.session || typeof snapshot.document !== 'string') return null;
    snapshot.top = frame === 0;
    if (snapshot.top) {
      if (typeof snapshot.path !== 'string' || !/^\/dashboard(?:\/|$)/.test(snapshot.path)) {
        courseTop = null;
        return null;
      }
      courseTop.path = snapshot.path;
    } else snapshot.path = authorized.path;
    // Other-origin players expose video state only; their navigation controls are out of scope.
    let sameSite = false;
    try { sameSite = new URL(sender.url).origin === 'https://sagarmeinyog.com'; } catch {}
    if (!sameSite) { snapshot.elements = snapshot.elements.filter((element) => element.tag === 'video'); delete snapshot.assessment; }
    if (frame !== 0) { delete snapshot.assessment; delete snapshot.profileName; delete snapshot.progress; }
    courseDocuments.set(frame, snapshot.document);
    const encoded = JSON.stringify(snapshot);
    if (encoded.length > 2000000) return null;
    const snapshotId = `${authorized.session}:${++courseSnapshotSequence}`;
    // 1000 UTF-16 characters stay below 16 KiB even after JSON escaping and UTF-8 encoding.
    const total = Math.ceil(encoded.length / 1000);
    for (let index = 0; index < total; index++) {
      if (command?.courseAutomation?.session !== authorized.session || !command?.enabled) return null;
      await courseReport({ type: 'courseChunk', session: authorized.session, snapshot: snapshotId, index, total, chunk: encoded.slice(index * 1000, (index + 1) * 1000) });
    }
    const fresh = await courseAuthorization(sender);
    if (!fresh || fresh.session !== authorized.session) return null;
    return { session: fresh.session, action: await gateCourseAction(fresh, sender.tab.id), playbackSpeed: fresh.playbackSpeed };
  })().then(respond, () => respond(null));
  return true;
});

// After an install, update or reload, open course tabs still run the old, cut-off script.
chrome.runtime.onInstalled.addListener(async () => {
  try {
    const tabs = await chrome.tabs.query({ url: `${SMY_ORIGIN}/*` });
    for (const tab of tabs) if (tab.id !== undefined && tab.status === 'complete') injectCourseScript(tab.id, null);
  } catch {}
});
