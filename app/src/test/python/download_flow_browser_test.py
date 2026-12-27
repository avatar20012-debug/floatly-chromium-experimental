#!/usr/bin/env python3
"""Browser regression test for the download-form popup compatibility shim."""
from __future__ import annotations

import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

from playwright.sync_api import sync_playwright


ASSET = __import__("pathlib").Path(__file__).resolve().parents[2] / "main" / "assets" / "download_form_compat.js"


class DownloadFlowHandler(BaseHTTPRequestHandler):
    posts: list[dict[str, list[str]]] = []

    def log_message(self, _format: str, *_args: object) -> None:
        pass

    def send_html(self, body: str, status: int = 200, headers: dict[str, str] | None = None) -> None:
        encoded = body.encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(encoded)))
        for name, value in (headers or {}).items():
            self.send_header(name, value)
        self.end_headers()
        self.wfile.write(encoded)

    def do_GET(self) -> None:
        path = urlparse(self.path)
        if path.path == "/":
            # A long document makes accidental href="#" navigation observable.
            self.send_html('''<!doctype html><meta charset="utf-8"><title>Download fixture</title>
<style>body{margin:0;font:16px sans-serif}#before{height:1100px}#top{height:90px;padding:20px}#spacer{height:1500px}</style>
<div id="before"></div><div id="top">Fixture <a id="download-link" href="#" onclick="document.getElementById('download-app').submit()">Download</a>
<form id="download-app" name="download-app" action="/generate-download-link" method="post">
<input type="hidden" name="csrf_token" value="csrf-dummy-123"><input type="hidden" name="item_id" value="fixture-42"></form>
</div><div id="spacer"></div><footer>Bottom</footer>''')
        elif path.path == "/intermediate":
            query = parse_qs(path.query)
            token = query.get("token", [""])[0]
            # The delayed redirect emulates the real intermediate page behavior.
            safe_token = token.replace("'", "")
            self.send_html(f'''<!doctype html><meta charset="utf-8"><title>Preparing file</title>
<script>setTimeout(function(){{location.replace('/file?token={safe_token}')}},180);</script>
Preparing download…''')
        elif path.path == "/file":
            query = parse_qs(path.query)
            token = query.get("token", [""])[0]
            self.send_response(200)
            self.send_header("Content-Type", "application/octet-stream")
            self.send_header("Content-Disposition", f'attachment; filename="download-{token}.bin"')
            self.send_header("Content-Length", "12")
            self.end_headers()
            self.wfile.write(b"fixture-file")
        else:
            self.send_error(404)

    def do_POST(self) -> None:
        if urlparse(self.path).path != "/generate-download-link":
            self.send_error(404)
            return
        length = int(self.headers.get("Content-Length", "0"))
        fields = parse_qs(self.rfile.read(length).decode("utf-8"), keep_blank_values=True)
        type(self).posts.append(fields)
        token = f"run{len(type(self).posts)}"
        self.send_response(302)
        self.send_header("Location", f"/intermediate?token={token}")
        self.send_header("Content-Length", "0")
        self.end_headers()


class DownloadFlowBrowserTest(unittest.TestCase):
    def test_two_clicks_post_once_and_download_in_distinct_popups(self) -> None:
        self.assertTrue(ASSET.is_file(), f"Compatibility asset not found: {ASSET}")
        DownloadFlowHandler.posts = []
        server = ThreadingHTTPServer(("127.0.0.1", 0), DownloadFlowHandler)
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        base = f"http://127.0.0.1:{server.server_port}"
        try:
            with sync_playwright() as p:
                browser = p.chromium.launch(executable_path="/usr/bin/chromium", headless=True,
                                           args=["--no-sandbox", "--disable-dev-shm-usage"])
                context = browser.new_context(accept_downloads=True)
                page = context.new_page()
                page.add_init_script(path=str(ASSET))
                page.goto(base + "/", wait_until="load")
                page.evaluate("window.scrollTo(0, 1100)")
                original_url = page.url
                original_scroll = page.evaluate("window.scrollY")
                original_title = page.title()
                popup_pages = []

                for expected_token in ("run1", "run2"):
                    with page.expect_popup(timeout=5000) as popup_info:
                        page.locator("#download-link").click()
                    popup = popup_info.value
                    with popup.expect_download(timeout=8000) as download_info:
                        # The intermediate response deliberately waits before redirecting.
                        popup.wait_for_timeout(250)
                    download = download_info.value
                    popup_pages.append(popup)
                    self.assertEqual(download.suggested_filename, f"download-{expected_token}.bin")
                    self.assertIn("/file?token=" + expected_token, download.url)
                    self.assertIn("/intermediate?token=" + expected_token, popup.url)
                    self.assertFalse(popup.is_closed())

                self.assertEqual(len(DownloadFlowHandler.posts), 2, "each click must issue exactly one POST")
                expected_fields = {"csrf_token": ["csrf-dummy-123"], "item_id": ["fixture-42"]}
                self.assertEqual(DownloadFlowHandler.posts, [expected_fields, expected_fields])
                self.assertEqual(page.url, original_url, "the source page must not navigate")
                self.assertEqual(page.evaluate("window.scrollY"), original_scroll, "source scroll position changed")
                self.assertEqual(page.title(), original_title)
                self.assertEqual(page.evaluate("document.getElementById('download-app').hasAttribute('target')"), False,
                                 "compatibility shim must not leave a target on the source form")
                self.assertEqual(len(context.pages), 3, "exactly one popup per click; no extra/original-page popup")
                self.assertEqual(sum(popup is page for popup in popup_pages), 0)
                for popup in popup_pages:
                    popup.close()
                context.close()
                browser.close()
        finally:
            server.shutdown()
            server.server_close()
            thread.join(timeout=2)


if __name__ == "__main__":
    unittest.main(verbosity=2)
