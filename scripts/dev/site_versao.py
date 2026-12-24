#!/usr/bin/env python3
"""Writes, in every page of the site (docs/), the version of the shared style and scripts: `site.css?v=<first 8 characters of its SHA-256>`.

A browser keeps docs/assets/*.css and *.js for some minutes, so after a change it could show the new page with the old style. With the version in
the address, a changed file is a new address and is fetched at once. SiteIntegrityTest fails when a page has another version than the file's.

Usage (from the repo root):  python3 scripts/dev/site_versao.py
"""
import hashlib
import re
from pathlib import Path

DOCS = Path(__file__).resolve().parents[2] / "docs"
LINK = re.compile(r'((?:href|src)="(?:\.\./|/reau/)?assets/([^"?]+\.(?:css|js)))(?:\?v=[0-9a-f]*)?"')


def version(name: str) -> str:
    return hashlib.sha256((DOCS / "assets" / name).read_bytes()).hexdigest()[:8]


def main() -> None:
    changed = 0
    for page in sorted(DOCS.rglob("*.html")):
        text = page.read_bytes().decode("utf-8")
        new = LINK.sub(lambda m: f'{m[1]}?v={version(m[2])}"', text)
        if new != text:
            page.write_bytes(new.encode("utf-8"))
            changed += 1
    print(f"{changed} pages changed")


if __name__ == "__main__":
    main()
