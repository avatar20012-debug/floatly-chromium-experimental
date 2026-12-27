#!/usr/bin/env python3
"""Source-level regression for same-tab links and explicit popup tabs."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
FLOATING_WINDOW = (ROOT / "main/java/com/pally/floatinginst/FloatingWindow.java").read_text()
LINK_ROUTER = (ROOT / "main/java/com/pally/floatinginst/LinkRouter.java").read_text()
PREFERENCES = (ROOT / "main/java/com/pally/floatinginst/AppPreferences.java").read_text()


def method_body(source: str, signature: str) -> str:
    start = source.index(signature)
    opening = source.index("{", start)
    depth = 0
    for index in range(opening, len(source)):
        if source[index] == "{":
            depth += 1
        elif source[index] == "}":
            depth -= 1
            if depth == 0:
                return source[opening + 1:index]
    raise AssertionError(f"Unclosed method body: {signature}")


navigation = method_body(FLOATING_WINDOW, "public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request)")
assert "addTab(" not in navigation, "normal URL navigation must not create another tab"
assert "openNewPageDestination" not in navigation, "GET clicks must not be rerouted into new tabs"
assert "return LinkRouter.handleUrl(context, view, url);" in navigation, "normal routing should remain active"

popup = method_body(FLOATING_WINDOW, "public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg)")
assert "addTab(\"\", null, selectNewTab, false)" in popup, "explicit popup requests must still create a tab"
assert "AppPreferences.switchToNewTab(context)" in popup, "foreground switching preference must remain active"
assert "targetTab.continueInBackground = !selectNewTab;" in popup, "new site tabs must remain in background by default"

assert "return prefs(context).getBoolean(\"open_links_inside\", true);" in PREFERENCES
assert "return !AppPreferences.openLinksInside(context) && openExternalBrowser(context, url, webView);" in LINK_ROUTER
print("navigation tabs regression: same-tab links preserved; explicit popups remain background/optional foreground")
