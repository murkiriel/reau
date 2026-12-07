"""Tests for docs/dev.html, docs/{pt,en,es}/dev.html and docs/assets/dev.js: the fixed address of the REau Dev (the test build), 07/12/2026.

GitHub has no fixed link for a pre-release whose tag changes with every build, so the site has a fixed address (docs/dev.html, which picks the
browser's language like the home page) and three pages in the layout of the site (docs/pt, en and es/dev.html) that ask GitHub's public API for
the latest releases, takes the first PRE-release `reau-dev-*` and sends the browser to its `REau-Dev*.apk`. The script runs here in Node (when it
is installed; the tests are skipped otherwise) against a fake page and a fake `fetch`: nothing goes to the network. Run from the repo root:
python3 -I -m unittest discover -s scripts -p "test_dev_page.py" -v
"""
import json
import re
import shutil
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DOCS = ROOT / "docs"
SCRIPT = DOCS / "assets" / "dev.js"
ROOT_PAGE = DOCS / "dev.html"
DOWNLOAD = "https://github.com/Murkiriel/reau/releases/download/"

# Loads dev.js in a sandbox with a fake page and a fake fetch; prints what the page did as JSON. argv: the script's path, then a JSON {answer, ok, reject}.
HARNESS = r"""
const vm = require('vm'), fs = require('fs');
const [path, spec] = [process.argv[1], JSON.parse(process.argv[2])];
const calls = [], replaced = [], timers = [], cleared = [], hidden = {}, links = [{hidden: true, attrs: {}, setAttribute(k, v) { this.attrs[k] = v; }}];
const waits = [{hidden: false}], fails = [{hidden: true}], listeners = {};
const sandbox = {
  document: {
    querySelector: (s) => (s === '.dev-wait' ? waits[0] : null),
    ...(spec.withEvents ? {addEventListener: (name, fn) => { (listeners[name] = listeners[name] || []).push(fn); }} : {}),
    querySelectorAll: (s) => (s === '.dev-wait' ? waits : s === '.dev-fail' ? fails : s === 'a.dev-apk' ? links : []),
  },
  location: {replace: (u) => replaced.push(u)},
  AbortController,
  setTimeout: (fn, ms) => { timers.push(ms); if (spec.fireTimer) Promise.resolve().then(fn); return timers.length; },
  clearTimeout: (id) => cleared.push(id),
  fetch: (url, options) => {
    calls.push({url, options: {...options, signal: !!options.signal}, signal: options.signal});
    if (spec.hang) return new Promise((resolve, reject) => options.signal.addEventListener('abort', () => reject(new Error('aborted'))));
    if (spec.reject) return Promise.reject(new Error('offline'));
    return Promise.resolve({ok: spec.ok !== false, json: () => Promise.resolve(spec.answer)});
  },
  module: {exports: {}},
};
vm.runInNewContext(fs.readFileSync(path, 'utf8'), sandbox);
setTimeout(() => {
  let afterSwitch = null;
  if (spec.switchAfter) {  // the site's script swaps the page's texts, links included: the link goes back to its first address, then the event is sent
    links[0].attrs.href = 'https://github.com/Murkiriel/reau/releases'; links[0].hidden = true;
    (listeners['reau:lang'] || []).forEach((fn) => fn());
    afterSwitch = links[0].hidden ? null : links[0].attrs.href;
  }
  console.log(JSON.stringify({listening: Object.keys(listeners), afterSwitch, calls: calls.map(({url, options}) => ({url, options})), timers, cleared, replaced, waitHidden: waits[0].hidden, failHidden: fails[0].hidden, link: links[0].attrs.href || null, linkHidden: links[0].hidden}));
}, 20);
"""

PICK = r"""
const m = require(process.argv[1]);
console.log(JSON.stringify(JSON.parse(process.argv[2]).map((list) => m.pick(list))));
"""


