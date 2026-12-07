// A fixed address for the REau Dev (the test build): docs/dev.html (the address that stays) picks the browser's language, like the home page, and sends it to
// docs/{pt,en,es}/dev.html; those pages, in the layout of the rest of the site, load this script, which asks GitHub's public API for the project's latest releases,
// takes the first PRE-release whose tag begins with reau-dev- and sends the browser to its REau-Dev*.apk. Plain JS: no library, no tracking, no cookie; the only request is the one to api.github.com below.
(function () {
  'use strict';
  var API = 'https://api.github.com/repos/Murkiriel/reau/releases?per_page=10';
  var PAGE = 'https://github.com/Murkiriel/reau/releases';
  var DOWNLOAD = PAGE + '/download/';
  var TAG = /^reau-dev-[0-9a-f]{7,40}$/;
  var NAME = /^REau-Dev[A-Za-z0-9._-]*\.apk$/;
  var TIMEOUT_MS = 8000;

  // The address of the REau-Dev APK of the first test pre-release of the list (GitHub gives the newest first), or null: only the project's own address, under that very tag.
  // Never an older pre-release's file when the newest has none (that would hand out an old build as the latest).
  function pick(list) {
    if (!Array.isArray(list)) return null;
    for (var i = 0; i < list.length; i++) {
      var r = list[i];
      if (!r || r.draft || !r.prerelease || typeof r.tag_name !== 'string' || r.tag_name.indexOf('reau-dev-') !== 0) continue;
      if (!TAG.test(r.tag_name) || !Array.isArray(r.assets)) return null;
      for (var j = 0; j < r.assets.length; j++) {
        var a = r.assets[j];
        if (!a || typeof a.name !== 'string' || typeof a.browser_download_url !== 'string') continue;
        if (!NAME.test(a.name) || a.name.indexOf('..') !== -1) continue;
        if (a.browser_download_url === DOWNLOAD + r.tag_name + '/' + a.name) return a.browser_download_url;
      }
      return null;
    }
    return null;
  }

  function run() {
    function each(selector, fn) { [].forEach.call(document.querySelectorAll(selector), fn); }
    function failed() {
      each('.dev-wait', function (p) { p.hidden = true; });
      each('.dev-fail', function (p) { p.hidden = false; });
    }
    // Switching the language of the page swaps the page's texts, links included: when the file is already found, its link is put back.
    var found = null;
    if (typeof document.addEventListener === 'function') {
      document.addEventListener('reau:lang', function () {
        if (found) each('a.dev-apk', function (link) { link.setAttribute('href', found); link.hidden = false; });
      });
    }
    if (typeof fetch !== 'function') { failed(); return; }
    // A request that never answers gives up after TIMEOUT_MS and the page shows its fallback (the Releases page).
    var control = typeof AbortController === 'function' ? new AbortController() : null;
    var timer = control ? setTimeout(function () { control.abort(); }, TIMEOUT_MS) : null;
    fetch(API, { headers: { Accept: 'application/vnd.github+json' }, credentials: 'omit', referrerPolicy: 'no-referrer', signal: control ? control.signal : undefined })
      .then(function (answer) { if (!answer.ok) throw new Error('status'); return answer.json(); })
      .then(function (list) {
        var apk = pick(list);
        if (!apk) { failed(); return; }
        found = apk;
        each('a.dev-apk', function (link) { link.setAttribute('href', apk); link.hidden = false; });
        location.replace(apk);
      })
      .catch(failed)
      .then(function () { if (timer) clearTimeout(timer); });
  }

  if (typeof document !== 'undefined' && document.querySelector('.dev-wait')) run();
  if (typeof module !== 'undefined' && module.exports) module.exports = { pick: pick, API: API, PAGE: PAGE };
})();
