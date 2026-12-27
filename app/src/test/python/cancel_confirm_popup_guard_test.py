#!/usr/bin/env python3
"""Local Chromium regression for the optional cancel-confirm popup guard."""
from pathlib import Path
from playwright.sync_api import sync_playwright

ASSET = Path(__file__).resolve().parents[2] / "main" / "assets" / "cancel_confirm_popup_guard.js"
HTML = '''<!doctype html><meta charset="utf-8"><body>
<div id="prompt" role="dialog">يرجى التأكيد للمتابعة
  <button id="cancel" onclick="window.adAttempts++;window.open('about:blank#advertisement','_blank')">يلغي</button>
  <button id="yes">نعم</button>
</div>
<a id="normal" href="about:blank#normal" target="_blank">Normal link</a>
<script>window.adAttempts=0;</script></body>'''

with sync_playwright() as p:
    browser = p.chromium.launch(executable_path="/usr/bin/chromium", headless=True,
                                args=["--no-sandbox", "--disable-dev-shm-usage"])
    context = browser.new_context()
    page = context.new_page()
    page.set_content(HTML)
    page.add_script_tag(path=str(ASSET))
    popups = []
    page.on("popup", lambda popup: popups.append(popup))

    # Cancel invokes the page handler, but its advertisement popup is suppressed.
    page.locator("#cancel").click()
    page.wait_for_timeout(100)
    assert page.evaluate("window.adAttempts") == 1, "cancel handler must still run"
    assert len(popups) == 0, "popup immediately after cancel must be blocked"

    # A second cancel-triggered popup in the same short interval is also blocked.
    page.locator("#cancel").click()
    assert page.evaluate("window.adAttempts") == 2, "repeated cancellation must still run"
    assert len(popups) == 0, "repeated advertisement popups must be blocked"

    # Unrelated links remain untouched; after timeout, ordinary popups work again.
    with page.expect_popup(timeout=3000) as normal_popup:
        page.locator("#normal").click()
    assert normal_popup.value.url == "about:blank#normal", "normal target=_blank link must work"
    normal_popup.value.close()
    page.evaluate("window.__floatlyCancelConfirmPopupGuard.stop()")
    context.close()
    browser.close()

print("cancel-confirm popup guard Chromium regression: all scenarios passed")
