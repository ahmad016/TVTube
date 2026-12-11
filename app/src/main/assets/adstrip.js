// TVTube ad script v2
(() => {
  'use strict';
  if (window !== top || location.origin !== 'https://www.youtube.com' || window.__tvTubeInstalled) return;
  window.__tvTubeInstalled = true;
  const debug = false; // Enabled by the Android debug build.
  const log = message => { if (debug) console.log('[adstrip] ' + message); };
  const parse = JSON.parse;
  const exact = new Set(['adPlacements', 'adSlots', 'playerAds', 'adBreakHeartbeatParams']);
  const renderer = key => /AdRenderer$|adSlot|promoted/i.test(key) && !exact.has(key);
  const hints = /adPlacements|adSlots?|playerAds|adBreakHeartbeatParams|AdRenderer"|promoted/i;

  // Remove an entire ad tile from a list, preserving its non-ad siblings.
  function prune(root) {
    const pending = [root], seen = new WeakSet();
    while (pending.length) {
      const item = pending.pop();
      if (!item || typeof item !== 'object' || seen.has(item)) continue;
      seen.add(item);
      if (Array.isArray(item)) {
        for (let i = item.length - 1; i >= 0; --i) {
          const child = item[i];
          const ad = child && typeof child === 'object' && Object.keys(child).find(renderer);
          if (ad) { item.splice(i, 1); log('removed list item ' + ad); }
          else pending.push(child);
        }
      } else {
        for (const key of Object.keys(item)) {
          if (exact.has(key) || renderer(key)) { delete item[key]; log('removed ' + key); }
          else pending.push(item[key]);
        }
      }
    }
    return root;
  }
  JSON.parse = function (raw, reviver) {
    // Prune JSON data before a caller's reviver can replace it with custom objects.
    if (typeof raw !== 'string' || !hints.test(raw)) return parse(raw, reviver);
    const value = prune(parse(raw));
    return typeof reviver === 'function' ? parse(JSON.stringify(value), reviver) : value;
  };
  const endpoint = url => {
    if (!url) return false;
    const u = new URL(url, location.href);
    return u.origin === location.origin && /^\/youtubei\/v\d+\/(player|browse|next)\/?$/.test(u.pathname);
  };
  function cleanText(raw) {
    if (!hints.test(raw)) return raw;
    const prefix = raw.match(/^\)\]\}'[^\n]*\n/)?.[0] || '';
    try { return prefix + JSON.stringify(prune(parse(raw.slice(prefix.length)))); }
    catch { return raw; } // Preserve incomplete or non-JSON responses.
  }

  // Intercept fetch body readers so clones retain their native URL, status and headers.
  for (const method of ['json', 'text']) {
    const read = Response.prototype[method];
    Response.prototype[method] = function (...args) {
      const body = read.apply(this, args);
      return endpoint(this.url) ? body.then(method === 'json' ? prune : cleanText) : body;
    };
  }
  for (const name of ['response', 'responseText']) {
    const proto = XMLHttpRequest.prototype;
    const descriptor = Object.getOwnPropertyDescriptor(proto, name);
    Object.defineProperty(proto, name, { ...descriptor, get() {
      const body = descriptor.get.call(this);
      if (this.readyState !== 4 || !endpoint(this.responseURL)) return body;
      if (typeof body === 'string') return cleanText(body);
      return this.responseType === 'json' ? prune(body) : body;
    } });
  }

  let initial = prune(window.ytInitialPlayerResponse);
  if (Object.getOwnPropertyDescriptor(window, 'ytInitialPlayerResponse')?.configurable !== false) {
    Object.defineProperty(window, 'ytInitialPlayerResponse', {
      configurable: true, enumerable: true, get: () => initial, set: value => { initial = prune(value); }
    });
  }
  let scheduled = false;
  function skip() {
    scheduled = false;
    const buttons = document.querySelectorAll('.ytp-ad-skip-button, .ytp-skip-ad-button, [class*="skip-ad-button"], [aria-label^="Skip ad" i]');
    for (const button of buttons) {
      if (button.getClientRects().length && !button.disabled && getComputedStyle(button).visibility === 'visible') {
        log('pressed skip'); button.click(); break;
      }
    }
  }
  new MutationObserver(() => {
    if (!scheduled) { scheduled = true; setTimeout(skip, 200); }
  }).observe(document, { childList: true, subtree: true });
  setInterval(skip, 1200);
  log('installed');
})();
