(() => {
  if (window !== top || window.__tvtubePlayerState) return;
  window.__tvtubePlayerState = true;

  const onWatchRoute = () => [location.pathname, location.hash.slice(1)].some(
    path => /(?:^|\/)(?:watch|shorts|live_stream)(?:[/?&]|$)/i.test(path)
  );
  let active, showTimer, safetyTimer, progressTimer;
  let visible = false;

  function hide() {
    clearTimeout(showTimer);
    clearTimeout(safetyTimer);
    clearInterval(progressTimer);
    active = null;
    if (visible) TVTubeBridge.setLoading(false);
    visible = false;
  }

  function loading(video) {
    if (active === video || document.hidden || !onWatchRoute()) return;
    hide();
    active = video;
    showTimer = setTimeout(() => {
      if (!video.isConnected || document.hidden || !onWatchRoute()) return hide();
      TVTubeBridge.setLoading(true);
      visible = true;
    }, 250);
    safetyTimer = setTimeout(hide, 20000);

    let previous = video.currentTime;
    let advancedSince = performance.now();
    progressTimer = setInterval(() => {
      if (!video.isConnected || !onWatchRoute()) return hide();
      const now = performance.now();
      const current = video.currentTime;
      if (video.paused || video.seeking || current <= previous) advancedSince = now;
      else if (now - advancedSince >= 300) hide();
      previous = current;
    }, 100);
  }

  for (const type of ['loadstart', 'waiting', 'seeking', 'stalled']) {
    document.addEventListener(type, event => {
      if (event.target instanceof HTMLVideoElement) loading(event.target);
    }, true);
  }
  for (const type of ['playing', 'canplay', 'pause', 'ended', 'error', 'emptied']) {
    document.addEventListener(type, event => {
      if (event.target === active && (type !== 'canplay' || !active.paused)) hide();
    }, true);
  }
  for (const type of ['hashchange', 'popstate']) {
    window.addEventListener(type, () => { if (!onWatchRoute()) hide(); });
  }
  document.addEventListener('visibilitychange', () => { if (document.hidden) hide(); });
  window.addEventListener('pagehide', hide);
})();
