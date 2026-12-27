#!/usr/bin/env python3
"""Real Chromium regression tests for the optional transparent overlay guard."""
from pathlib import Path
from playwright.sync_api import sync_playwright

SOURCE = (Path(__file__).resolve().parents[2] / 'main' / 'assets' / 'overlay_guard.js').read_text()
HTML = '''<!doctype html><html><head><style>
body {margin:0} #download {position:absolute;left:80px;top:100px;display:block;width:160px;height:50px;background:green}
#safe {position:absolute;left:80px;top:200px;width:160px;height:50px}
</style></head><body><a href="#download" id="download">Download</a>
<button id="safe">Normal</button>
<script>window.events=[];for (let id of ['download','safe']) document.getElementById(id).addEventListener('click',e=>{e.preventDefault();events.push(id)});</script>
</body></html>'''


def add_guard(page):
    page.evaluate("window.__floatlyOverlayWarning='تنبيه'")
    page.add_script_tag(content=SOURCE)


def check(value, msg):
    if not value:
        raise AssertionError(msg)


with sync_playwright() as p:
    browser = p.chromium.launch(executable_path='/usr/bin/chromium', headless=True, args=['--no-sandbox'])
    page = browser.new_page(viewport={'width': 800, 'height': 600})
    page.route('https://example.com/**', lambda route: route.abort())

    # Baseline: absent setting/script leaves normal links alone.
    page.set_content(HTML)
    page.locator('#download').click()
    check(page.evaluate('events.join()') == 'download', 'default off must leave link behavior untouched')

    # Protection enabled without a suspected overlay preserves real links and downloads.
    page.set_content(HTML + '<a id="file" href="data:text/plain,hello" download="example.txt">file</a>')
    add_guard(page)
    page.locator('#download').click()
    check(page.evaluate('events.join()') == 'download', 'uncovered links must keep working')
    with page.expect_download() as download_info:
        page.locator('#file').click()
    check(download_info.value.suggested_filename == 'example.txt', 'real download must still be triggered')
    check(page.locator('[data-floatly-guard="warning"]').count() == 0, 'uncovered links must not warn')
    page.evaluate('window.__floatlyOverlayGuard.stop()')

    # Reproduce the observed fixed, full-window, blank overlay frame.
    page.set_content(HTML + '<iframe id="random-overlay" style="position:fixed;inset:0;width:100%;height:100%;z-index:2147483647;border:0;background:transparent"></iframe>')
    add_guard(page)
    check(page.locator('#random-overlay').evaluate("e=>getComputedStyle(e).pointerEvents") == 'none', 'large suspicious frame should be guarded')
    page.locator('#download').click()
    check(page.evaluate('events.length') == 0, 'first tap on guarded overlay must not activate real link')
    check(page.locator('[data-floatly-guard="warning"]').inner_text() == 'تنبيه', 'warning must be shown')
    page.locator('#download').click()
    check(page.evaluate('events.join()') == 'download', 'next real tap must preserve the native link handler')
    page.evaluate('window.__floatlyOverlayGuard.stop()')
    check(page.locator('#random-overlay').evaluate("e=>e.style.getPropertyValue('pointer-events')") == '', 'turning off must restore pointer events')

    # Two sibling overlays, one partial and one full-size, share a stacking order.
    page.set_content(HTML + '''<iframe id="partial" style="position:fixed;left:40px;top:40px;width:400px;height:400px;z-index:2147483647"></iframe>
        <iframe id="full" style="position:fixed;inset:0;width:100%;height:100%;z-index:2147483647"></iframe>''')
    add_guard(page)
    for selector in ('#partial', '#full'):
        check(page.locator(selector).evaluate("e=>getComputedStyle(e).pointerEvents") == 'none', selector + ' should be guarded')
    page.mouse.click(100, 115)
    check(page.evaluate('events.length') == 0, 'first click with stacked frames must be intercepted')
    check(page.locator('[data-floatly-guard="warning"]').inner_text() == 'تنبيه', 'stacked frames must produce one warning')
    page.mouse.click(100, 115)
    check(page.evaluate('events.join()') == 'download', 'second click must work through both frames')
    page.evaluate('window.__floatlyOverlayGuard.stop()')
    for selector in ('#partial', '#full'):
        check(page.locator(selector).evaluate("e=>e.style.getPropertyValue('pointer-events')") == '', selector + ' interaction must be restored')

    # Opaque version tokens must not be mistaken for sensitive words in URL values.
    page.set_content('''<a id="version" href="https://dzapk.com/download/yowindow-weather-unlimited-full-paid?version=OeZagXmAPv3EJ5n"
        style="position:absolute;left:120px;top:160px;width:220px;height:44px">Download v2.59.7</a>
        <iframe style="position:fixed;inset:0;width:100%;height:100%;z-index:2147483647"></iframe>''')
    page.evaluate("window.clicks=[];document.addEventListener('click',e=>{if(e.target.closest('#version')){clicks.push('version');e.preventDefault()}})")
    add_guard(page)
    page.mouse.click(160, 180)
    check(page.locator('[data-floatly-guard="warning"]').inner_text() == 'تنبيه', 'opaque version token containing map must not suppress warning')
    check(page.evaluate('clicks.length') == 0, 'first click on version link must be blocked')
    page.mouse.click(160, 180)
    check(page.evaluate("clicks.join()") == 'version', 'second click on version link must pass through')
    page.evaluate('window.__floatlyOverlayGuard.stop()')

    # True map links remain exempt from the warning and keep their page handler.
    page.set_content('''<a id="map" href="https://maps.google.com/maps?q=30,31"
        style="position:absolute;left:120px;top:160px;width:220px;height:44px">Open map</a>
        <iframe style="position:fixed;inset:0;width:100%;height:100%;z-index:2147483647"></iframe>''')
    page.evaluate("window.clicks=[];document.addEventListener('click',e=>{if(e.target.closest('#map')){clicks.push('map');e.preventDefault()}})")
    add_guard(page)
    page.mouse.click(160, 180)
    check(page.locator('[data-floatly-guard="warning"]').count() == 0, 'true map link must retain its exemption')
    check(page.evaluate("clicks.join()") == 'map', 'true map link handler must still receive its click')
    page.evaluate('window.__floatlyOverlayGuard.stop()')

    # A real download underneath an overlay is suppressed once, then succeeds.
    page.set_content('''<a id="file" href="data:text/plain,hello" download="actual.txt"
        style="position:absolute;left:80px;top:100px">Download file</a>
        <iframe style="position:fixed;inset:0;width:100%;height:100%;z-index:2147483647"></iframe>''')
    add_guard(page)
    downloads = []
    page.on('download', lambda d: downloads.append(d))
    page.mouse.click(100, 105)
    page.wait_for_timeout(200)
    check(not downloads, 'first intercepted click must not start a download')
    with page.expect_download() as download_info:
        page.mouse.click(100, 105)
    check(download_info.value.suggested_filename == 'actual.txt', 'next click should start the real download')
    page.evaluate('window.__floatlyOverlayGuard.stop()')

    # The blocked press opens no tab; the next press preserves a real target=_blank link.
    page.set_content('''<a id="next" href="about:blank#actual" target="_blank"
        style="position:absolute;left:80px;top:100px">Next page</a>
        <iframe style="position:fixed;inset:0;width:100%;height:100%;z-index:2147483647"></iframe>''')
    add_guard(page)
    popups = []
    page.on('popup', lambda popup: popups.append(popup))
    page.mouse.click(100, 105)
    page.wait_for_timeout(200)
    check(not popups, 'first intercepted click must not open any tab')
    with page.expect_popup() as popup_info:
        page.mouse.click(100, 105)
    popup_info.value.wait_for_load_state()
    check(popup_info.value.url == 'about:blank#actual', 'next click must open the real link')
    popup_info.value.close()
    page.evaluate('window.__floatlyOverlayGuard.stop()')

    # An unrelated keyboard action is not swallowed by a prior interrupted pointer gesture.
    page.set_content(HTML + '<iframe style="position:fixed;inset:0;width:100%;height:100%;z-index:2147483647"></iframe>')
    add_guard(page)
    page.locator('#safe').focus()
    page.mouse.move(100, 115)
    page.mouse.down()
    page.keyboard.press('Enter')
    check(page.evaluate('events.join()') == 'safe', 'keyboard activation must not be suppressed by another pointer gesture')
    page.mouse.up()
    page.evaluate('window.__floatlyOverlayGuard.stop()')

    # A high-z frame that sits behind a legitimate button does not block that button.
    page.set_content(HTML + '<iframe style="position:fixed;inset:0;width:100%;height:100%;z-index:1000000"></iframe>')
    page.locator('#download').evaluate("e=>e.style.zIndex='1000001'")
    add_guard(page)
    page.mouse.click(100, 115)
    check(page.evaluate('events.join()') == 'download', 'a frame behind the button must not cause a warning')
    check(page.locator('[data-floatly-guard="warning"]').count() == 0, 'a frame behind the button must not warn')
    page.evaluate('window.__floatlyOverlayGuard.stop()')

    # Preserve both an existing inline value and its priority on disable/re-enable.
    page.set_content(HTML + '<iframe id="overlay" style="position:fixed;inset:0;width:100%;height:100%;z-index:2147483647;pointer-events:auto!important"></iframe>')
    for _ in range(2):
        add_guard(page)
        check(page.locator('#overlay').evaluate("e=>getComputedStyle(e).pointerEvents") == 'none', 'overlay should be guarded after enable')
        page.evaluate('window.__floatlyOverlayGuard.stop()')
        check(page.locator('#overlay').evaluate("e=>e.style.getPropertyValue('pointer-events')") == 'auto', 'disable restores previous value')
        check(page.locator('#overlay').evaluate("e=>e.style.getPropertyPriority('pointer-events')") == 'important', 'disable restores previous priority')

    # Legitimate small, visible, security, and low-z frames are not modified.
    page.set_content(HTML + '''<iframe id="captcha" title="reCAPTCHA" style="position:fixed;inset:0;width:100%;height:100%;z-index:2147483647"></iframe>
<iframe id="payment" title="Payment checkout" style="position:fixed;inset:0;width:100%;height:100%;z-index:2147483647"></iframe>
<iframe id="small" style="position:fixed;left:0;top:0;width:200px;height:80px;z-index:2147483647"></iframe>
<iframe id="low" style="position:fixed;left:0;top:0;width:100%;height:100%;z-index:5"></iframe>
<iframe id="auto" style="position:fixed;left:0;top:0;width:100%;height:100%;z-index:auto"></iframe>
<iframe id="opaque" style="position:fixed;inset:0;width:100%;height:100%;z-index:2147483647;background:white"></iframe>
<iframe id="srcdoc" srcdoc="&lt;p&gt;Legitimate content&lt;/p&gt;" style="position:fixed;inset:0;width:100%;height:100%;z-index:2147483647"></iframe>
<iframe id="external" src="https://example.com/" style="position:fixed;inset:0;width:100%;height:100%;z-index:2147483647"></iframe>''')
    add_guard(page)
    for selector in ('#captcha','#payment','#small','#low','#auto','#opaque','#srcdoc','#external'):
        check(page.locator(selector).evaluate("e=>e.style.getPropertyValue('pointer-events')") != 'none', selector + ' should not be changed')
    page.evaluate('window.__floatlyOverlayGuard.stop()')

    # Dynamically inserted fully transparent unlabelled _blank overlay.
    page.set_content(HTML)
    add_guard(page)
    page.evaluate('''() => {let a=document.createElement('a');a.id='dynamic';a.href='https://example.com/';a.target='_blank';a.style.cssText='position:fixed;inset:0;z-index:2147483647;opacity:0';document.body.appendChild(a)}''')
    page.wait_for_timeout(400)
    check(page.locator('#dynamic').evaluate("e=>getComputedStyle(e).pointerEvents") == 'none', 'dynamic deceptive link should be guarded')
    page.locator('#safe').click()
    check(page.evaluate('events.length') == 0, 'first click on suspected layer must not open its link or activate button')
    page.locator('#safe').click()
    check(page.evaluate('events.join()') == 'safe', 'later real click must work')
    page.evaluate('window.__floatlyOverlayGuard.stop()')

    # Automatic close only for clearly identified ad controls; do not touch consent.
    page.set_content(HTML + '''<div data-ad-overlay style="position:fixed;inset:0;z-index:100"><button aria-label="Close ad" onclick="window.adClosed=true">x</button></div>
<div data-ad-overlay id="cookie-consent" style="position:fixed;inset:0"><button aria-label="Close ad" onclick="window.consentClosed=true">x</button></div>''')
    add_guard(page)
    check(page.evaluate('window.adClosed === true'), 'clear ad close control should be clicked')
    check(page.evaluate('window.consentClosed !== true'), 'consent controls must be left alone')

    browser.close()
print('overlay_guard Chromium regression: all scenarios passed')
