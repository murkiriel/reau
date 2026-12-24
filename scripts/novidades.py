#!/usr/bin/env python3
"""Writes the "What's new" texts that the app shows after an update (assets/novidades/<language>.md) from the three CHANGELOGs, so the texts never drift from them.

Each CHANGELOG section may carry one hidden block (an HTML comment, which GitHub does not draw) with the 5 to 8 short lines, in the rider's words, that the app shows:

    ## [Unreleased]

    <!-- whats-new
    - A short line, in the language of this CHANGELOG.
    - Another one.
    -->

The text of the app is the block of ONE section, the version being built:
  * the section `## [X.Y.Z]` of the version asked for (`--version`, by default the `appVersionName` of build.gradle.kts), when the CHANGELOG has it (a released version);
  * otherwise `## [Unreleased]`: the version in progress, whose section has not been renamed yet. The release renames `[Unreleased]` to `[X.Y.Z] - date` and the block goes with it,
    so the same text stays under the version afterwards and nothing needs rewriting at the release.
The version that is written in the asset is the base version (`0.5.0`, for `0.5.0` and for `0.5.0-dev+26.12.08-09.37`).

Languages: en <- CHANGELOG.md, pt <- CHANGELOG.pt-br.md, es <- CHANGELOG.es.md. Hindi, Italian, Thai, German, French, Indonesian and Korean have no CHANGELOG: their assets (hi.md, it.md, th.md, de.md, fr.md, id.md, ko.md) are written by hand, are never touched here and
are only checked (same version, same number of lines as the English one); the native speaker reviews them (R37).

Usage (from anywhere):  python3 scripts/novidades.py [--version X.Y.Z] [--check]
  without --check: writes the three assets (and checks hi.md, it.md, th.md, de.md, fr.md, id.md and ko.md); exit 1 when a CHANGELOG has no good block or a hand-written asset does not match
  --check:         writes nothing; exit 1 when an asset is not what the CHANGELOGs say (the unit test of the app runs the same comparison)
"""
import argparse
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app/src/main/assets/novidades"
SOURCES = {"en": "CHANGELOG.md", "pt": "CHANGELOG.pt-br.md", "es": "CHANGELOG.es.md"}
HAND_WRITTEN = ("hi", "it", "th", "de", "fr", "id", "ko")
MIN_LINES = 5
MAX_LINES = 8
MAX_CHARS = 150

SECTION = re.compile(r"^## \[([^\]]+)\]", re.M)
BLOCK = re.compile(r"<!--\s*whats-new\s*\n(.*?)-->", re.S)


class NovidadesError(Exception):
    pass


def base_version(version_name: str) -> str:
    """`0.5.0-dev+26.12.08-09.37` and `0.5.0` are both `0.5.0`: the Dev shows the news of a version once, not once per build."""
    return re.split(r"[-+]", version_name.strip(), maxsplit=1)[0]


def app_version(gradle: Path = ROOT / "app/build.gradle.kts") -> str:
    found = re.search(r'^val appVersionName = "([^"]+)"', gradle.read_text(encoding="utf-8"), re.M)
    if not found:
        raise NovidadesError(f"appVersionName not found in {gradle}")
    return base_version(found.group(1))


def section(changelog: str, version: str):
    """The text of the section of `version` or, when the CHANGELOG has none, of [Unreleased]; None when neither exists."""
    marks = list(SECTION.finditer(changelog))
    wanted = {m.group(1): i for i, m in reversed(list(enumerate(marks)))}
    key = version if version in wanted else ("Unreleased" if "Unreleased" in wanted else None)
    if key is None:
        return None
    i = wanted[key]
    end = marks[i + 1].start() if i + 1 < len(marks) else len(changelog)
    return changelog[marks[i].end():end]


