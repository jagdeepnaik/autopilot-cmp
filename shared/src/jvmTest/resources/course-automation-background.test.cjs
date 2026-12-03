const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const source = fs.readFileSync(path.resolve(__dirname, '../../jvmMain/resources/chrome-extension/course-automation-background.js'), 'utf8');
function fixture() {
  const reports = [];
  const calls = [];
  const notices = [];
  const timers = [];
  let listener;
  // One course tab (1) in window 7. `tabActive` and `lastWindow` say whether it is in front.
  const context = {
    command: { enabled: true, courseAutomation: { session: 'run' } },
    focused: true, active: 1, tabActive: true, lastWindow: 7, minimized: false, URL, Date, Map, Set, Promise, JSON, String, Number,
    BASE: 'http://127.0.0.1:47613', EVENT_TIMEOUT_MILLIS: 10000,
    fetchApp: async (_path, options) => { reports.push(options.body); return { ok: true }; },
    // Timers run only when a test calls runTimers(), so the 5-second notice needs no real wait.
    setTimeout: (fn) => { timers.push(fn); return timers.length; },
    clearTimeout: (id) => { timers[id - 1] = null; },
    setInterval: () => 0, clearInterval: () => {},
    chrome: {
      runtime: { onMessage: { addListener: (value) => { listener = value; } }, onInstalled: { addListener() {} }, lastError: undefined },
      tabs: {
        get: async (id) => ({ id, active: context.tabActive, windowId: 7, status: 'complete', url: 'https://sagarmeinyog.com/dashboard' }),
        update: async (id, change) => { calls.push({ id, ...change }); if (change.active) context.tabActive = true; return {}; },
        query: async () => [],
      },
      windows: {
        get: async (id) => ({ id, state: context.minimized ? 'minimized' : 'normal' }),
        getLastFocused: async () => ({ id: context.lastWindow, focused: context.focused }),
        update: async (id, change) => { calls.push({ window: id, ...change }); if (change.focused) { context.lastWindow = id; context.minimized = false; } return {}; },
      },
      notifications: { create: (id, options, done) => { notices.push(options.message); done?.(); }, clear: (id, done) => done?.() },
    },
    activeTabId: async () => context.active,
  };
  vm.runInNewContext(source, context);
  const sender = { tab: { id: 1 }, frameId: 0, url: 'https://sagarmeinyog.com/dashboard/courses/abc' };
  const send = (message, from = sender) => new Promise(resolve => listener(message, from, resolve));
  const snapshot = { session: 'run', document: 'doc', path: '/dashboard/courses/abc', elements: [{ id: 'watch', tag: 'button', label: 'Watch video' }] };
  // Fires every pending timer, including ones those timers start (the short wait after bringing the tab forward).
  const runTimers = async () => {
    for (let round = 0; round < 10; round++) {
      const due = timers.splice(0);
      for (const fn of due) if (fn) fn();
      for (let i = 0; i < 20; i++) await new Promise(r => setImmediate(r));
    }
  };
  const events = (type) => reports.map(body => JSON.parse(body)).filter(event => event.type === type);
  return { context, reports, sender, send, snapshot, calls, notices, runTimers, events };
}

test('authorized inventory response carries the selected playback speed', async () => {
  const { context, send, snapshot } = fixture();
  context.command.courseAutomation.playbackSpeed = 2;
  assert.equal((await send({ type: 'courseInventory', snapshot })).playbackSpeed, 2);
});

test('inventory needs no tabs URL permission, stays local and never exceeds the bridge event limit', async () => {
  const { send, reports, snapshot } = fixture();
  snapshot.elements[0].context = '\u0000\\"😀'.repeat(1000);
  assert.equal((await send({ type: 'courseHello' })).session, 'run');
  await send({ type: 'courseInventory', snapshot });
  assert.ok(reports.length > 1);
  assert.ok(reports.every(body => Buffer.byteLength(body) < 16 * 1024));
  const restored = JSON.parse(reports.map(body => JSON.parse(body).chunk).join(''));
  assert.equal(restored.elements[0].context, snapshot.elements[0].context);
});

test('stopped, other-tab and other-site messages cannot report or receive actions', async () => {
  const { context, reports, send, sender, snapshot } = fixture();
  await send({ type: 'courseHello' });
  // The local app can be OS-focused while Chrome remains the last-focused browser window.
  // That must not block commands to Chrome's active, already-authorized course tab.
  context.focused = false;
  assert.equal((await send({ type: 'courseInventory', snapshot })).session, 'run');
  reports.length = 0;
  context.focused = true;
  // Even when another tab is the selected one, only the run's own course tab is heard.
  context.active = 2;
  assert.equal(await send({ type: 'courseHello' }, { ...sender, tab: { id: 2 } }), null);
  context.active = 1;
  assert.equal(await send({ type: 'courseHello' }, { ...sender, url: 'https://example.com/dashboard' }), null);
  context.command.enabled = false;
  assert.equal(await send({ type: 'courseInventory', snapshot }), null);
  assert.equal(reports.length, 0);
});