def release(tag: str, assets: list, prerelease: bool = True, draft: bool = False) -> dict:
    return {"tag_name": tag, "prerelease": prerelease, "draft": draft, "assets": assets}


def asset(tag: str, name: str) -> dict:
    return {"name": name, "browser_download_url": f"{DOWNLOAD}{tag}/{name}"}


@unittest.skipUnless(shutil.which("node"), "node is not installed")
class DevScriptTest(unittest.TestCase):
    def pick(self, *lists):
        done = subprocess.run(["node", "-e", PICK, str(SCRIPT), json.dumps(list(lists))], capture_output=True, text=True, check=True)
        return json.loads(done.stdout)

    def run_page(self, **spec):
        done = subprocess.run(["node", "-e", HARNESS, str(SCRIPT), json.dumps(spec)], capture_output=True, text=True, check=True)
        return json.loads(done.stdout)

    def test_the_first_test_pre_release_gives_its_dev_apk(self):
        tag = "reau-dev-8fe33b55"
        old = "reau-dev-0b1c2d3e"
        [url] = self.pick([
            release("v0.4.1", [asset("v0.4.1", "REau-0.4.1.apk")], prerelease=False),
            release(tag, [asset(tag, "SHA256SUMS"), asset(tag, "REau-Dev-8fe33b55.apk")]),
            release(old, [asset(old, "REau-Dev-0b1c2d3e.apk")]),
        ])
        self.assertEqual(f"{DOWNLOAD}{tag}/REau-Dev-8fe33b55.apk", url)

    def test_what_is_not_a_test_pre_release_is_skipped_but_never_an_older_one_for_a_newer_without_apk(self):
        tag = "reau-dev-8fe33b55"
        old = "reau-dev-0b1c2d3e"
        got = self.pick(
            [release(tag, [asset(tag, "REau-Dev-8fe33b55.apk")], prerelease=False)],  # a release that carries a test tag
            [release(tag, [asset(tag, "REau-Dev-8fe33b55.apk")], draft=True)],
            [release("v0.5.0-rc1", [asset("v0.5.0-rc1", "REau-Dev-x.apk")]), release("nightly", [])],
            [release(tag, []), release(old, [asset(old, "REau-Dev-0b1c2d3e.apk")])],  # the newest has no file yet
            [release("reau-dev-NOTAHASH", [asset("reau-dev-NOTAHASH", "REau-Dev-x.apk")])],
            [release("reau-dev-NOTAHASH", [asset("reau-dev-NOTAHASH", "REau-Dev-x.apk")]), release(old, [asset(old, "REau-Dev-0b1c2d3e.apk")])],
            [{"tag_name": tag, "prerelease": True, "assets": "x"}, release(old, [asset(old, "REau-Dev-0b1c2d3e.apk")])],
            [],
            [None, 1, "x", {}],
        )
        self.assertEqual([None] * 9, got)

    def test_only_the_projects_own_address_under_the_very_tag_and_a_dev_apk_name_is_taken(self):
        tag = "reau-dev-8fe33b55"
        name = "REau-Dev-8fe33b55.apk"
        bad = [
            f"{DOWNLOAD}reau-dev-0b1c2d3e/{name}",
            f"https://github.com/Someone/else/releases/download/{tag}/{name}",
            f"http://github.com/Murkiriel/reau/releases/download/{tag}/{name}",
            f"https://evil.example/Murkiriel/reau/releases/download/{tag}/{name}",
            f"{DOWNLOAD}{tag}/x/{name}",
            f"{DOWNLOAD}{tag}/{name}?x=1",
            f"{DOWNLOAD}{tag}/{name}#x",
            "https://github.com/Murkiriel/reau/releases/latest/download/" + name,
            "",
        ]
        lists = [[release(tag, [{"name": name, "browser_download_url": url}])] for url in bad]
        self.assertEqual([None] * len(bad), self.pick(*lists))
        names = ["REau.apk", "REau-0.4.1.apk", "REau-Dev.apk.exe", "../REau-Dev-x.apk", "REau-Dev-..apk", "REau-Dev x.apk", "xREau-Dev-x.apk"]
        lists = [[release(tag, [{"name": n, "browser_download_url": f"{DOWNLOAD}{tag}/{n}"}])] for n in names]
        self.assertEqual([None] * len(names), self.pick(*lists))
        self.assertEqual([f"{DOWNLOAD}{tag}/REau-Dev.apk"], self.pick([release(tag, [asset(tag, "REau-Dev.apk")])]))

    def test_the_page_asks_the_public_api_once_with_no_credentials_and_redirects_to_the_apk(self):
        tag = "reau-dev-8fe33b55"
        got = self.run_page(answer=[release(tag, [asset(tag, "REau-Dev-8fe33b55.apk")])])
        self.assertEqual(["https://api.github.com/repos/Murkiriel/reau/releases?per_page=10"], [c["url"] for c in got["calls"]])
        self.assertEqual("omit", got["calls"][0]["options"]["credentials"])
        self.assertEqual("no-referrer", got["calls"][0]["options"]["referrerPolicy"])
        self.assertEqual([f"{DOWNLOAD}{tag}/REau-Dev-8fe33b55.apk"], got["replaced"])
        self.assertEqual(f"{DOWNLOAD}{tag}/REau-Dev-8fe33b55.apk", got["link"])
        self.assertFalse(got["linkHidden"])
        self.assertTrue(got["failHidden"])

    def test_a_request_that_never_answers_is_given_up_after_8_seconds_and_shows_the_fallback(self):
        got = self.run_page(hang=True, fireTimer=True)
        self.assertEqual([8000], got["timers"])
        self.assertTrue(got["calls"][0]["options"]["signal"])
        self.assertEqual([], got["replaced"])
        self.assertTrue(got["waitHidden"])
        self.assertFalse(got["failHidden"])
        self.assertIsNone(got["link"])

    def test_the_timer_is_set_with_the_request_and_cleared_when_the_answer_comes(self):
        tag = "reau-dev-8fe33b55"
        got = self.run_page(answer=[release(tag, [asset(tag, "REau-Dev-8fe33b55.apk")])])
        self.assertEqual([8000], got["timers"])
        self.assertEqual([1], got["cleared"])
        self.assertEqual(1, len(got["replaced"]))
        failed = self.run_page(reject=True)
        self.assertEqual([1], failed["cleared"])

    def test_with_no_answer_or_no_apk_nothing_is_opened_and_the_fallback_is_shown(self):
        good = [release("reau-dev-8fe33b55", [asset("reau-dev-8fe33b55", "REau-Dev-8fe33b55.apk")])]
        for spec in ({"reject": True}, {"ok": False, "answer": {"message": "rate limit"}}, {"ok": False, "answer": good}, {"answer": []}, {"answer": {"message": "x"}},
                     {"answer": [release("reau-dev-8fe33b55", [])]}):
            with self.subTest(spec=spec):
                got = self.run_page(**spec)
                self.assertEqual([], got["replaced"])
                self.assertTrue(got["waitHidden"])
                self.assertFalse(got["failHidden"])
                self.assertIsNone(got["link"])

    def test_the_apk_link_is_put_back_when_the_language_is_switched_after_the_file_was_found(self):
        tag = "reau-dev-8fe33b55"
        got = self.run_page(answer=[release(tag, [asset(tag, "REau-Dev-8fe33b55.apk")])], withEvents=True, switchAfter=True)
        self.assertEqual(f"{DOWNLOAD}{tag}/REau-Dev-8fe33b55.apk", got["link"])
        self.assertEqual(["reau:lang"], got["listening"])
        self.assertEqual(f"{DOWNLOAD}{tag}/REau-Dev-8fe33b55.apk", got["afterSwitch"])
        # With no file found, a switch changes nothing.
        got = self.run_page(reject=True, withEvents=True, switchAfter=True)
        self.assertIsNone(got["afterSwitch"])
        self.assertTrue(got["linkHidden"])

    def test_the_script_has_no_library_no_tracking_and_one_address(self):
        text = SCRIPT.read_text(encoding="utf-8")
        for word in ("localStorage", "sessionStorage", "document.cookie", "XMLHttpRequest", "sendBeacon", "import(", "require(", "eval(", "innerHTML", "document.write"):
            self.assertNotIn(word, text.replace("typeof module", ""), word)
        self.assertEqual({"https://api.github.com/repos/Murkiriel/reau/releases?per_page=10", "https://github.com/Murkiriel/reau/releases"}, set(re.findall(r"https://[^'\" ]+", text)))


