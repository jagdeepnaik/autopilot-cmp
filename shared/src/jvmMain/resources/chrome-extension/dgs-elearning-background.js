// Independent DGS channel. No account/session APIs; only visible e-book controls and media.
let dgsBinding = null;
const dgsMedia = new Map();
function dgsSource(value) {
  try { const u=new URL(value); return /(^|\.)youtube(?:-nocookie)?\.com$/.test(u.hostname) ? u.pathname.split('/').pop() : u.href; } catch { return null; }
}
async function dgsAuthorize(sender, readCourseList=false) {
  const current=command?.enabled ? command.dgs : null;
  if(!current) { dgsBinding=null; dgsMedia.clear(); releaseAwakeTab('dgs'); return null; }
  if(dgsBinding?.session!==current.session) { dgsBinding={session:current.session,tab:null,at:0,source:null}; dgsMedia.clear(); }
  if(!sender.tab) return null;
  // Once bound, the run follows its own tab, in front or in the background (owner request, 3 December 2026).
  if(dgsBinding.tab!==null) return dgsBinding.tab===sender.tab.id ? current : null;
  // The run binds the tab that is selected when it starts.
  if(sender.tab.id!==await activeTabId()) return null;
  const win=await chrome.windows.getLastFocused();
  if(!win.focused && !readCourseList) return null;
  return current;
}
chrome.runtime.onMessage.addListener((message,sender,respond)=>{
  if(!['dgsTick','dgsMedia','dgsClick','dgsPlainClicked'].includes(message.type)) return false;
  (async()=>{
    const url=new URL(sender.url);
    // Reading the course list must work while the app popup is in front. Actions still require focus.
    const readCourseList=message.type==='dgsTick' && (sender.frameId??0)===0 && url.origin==='https://dgsstcwlms.aduacademy.in' && ['/form/studenthome','/form/ebook'].includes(message.reading?.path || url.pathname);
    const current=await dgsAuthorize(sender,readCourseList); if(!current) return null;
    if(message.type==='dgsPlainClicked') {
      // A plain in-page click worked, so no Chrome input (and no "debugging this browser" bar) was needed.
      if((sender.frameId??0)!==0 || sender.tab.id!==dgsBinding.tab || message.session!==current.session || typeof message.request!=='string') return null;
      await fetch(`${BASE}/event`,{method:'POST',headers:{'Content-Type':'text/plain'},body:JSON.stringify(withBrowser({type:'dgsBrowserAction',session:current.session,request:message.request,success:true,problem:null,method:'plain'}))});
      return {accepted:true};
    }
    if(message.type==='dgsClick') {
      if((sender.frameId??0)!==0 || url.origin!=='https://dgsstcwlms.aduacademy.in' || sender.tab.id!==dgsBinding.tab || message.session!==current.session || !current.nativeClicks || message.request!==current.request || message.action!==current.action || message.page!==current.page || !['selectCourse','next','previous','first'].includes(message.action) || message.path!==(message.action==='selectCourse'?'/form/studenthome':'/form/ebook') || !Number.isInteger(message.x) || !Number.isInteger(message.y) || Math.abs(message.x)>100000 || Math.abs(message.y)>100000) return null;
      await fetch(`${BASE}/event`,{method:'POST',headers:{'Content-Type':'text/plain'},body:JSON.stringify(withBrowser({type:'dgsClick',session:current.session,request:message.request,action:message.action,page:message.page,x:message.x,y:message.y}))});
      return {accepted:true};
    }
    if(message.type==='dgsMedia') {
      if(!/(^|\.)youtube(?:-nocookie)?\.com$/.test(url.hostname) || !url.pathname.startsWith('/embed/') || Date.now()-dgsBinding.at>2500 || dgsBinding.tab!==sender.tab.id) return null;
      const source=dgsSource(sender.url);
      if(source!==dgsBinding.source) return null;
      dgsMedia.set(source,{state:message.state,speed:message.speed,at:Date.now()});
      return {session:current.session,play:current.action==='read',speed:current.playbackSpeed};
    }
    if((sender.frameId??0)!==0 || url.origin!=='https://dgsstcwlms.aduacademy.in') return null;
    const reading=message.reading;
    if(!reading || typeof reading.page!=='string' || reading.page.length>128 || typeof reading.title!=='string' || reading.title.length>240) return null;
    dgsBinding.tab=sender.tab.id; dgsBinding.at=Date.now(); dgsBinding.source=dgsSource(message.source);
    keepTabAwake('dgs',sender.tab.id,'dgsWake');
    const media=dgsMedia.get(dgsBinding.source);
    // State is reported by the actual media frame; never assume a timer means a video ended.
    if(dgsBinding.source) {
      reading.media=media && Date.now()-media.at<2500 ? media.state : 'waiting';
      reading.speed=media && Date.now()-media.at<2500 ? media.speed : null;
    }
    await fetch(`${BASE}/event`,{method:'POST',headers:{'Content-Type':'text/plain'},body:JSON.stringify(withBrowser({...reading,type:'dgsReading',session:current.session,focused:true}))});
    const fresh=await dgsAuthorize(sender);
    return fresh?.session===current.session ? {...fresh,media:reading.media} : null;
  })().then(respond,error=>{ console.warn("[AutoPilot DGS bridge]",String(error?.message || error)); respond(null); });
  return true;
});
