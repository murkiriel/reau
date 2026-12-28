"""Tests for scripts/novidades.py: the "What's new" texts of the app are the hidden `whats-new` block of the CHANGELOG section of the version being built, one file per language.

Run from the repo root:  python3 -I -m unittest discover -s scripts -p "test_novidades.py" -v
"""
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

import novidades  # noqa: E402

LINES = [f"Line number {i} of the news." for i in range(1, 7)]


def changelog(unreleased=None, released=None, version="0.4.1"):
    """A CHANGELOG with an [Unreleased] section and a released one; each has the block given (None: none)."""
    def block(lines):
        return "" if lines is None else "<!-- whats-new\n" + "".join(f"- {ln}\n" for ln in lines) + "-->\n"
    text = "# Changelog\n\n## [Unreleased]\n\n" + block(unreleased) + "### Added\n- **Something.** Text.\n\n"
    text += f"## [{version}] - 2026-12-10\n\n" + block(released) + "### Added\n- **Other.** Text.\n\n## [0.4.0] - 2026-12-01\n\n- **Old.** Text.\n"
    return text


class Extraction(unittest.TestCase):
    def test_the_block_of_unreleased_is_used_while_the_version_has_no_section(self):
        text = "## [Unreleased]\n\n<!-- whats-new\n" + "".join(f"- {ln}\n" for ln in LINES) + "-->\n\n### Added\n- x\n\n## [0.4.1] - 2026-12-05\n- old\n"
        self.assertEqual(LINES, novidades.lines_of(text, "0.5.0"))

    def test_the_section_of_the_version_wins_over_unreleased_once_it_is_released(self):
        other = [f"Other line {i} of the news." for i in range(1, 6)]
        text = changelog(unreleased=other, released=LINES, version="0.5.0")
        self.assertEqual(LINES, novidades.lines_of(text, "0.5.0"))
        self.assertEqual(other, novidades.lines_of(text, "0.6.0"), "a version with no section is the one in progress")

    def test_a_block_of_another_section_is_not_taken(self):
        text = changelog(unreleased=None, released=LINES)
        with self.assertRaises(novidades.NovidadesError):
            novidades.lines_of(text, "0.6.0")

    def test_no_section_no_block_two_blocks(self):
        with self.assertRaises(novidades.NovidadesError):
            novidades.lines_of("## [0.4.1] - 2026\n- x\n", "0.5.0")
        with self.assertRaises(novidades.NovidadesError):
            novidades.lines_of("## [Unreleased]\n\n### Added\n- x\n", "0.5.0")
        two = "## [Unreleased]\n\n" + ("<!-- whats-new\n" + "".join(f"- {ln}\n" for ln in LINES) + "-->\n") * 2
        with self.assertRaises(novidades.NovidadesError):
            novidades.lines_of(two, "0.5.0")

    def test_the_number_of_lines_and_their_size_are_limited(self):
        for count in (4, 9):
            with self.assertRaises(novidades.NovidadesError, msg=count):
                novidades.lines_of(changelog(unreleased=LINES[:1] * count), "0.5.0")
        for count in (5, 8):
            self.assertEqual(count, len(novidades.lines_of(changelog(unreleased=[f"Line {i} ok" for i in range(count)]), "0.5.0")))
        with self.assertRaises(novidades.NovidadesError):
            novidades.lines_of(changelog(unreleased=LINES[:5] + ["x" * (novidades.MAX_CHARS + 1)]), "0.5.0")
        self.assertEqual(6, len(novidades.lines_of(changelog(unreleased=LINES[:5] + ["x" * novidades.MAX_CHARS]), "0.5.0")))

    def test_a_line_that_is_not_a_dash_item_is_refused(self):
        text = "## [Unreleased]\n\n<!-- whats-new\n" + "".join(f"- {ln}\n" for ln in LINES) + "stray text\n-->\n"
        with self.assertRaises(novidades.NovidadesError):
            novidades.lines_of(text, "0.5.0")

    def test_the_version_is_the_base_one(self):
        self.assertEqual("0.5.0", novidades.base_version("0.5.0"))
        self.assertEqual("0.5.0", novidades.base_version("0.5.0-dev+26.12.08-09.37"))

    def test_the_asset_reads_back(self):
        self.assertEqual(("0.5.0", LINES), novidades.read_asset(novidades.render("0.5.0", LINES)))
        with self.assertRaises(novidades.NovidadesError):
            novidades.read_asset("no title\n- x\n")


