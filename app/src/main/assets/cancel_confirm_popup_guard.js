(function () {
    'use strict';
    if (window.__floatlyCancelConfirmPopupGuard) {
        window.__floatlyCancelConfirmPopupGuard.start();
        return;
    }

    var enabled = true;
    var blockUntil = 0;
    var originalOpen = window.open;

    function isContinuationPrompt() {
        var text = document.body ? (document.body.innerText || '') : '';
        var normalized = text.toLowerCase();
        var arabic = normalized.indexOf('التأكيد') !== -1 &&
            (normalized.indexOf('المتابعة') !== -1 || normalized.indexOf('متابعة') !== -1 || normalized.indexOf('الاستمرار') !== -1);
        var english = normalized.indexOf('confirm') !== -1 &&
            (normalized.indexOf('continue') !== -1 || normalized.indexOf('proceed') !== -1);
        return arabic || english;
    }

    function isCancelControl(control) {
        var labels = [control.getAttribute('aria-label'), control.getAttribute('value'),
            control.innerText, control.textContent, control.getAttribute('title')];
        var pattern = /^(cancel|cancel download|no|decline|إلغاء|الغاء|يلغي|يلغى|لا)$/;
        return labels.some(function (value) {
            return value && pattern.test(value.trim().replace(/\s+/g, ' ').toLowerCase());
        });
    }

    function onClick(event) {
        if (!enabled || !isContinuationPrompt()) return;
        var target = event.target;
        var control = target && target.closest
            ? target.closest('button,[role="button"],a,input[type="button"],input[type="submit"]')
            : null;
        if (!control || !isCancelControl(control)) return;

        blockUntil = Date.now() + 2500;
        // Stop only the default new-tab navigation; keep the site's cancel click handlers intact.
        if (control.tagName === 'A' && control.target && control.target.toLowerCase() === '_blank') {
            event.preventDefault();
        }
    }

    function guardedOpen() {
        if (enabled && Date.now() <= blockUntil) return null;
        return originalOpen ? originalOpen.apply(window, arguments) : null;
    }

    function start() {
        enabled = true;
        document.addEventListener('click', onClick, true);
    }

    function stop() {
        enabled = false;
        blockUntil = 0;
        document.removeEventListener('click', onClick, true);
        if (window.open === guardedOpen) window.open = originalOpen;
        try { delete window.__floatlyCancelConfirmPopupGuard; } catch (ignored) { }
    }

    window.open = guardedOpen;
    window.__floatlyCancelConfirmPopupGuard = { start: start, stop: stop };
    start();
})();