test('acknowledgement must match the active session, request and registered document', async () => {
  const { context, reports, send, snapshot } = fixture();
  await send({ type: 'courseInventory', snapshot });
  reports.length = 0;
  context.command.courseAutomation.action = { document: 'doc', request: 3, element: 'watch', kind: 'click' };
  const ack = { type: 'courseAction', session: 'run', document: 'doc', request: 3, success: true };
  await send({ ...ack, session: 'old' });
  await send({ ...ack, request: 2 });
  await send({ ...ack, document: 'old-doc' });
  assert.equal(reports.length, 0);
  await send(ack);
  assert.equal(reports.length, 1);
  assert.equal(JSON.parse(reports[0]).request, 3);
});

test('the removed debugger play request is ignored (Sagar Mein Yog never uses the debugger)', async () => {
  const { send, snapshot } = fixture();
  await send({ type: 'courseInventory', snapshot });
  const answered = await Promise.race([send({ type: 'courseBrowserPlay', session: 'run', document: 'doc', request: 1, element: 'video' }).then(() => true),
    new Promise(resolve => setImmediate(() => resolve(false)))]);
  assert.equal(answered, false);
});

test('client-side navigation uses the live document path even when Chrome retains the original sender URL', async () => {
  const { send, sender, snapshot, reports } = fixture();
  const initialSender = { ...sender, documentId: 'same-document', url: 'https://sagarmeinyog.com/dashboard' };
  await send({ type: 'courseHello' }, initialSender);
  await send({ type: 'courseInventory', snapshot }, initialSender);
  let restored = JSON.parse(reports.map(body => JSON.parse(body).chunk).join(''));
  assert.equal(restored.path, '/dashboard/courses/abc');
  reports.length = 0;
  await send({ type: 'courseHello' }, initialSender);
  const player = { ...initialSender, frameId: 9, url: 'https://player.example.com/embed' };
  await send({ type: 'courseInventory', snapshot: { ...snapshot, path: '/embed', elements: [{ id: 'video', tag: 'video' }] } }, player);
  restored = JSON.parse(reports.map(body => JSON.parse(body).chunk).join(''));
  assert.equal(restored.path, '/dashboard/courses/abc');
  assert.equal(restored.top, false);
});

test('an embedded player cannot authorize the tab and its non-video controls are excluded', async () => {
  const { send, sender, snapshot, reports } = fixture();
  const player = { ...sender, frameId: 7, url: 'https://player.example.com/embed' };
  assert.equal(await send({ type: 'courseHello' }, player), null);
  await send({ type: 'courseHello' });
  snapshot.elements.push({ id: 'video', tag: 'video' });
  snapshot.assessment = { module: 'forged', result: 'passed', questions: [] };
  await send({ type: 'courseInventory', snapshot }, player);
  const restored = JSON.parse(reports.map(body => JSON.parse(body).chunk).join(''));
  assert.deepEqual(restored.elements.map(element => element.tag), ['video']);
  assert.equal(restored.top, false);
  assert.equal(restored.assessment, undefined);
});

test('profile identity and progress rows are accepted only from the top page', async () => {
  const { send, sender, snapshot, reports } = fixture();
  snapshot.profileName = 'User'; snapshot.progress = { page: 1, rows: [{ course: 'Example' }] };
  await send({ type: 'courseInventory', snapshot });
  let restored = JSON.parse(reports.map(body => JSON.parse(body).chunk).join(''));
  assert.equal(restored.profileName, 'User');
  reports.length = 0;
  await send({ type: 'courseInventory', snapshot }, { ...sender, frameId: 2 });
  restored = JSON.parse(reports.map(body => JSON.parse(body).chunk).join(''));
  assert.equal(restored.profileName, undefined);
  assert.equal(restored.progress, undefined);
});

const answer = { document: 'doc', request: 5, element: 'option-a', kind: 'assessmentAnswer' };

test('in the background the course tab still gets navigation and video steps, and is kept awake', async () => {
  const { context, send, snapshot, calls } = fixture();
  await send({ type: 'courseHello' });
  context.tabActive = false; context.lastWindow = 3; context.active = 2; // the user works in another tab and window
  context.command.courseAutomation.action = { document: 'doc', request: 4, element: 'watch', kind: 'click' };
  assert.equal((await send({ type: 'courseInventory', snapshot })).action.request, 4);
  assert.ok(calls.some(call => call.id === 1 && call.autoDiscardable === false));
  assert.ok(!calls.some(call => call.active || call.focused), 'never brought to the front for navigation');
});

