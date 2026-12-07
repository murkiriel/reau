"""Tests for docs/dev.html and docs/assets/dev.js: the fixed address of the REau Dev (the test build), 07/12/2026.

GitHub has no fixed link for a pre-release whose tag changes with every build, so the site has a small page that asks GitHub's public API for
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
PAGE = DOCS / "dev.html"
DOWNLOAD = "https://github.com/Murkiriel/reau/releases/download/"

# Loads dev.js in a sandbox with a fake page and a fake fetch; prints what the page did as JSON. argv: the script's path, then a JSON {answer, ok, reject}.
HARNESS = r"""
const vm = require('vm'), fs = require('fs');
const [path, spec] = [process.argv[1], JSON.parse(process.argv[2])];
const calls = [], replaced = [], timers = [], cleared = [], hidden = {}, links = [{hidden: true, attrs: {}, setAttribute(k, v) { this.attrs[k] = v; }}];
const waits = [{hidden: false}], fails = [{hidden: true}];
const sandbox = {
  document: {
    querySelector: (s) => (s === '.dev-wait' ? waits[0] : null),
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
  console.log(JSON.stringify({calls: calls.map(({url, options}) => ({url, options})), timers, cleared, replaced, waitHidden: waits[0].hidden, failHidden: fails[0].hidden, link: links[0].attrs.href || null, linkHidden: links[0].hidden}));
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

    def test_the_script_has_no_library_no_tracking_and_one_address(self):
        text = SCRIPT.read_text(encoding="utf-8")
        for word in ("localStorage", "sessionStorage", "document.cookie", "XMLHttpRequest", "sendBeacon", "import(", "require(", "eval(", "innerHTML", "document.write"):
            self.assertNotIn(word, text.replace("typeof module", ""), word)
        self.assertEqual({"https://api.github.com/repos/Murkiriel/reau/releases?per_page=10", "https://github.com/Murkiriel/reau/releases"}, set(re.findall(r"https://[^'\" ]+", text)))


class DevPageTest(unittest.TestCase):
    def test_the_page_loads_the_script_says_what_it_does_in_three_languages_and_is_not_indexed(self):
        html = PAGE.read_text(encoding="utf-8")
        self.assertIn('<script src="/reau/assets/dev.js" defer></script>', html)
        self.assertIn('<meta name="robots" content="noindex">', html)
        for text in ("Baixando a REau Dev mais recente…", "Downloading the latest REau Dev…", "Descargando la REau Dev más reciente…"):
            self.assertIn(text, html)
        for lang in ("pt-BR", "en", "es"):
            self.assertIn(f'<section lang="{lang}">', html)
        self.assertEqual(3, html.count('class="dev-wait"'))
        self.assertEqual(3, html.count('class="dev-fail" hidden'))
        self.assertIn("<noscript>", html)
        self.assertEqual(["/reau/assets/dev.js", "/reau/assets/site.js"], re.findall(r'<script src="([^"]+)"', html))

    def test_it_is_a_fixed_address_that_the_menu_the_sitemap_and_the_languages_do_not_know(self):
        self.assertNotIn("dev.html", (DOCS / "sitemap.xml").read_text(encoding="utf-8"))
        for page in DOCS.glob("*/*.html"):
            self.assertNotIn("dev.html", page.read_text(encoding="utf-8"), page.name)
        self.assertNotIn("dev.html", (DOCS / "index.html").read_text(encoding="utf-8"))
        self.assertNotIn("dev.html", (DOCS / "404.html").read_text(encoding="utf-8"))

    def test_the_page_names_only_the_projects_own_github_addresses(self):
        html = PAGE.read_text(encoding="utf-8")
        hosts = set(re.findall(r'(?:href|src)="(https?://[^"/]+)', html))
        self.assertEqual({"https://github.com"}, hosts)
        for link in re.findall(r'href="(https://github\.com[^"]*)"', html):
            self.assertTrue(link.startswith("https://github.com/Murkiriel/reau"), link)


if __name__ == "__main__":
    unittest.main()