def lines_of(changelog: str, version: str, name: str = "CHANGELOG"):
    """The short lines of the hidden block of the section; raises NovidadesError, saying what is wrong, when there is no good block."""
    body = section(changelog, version)
    if body is None:
        raise NovidadesError(f"{name}: no section [{version}] or [Unreleased]")
    blocks = BLOCK.findall(body)
    if len(blocks) != 1:
        raise NovidadesError(f"{name}: the section needs exactly one `<!-- whats-new` block, it has {len(blocks)}")
    lines = [ln.strip() for ln in blocks[0].splitlines() if ln.strip()]
    bad = [ln for ln in lines if not ln.startswith("- ") or not ln[2:].strip()]
    if bad:
        raise NovidadesError(f"{name}: every line of the block starts with `- `: {bad[0]!r}")
    lines = [ln[2:].strip() for ln in lines]
    if not MIN_LINES <= len(lines) <= MAX_LINES:
        raise NovidadesError(f"{name}: the block has {len(lines)} lines, it must have {MIN_LINES} to {MAX_LINES}")
    long = [ln for ln in lines if len(ln) > MAX_CHARS]
    if long:
        raise NovidadesError(f"{name}: a line has {len(long[0])} characters (limit {MAX_CHARS}): {long[0]!r}")
    return lines


def render(version: str, lines) -> str:
    """The asset: `# version` and one `- ` line each (the app reads it with the parser of the terms of use)."""
    return f"# {version}\n\n" + "".join(f"- {ln}\n" for ln in lines)


def read_asset(text: str):
    """(version, lines) of an asset, or raises NovidadesError."""
    rows = [ln.strip() for ln in text.splitlines() if ln.strip()]
    if not rows or not rows[0].startswith("# "):
        raise NovidadesError("the asset does not start with `# version`")
    if any(not ln.startswith("- ") for ln in rows[1:]):
        raise NovidadesError("the asset has a line that is not `- `")
    return rows[0][2:].strip(), [ln[2:].strip() for ln in rows[1:]]


def build(version: str, root: Path = ROOT):
    """{language: asset text} of the three languages with a CHANGELOG."""
    return {lang: render(version, lines_of((root / name).read_text(encoding="utf-8"), version, name)) for lang, name in SOURCES.items()}


def check_hand_written(version: str, english: str, assets: Path = ASSETS):
    """The problems of the hand-written assets (hi.md, it.md, th.md, de.md, fr.md, id.md, ko.md), as a list of texts."""
    problems = []
    wanted = len(read_asset(english)[1])
    for lang in HAND_WRITTEN:
        path = assets / f"{lang}.md"
        if not path.is_file():
            problems.append(f"{path.name} does not exist")
            continue
        try:
            found, lines = read_asset(path.read_text(encoding="utf-8"))
        except NovidadesError as e:
            problems.append(f"{path.name}: {e}")
            continue
        if found != version:
            problems.append(f"{path.name} is for {found}, the version is {version}")
        if len(lines) != wanted:
            problems.append(f"{path.name} has {len(lines)} lines, the English one has {wanted}")
    return problems


def run(version: str, check_only: bool, root: Path = ROOT, assets: Path = ASSETS):
    """The problems found (empty: all good); writes the assets unless `check_only`."""
    problems = []
    try:
        texts = build(version, root)
    except NovidadesError as e:
        return [str(e)]
    for lang, text in texts.items():
        path = assets / f"{lang}.md"
        if check_only:
            if not path.is_file() or path.read_text(encoding="utf-8") != text:
                problems.append(f"{path.name} is not what {SOURCES[lang]} says (run scripts/novidades.py)")
        else:
            assets.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding="utf-8")
    if not problems:
        problems += check_hand_written(version, texts["en"], assets)
    return problems


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--version", help="the version (default: appVersionName of build.gradle.kts)")
    parser.add_argument("--check", action="store_true", help="write nothing, only compare")
    args = parser.parse_args(argv)
    try:
        version = base_version(args.version) if args.version else app_version()
    except NovidadesError as e:
        print(f"error: {e}", file=sys.stderr)
        return 1
    problems = run(version, args.check)
    for p in problems:
        print(f"error: {p}", file=sys.stderr)
    if not problems:
        print(f"ok: what's new of {version} {'matches' if args.check else 'written from'} the CHANGELOGs")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
