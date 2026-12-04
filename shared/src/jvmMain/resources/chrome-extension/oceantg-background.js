let oceanSession = null;
let oceanTab = null;
let oceanPlayerTab = null;
const OCEAN_ORIGIN = 'https://app1.oceantg.com';
// OLP opens each chapter with window.open from the chapter row. A click made by the page helper isn't a user gesture,
// so Chrome's pop-up blocker stopped every chapter (owner report, 4 December 2026). Pop-ups are allowed for this one
// site, which keeps the chapter window's link to the course page that records its progress.
async function oceanAllowPopups() {
  const popups = chrome.contentSettings?.popups; if (!popups) return;
  try {
    const now = await popups.get({ primaryUrl: OCEAN_ORIGIN + '/' });
    if (now?.setting !== 'allow') await popups.set({ primaryPattern: OCEAN_ORIGIN + '/*', setting: 'allow' });
  } catch (error) { console.warn('[AutoPilot OLP pop-ups]', String(error?.message || error)); }
}
async function oceanAuthorized(sender) {
  const current = command?.enabled ? command.oceanTG : null;
  if (!current) { oceanSession = null; oceanTab = null; oceanPlayerTab = null; releaseAwakeTab('ocean'); releaseAwakeTab('oceanPlayer'); return null; }
  if (oceanSession !== current.session) { oceanSession = current.session; oceanTab = null; oceanPlayerTab = null; }
  const tab = sender.tab;
  if (!tab) return null;
  let url; try { url = new URL(sender.url); } catch { return null; }
  if (url.origin !== OCEAN_ORIGIN) return null;
  // Once bound, the run follows its own tab, in front or in the background (owner request, 3 December 2026),
  // and the chapter window that tab opens.
  if (oceanTab !== null) {
    if (tab.id === oceanTab || tab.id === oceanPlayerTab) return current;
    if (tab.openerTabId === oceanTab) { oceanPlayerTab = tab.id; keepTabAwake('oceanPlayer', tab.id, 'oceanWake'); return current; }
    return null;
  }
  // The run binds the tab that is selected, with Chrome in front, when it starts.
  if (tab.id !== await activeTabId()) return null;
  const focused = await chrome.windows.getLastFocused();
  if (!focused.focused) return null;
  oceanTab = tab.id;
  keepTabAwake('ocean', tab.id, 'oceanWake');
  await oceanAllowPopups();
  return current;
}
chrome.runtime.onMessage.addListener((message, sender, respond) => {
  if (!['oceanHello', 'oceanReading', 'oceanAction'].includes(message.type)) return false;
  (async () => {
    const current = await oceanAuthorized(sender); if (!current) return null;
    if (message.type === 'oceanHello') return { session: current.session };
    if (message.session !== current.session) return null;
    if (message.type === 'oceanAction') {
      const action = current.action;
      if (action && action.request === message.request && action.document === message.document) {
        await fetch(`${BASE}/event`, { method:'POST', headers:{'Content-Type':'text/plain'}, body:JSON.stringify(withBrowser({ type:'oceanAction', session:current.session, request:message.request, success:message.success===true })) });
      }
      return null;
    }
    const reading = message.reading;
    if (!reading || reading.document !== message.document) return null;
    const encoded = JSON.stringify(withBrowser(reading)); if (encoded.length > 16000) return null;
    await fetch(`${BASE}/event`, { method:'POST', headers:{'Content-Type':'text/plain'}, body:encoded });
    const fresh = await oceanAuthorized(sender);
    return fresh?.session === current.session ? { session:fresh.session, action:fresh.action } : null;
  })().then(respond, () => respond(null));
  return true;
});
