(function (window, document) {
  'use strict';
  if (window.__floatlyOverlayGuard) return;

  // A transparent background on an iframe is only a heuristic, not proof of its contents.
  // Keep the criteria deliberately narrow: very large, fixed, extreme stacking order,
  // and either an empty frame source or an explicitly ad-labelled frame.
  var guarded = new Map();
  var closed = new WeakSet();
  var scheduled = null;
  var stopped = false;
  var warningNode = null;
  var warningTimer = null;
  var pendingClick = null;
  var sensitive = /captcha|recaptcha|hcaptcha|turnstile|challenge|security|verif|login|sign.?in|auth|oauth|payment|checkout|billing|stripe|paypal|bank|consent|privacy|cookie|video|player/i;
  var adHint = /(^|[^a-z])(ads?|advert(?:isement|ising)?|sponsor|popunder|pop.?up.?ad|click.?under)([^a-z]|$)/i;

  function urlHints(value) {
    if (!value) return '';
    try {
      var url = new URL(value, document.baseURI);
      return [url.hostname, url.pathname, Array.from(url.searchParams.keys()).join(' ')].join(' ');
    } catch (_) {
      return String(value).split(/[?#]/, 1)[0];
    }
  }
  function metadata(el) {
    return [el.id, el.className, el.getAttribute('name'), el.getAttribute('title'),
      el.getAttribute('aria-label'), urlHints(el.getAttribute('src')), urlHints(el.getAttribute('href'))].join(' ');
  }
  function sensitiveElement(el) {
    var text = metadata(el);
    return sensitive.test(text) || /(^|[^a-z])maps?([^a-z]|$)/i.test(text);
  }
  function transparentBackground(style) {
    return style.backgroundColor === 'transparent' || style.backgroundColor === 'rgba(0, 0, 0, 0)';
  }
  function suspicious(el, minArea) {
    if (!el || el.nodeType !== 1 || !el.isConnected) return false;
    if (el.closest('[data-floatly-guard]') || sensitiveElement(el)) return false;
    var style = window.getComputedStyle(el), rect = el.getBoundingClientRect();
    if (style.display === 'none' || style.visibility !== 'visible') return false;
    var zIndex = Number.parseInt(style.zIndex, 10);
    if (style.position !== 'fixed' || !Number.isFinite(zIndex) || zIndex < 1000000) return false;
    var viewport = Math.max(1, window.innerWidth * window.innerHeight);
    if ((rect.width * rect.height) / viewport < (minArea || 0.65) || rect.width < 100 || rect.height < 100) return false;
    if (!transparentBackground(style)) return false;
    var tag = el.tagName.toLowerCase();
    var opacity = Number.parseFloat(style.opacity);
    if (tag === 'iframe') {
      var src = (el.getAttribute('src') || '').trim();
      if (el.getAttribute('srcdoc')) return false;
      return !src || src === 'about:blank' || (adHint.test(metadata(el)) && opacity <= 0.05);
    }
    if (tag !== 'a' && tag !== 'div') return false;
    if (opacity > 0.05 || (el.textContent || '').trim() || el.getAttribute('aria-label')) return false;
    if (el.querySelector('input, button, select, textarea, video, canvas, svg')) return false;
    return adHint.test(metadata(el)) || (tag === 'a' && el.getAttribute('target') === '_blank');
  }
  function guard(el) {
    if (guarded.has(el)) return;
    if (window.getComputedStyle(el).pointerEvents === 'none') return;
    guarded.set(el, { value: el.style.getPropertyValue('pointer-events'),
      priority: el.style.getPropertyPriority('pointer-events'), warned: false });
    el.style.setProperty('pointer-events', 'none', 'important');
  }
  function restore(el, state) {
    if (el.style.getPropertyValue('pointer-events') === 'none' &&
        el.style.getPropertyPriority('pointer-events') === 'important') {
      if (state.value) el.style.setProperty('pointer-events', state.value, state.priority);
      else el.style.removeProperty('pointer-events');
    }
  }
  function closeClearlyMarkedAds() {
    var ads = document.querySelectorAll('[data-ad-overlay], [data-ad-interstitial], [id*="ad-overlay"], [class*="ad-overlay"], [id*="ad-interstitial"], [class*="ad-interstitial"]');
    Array.prototype.forEach.call(ads, function (ad) {
      if (closed.has(ad) || sensitiveElement(ad)) return;
      var style = window.getComputedStyle(ad);
      if (style.display === 'none' || style.visibility !== 'visible' ||
          (style.position !== 'fixed' && style.position !== 'absolute')) return;
      var buttons = ad.querySelectorAll('button');
      for (var i = 0; i < buttons.length; i++) {
        var button = buttons[i];
        if (button.disabled || button.closest('form')) continue;
        var label = (button.getAttribute('aria-label') || button.getAttribute('title') || button.textContent || '').trim();
        if (/^(close ad|close advertisement|skip ad|skip advertisement|إغلاق الإعلان|اغلاق الاعلان|تخطي الإعلان|تخطي الاعلان)$/i.test(label)) {
          closed.add(ad); button.click(); break;
        }
      }
    });
  }
  function scan() {
    if (stopped) return;
    scheduled = null;
    var all = document.querySelectorAll('iframe, a, div');
    var candidates = new Set();
    var primaryFrames = [];
    Array.prototype.forEach.call(all, function (el) {
      if (suspicious(el)) {
        candidates.add(el);
        if (el.tagName.toLowerCase() === 'iframe') primaryFrames.push(el);
      }
    });
    // A second blank frame can sit immediately behind a full-window frame. Only
    // group partial frames when they share its parent, extreme z-index and overlap.
    Array.prototype.forEach.call(all, function (el) {
      if (el.tagName.toLowerCase() !== 'iframe' || candidates.has(el) || !suspicious(el, 0.2)) return;
      var rect = el.getBoundingClientRect(), z = window.getComputedStyle(el).zIndex;
      var paired = primaryFrames.some(function (primary) {
        if (primary.parentElement !== el.parentElement || window.getComputedStyle(primary).zIndex !== z) return false;
        var r = primary.getBoundingClientRect();
        return rect.left < r.right && rect.right > r.left && rect.top < r.bottom && rect.bottom > r.top;
      });
      if (paired) candidates.add(el);
    });
    guarded.forEach(function (state, el) {
      if (!candidates.has(el)) { restore(el, state); guarded.delete(el); }
    });
    candidates.forEach(function (el) { if (!guarded.has(el)) guard(el); });
    closeClearlyMarkedAds();
  }
  function scheduleScan() {
    if (stopped || scheduled !== null) return;
    scheduled = window.setTimeout(scan, 150);
  }
  function actionable(el) {
    if (!el || !el.closest) return false;
    var target = el.closest('a[href], button, [role="button"], input[type="submit"], input[type="button"]');
    if (!target || target.closest('[data-floatly-guard]')) return false;
    return !sensitiveElement(target);
  }
  function warn() {
    if (warningNode) warningNode.remove();
    warningNode = document.createElement('div');
    warningNode.setAttribute('data-floatly-guard', 'warning');
    warningNode.setAttribute('role', 'status');
    warningNode.textContent = window.__floatlyOverlayWarning || 'تنبيه';
    warningNode.style.cssText = 'position:fixed!important;left:50%!important;bottom:24px!important;transform:translateX(-50%)!important;z-index:2147483647!important;background:#222!important;color:#fff!important;padding:10px 22px!important;border-radius:20px!important;pointer-events:none!important;font:600 16px sans-serif!important;';
    (document.body || document.documentElement).appendChild(warningNode);
    if (warningTimer) window.clearTimeout(warningTimer);
    warningTimer = window.setTimeout(function () { if (warningNode) warningNode.remove(); warningNode = null; }, 1800);
  }
  function interceptsAt(el, state, x, y) {
    // Check the actual stacking order; a large frame behind a button is not an obstruction.
    if (el.style.getPropertyValue('pointer-events') !== 'none' ||
        el.style.getPropertyPriority('pointer-events') !== 'important') return false;
    restore(el, state);
    var hit = document.elementFromPoint(x, y);
    el.style.setProperty('pointer-events', 'none', 'important');
    return !!hit && (hit === el || el.contains(hit));
  }
  function onPointerDown(event) {
    if (!event.isTrusted) return;
    pendingClick = null;
    if (!actionable(event.target)) return;
    var found = false;
    guarded.forEach(function (state, el) {
      if (state.warned || !el.isConnected) return;
      var r = el.getBoundingClientRect();
      if (event.clientX >= r.left && event.clientX <= r.right &&
          event.clientY >= r.top && event.clientY <= r.bottom &&
          interceptsAt(el, state, event.clientX, event.clientY)) {
        state.warned = true;
        found = true;
      }
    });
    if (!found) return;
    pendingClick = { target: event.target, x: event.clientX, y: event.clientY, until: Date.now() + 800 };
    event.preventDefault(); event.stopImmediatePropagation();
    warn();
  }
  function onClick(event) {
    if (!event.isTrusted || !pendingClick) return;
    var pending = pendingClick;
    pendingClick = null;
    if (Date.now() > pending.until || event.detail === 0 || event.target !== pending.target ||
        Math.abs(event.clientX - pending.x) > 20 || Math.abs(event.clientY - pending.y) > 20) return;
    event.preventDefault(); event.stopImmediatePropagation();
  }
  document.addEventListener('pointerdown', onPointerDown, true);
  document.addEventListener('click', onClick, true);
  var observer = new MutationObserver(scheduleScan);
  observer.observe(document.documentElement, { childList: true, subtree: true });
  window.addEventListener('scroll', scheduleScan, true);
  window.addEventListener('resize', scheduleScan, true);
  var interval = window.setInterval(scan, 2000);
  window.__floatlyOverlayGuard = {
    stop: function () {
      stopped = true;
      observer.disconnect();
      window.clearInterval(interval);
      if (scheduled !== null) window.clearTimeout(scheduled);
      if (warningTimer) window.clearTimeout(warningTimer);
      document.removeEventListener('pointerdown', onPointerDown, true);
      document.removeEventListener('click', onClick, true);
      window.removeEventListener('scroll', scheduleScan, true);
      window.removeEventListener('resize', scheduleScan, true);
      if (warningNode) warningNode.remove();
      guarded.forEach(function (state, el) { restore(el, state); }); guarded.clear();
      delete window.__floatlyOverlayGuard;
    }
  };
  scan();
})(window, document);