class Writing(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.assets = self.root / "assets"
        for lang, name in novidades.SOURCES.items():
            (self.root / name).write_text(changelog(unreleased=[f"{lang} {ln}" for ln in LINES]), encoding="utf-8")

    def hindi(self, version="0.5.0", count=6, lang="hi", others=True):
        self.assets.mkdir(exist_ok=True)
        (self.assets / f"{lang}.md").write_text(novidades.render(version, [f"{lang} {i}" for i in range(count)]), encoding="utf-8")
        if others:
            for other in novidades.HAND_WRITTEN:
                if other != lang:
                    (self.assets / f"{other}.md").write_text(novidades.render("0.5.0", [f"{other} {i}" for i in range(len(LINES))]), encoding="utf-8")

    def test_it_writes_the_three_assets_and_checks_the_hindi_and_italian_ones(self):
        self.hindi()
        self.assertEqual([], novidades.run("0.5.0", False, self.root, self.assets))
        for lang in novidades.SOURCES:
            self.assertEqual(("0.5.0", [f"{lang} {ln}" for ln in LINES]), novidades.read_asset((self.assets / f"{lang}.md").read_text(encoding="utf-8")))
        self.assertEqual([], novidades.run("0.5.0", True, self.root, self.assets))

    def test_check_finds_an_asset_that_drifted_and_writes_nothing(self):
        self.hindi()
        novidades.run("0.5.0", False, self.root, self.assets)
        (self.assets / "pt.md").write_text("# 0.5.0\n\n- other\n", encoding="utf-8")
        problems = novidades.run("0.5.0", True, self.root, self.assets)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("pt.md", problems[0])
        self.assertEqual("# 0.5.0\n\n- other\n", (self.assets / "pt.md").read_text(encoding="utf-8"))

    def test_check_finds_a_missing_asset(self):
        self.hindi()
        problems = novidades.run("0.5.0", True, self.root, self.assets)
        self.assertEqual(3, len(problems))

    def test_the_hindi_asset_must_exist_match_the_version_and_have_as_many_lines_as_english(self):
        problems = novidades.run("0.5.0", False, self.root, self.assets)
        self.assertTrue(any("hi.md does not exist" in p for p in problems), problems)
        self.assertTrue(any("it.md does not exist" in p for p in problems), problems)
        self.hindi(version="0.4.1")
        self.assertTrue(any("0.4.1" in p for p in novidades.run("0.5.0", False, self.root, self.assets)))
        self.hindi(count=5)
        self.assertTrue(any("5 lines" in p for p in novidades.run("0.5.0", False, self.root, self.assets)))

    def test_the_italian_asset_is_held_to_the_same_rules(self):
        self.hindi(lang="it", version="0.4.1")
        problems = novidades.run("0.5.0", False, self.root, self.assets)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("it.md is for 0.4.1", problems[0])
        self.hindi(lang="it", count=7)
        problems = novidades.run("0.5.0", False, self.root, self.assets)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("it.md has 7 lines", problems[0])
        (self.assets / "it.md").unlink()
        self.assertTrue(any("it.md does not exist" in p for p in novidades.run("0.5.0", False, self.root, self.assets)))

    def test_a_changelog_with_no_good_block_stops_everything(self):
        (self.root / "CHANGELOG.es.md").write_text("## [Unreleased]\n- x\n", encoding="utf-8")
        problems = novidades.run("0.5.0", False, self.root, self.assets)
        self.assertEqual(1, len(problems))
        self.assertIn("CHANGELOG.es.md", problems[0])
        self.assertFalse(self.assets.exists(), "nothing was written")


class TheRepository(unittest.TestCase):
    def test_the_assets_of_the_repository_are_what_its_changelogs_say(self):
        # 0.5.9 is a provisional number with no CHANGELOG section yet: its texts stay the 0.5.0 ones (as in WhatsNewTest).
        version = novidades.app_version()
        self.assertEqual([], novidades.run("0.5.0" if version == "0.5.9" else version, True))


if __name__ == "__main__":
    unittest.main()
