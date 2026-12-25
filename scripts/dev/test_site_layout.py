"""The site's header as a browser lays it out, in the ten languages: on the phone the menu is under the name; on a wide screen the name fills the two rows.

Each page is opened in a frame of the screen's size inside one run of a headless Chrome, which says where the pieces of the header ended up. The pages
come from a server of this test on 127.0.0.1, and Chrome may reach no other address. With no Chrome the test is skipped, except on the CI, where it fails.
"""
import functools
import http.server
import json
import os
import re
import shutil
import subprocess
import tempfile
import threading
import unittest
from html import unescape
from pathlib import Path

DOCS = Path(__file__).resolve().parents[2] / "docs"
LANGS = ("de", "en", "es", "fr", "hi", "id", "it", "ko", "pt", "th")
PHONES = ((360, 800), (412, 915), (600, 900), (800, 360), (932, 430))
NOT_YET_WIDE = (1200, 800)
WIDE = ((1240, 800), (1440, 900))
CHROME = os.environ.get("CHROME") or next(filter(None, map(shutil.which, ("google-chrome", "chromium", "chromium-browser"))), None)

PROBE = """<!doctype html><meta charset="utf-8"><body><pre id="out"></pre><script>
var sizes=%s,langs=%s,frames=[];
langs.forEach(function(l){sizes.forEach(function(s){var f=document.createElement('iframe');f.width=s[0];f.height=s[1];f.style.border='0';
f.src='/'+l+'/index.html';document.body.appendChild(f);frames.push({l:l,s:s,f:f});});});
function box(d,q){var e=d.querySelector(q),r=e.getBoundingClientRect();return {left:r.left,right:r.right,top:r.top,bottom:r.bottom,font:parseFloat(getComputedStyle(e).fontSize)};}
window.addEventListener('load',function(){Promise.all(frames.map(function(p){return p.f.contentDocument.fonts.ready;})).then(function(){
document.getElementById('out').textContent=JSON.stringify(frames.map(function(p){var d=p.f.contentDocument;
return {lang:p.l,size:p.s,bar:box(d,'.bar'),brand:box(d,'.brand'),mark:box(d,'.brand img'),nav:box(d,'nav.main'),tools:box(d,'.tools')};}));});});
</script>"""


class Handler(http.server.SimpleHTTPRequestHandler):
    def log_message(self, format, *args):
        pass

    def do_GET(self):
        if self.path != "/probe.html":
            return super().do_GET()
        body = (PROBE % (json.dumps(PHONES + (NOT_YET_WIDE,) + WIDE), json.dumps(LANGS))).encode()
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)
        return None


def measure():
    server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), functools.partial(Handler, directory=str(DOCS)))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        with tempfile.TemporaryDirectory() as profile:
            done = subprocess.run(
                [CHROME, "--headless=new", "--no-sandbox", "--disable-gpu", "--hide-scrollbars", "--no-first-run", "--disable-background-networking",
                 "--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1", f"--user-data-dir={profile}", "--window-size=1600,1000",
                 "--virtual-time-budget=30000", "--dump-dom", f"http://127.0.0.1:{server.server_address[1]}/probe.html"],
                capture_output=True, text=True, encoding="utf-8", timeout=180, check=True, stdin=subprocess.DEVNULL,
            )
    finally:
        server.shutdown()
        server.server_close()
    found = re.search(r'<pre id="out">(.*?)</pre>', done.stdout, re.S)
    if not found or not found.group(1):
        raise AssertionError(f"the browser measured nothing:\n{done.stdout[-2000:]}\n{done.stderr[-2000:]}")
    return json.loads(unescape(found.group(1)))


@unittest.skipUnless(CHROME or os.environ.get("CI"), "no Chrome on this machine")
class SiteHeaderLayout(unittest.TestCase):
    seen: list

    @classmethod
    def setUpClass(cls):
        cls.seen = measure()

    def at(self, sizes):
        pages = [p for p in self.seen if tuple(p["size"]) in sizes]
        self.assertEqual(len(sizes) * len(LANGS), len(pages))
        return pages

    def test_on_the_phone_the_menu_is_under_the_name(self):
        for p in self.at(PHONES):
            with self.subTest(lang=p["lang"], size=p["size"]):
                self.assertGreaterEqual(p["nav"]["top"], p["brand"]["bottom"] - 1, "the menu went up beside the name")
                self.assertGreaterEqual(p["nav"]["right"] - p["nav"]["left"], (p["bar"]["right"] - p["bar"]["left"]) * 0.9, "a row of its own")

    def test_on_a_wide_screen_the_name_fills_the_two_rows(self):
        for p in self.at(WIDE):
            with self.subTest(lang=p["lang"], size=p["size"]):
                brand, nav, tools = p["brand"], p["nav"], p["tools"]
                self.assertEqual(52, brand["font"], "the size of the name")
                self.assertAlmostEqual(84, p["mark"]["right"] - p["mark"]["left"], delta=1, msg="the size of the logo")
                self.assertGreaterEqual(nav["left"], brand["right"] - 1, "the menu is beside the name, not under it")
                self.assertGreaterEqual(tools["left"], brand["right"] - 1)
                self.assertGreaterEqual(tools["top"], nav["bottom"] - 1, "two rows beside the name: the menu, then the tools")
                middle = (brand["top"] + brand["bottom"]) / 2
                self.assertAlmostEqual((nav["top"] + tools["bottom"]) / 2, middle, delta=8, msg="the name is centred on the two rows")

    def test_the_big_name_waits_for_the_width_where_the_bar_takes_it(self):
        for p in self.at((NOT_YET_WIDE,)):
            with self.subTest(lang=p["lang"]):
                self.assertLess(p["brand"]["font"], 52)


if __name__ == "__main__":
    unittest.main()
