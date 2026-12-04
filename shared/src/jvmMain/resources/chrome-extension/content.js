// Shared scroll-and-click support in each frame. Reports scroll position, plays encountered videos,
// and clicks requested button text once. Disabled controls are skipped. Videos are never seeked.
// Sagar Mein Yog automation uses its own separate script and action channel.
(() => {
  if (window.__autoPilotHelper) return;
  window.__autoPilotHelper = true;

  const ACTIVE_TICK_MILLIS = 700;
  const IDLE_TICK_MILLIS = 2000;
  const MAX_LABEL_LENGTH = 40;
  const BOTTOM_TOLERANCE_PIXELS = 2;
  const MAX_HASHED_CHARACTERS = 200000;
  const VIDEO_END_TOLERANCE_SECONDS = 0.5;
  // Some pages report more content than they let you scroll to, so no movement counts as the end.
  const CANNOT_SCROLL_MILLIS = 3000;
  const MAX_SCROLL_DRIFT_PIXELS = 50;
  // A page that never finishes loading, such as one with a stuck iframe, mustn't hold a run forever.
  const MAX_LOAD_WAIT_MILLIS = 15000;
  // Older course pages often use links without an href, or plain elements with an onclick handler.
  const CLICKABLE = 'button, a, summary, [onclick], [role="button"], [role="link"], input[type="button"], input[type="submit"]';

  // Many players show a picture and a button, and only create the video once it's pressed.
  const PLAY_CONTROL_CANDIDATES = `${CLICKABLE}, [class*="play" i], [id*="play" i], [aria-label*="play" i], [title*="play" i]`;
  const PLAY_CONTROL = /(^|[\s_-])play([\s_-]|$)|play[-_]?(button|btn|icon|overlay)/i;
  const NOT_PLAY_CONTROL = /pause|playlist|\b(stop|next|prev|previous|again|all)\b/i;
  const MIN_PLAY_CONTROL_PIXELS = 16;
  const PLAY_CONTROL_WAIT_MILLIS = 8000;

  let settings = { enabled: false };
  let scroller = null;
  let lastFrameTime = null;
  let carry = 0;
  let scrollTarget = 0;
  let lastScrollTop = 0;
  let lastMovedAt = 0;
  let cannotScroll = false;
  const startedAt = Date.now();
  const watchedVideos = new WeakSet();
  const videosInView = new WeakSet();
  const videosReached = new WeakSet();
  const videosStarted = new WeakSet();
  const videosFinished = new WeakSet();
  const videosRefused = new WeakSet();
  const pressedPlayControls = new WeakSet();
  let playControlPressedAt = 0;
  const videoViewObserver = new IntersectionObserver((entries) => {
    for (const entry of entries) {
      if (!entry.isIntersecting) {
        videosInView.delete(entry.target);
        continue;
      }
      videosInView.add(entry.target);
      // Remembered, so a fast scroll past a video still stops for it.
      if (isWatchingVideos()) videosReached.add(entry.target);
    }
  }, { threshold: 0.25 });

  function allRoots() {
    const roots = [document];
    for (let i = 0; i < roots.length; i++) {
      for (const element of roots[i].querySelectorAll("*")) {
        if (element.shadowRoot) roots.push(element.shadowRoot);
      }
    }
    return roots;
  }

  function isUsable(element) {
    if (element.disabled || element.getAttribute("aria-disabled") === "true") return false;
    const box = element.getBoundingClientRect();
    if (box.width <= 0 || box.height <= 0) return false;
    const style = getComputedStyle(element);
    return style.visibility !== "hidden" && style.display !== "none" && style.pointerEvents !== "none";
  }

  function labelOf(element) {
    const label = element.getAttribute("aria-label") || element.innerText || element.value || element.title || "";
    return label.replace(/\s+/g, " ").trim();
  }

  function wordRank(label, words) {
    const text = label.toLowerCase();
    for (let i = 0; i < words.length; i++) {
      const word = words[i].toLowerCase();
      if (text === word) return i * 2;
      const escaped = word.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
      if (new RegExp(`(^|\\W)${escaped}($|\\W)`).test(text)) return i * 2 + 1;
    }
    return null;
  }

  function findButton(words, roots) {
    let best = null;
    for (const root of roots) {
      for (const element of root.querySelectorAll(CLICKABLE)) {
        const label = labelOf(element);
        if (!label || label.length > MAX_LABEL_LENGTH || !isUsable(element)) continue;
        const rank = wordRank(label, words);
        if (rank !== null && (!best || rank < best.rank)) best = { element, label, rank };
      }
    }
    return best;
  }

  function findScroller() {
    let best = null;
    let bestArea = 0;
    const page = document.scrollingElement;
    if (page && page.scrollHeight > page.clientHeight + 1) {
      best = page;
      bestArea = page.clientWidth * page.clientHeight;
    }
    for (const element of document.querySelectorAll("*")) {
      if (element.scrollHeight <= element.clientHeight + 1 || element.clientHeight < 100) continue;
      const overflow = getComputedStyle(element).overflowY;
      if (overflow !== "auto" && overflow !== "scroll") continue;
      const area = element.clientWidth * element.clientHeight;
      if (area > bestArea) {
        best = element;
        bestArea = area;
      }
    }
    return { element: best, area: bestArea };
  }

  function hash(text) {
    let value = 0;
    const length = Math.min(text.length, MAX_HASHED_CHARACTERS);
    for (let i = 0; i < length; i++) value = (value * 31 + text.charCodeAt(i)) | 0;
    return value;
  }

  // A page still loading doesn't count as the bottom, and nothing to scroll does. Content is a set
  // of hashes, so the app can tell the page changed without receiving its address, text or images.
  function readPage() {
    const loaded = document.readyState === "complete" || Date.now() - startedAt >= MAX_LOAD_WAIT_MILLIS;
    const reachedEnd = !scroller || cannotScroll || scroller.scrollTop + scroller.clientHeight >= scroller.scrollHeight - BOTTOM_TOLERANCE_PIXELS;
    const text = document.body ? document.body.textContent : "";
    const images = [...document.images].map((image) => image.currentSrc).join();
    const height = document.documentElement.scrollHeight;
    return { scrollPosition: Math.round(scroller?.scrollTop || 0), mediaPosition: [...videosReached].map(v => Math.floor(v.currentTime || 0)).join(","), atBottom: loaded && reachedEnd, content: `${hash(location.href)}:${height}:${text.length}:${hash(text)}:${hash(images)}` };
  }

  function watchVideos(roots) {
    for (const root of roots) {
      for (const video of root.querySelectorAll("video")) {
        if (watchedVideos.has(video)) continue;
        watchedVideos.add(video);
        videoViewObserver.observe(video);
      }
    }
  }

  function isWatchingVideos() {
    return settings.enabled && settings.autoRun && settings.watchVideos;
  }

  // Looping or silent autoplaying videos are decoration, and a live stream never ends.
  function isWorthWatching(video) {
    // A course video the course script had to mute (Chrome refused sound) is still worth watching.
    if (video.loop || (video.muted && video.autoplay && !window.__courseAutomation?.mutedHere?.(video)) || video.duration === Infinity) return false;
    const box = video.getBoundingClientRect();
    if (box.width <= 0 || box.height <= 0) return false;
    const style = getComputedStyle(video);
    return style.visibility !== "hidden" && style.display !== "none";
  }

  function hasFinished(video) {
    if (video.ended || videosFinished.has(video)) return true;
    return Number.isFinite(video.duration) && video.duration > 0 && video.currentTime >= video.duration - VIDEO_END_TOLERANCE_SECONDS;
  }

  function startVideo(video) {
    videosStarted.add(video);
    video.scrollIntoView({ block: "center" });
    Promise.resolve(video.play()).catch((error) => {
      // Browsers can refuse to start sound by themselves. Nothing to play means nothing to wait for.
      if (error.name === "NotAllowedError") videosRefused.add(video);
      else if (error.name === "NotSupportedError") videosFinished.add(video);
    });
  }

  function isPlayControl(element) {
    const text = [element.getAttribute("aria-label"), element.getAttribute("title"), element.getAttribute("class"), element.id, labelOf(element)]
      .filter(Boolean).join(" ");
    return PLAY_CONTROL.test(text) && !NOT_PLAY_CONTROL.test(text);
  }

  function isOnScreen(element) {
    const box = element.getBoundingClientRect();
    return box.width >= MIN_PLAY_CONTROL_PIXELS && box.height >= MIN_PLAY_CONTROL_PIXELS
      && box.bottom > 0 && box.right > 0 && box.top < window.innerHeight && box.left < window.innerWidth;
  }

  // Each control is pressed once, so a video that has ended isn't started over.
  function pressPlayControl(roots) {
    for (const root of roots) {
      for (const element of root.querySelectorAll(PLAY_CONTROL_CANDIDATES)) {
        if (pressedPlayControls.has(element) || !isOnScreen(element) || !isUsable(element) || !isPlayControl(element)) continue;
        pressedPlayControls.add(element);
        playControlPressedAt = Date.now();
        element.scrollIntoView({ block: "center" });
        element.click();
        return true;
      }
    }
    return false;
  }

  // The first watched video's player state, for the app's run log: numbers and flags only, never its
  // address. Whole seconds, so it changes about once a second rather than on every frame.
  function videoDetail(roots) {
    if (!isWatchingVideos()) return null;
    for (const root of roots) {
      for (const video of root.querySelectorAll("video")) {
        if (!videosReached.has(video) || !isWorthWatching(video)) continue;
        return {
          paused: video.paused, ended: video.ended, currentTime: Math.floor(video.currentTime || 0),
          duration: Number.isFinite(video.duration) ? Math.round(video.duration) : null,
          readyState: video.readyState, networkState: video.networkState, errorCode: video.error ? video.error.code : null,
          muted: video.muted, buffering: !video.paused && !video.ended && video.readyState < 3,
        };
      }
    }
    return null;
  }

  // "playing", "needsPlay" or "none". Once started, a pause is left alone: it's the viewer's choice.
  function checkVideos(roots) {
    if (!isWatchingVideos()) return "none";
    let needsPlay = false;
    for (const root of roots) {
      for (const video of root.querySelectorAll("video")) {
        if (!isWorthWatching(video)) continue;
        if (videosInView.has(video)) videosReached.add(video);
        if (!videosReached.has(video)) continue;
        // Before the finished check, because players reuse one element for several clips.
        if (!video.paused && !video.ended) return "playing";
        if (hasFinished(video)) continue;
        if (!videosStarted.has(video)) {
          startVideo(video);
          return "playing";
        }
        needsPlay = true;
      }
    }
    if (needsPlay) return "needsPlay";
    // Holds the page while the player loads. A control that starts nothing doesn't hold it for long.
    if (Date.now() - playControlPressedAt < PLAY_CONTROL_WAIT_MILLIS) return "playing";
    return pressPlayControl(roots) ? "playing" : "none";
  }

  // A hidden tab gets no animation frames, so scrolling steps on a timer there, and on the worker's wake-ups
  // once Chrome slows that timer down (the run goes on in a background tab).
  const nextFrame = (step) => document.hidden ? setTimeout(() => step(performance.now()), 250) : requestAnimationFrame(step);
  let stepScheduled = false;
  function scheduleScroll() {
    if (stepScheduled) return;
    stepScheduled = true;
    nextFrame((time) => { stepScheduled = false; scrollStep(time); });
  }
  function scrollStep(time, schedule = true) {
    if (!settings.enabled || !settings.scrolling || !scroller) {
      lastFrameTime = null;
      carry = 0;
      cannotScroll = false;
      return;
    }
    if (lastFrameTime === null) {
      scrollTarget = scroller.scrollTop;
      lastScrollTop = scroller.scrollTop;
      lastMovedAt = time;
    } else {
      // Checked before moving, so a page that snaps back doesn't look like it moved.
      if (scroller.scrollTop !== lastScrollTop) {
        lastScrollTop = scroller.scrollTop;
        lastMovedAt = time;
        cannotScroll = false;
      } else if (time - lastMovedAt >= CANNOT_SCROLL_MILLIS) {
        cannotScroll = true;
      }
      carry += (settings.pixelsPerSecond * Math.min(1500, Math.max(0, time - lastFrameTime))) / 1000;
      const whole = Math.floor(carry);
      if (whole > 0) {
        // A running target, because a browser zoom can round away a small step every time, and
        // instant, because a page's smooth scrolling would restart on every step.
        if (Math.abs(scrollTarget - scroller.scrollTop) > MAX_SCROLL_DRIFT_PIXELS) scrollTarget = scroller.scrollTop;
        scrollTarget += whole;
        scroller.scrollTo({ top: scrollTarget, behavior: "instant" });
        carry -= whole;
      }
    }
    lastFrameTime = time;
    if (schedule) scheduleScroll();
  }

  let ticking = false;
  async function tick(reschedule = true) {
    if (ticking) { if (reschedule) setTimeout(tick, ACTIVE_TICK_MILLIS); return; }
    ticking = true;
    try { await tickOnce(); } finally { ticking = false; }
    if (reschedule && chrome.runtime?.id) setTimeout(tick, settings.enabled ? ACTIVE_TICK_MILLIS : IDLE_TICK_MILLIS);
  }

  async function tickOnce() {
    let area = 0;
    let reading = null;
    let video = "none";
    let detail = null;
    let textMatch = null;
    if (settings.enabled) {
      const roots = allRoots();
      watchVideos(roots);
      const scroll = findScroller();
      scroller = scroll.element;
      area = scroll.area;
      if (settings.autoRun) reading = readPage();
      video = checkVideos(roots);
      detail = videoDetail(roots);
      if (settings.clickText) textMatch = findButton([settings.clickText], roots);
    }
    let response;
    try {
      response = await chrome.runtime.sendMessage({ type: "tick", area, reading, video, videoDetail: detail, textRank: textMatch ? textMatch.rank : null });
    } catch {
      if (!chrome.runtime?.id) {
        return; // The extension was reloaded; the new copy takes over.
      }
    }
    const wasScrolling = settings.enabled && settings.scrolling;
    settings = response || { enabled: false };
    if (settings.enabled && settings.scrolling && !wasScrolling) scheduleScroll();
  }

  chrome.runtime.onMessage.addListener((message, sender, respond) => {
    if (message.type === "scrollWake") {
      // The worker's once-a-second wake-up while the run's tab is in the background.
      tick(false).then(() => {
        if (document.hidden && settings.enabled && settings.scrolling) { scrollStep(performance.now(), false); scheduleScroll(); }
      });
      return;
    }
    if (message.type === "clickText") {
      // Found again at the moment of clicking, so it's still there and still enabled.
      const match = findButton([message.text], allRoots());
      if (!match) {
        respond({ clicked: null });
        return;
      }
      match.element.scrollIntoView({ block: "center" });
      match.element.click();
      respond({ clicked: match.label });
      return;
    }
  });

  tick();
})();
