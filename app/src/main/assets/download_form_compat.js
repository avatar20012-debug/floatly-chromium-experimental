(function (window, document) {
  'use strict';

  // WebView clients may evaluate this asset repeatedly from onPageFinished.
  var installKey = '__downloadFormCompatInstalled';
  if (window[installKey]) return;
  window[installKey] = true;
  var userActivation = false;

  function rememberUserActivation(event) {
    if (!event.isTrusted) return;
    userActivation = true;
    window.setTimeout(function () { userActivation = false; }, 0);
  }
  document.addEventListener('click', rememberUserActivation, true);
  document.addEventListener('keydown', rememberUserActivation, true);

  function isDownloadForm(form) {
    if (!form || !form.getAttribute) return false;
    var action = form.getAttribute('action') || form.action || '';
    var id = form.getAttribute('id') || form.id || '';
    var name = form.getAttribute('name') || form.name || '';
    return /download/i.test(String(action) + ' ' + String(id) + ' ' + String(name));
  }

  function hasDeclaredTarget(form) {
    return form.hasAttribute ? form.hasAttribute('target') : form.getAttribute('target') !== null;
  }

  function submitInPopup(form, nativeSubmit) {
    if (!userActivation || !isDownloadForm(form) || hasDeclaredTarget(form)) {
      return nativeSubmit.call(form);
    }

    // A target set immediately before native submit is captured by the browser;
    // restore it synchronously so page state is not permanently altered.
    form.setAttribute('target', '_blank');
    try {
      return nativeSubmit.call(form);
    } finally {
      form.removeAttribute('target');
    }
  }

  // An actual submit event is dispatched by user activation/requestSubmit.
  // Leave default form submission untouched; only select its browsing context.
  document.addEventListener('submit', function (event) {
    var form = event.target;
    if (!userActivation || !isDownloadForm(form) || hasDeclaredTarget(form)) return;
    form.setAttribute('target', '_blank');
    window.setTimeout(function () {
      if (form.getAttribute('target') === '_blank') form.removeAttribute('target');
    }, 0);
  }, true);

  // HTMLFormElement.submit() bypasses the submit event. Wrap it without changing
  // method, action, fields, propagation, or any unrelated form submission.
  if (window.HTMLFormElement && window.HTMLFormElement.prototype) {
    var prototype = window.HTMLFormElement.prototype;
    var originalSubmit = prototype.submit;
    if (typeof originalSubmit === 'function' && !originalSubmit.__downloadCompatWrapped) {
      var wrappedSubmit = function () {
        return submitInPopup(this, originalSubmit);
      };
      wrappedSubmit.__downloadCompatWrapped = true;
      prototype.submit = wrappedSubmit;
    }
  }

  // dzapk's # link uses inline onclick to submit the download form. Suppress
  // only the anchor's default fragment navigation (which jumps the page); do
  // not stop propagation or cancel its inline onclick handler.
  document.addEventListener('click', function (event) {
    var node = event.target;
    while (node && node !== document) {
      if (String(node.tagName || '').toLowerCase() === 'a' &&
          (node.getAttribute('href') || '') === '#' &&
          /getElementById\s*\([^)]*download[^)]*\)\s*\.\s*submit\s*\(/i.test(node.getAttribute('onclick') || '')) {
        var match = (node.getAttribute('onclick') || '').match(/getElementById\s*\(\s*['"]([^'"]+)['"]/i);
        var form = match && document.getElementById(match[1]);
        if (isDownloadForm(form) && event.preventDefault) event.preventDefault();
        return;
      }
      node = node.parentNode;
    }
  }, false);
})(window, document);