test('answering waits for a 5-second notice, then the tab comes to the front and answering starts', async () => {
  const { context, send, snapshot, calls, notices, runTimers, events } = fixture();
  await send({ type: 'courseHello' });
  context.tabActive = false; context.lastWindow = 3;
  context.command.courseAutomation.action = answer;
  assert.equal((await send({ type: 'courseInventory', snapshot })).action, null, 'no answer while the tab is behind');
  assert.match(notices[0], /in 5 seconds/);
  assert.equal(events('smyFrontSoon')[0].reason, 'answer');
  assert.ok(!calls.some(call => call.active), 'nothing moves before the 5 seconds are up');
  await runTimers();
  assert.ok(calls.some(call => call.id === 1 && call.active === true));
  assert.ok(calls.some(call => call.window === 7 && call.focused === true));
  assert.equal(events('smyFront')[0].success, true);
  assert.equal((await send({ type: 'courseInventory', snapshot })).action.request, 5);
});

test('a minimised course window is restored before answering', async () => {
  const { context, send, snapshot, calls, runTimers } = fixture();
  await send({ type: 'courseHello' });
  context.minimized = true;
  context.command.courseAutomation.action = answer;
  assert.equal((await send({ type: 'courseInventory', snapshot })).action, null);
  await runTimers();
  assert.ok(calls.some(call => call.window === 7 && call.state === 'normal' && call.focused === true));
});

test('switching away mid-assessment brings the tab back once, then the run waits for the user', async () => {
  const { context, send, snapshot, notices, runTimers, events } = fixture();
  await send({ type: 'courseHello' });
  context.command.courseAutomation.action = answer;
  for (let bring = 0; bring < 2; bring++) {
    context.tabActive = false; context.lastWindow = 3;
    assert.equal((await send({ type: 'courseInventory', snapshot })).action, null);
    await runTimers();
    assert.equal((await send({ type: 'courseInventory', snapshot })).action.request, 5);
  }
  context.tabActive = false; context.lastWindow = 3;
  assert.equal((await send({ type: 'courseInventory', snapshot })).action, null);
  await runTimers();
  assert.equal(events('smyFrontWaiting').length, 1);
  assert.match(notices.at(-1), /Bring the Sagar Mein Yog tab to the front/);
  assert.equal(context.tabActive, false, 'not brought a third time');
  // The user brings it back: answering continues.
  context.tabActive = true; context.lastWindow = 7;
  assert.equal((await send({ type: 'courseInventory', snapshot })).action.request, 5);
});

test('a video that will not start in the background brings the tab forward once after 10 seconds', async () => {
  const { context, send, snapshot, calls, runTimers, events } = fixture();
  await send({ type: 'courseHello' });
  context.tabActive = false; context.lastWindow = 3;
  const realNow = Date.now; let now = 1_000_000; context.Date = { now: () => now };
  try {
    context.command.courseAutomation.action = { document: 'doc', request: 6, element: 'video', kind: 'play' };
    assert.equal((await send({ type: 'courseInventory', snapshot })).action.request, 6, 'play is still tried in the background');
    now += 5000; await send({ type: 'courseInventory', snapshot });
    assert.equal(events('smyFrontSoon').length, 0);
    now += 5000; await send({ type: 'courseInventory', snapshot });
    assert.equal(events('smyFrontSoon')[0].reason, 'video');
    await runTimers();
    assert.ok(calls.some(call => call.id === 1 && call.active === true));
    // Once per video: back in the background, the same video doesn't pull the tab forward again.
    context.tabActive = false; context.lastWindow = 3;
    now += 20000; await send({ type: 'courseInventory', snapshot });
    now += 20000; await send({ type: 'courseInventory', snapshot });
    assert.equal(events('smyFrontSoon').length, 1);
  } finally { context.Date = { now: realNow }; }
});

test('stopping the run cancels a pending bring-to-front and lets Chrome manage the tab again', async () => {
  const { context, send, snapshot, calls, runTimers } = fixture();
  await send({ type: 'courseHello' });
  context.tabActive = false; context.lastWindow = 3;
  context.command.courseAutomation.action = answer;
  await send({ type: 'courseInventory', snapshot });
  context.command = null;
  context.applySmyPageRequest(null);
  await runTimers();
  assert.ok(!calls.some(call => call.active), 'not brought forward after stop');
  assert.ok(calls.some(call => call.id === 1 && call.autoDiscardable === true));
});