LANGUAGES = {"pt": "pt-BR", "en": "en", "es": "es"}
WAIT = {"pt": "Baixando a REau Dev mais recente…", "en": "Downloading the latest REau Dev…", "es": "Descargando la REau Dev más reciente…"}


class DevPageTest(unittest.TestCase):
    """docs/{pt,en,es}/dev.html, three pages in the layout of the site, and docs/dev.html, the fixed address that picks the language."""

    def page(self, language: str) -> str:
        return (DOCS / language / "dev.html").read_text(encoding="utf-8")

    def test_each_language_has_its_page_in_the_layout_of_the_site_with_the_script_and_no_index(self):
        for language, said in LANGUAGES.items():
            with self.subTest(language=language):
                html = self.page(language)
                self.assertTrue(html.startswith(f'<!doctype html><html lang="{said}">'))
                self.assertIn('<meta name="robots" content="noindex">', html)
                self.assertIn('<link rel="stylesheet" href="../assets/site.css">', html)
                self.assertIn(f'<link rel="canonical" href="https://murkiriel.github.io/reau/{language}/dev.html">', html)
                for other in LANGUAGES:
                    self.assertIn(f'<link rel="alternate" hreflang="{LANGUAGES[other]}" href="https://murkiriel.github.io/reau/{other}/dev.html">', html)
                for part in ('<header class="top">', '<nav class="main"', '<div class="langs"', '<footer class="foot">', '<noscript><p>'):
                    self.assertIn(part, html)
                self.assertEqual(["../assets/dev.js", "../assets/site.js"], re.findall(r'<script src="([^"]+)"', html))
                self.assertIn(WAIT[language], html)
                self.assertEqual(1, html.count('class="dev-wait"'))
                self.assertEqual(1, html.count('class="dev-fail" hidden'))
                self.assertEqual(1, html.count('class="dev-apk" href="https://github.com/Murkiriel/reau/releases" hidden'))
                self.assertEqual(1, html.count("<h1"))
                self.assertNotIn("<section", html)  # one language per page
                self.assertNotIn("innerHTML", html)

    def test_the_flags_lead_to_the_page_of_the_other_language_and_mark_the_current_one(self):
        for language in LANGUAGES:
            with self.subTest(language=language):
                flags = re.search(r'<div class="langs".*?</div>', self.page(language), re.S).group(0)
                links = re.findall(r'<a href="([^"]+)" hreflang="([^"]+)"[^>]*?( aria-current="page")?>', flags)
                self.assertEqual(["pt-BR", "en", "es"], [hreflang for _, hreflang, _ in links])
                for href, hreflang, current in links:
                    target = next(code for code, said in LANGUAGES.items() if said == hreflang)
                    self.assertEqual("dev.html" if target == language else f"../{target}/dev.html", href)
                    self.assertEqual(target == language, bool(current))

    def test_the_menu_is_the_sites_own_with_no_item_for_the_dev_and_the_sitemap_does_not_list_the_pages(self):
        self.assertNotIn("dev.html", (DOCS / "sitemap.xml").read_text(encoding="utf-8"))
        for language in LANGUAGES:
            nav = lambda html: re.search(r'<nav class="main".*?<div class="langs"', html, re.S).group(0)
            own = nav(self.page(language))
            self.assertEqual(nav((DOCS / language / "privacy.html").read_text(encoding="utf-8")).replace(' aria-current="page"', ""), own)
            self.assertNotIn("dev.html", own)
            for page in (DOCS / language).glob("*.html"):
                if page.name != "dev.html":
                    self.assertNotIn("dev.html", page.read_text(encoding="utf-8"), page.name)
        self.assertNotIn("dev.html", (DOCS / "index.html").read_text(encoding="utf-8"))
        self.assertNotIn("dev.html", (DOCS / "404.html").read_text(encoding="utf-8"))

    def test_the_fixed_address_is_kept_and_has_the_three_links_without_javascript(self):
        html = ROOT_PAGE.read_text(encoding="utf-8")
        self.assertIn('<meta name="robots" content="noindex">', html)
        self.assertEqual(["pt/dev.html", "en/dev.html", "es/dev.html"], re.findall(r'<a class="btn p" href="([^"]+)"', html))
        self.assertNotIn("<script src=", html)
        for language in LANGUAGES:
            self.assertTrue((DOCS / language / "dev.html").is_file())

    def test_the_fixed_address_picks_the_language_of_the_browser_like_the_home_page(self):
        # The chooser is the home page's own, with the page added to its destination.
        def chooser(path: Path) -> str:
            return re.search(r"<script>try\{var s=null;.*?</script>", path.read_text(encoding="utf-8"), re.S).group(0)

        self.assertEqual(chooser(DOCS / "index.html").replace("location.replace(v+'/')", "location.replace(v+'/dev.html')"), chooser(ROOT_PAGE))

    def test_the_chooser_goes_to_the_right_language(self):
        if not shutil.which("node"):
            self.skipTest("node is not installed")
        code = r"""
const vm = require('vm');
const [script, spec] = [process.argv[1], JSON.parse(process.argv[2])];
let went = null;
const sandbox = {
  localStorage: {getItem: () => { if (spec.broken) throw new Error('blocked'); return spec.stored; }},
  navigator: {language: spec.language},
  location: {replace: (u) => { went = u; }},
};
vm.runInNewContext(script, sandbox);
console.log(JSON.stringify(went));
"""
        script = re.search(r"<script>(try\{var s=null;.*?)</script>", ROOT_PAGE.read_text(encoding="utf-8"), re.S).group(1)
        cases = [
            ({"language": "pt-BR"}, "pt/dev.html"), ({"language": "pt-PT"}, "pt/dev.html"), ({"language": "es-MX"}, "es/dev.html"), ({"language": "es"}, "es/dev.html"),
            ({"language": "en-US"}, "en/dev.html"), ({"language": "de"}, "en/dev.html"), ({"language": None}, "en/dev.html"),
            ({"language": "en-US", "stored": "pt"}, "pt/dev.html"), ({"language": "pt-BR", "stored": "es"}, "es/dev.html"), ({"language": "pt-BR", "stored": "xx"}, "pt/dev.html"),
            ({"language": "es-ES", "broken": True}, "es/dev.html"),
        ]
        for spec, want in cases:
            with self.subTest(spec=spec):
                done = subprocess.run(["node", "-e", code, script, json.dumps(spec)], capture_output=True, text=True, check=True)
                self.assertEqual(want, json.loads(done.stdout))

    def test_the_pages_name_only_the_projects_own_github_addresses(self):
        for language in LANGUAGES:
            html = self.page(language)
            hosts = set(re.findall(r'(?:href|src)="(https?://[^"/]+)', html))
            self.assertEqual({"https://github.com"}, hosts - {"https://murkiriel.github.io"})
            for link in re.findall(r'href="(https://github\.com[^"]*)"', html):
                self.assertTrue(link.startswith("https://github.com/Murkiriel/reau"), link)


if __name__ == "__main__":
    unittest.main()
