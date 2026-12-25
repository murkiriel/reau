"""Tests for scripts/release.sh: the checks that stop a release, and what it copies and sends when they all pass.

Each test builds a small git repository in a temporary folder (the script is copied into its scripts/, since it finds the repository by
its own place) and runs the script against fakes: a `gradlew` that writes a pretend APK, an `apksigner` in a fake SDK, a `gh` on the
PATH, and an audit script. Every fake writes its arguments to a log, so a test can say what was NOT run (nothing is compiled or sent
when a check fails). git is the real one, on the temporary repository only. The release key is never used: the variables hold dummy
secrets, and the tests check that no output repeats them. Run from the repo root:  python3 -I -m unittest discover -s scripts -p "test_release.py" -v
"""
import os
import shutil
import stat
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent / "release.sh"
OFFICIAL = "63f5c3ba687699b0b4288a878bd8372bed2c9632222d7f673ea71073aa208970"
OTHER = "a" * 64
SECRETS = {
    "REAU_KEY_ALIAS": "alias-secreto-xyz",
    "REAU_KEYSTORE_PASSWORD": "senha-da-loja-123",
    "REAU_KEY_PASSWORD": "senha-da-chave-456",
}
GIT_ENV = {"GIT_AUTHOR_NAME": "t", "GIT_AUTHOR_EMAIL": "t@example.com", "GIT_COMMITTER_NAME": "t", "GIT_COMMITTER_EMAIL": "t@example.com",
           "GIT_CONFIG_GLOBAL": "/dev/null", "GIT_CONFIG_SYSTEM": "/dev/null"}


def executable(path: Path, text: str) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")
    path.chmod(path.stat().st_mode | stat.S_IXUSR)
    return path


def fake_apksigner(path: Path, cert: str, v2: bool = True) -> None:
    v2_line = f"Verified using v2 scheme (APK Signature Scheme v2): {'true' if v2 else 'false'}"
    executable(path, f"""#!/usr/bin/env bash
echo "apksigner $*" >> "$FAKE_LOG"
echo "Verifies"
echo "Verified using v1 scheme (JAR signing): false"
echo "{v2_line}"
echo "Number of signers: 1"
echo "Signer #1 certificate DN: CN=REau"
echo "Signer #1 certificate SHA-256 digest: {cert.upper()}"
""")


def fake_aapt2(path: Path) -> None:
    executable(path, """#!/usr/bin/env bash
echo "aapt2 $*" >> "$FAKE_LOG"
echo "package: name='com.reau.app' versionCode='30030100' versionName='$FAKE_APK_VERSION' platformBuildVersionName='16'"
echo "minSdkVersion:'29'"
""")


class Release:
    """A temporary repository at version 0.3.1, tagged v0.3.1, with the fakes around it."""

    def __init__(self, tmp: Path):
        self.tmp = tmp
        self.repo = tmp / "repo"
        self.log = tmp / "calls.log"
        self.sdk = tmp / "sdk"
        self.bin = tmp / "bin"
        self.keystore = tmp / "chave.jks"
        self.keystore.write_bytes(b"not a real key")
        (self.repo / "scripts").mkdir(parents=True)
        (self.repo / "app").mkdir()
        (self.repo / "scripts" / "release.sh").write_text(SCRIPT.read_text(encoding="utf-8"), encoding="utf-8")
        (self.repo / "app" / "build.gradle.kts").write_text('val appVersionName = "0.3.1"\nval releaseVersionCode = 30_030_100\n', encoding="utf-8")
        for name in ("CHANGELOG.md", "CHANGELOG.pt-br.md", "CHANGELOG.es.md"):
            (self.repo / name).write_text("# Changelog\n\n## [0.3.1] - 2026-12-01\n\n### Fixed\n- x\n\n## [0.3.0] - 2026-11-25\n", encoding="utf-8")
        (self.repo / ".gitignore").write_text("/build\n/app/build\n", encoding="utf-8")
        executable(self.repo / "gradlew", """#!/usr/bin/env bash
echo "gradlew $*" >> "$FAKE_LOG"
echo "env REAU_KEYSTORE=${REAU_KEYSTORE:-vazio} REAU_KEY_PASSWORD=${REAU_KEY_PASSWORD:-vazio}" >> "$FAKE_LOG"
if [ -n "${FAKE_GRADLE_FAILS:-}" ]; then exit 1; fi
mkdir -p app/build/outputs/apk/release
printf '%s' "${FAKE_APK_CONTENT:-APK de mentira}" > app/build/outputs/apk/release/app-release.apk
""")
        executable(self.repo / "scripts" / "audit.py", """import os, sys
open(os.environ["FAKE_LOG"], "a").write("audit " + " ".join(sys.argv[1:]) + "\\n")
sys.exit(int(os.environ.get("FAKE_AUDIT_EXIT", "0")))
""")
        executable(self.repo / "scripts" / "commit.py", """import os, sys
open(os.environ["FAKE_LOG"], "a").write("commit " + " ".join(sys.argv[1:]) + "\\n")
if os.environ.get("FAKE_COMMIT_EXIT"):
    sys.exit(int(os.environ["FAKE_COMMIT_EXIT"]))
print("git_commit=" + os.environ["FAKE_APK_GIT_COMMIT"])
print("revision=" + os.environ["FAKE_APK_REVISION"])
""")
        # The fake gh also keeps a copy of the APK it was handed (the last but one argument of "release create"): what "was uploaded".
        executable(self.bin / "gh", '#!/usr/bin/env bash\necho "gh $*" >> "$FAKE_LOG"\nif [ "$1 $2" = "release create" ]; then cp "${@: -2:1}" "$FAKE_LOG.enviado"; fi\n')
        fake_apksigner(self.sdk / "build-tools" / "36.1.0" / "apksigner", OFFICIAL)
        fake_apksigner(self.sdk / "build-tools" / "9.0.0" / "apksigner", OTHER)  # older by version, newer as text: must not be taken
        fake_aapt2(self.sdk / "build-tools" / "36.1.0" / "aapt2")
        self.git("init", "-q", "-b", "main")
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "release 0.3.1")
        self.git("tag", "-a", "v0.3.1", "-m", "REau 0.3.1")
        self.notes = tmp / "notas.md"
        self.notes.write_text("Notas da release 0.3.1.\n", encoding="utf-8")
        self.apk = tmp / "pronto.apk"
        self.apk.write_bytes(b"APK ja montado")

    def guard_git(self) -> None:
        """Puts a `git` on the PATH that logs every call and refuses (exit 99) the ones that change anything, then hands the rest to the real git."""
        real = shutil.which("git")
        executable(self.bin / "git", f"""#!/usr/bin/env bash
echo "git $*" >> "$FAKE_LOG"
case "$1" in
  status | rev-parse | log | diff | show | describe | ls-files | cat-file | tag) ;;
  *) echo "PROIBIDO git $*" >> "$FAKE_LOG"; exit 99 ;;
esac
if [ "$1" = tag ] && [ $# -gt 1 ]; then echo "PROIBIDO git $*" >> "$FAKE_LOG"; exit 99; fi
exec {real} "$@"
""")

    def git(self, *args: str) -> str:
        return subprocess.run(["git", *args], cwd=self.repo, env={**os.environ, **GIT_ENV}, capture_output=True, text=True, check=True).stdout.strip()

    def run(self, *args: str, env: dict | None = None, remove: tuple = ()):
        full = {
            **os.environ, **GIT_ENV, **SECRETS,
            "PATH": f"{self.bin}{os.pathsep}{os.environ['PATH']}", "HOME": str(self.tmp / "home"),
            "ANDROID_HOME": str(self.sdk), "ANDROID_SDK_ROOT": "", "REAU_KEYSTORE": str(self.keystore),
            "FAKE_LOG": str(self.log), "APK_AUDIT": str(self.repo / "scripts" / "audit.py"), "APK_COMMIT": str(self.repo / "scripts" / "commit.py"),
            # What the APK says it was built from: by default the commit of the tag (the repository's HEAD), as the real build writes it.
            "FAKE_APK_GIT_COMMIT": self.head()[:12], "FAKE_APK_REVISION": self.head(), "FAKE_APK_VERSION": "0.3.1",
            **(env or {}),
        }
        for name in remove:
            full.pop(name, None)
        return subprocess.run(["bash", str(self.repo / "scripts" / "release.sh"), *args], env=full, capture_output=True, text=True, cwd=self.tmp)

    def built(self, *args: str) -> Path:
        """The first round, without --publicar: builds and keeps the APK to be tested. The log is emptied, so what follows is only the publishing."""
        done = self.run("0.3.1", *args)
        assert done.returncode == 0, done.stdout + done.stderr
        self.log.unlink()
        return self.repo / "build" / "release-0.3.1"

    def head(self) -> str:
        return self.git("rev-parse", "HEAD")

    def calls(self) -> list[str]:
        return self.log.read_text(encoding="utf-8").splitlines() if self.log.exists() else []

    def called(self, prefix: str) -> bool:
        return any(c.startswith(prefix) for c in self.calls())


class ReleaseCase(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.r = Release(Path(self._tmp.name))

    def assertStopped(self, done, message: str, compiled: bool = False):
        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertIn(message, done.stderr)
        self.assertEqual(compiled, self.r.called("gradlew"), self.r.calls())
        self.assertFalse(self.r.called("gh"), self.r.calls())
        self.assertFalse((self.r.repo / "build").exists())


class RefusedBeforeBuildingTest(ReleaseCase):
    def test_a_dirty_tree_stops_before_anything_is_built(self):
        (self.r.repo / "sobra.txt").write_text("x", encoding="utf-8")
        done = self.r.run("0.3.1")
        self.assertStopped(done, "não está limpa")
        self.assertIn("sobra.txt", done.stderr)

    def test_a_modified_tracked_file_is_dirty_too(self):
        (self.r.repo / "CHANGELOG.md").write_text("mudou\n", encoding="utf-8")
        self.assertStopped(self.r.run("0.3.1"), "não está limpa")

    def test_a_missing_tag_stops_and_says_how_to_make_it_without_making_it(self):
        self.r.git("tag", "-d", "v0.3.1")
        done = self.r.run("0.3.1")
        self.assertStopped(done, 'git tag -a v0.3.1 -m "REau 0.3.1"')
        self.assertEqual("", self.r.git("tag", "--list"))

    def test_a_tag_on_another_commit_stops(self):
        (self.r.repo / "novo.txt").write_text("x", encoding="utf-8")
        self.r.git("add", "-A")
        self.r.git("commit", "-q", "-m", "depois da tag")
        done = self.r.run("0.3.1")
        self.assertStopped(done, "a tag v0.3.1 aponta para")
        self.assertIn(self.r.git("rev-parse", "v0.3.1^{commit}")[:12], done.stderr)

    def test_a_version_different_from_the_build_version_name_stops(self):
        for name in ("CHANGELOG.md", "CHANGELOG.pt-br.md", "CHANGELOG.es.md"):
            path = self.r.repo / name
            path.write_text(path.read_text(encoding="utf-8").replace("0.3.1", "0.3.2"), encoding="utf-8")
        self.r.git("commit", "-q", "-am", "changelogs na 0.3.2")
        self.r.git("tag", "-a", "v0.3.2", "-m", "REau 0.3.2")
        done = self.r.run("0.3.2")
        self.assertStopped(done, "o versionName do build é 0.3.1, não 0.3.2")

    def test_a_changelog_without_the_section_stops_and_names_it(self):
        path = self.r.repo / "CHANGELOG.es.md"
        path.write_text(path.read_text(encoding="utf-8").replace("## [0.3.1] - 2026-12-01", "## [0.3.1]"), encoding="utf-8")
        self.r.git("commit", "-q", "-am", "sem data")
        self.r.git("tag", "-f", "-a", "v0.3.1", "-m", "REau 0.3.1")
        self.assertStopped(self.r.run("0.3.1"), "CHANGELOG.es.md não tem a seção")

    def test_a_changelog_section_with_no_item_stops_and_names_it(self):
        path = self.r.repo / "CHANGELOG.pt-br.md"
        path.write_text(path.read_text(encoding="utf-8").replace("### Fixed\n- x\n", "### Fixed\n"), encoding="utf-8")
        self.r.git("commit", "-q", "-am", "seção vazia")
        self.r.git("tag", "-f", "-a", "v0.3.1", "-m", "REau 0.3.1")
        self.assertStopped(self.r.run("0.3.1"), "CHANGELOG.pt-br.md tem a seção 0.3.1 vazia")

    def test_the_items_of_the_whats_new_block_do_not_count_as_items_of_the_section(self):
        # The hidden block of the "What's new" texts has lines that start with "- " too; they are a comment, so a section with only them is empty.
        path = self.r.repo / "CHANGELOG.md"
        path.write_text(path.read_text(encoding="utf-8").replace("### Fixed\n- x\n", "<!-- whats-new\n- a\n- b\n-->\n### Fixed\n"), encoding="utf-8")
        self.r.git("commit", "-q", "-am", "só o bloco das novidades")
        self.r.git("tag", "-f", "-a", "v0.3.1", "-m", "REau 0.3.1")
        self.assertStopped(self.r.run("0.3.1"), "CHANGELOG.md tem a seção 0.3.1 vazia")

    def test_a_section_with_the_whats_new_block_and_a_real_item_is_not_empty(self):
        path = self.r.repo / "CHANGELOG.md"
        path.write_text(path.read_text(encoding="utf-8").replace("### Fixed\n- x\n", "<!-- whats-new\n- a\n-->\n### Fixed\n- x\n"), encoding="utf-8")
        self.r.git("commit", "-q", "-am", "o bloco e um item")
        self.r.git("tag", "-f", "-a", "v0.3.1", "-m", "REau 0.3.1")
        done = self.r.run("0.3.1")
        self.assertNotIn("vazia", done.stdout + done.stderr)
        self.assertIn("seção 0.3.1 nos três CHANGELOGs, com itens", done.stdout + done.stderr)

    def test_a_one_line_comment_is_skipped_too(self):
        path = self.r.repo / "CHANGELOG.md"
        path.write_text(path.read_text(encoding="utf-8").replace("### Fixed\n- x\n", "<!-- - a -->\n### Fixed\n"), encoding="utf-8")
        self.r.git("commit", "-q", "-am", "comentário de uma linha")
        self.r.git("tag", "-f", "-a", "v0.3.1", "-m", "REau 0.3.1")
        self.assertStopped(self.r.run("0.3.1"), "CHANGELOG.md tem a seção 0.3.1 vazia")

    def test_a_one_line_comment_does_not_hide_the_items_after_it(self):
        path = self.r.repo / "CHANGELOG.md"
        path.write_text(path.read_text(encoding="utf-8").replace("### Fixed\n- x\n", "<!-- - a -->\n### Fixed\n- x\n"), encoding="utf-8")
        self.r.git("commit", "-q", "-am", "comentário de uma linha e um item")
        self.r.git("tag", "-f", "-a", "v0.3.1", "-m", "REau 0.3.1")
        done = self.r.run("0.3.1")
        self.assertNotIn("vazia", done.stdout + done.stderr)

    def test_notes_that_do_not_name_the_version_stop(self):
        self.r.notes.write_text("Notas de outra versão, a 0.3.0.\n", encoding="utf-8")
        done = self.r.run("0.3.1", "--publicar", "--notas", str(self.r.notes))
        self.assertStopped(done, "não citam a versão 0.3.1")

    def test_notes_that_link_a_file_of_another_tag_stop(self):
        self.r.notes.write_text("REau 0.3.1. [CHANGELOG](https://example.org/p/blob/v0.3.0/CHANGELOG.md)\n", encoding="utf-8")
        done = self.r.run("0.3.1", "--publicar", "--notas", str(self.r.notes))
        self.assertStopped(done, "citam um arquivo da tag v0.3.0 (CHANGELOG.md), e a release é a v0.3.1")

    def test_notes_that_link_a_file_the_tag_does_not_have_stop(self):
        self.r.notes.write_text("REau 0.3.1. [x](https://example.org/p/blob/v0.3.1/CHANGELOG.fr.md)\n", encoding="utf-8")
        done = self.r.run("0.3.1", "--publicar", "--notas", str(self.r.notes))
        self.assertStopped(done, "citam CHANGELOG.fr.md, que não existe na tag v0.3.1")

    def test_a_link_with_an_anchor_a_query_a_bracket_or_a_final_punctuation_is_the_same_file(self):
        for ending in ("#section", ".", ">", "?plain=1", ",", "#a?b.", ")", "\"", "]", ";"):
            with self.subTest(ending=ending):
                if not (self.r.repo / "build").exists():
                    self.r.built()
                self.r.notes.write_text(f"REau 0.3.1. <https://example.org/p/blob/v0.3.1/CHANGELOG.md{ending} fim\n", encoding="utf-8")
                done = self.r.run("0.3.1", "--publicar", "--notas", str(self.r.notes))
                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertIn("ok: as notas citam a versão 0.3.1", done.stdout)

    def test_a_link_to_a_missing_file_still_stops_with_an_anchor_or_a_final_dot(self):
        for ending in ("#section", ".", "?plain=1", ">"):
            with self.subTest(ending=ending):
                self.r.log.unlink(missing_ok=True)
                self.r.notes.write_text(f"REau 0.3.1. https://example.org/p/blob/v0.3.1/NAO-HA.md{ending}\n", encoding="utf-8")
                done = self.r.run("0.3.1", "--publicar", "--notas", str(self.r.notes))
                self.assertStopped(done, "citam NAO-HA.md, que não existe na tag v0.3.1")

    def test_a_notes_file_that_does_not_exist_stops_even_without_publishing(self):
        done = self.r.run("0.3.1", "--notas", str(self.r.tmp / "nao-ha.md"))
        self.assertStopped(done, "o arquivo de notas não existe ou está vazio")

    def test_a_relative_notes_path_is_taken_from_where_the_script_was_called(self):
        # The script enters the repository's root; the notes are given from the folder the maintainer is in (the tests run it from the temporary folder).
        self.r.built()
        done = self.r.run("0.3.1", "--publicar", "--notas", self.r.notes.name)
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn(f"--notes-file {self.r.notes} ", " ".join(c for c in self.r.calls() if c.startswith("gh")) + " ")

    def test_notes_with_the_right_links_pass(self):
        self.r.notes.write_text("REau 0.3.1. [a](https://example.org/p/blob/v0.3.1/CHANGELOG.md) [b](https://example.org/p/blob/v0.3.1/CHANGELOG.es.md)\n", encoding="utf-8")
        self.r.built()
        done = self.r.run("0.3.1", "--publicar", "--notas", str(self.r.notes))
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("ok: as notas citam a versão 0.3.1", done.stdout)

    def test_a_missing_key_variable_stops_naming_only_the_variable(self):
        done = self.r.run("0.3.1", remove=("REAU_KEY_PASSWORD",))
        self.assertStopped(done, "REAU_KEY_PASSWORD")
        self.assertNotIn("REAU_KEY_ALIAS", done.stderr)
        for secret in SECRETS.values():
            self.assertNotIn(secret, done.stdout + done.stderr)

    def test_several_missing_variables_are_all_named_and_no_value_leaks(self):
        done = self.r.run("0.3.1", env={"REAU_KEY_ALIAS": ""}, remove=("REAU_KEYSTORE_PASSWORD",))
        self.assertStopped(done, "REAU_KEY_ALIAS REAU_KEYSTORE_PASSWORD")
        for secret in SECRETS.values():
            self.assertNotIn(secret, done.stdout + done.stderr)

    def test_a_keystore_that_is_not_a_file_stops_without_printing_its_path(self):
        done = self.r.run("0.3.1", env={"REAU_KEYSTORE": str(self.r.tmp / "nao-existe.jks")})
        self.assertStopped(done, "REAU_KEYSTORE não é um arquivo")
        self.assertNotIn("nao-existe", done.stdout + done.stderr)

    def test_a_relative_keystore_path_stops(self):
        self.assertStopped(self.r.run("0.3.1", env={"REAU_KEYSTORE": "chave.jks"}), "ABSOLUTO")

    def test_publishing_without_notes_is_a_usage_error_before_any_check(self):
        done = self.r.run("0.3.1", "--publicar")
        self.assertEqual(2, done.returncode)
        self.assertIn("--notas", done.stderr)
        self.assertEqual([], self.r.calls())

    def test_a_bad_version_or_option_is_a_usage_error(self):
        for args in (("v0.3.1",), ("0.3",), (), ("0.3.1", "--nada"), ("0.3.1", "--apk", "x.apk"), ("0.3.1", "--so-conferir")):
            with self.subTest(args=args):
                self.assertEqual(2, self.r.run(*args).returncode)


class RefusedAfterBuildingTest(ReleaseCase):
    def test_a_different_certificate_stops_and_nothing_is_copied_or_sent(self):
        fake_apksigner(self.r.sdk / "build-tools" / "36.1.0" / "apksigner", OTHER)
        done = self.r.run("0.3.1")
        self.assertStopped(done, "o certificado do APK não é o do projeto", compiled=True)
        self.assertIn(OTHER, done.stderr)
        self.assertFalse(self.r.called("audit"))

    def test_a_signature_without_v2_stops(self):
        fake_apksigner(self.r.sdk / "build-tools" / "36.1.0" / "apksigner", OFFICIAL, v2=False)
        self.assertStopped(self.r.run("0.3.1"), "não confirma a assinatura v2", compiled=True)

    def test_the_newest_build_tools_by_version_number_is_the_one_used(self):
        done = self.r.run("0.3.1")
        self.assertEqual(0, done.returncode, done.stderr)
        self.assertEqual(1, sum(1 for c in self.r.calls() if c.startswith("apksigner")))
        self.assertIn("apksigner verify --verbose --print-certs", " ".join(self.r.calls()))

    def test_no_apksigner_stops(self):
        done = self.r.run("0.3.1", env={"ANDROID_HOME": str(self.r.tmp / "vazio")})
        self.assertStopped(done, "não achei o apksigner", compiled=True)

    def test_an_apk_built_at_another_commit_stops_before_the_copy_and_says_both(self):
        done = self.r.run("0.3.1", env={"FAKE_APK_GIT_COMMIT": "f4159745aaaa"})
        self.assertStopped(done, 'o APK foi montado no commit "f4159745aaaa"', compiled=True)
        self.assertIn(self.r.head()[:12], done.stderr)
        self.assertFalse(self.r.called("audit"))

    def test_an_apk_with_no_git_commit_stops(self):
        self.assertStopped(self.r.run("0.3.1", env={"FAKE_APK_GIT_COMMIT": "?"}), 'o APK foi montado no commit "?"', compiled=True)

    def test_an_apk_whose_textproto_has_no_revision_stops_and_says_to_build_in_a_clone(self):
        done = self.r.run("0.3.1", env={"FAKE_APK_REVISION": ""})
        self.assertStopped(done, "NO_VALID_GIT_FOUND", compiled=True)
        self.assertIn("monte num clone", done.stderr)

    def test_an_apk_whose_textproto_names_another_commit_stops(self):
        done = self.r.run("0.3.1", env={"FAKE_APK_REVISION": "f" * 40})
        self.assertStopped(done, "o revision gravado no APK é ffffffffffff", compiled=True)

    def test_the_commit_read_is_compared_with_the_tag_not_with_the_head_alone(self):
        # The tag is on the HEAD here; the comparison uses the tag's commit, and a short commit that merely begins alike does not pass.
        done = self.r.run("0.3.1", env={"FAKE_APK_GIT_COMMIT": self.r.head()[:11]})
        self.assertStopped(done, "o APK foi montado no commit", compiled=True)

    def test_an_apk_whose_commit_cannot_be_read_stops(self):
        self.assertStopped(self.r.run("0.3.1", env={"FAKE_COMMIT_EXIT": "1"}), "não consegui ler o commit gravado no APK", compiled=True)

    def test_the_commit_is_read_with_the_dexdump_of_the_same_build_tools_as_the_apksigner(self):
        done = self.r.run("0.3.1")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        read = [c for c in self.r.calls() if c.startswith("commit ")]
        self.assertEqual(1, len(read), self.r.calls())
        self.assertTrue(read[0].endswith(f"--dexdump {self.r.sdk}/build-tools/36.1.0/dexdump"), read)

    def test_an_audit_that_finds_something_new_stops_before_the_copy(self):
        done = self.r.run("0.3.1", env={"FAKE_AUDIT_EXIT": "1"})
        self.assertStopped(done, "a auditoria do APK acusou algo", compiled=True)

    def test_a_failed_build_stops_and_no_old_apk_is_taken(self):
        old = self.r.repo / "app" / "build" / "outputs" / "apk" / "release"
        old.mkdir(parents=True)
        (old / "app-release.apk").write_bytes(b"velho")
        done = self.r.run("0.3.1", env={"FAKE_GRADLE_FAILS": "1"})
        self.assertStopped(done, "o Gradle falhou", compiled=True)


class ReleaseRunTest(ReleaseCase):
    def test_it_builds_checks_copies_and_sums_without_publishing(self):
        done = self.r.run("0.3.1")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["gradlew --no-build-cache clean :app:assembleRelease"], [c for c in self.r.calls() if c.startswith("gradlew")])
        out = self.r.repo / "build" / "release-0.3.1"
        self.assertEqual(["REau.apk", "SHA256SUMS"], sorted(p.name for p in out.iterdir()))
        self.assertEqual(b"APK de mentira", (out / "REau.apk").read_bytes())
        # SHA256SUMS lists the one APK, and `sha256sum -c` checks it
        sums = {line.split()[1]: line.split()[0] for line in (out / "SHA256SUMS").read_text(encoding="utf-8").splitlines()}
        self.assertEqual({"REau.apk"}, set(sums))
        checked = subprocess.run(["sha256sum", "-c", "SHA256SUMS"], cwd=out, capture_output=True, text=True)
        self.assertEqual(0, checked.returncode, checked.stderr)
        self.assertFalse(self.r.called("gh"))
        self.assertIn("gh release create v0.3.1 --draft --verify-tag --title REau\\ 0.3.1 --notes-file NOTAS.md", done.stdout)
        self.assertIn(self.r.git("rev-parse", "HEAD"), done.stdout)
        self.assertIn(OFFICIAL, done.stdout)
        self.assertIn("sha256sum -c", done.stdout)
        self.assertEqual("", self.r.git("status", "--porcelain"))
        for secret in SECRETS.values():
            self.assertNotIn(secret, done.stdout + done.stderr)

    def test_a_pilot_version_with_a_three_digit_patch_is_released_like_any_other(self):
        # 0.3.100 (versionCode 30_039_910, the pilots' exception to the formula): the name has three digits in the patch, the section and the tag are found by it whole,
        # and the 0.3.1 section of the same changelog is not taken for it (nor the other way round).
        (self.r.repo / "app" / "build.gradle.kts").write_text('val appVersionName = "0.3.100"\nval releaseVersionCode = 30_039_910\n', encoding="utf-8")
        for name in ("CHANGELOG.md", "CHANGELOG.pt-br.md", "CHANGELOG.es.md"):
            path = self.r.repo / name
            path.write_text(path.read_text(encoding="utf-8").replace("## [0.3.1] - 2026-12-01", "## [0.3.100] - 2026-12-01\n\n### Fixed\n- y\n\n## [0.3.1] - 2026-11-30"), encoding="utf-8")
        self.r.git("commit", "-q", "-am", "pilot 0.3.100")
        self.r.git("tag", "-a", "v0.3.100", "-m", "REau 0.3.100")
        done = self.r.run("0.3.100", env={"FAKE_APK_VERSION": "0.3.100"})
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["REau.apk", "SHA256SUMS"], sorted(p.name for p in (self.r.repo / "build" / "release-0.3.100").iterdir()))
        # The shorter name must not be satisfied by the longer one's section: 0.3.10 has none.
        short = self.r.run("0.3.10")
        self.assertEqual(1, short.returncode, short.stdout + short.stderr)
        self.assertIn("a tag v0.3.10", short.stderr)

    def test_the_output_folder_can_be_chosen(self):
        out = self.r.tmp / "minha-saida"
        done = self.r.run("0.3.1", "--saida", str(out))
        self.assertEqual(0, done.returncode, done.stderr)
        self.assertTrue((out / "REau.apk").is_file())
        self.assertFalse((self.r.repo / "build").exists())

    def test_publishing_creates_a_draft_of_the_tag_with_the_two_files(self):
        self.r.built()
        done = self.r.run("0.3.1", "--publicar", "--notas", str(self.r.notes))
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        out = self.r.repo / "build" / "release-0.3.1"
        self.assertEqual(
            [f"gh release create v0.3.1 --draft --verify-tag --title REau 0.3.1 --notes-file {self.r.notes} {out}/REau.apk {out}/SHA256SUMS"],
            [c for c in self.r.calls() if c.startswith("gh")])

    def test_only_check_runs_the_checks_on_a_built_apk_and_does_not_build_copy_or_send(self):
        done = self.r.run("0.3.1", "--so-conferir", "--apk", str(self.r.apk))
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertFalse(self.r.called("gradlew"))
        self.assertFalse(self.r.called("gh"))
        self.assertTrue(self.r.called("apksigner"))
        self.assertTrue(self.r.called(f"audit {self.r.apk}"))
        self.assertFalse((self.r.repo / "build").exists())

    def test_only_check_still_does_the_tree_tag_version_and_key_checks(self):
        (self.r.repo / "sobra.txt").write_text("x", encoding="utf-8")
        self.assertEqual(1, self.r.run("0.3.1", "--so-conferir", "--apk", str(self.r.apk)).returncode)
        (self.r.repo / "sobra.txt").unlink()
        done = self.r.run("0.3.1", "--so-conferir", "--apk", str(self.r.apk), remove=("REAU_KEYSTORE_PASSWORD",))
        self.assertEqual(1, done.returncode)
        self.assertIn("REAU_KEYSTORE_PASSWORD", done.stderr)
        self.assertFalse(self.r.called("apksigner"))

    def test_only_check_takes_a_relative_apk_path_from_where_the_script_was_called(self):
        done = self.r.run("0.3.1", "--so-conferir", "--apk", self.r.apk.name)
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertTrue(self.r.called(f"audit {self.r.apk}"), self.r.calls())

    def test_only_check_with_an_apk_of_another_commit_stops(self):
        done = self.r.run("0.3.1", "--so-conferir", "--apk", str(self.r.apk), env={"FAKE_APK_GIT_COMMIT": "f4159745aaaa"})
        self.assertEqual(1, done.returncode)
        self.assertIn("o APK foi montado no commit", done.stderr)

    def test_only_check_with_another_certificate_stops(self):
        fake_apksigner(self.r.sdk / "build-tools" / "36.1.0" / "apksigner", OTHER)
        done = self.r.run("0.3.1", "--so-conferir", "--apk", str(self.r.apk))
        self.assertEqual(1, done.returncode)
        self.assertIn("não é o do projeto", done.stderr)


class TestedApkTest(ReleaseCase):
    """Two rounds: the first builds from scratch and keeps the APK to be tried on the phone; --publicar sends that very file and builds nothing."""

    def publish(self, **kwargs):
        return self.r.run("0.3.1", "--publicar", "--notas", str(self.r.notes), **kwargs)

    def assertNotSent(self, done, message: str):
        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertIn(message, done.stderr)
        self.assertFalse(self.r.called("gradlew"), self.r.calls())
        self.assertFalse(self.r.called("gh"), self.r.calls())

    def test_the_build_is_clean_and_without_the_build_cache_and_comes_before_the_checks(self):
        done = self.r.run("0.3.1")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        calls = self.r.calls()
        build = calls.index("gradlew --no-build-cache clean :app:assembleRelease")
        self.assertLess(build, next(i for i, c in enumerate(calls) if c.startswith("apksigner")))

    def test_what_is_published_is_byte_for_byte_the_apk_of_the_first_round(self):
        out = self.r.built()
        tested = (out / "REau.apk").read_bytes()
        sums = (out / "SHA256SUMS").read_bytes()
        done = self.publish(env={"FAKE_APK_CONTENT": "outra compilacao"})
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertFalse(self.r.called("gradlew"), self.r.calls())
        self.assertEqual(tested, Path(f"{self.r.log}.enviado").read_bytes())
        self.assertEqual((tested, sums), ((out / "REau.apk").read_bytes(), (out / "SHA256SUMS").read_bytes()))
        # the checks run on that file, not on what is in app/build
        self.assertIn(f"audit {out}/REau.apk", self.r.calls())
        self.assertIn(f"apksigner verify --verbose --print-certs {out}/REau.apk", self.r.calls())

    def test_publishing_without_a_first_round_is_refused_and_builds_nothing(self):
        self.assertNotSent(self.publish(), "não há APK pronto em")

    def test_publishing_takes_the_folder_chosen_with_saida(self):
        out = self.r.tmp / "minha-saida"
        self.r.run("0.3.1", "--saida", str(out))
        self.r.log.unlink()
        self.assertNotSent(self.publish(), "não há APK pronto em")
        done = self.r.run("0.3.1", "--saida", str(out), "--publicar", "--notas", str(self.r.notes))
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn(f"{out}/REau.apk {out}/SHA256SUMS", "\n".join(self.r.calls()))

    def test_a_swapped_apk_is_refused(self):
        out = self.r.built()
        (out / "REau.apk").write_bytes(b"outro APK")
        self.assertNotSent(self.publish(), "não é o do SHA256SUMS")

    def test_missing_or_edited_sums_are_refused(self):
        out = self.r.built()
        sums = (out / "SHA256SUMS").read_text(encoding="utf-8")
        (out / "SHA256SUMS").write_text(sums + sums.replace("REau.apk", "outro.apk"), encoding="utf-8")
        self.assertNotSent(self.publish(), "não é o do SHA256SUMS")
        (out / "SHA256SUMS").unlink()
        self.assertNotSent(self.publish(), "não há " + str(out / "SHA256SUMS"))

    def test_a_missing_apk_with_the_sums_left_is_refused(self):
        out = self.r.built()
        (out / "REau.apk").unlink()
        self.assertNotSent(self.publish(), "não há APK pronto em")

    def test_an_apk_of_another_commit_is_refused(self):
        self.r.built()
        self.assertNotSent(self.publish(env={"FAKE_APK_GIT_COMMIT": "f4159745aaaa"}), 'o APK foi montado no commit "f4159745aaaa"')
        self.assertNotSent(self.publish(env={"FAKE_APK_REVISION": "f" * 40}), "o revision gravado no APK é ffffffffffff")

    def test_after_the_tag_moves_the_apk_of_the_old_commit_is_refused(self):
        old = self.r.head()
        self.r.built()
        (self.r.repo / "novo.txt").write_text("x", encoding="utf-8")
        self.r.git("add", "-A")
        self.r.git("commit", "-q", "-m", "conserto")
        self.r.git("tag", "-f", "-a", "v0.3.1", "-m", "REau 0.3.1")
        self.assertNotSent(self.publish(env={"FAKE_APK_GIT_COMMIT": old[:12], "FAKE_APK_REVISION": old}), "o APK foi montado no commit")

    def test_an_apk_of_another_version_certificate_or_audit_is_refused(self):
        self.r.built()
        self.assertNotSent(self.publish(env={"FAKE_APK_VERSION": "0.3.0"}), 'o APK é da versão "0.3.0", não da 0.3.1')
        self.assertNotSent(self.publish(env={"FAKE_APK_VERSION": "0.3.10"}), "não da 0.3.1")
        self.assertNotSent(self.publish(env={"FAKE_AUDIT_EXIT": "1"}), "a auditoria do APK acusou")
        fake_apksigner(self.r.sdk / "build-tools" / "36.1.0" / "apksigner", OTHER)
        self.assertNotSent(self.publish(), "não é o do projeto")

    def test_the_version_is_checked_in_the_first_round_too_and_nothing_is_kept(self):
        done = self.r.run("0.3.1", env={"FAKE_APK_VERSION": "0.3.0"})
        self.assertStopped(done, 'o APK é da versão "0.3.0"', compiled=True)

    def test_a_new_build_does_not_replace_the_apk_that_may_have_been_tested(self):
        out = self.r.built()
        done = self.r.run("0.3.1", env={"FAKE_APK_CONTENT": "outra compilacao"})
        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertIn("já há outro APK em", done.stderr)
        self.assertEqual(b"APK de mentira", (out / "REau.apk").read_bytes())
        self.assertEqual(0, self.publish().returncode)


class DryRunTest(ReleaseCase):
    """--ensaio (and --dry-run): the whole path, with the checks and the build for real and nothing that changes the repository, the output
    folder or GitHub. git and gh on the PATH are guards that log every call and fail on anything that changes something."""

    def setUp(self):
        super().setUp()
        self.r.guard_git()
        # The dry run builds with the debug key, so its APK carries another certificate than the project's (the official one would stop it, below).
        fake_apksigner(self.r.sdk / "build-tools" / "36.1.0" / "apksigner", OTHER)
        self.before = (self.r.git("rev-parse", "HEAD"), self.r.git("tag", "--list"), self.r.git("status", "--porcelain"))

    def assertNothingChanged(self, done):
        self.assertFalse(any("PROIBIDO" in c for c in self.r.calls()), self.r.calls())
        self.assertFalse(self.r.called("gh"), self.r.calls())
        self.assertFalse((self.r.repo / "build").exists())
        self.assertFalse(self.r.called("git commit") or self.r.called("git push") or self.r.called("git merge"))
        self.assertEqual(self.before, (self.r.git("rev-parse", "HEAD"), self.r.git("tag", "--list"), self.r.git("status", "--porcelain")))
        for secret in SECRETS.values():
            self.assertNotIn(secret, done.stdout + done.stderr)

    def test_it_runs_the_checks_and_the_build_but_only_prints_what_changes_things(self):
        done = self.r.run("0.3.1", "--ensaio")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertNothingChanged(done)
        self.assertTrue(self.r.called("git status"))
        self.assertTrue(self.r.called("gradlew"))
        self.assertTrue(self.r.called("apksigner"))
        self.assertTrue(self.r.called("audit"))
        out = self.r.repo / "build" / "release-0.3.1"
        self.assertIn(f"[ensaio] faria: mkdir -p {out}", done.stdout)
        self.assertIn(f"[ensaio] faria: cp -f {self.r.repo}/app/build/outputs/apk/release/app-release.apk {out}/REau.apk", done.stdout)
        self.assertIn(f"[ensaio] faria: (cd {out} && sha256sum REau.apk > SHA256SUMS)", done.stdout)
        self.assertIn("Ensaio terminado: nada foi publicado.", done.stdout)
        self.assertIn("Sem --publicar: nada foi enviado", done.stdout)

    def test_dry_run_is_a_synonym(self):
        done = self.r.run("0.3.1", "--dry-run")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("Ensaio terminado: nada foi publicado.", done.stdout)
        self.assertNothingChanged(done)

    def test_the_release_key_is_never_given_to_the_build_and_the_debug_key_is_asked_for(self):
        done = self.r.run("0.3.1", "--ensaio")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("gradlew -PreauDebugSigned=true --no-build-cache clean :app:assembleRelease", self.r.calls())
        self.assertIn("env REAU_KEYSTORE=vazio REAU_KEY_PASSWORD=vazio", self.r.calls())
        self.assertNotIn(str(self.r.keystore), "\n".join(self.r.calls()))

    def test_the_certificate_of_the_debug_key_is_not_a_problem_and_the_official_one_is_named(self):
        fake_apksigner(self.r.sdk / "build-tools" / "36.1.0" / "apksigner", OTHER)
        done = self.r.run("0.3.1", "--ensaio")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn(OTHER, done.stdout)
        self.assertIn(f"exige o certificado do projeto: {OFFICIAL}", done.stdout)

    def test_the_project_certificate_in_a_dry_run_stops_it(self):
        # The release key must never reach the dry run's build: if the APK comes out with the project's certificate, it got there some other way.
        fake_apksigner(self.r.sdk / "build-tools" / "36.1.0" / "apksigner", OFFICIAL)
        done = self.r.run("0.3.1", "--ensaio")
        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertIn("saiu assinado com o certificado do projeto", done.stderr)
        self.assertIn("Ensaio interrompido: nada foi publicado.", done.stderr)
        self.assertNothingChanged(done)

    def test_a_description_in_the_callers_environment_is_not_printed(self):
        done = self.r.run("0.3.1", "--ensaio", env={"DESCRICAO": "texto de fora"})
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertNotIn("texto de fora", done.stdout)

    def test_publishing_only_prints_the_gh_command(self):
        done = self.r.run("0.3.1", "--ensaio", "--publicar", "--notas", str(self.r.notes))
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertNothingChanged(done)
        out = self.r.repo / "build" / "release-0.3.1"
        self.assertIn(f"[ensaio] faria: gh release create v0.3.1 --draft --verify-tag --title REau\\ 0.3.1 --notes-file {self.r.notes} "
                      f"{out}/REau.apk {out}/SHA256SUMS", done.stdout)
        self.assertIn("Ensaio terminado: nada foi publicado.", done.stdout)
        self.assertNotIn("rascunho criado", done.stdout)

    def test_the_output_folder_is_not_created_even_when_chosen(self):
        out = self.r.tmp / "minha-saida"
        done = self.r.run("0.3.1", "--ensaio", "--saida", str(out))
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertFalse(out.exists())
        self.assertIn(f"[ensaio] faria: mkdir -p {out}", done.stdout)
        self.assertNothingChanged(done)

    def test_problems_do_not_stop_it_but_are_listed_and_the_exit_is_1(self):
        self.r.git("tag", "-d", "v0.3.1")
        self.before = (self.r.git("rev-parse", "HEAD"), self.r.git("tag", "--list"), self.r.git("status", "--porcelain"))
        (self.r.repo / "sobra.txt").write_text("x", encoding="utf-8")
        self.before = self.before[:2] + (self.r.git("status", "--porcelain"),)
        done = self.r.run("0.3.1", "--ensaio", "--publicar", "--notas", str(self.r.notes), remove=("REAU_KEY_PASSWORD",))
        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertNothingChanged(done)
        self.assertIn("não está limpa", done.stderr)
        self.assertIn("a tag v0.3.1 não existe", done.stderr)
        self.assertIn("REAU_KEY_PASSWORD", done.stderr)
        self.assertIn("Pendências", done.stdout)
        self.assertIn("Ensaio terminado: nada foi publicado.", done.stdout)
        self.assertTrue(self.r.called("gradlew"))

    def test_an_apk_of_another_commit_is_a_pending_item_of_the_dry_run(self):
        done = self.r.run("0.3.1", "--ensaio", env={"FAKE_APK_GIT_COMMIT": "f4159745aaaa", "FAKE_APK_REVISION": ""})
        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertNothingChanged(done)
        self.assertIn("Pendências", done.stdout)
        self.assertIn('o APK foi montado no commit "f4159745aaaa"', done.stdout)
        self.assertIn("NO_VALID_GIT_FOUND", done.stdout)

    def test_the_apk_is_compared_with_the_tags_commit_even_when_the_head_is_another(self):
        # The tag stays on the old commit and the HEAD moves on (the tree is clean): the pending item is the tag, and an APK of the tag's commit has none of its own.
        tag_commit = self.r.head()
        (self.r.repo / "novo.txt").write_text("x", encoding="utf-8")
        self.r.git("add", "-A")
        self.r.git("commit", "-q", "-m", "depois da tag")
        self.before = (self.r.git("rev-parse", "HEAD"), self.r.git("tag", "--list"), self.r.git("status", "--porcelain"))
        done = self.r.run("0.3.1", "--ensaio", env={"FAKE_APK_GIT_COMMIT": tag_commit[:12], "FAKE_APK_REVISION": tag_commit})
        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertIn("a tag v0.3.1 aponta para", done.stderr)
        self.assertNotIn("o APK foi montado no commit", done.stdout + done.stderr)
        self.assertNotIn("o revision gravado no APK", done.stdout + done.stderr)
        self.assertIn(f"ok: o APK foi montado em {tag_commit[:12]}", done.stdout)
        head = self.r.git("rev-parse", "HEAD")
        done = self.r.run("0.3.1", "--ensaio", env={"FAKE_APK_GIT_COMMIT": head[:12], "FAKE_APK_REVISION": head})
        self.assertIn(f"o APK foi montado no commit \"{head[:12]}\"", done.stdout)
        self.assertIn(f"a tag v0.3.1 está em {tag_commit[:12]}", done.stdout)

    def test_a_failed_build_still_stops_and_says_nothing_was_published(self):
        done = self.r.run("0.3.1", "--ensaio", env={"FAKE_GRADLE_FAILS": "1"})
        self.assertEqual(1, done.returncode)
        self.assertIn("o Gradle falhou", done.stderr)
        self.assertIn("Ensaio interrompido: nada foi publicado.", done.stderr)
        self.assertNothingChanged(done)

    def test_it_does_not_combine_with_only_check_and_the_help_names_it(self):
        done = self.r.run("0.3.1", "--ensaio", "--so-conferir", "--apk", str(self.r.apk))
        self.assertEqual(2, done.returncode)
        self.assertEqual([], self.r.calls())
        helped = self.r.run("--help")
        self.assertEqual(0, helped.returncode)
        self.assertIn("--ensaio", helped.stderr)
        self.assertIn("--dry-run", helped.stderr)

    def test_without_the_dry_run_the_guards_would_have_been_hit(self):
        """Proves the guard works: the real run calls gh, so the test above that finds no gh call means something."""
        fake_apksigner(self.r.sdk / "build-tools" / "36.1.0" / "apksigner", OFFICIAL)  # a real run is signed with the release key
        self.r.built()
        done = self.r.run("0.3.1", "--publicar", "--notas", str(self.r.notes))
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertTrue(self.r.called("gh release create"))

    def test_the_summary_sends_the_draft_to_the_publishing_script_and_not_to_the_publish_button_of_the_site(self):
        fake_apksigner(self.r.sdk / "build-tools" / "36.1.0" / "apksigner", OFFICIAL)
        self.r.built()
        done = self.r.run("0.3.1", "--publicar", "--notas", str(self.r.notes))
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("scripts/publicar_release.sh 0.3.1", done.stdout)
        self.assertIn('NÃO com o botão "Publish" do site', done.stdout)
        self.assertIn("a release sairia mutável", done.stdout)
        # the script's own header says it too, and it never publishes the draft by itself
        header = "\n".join(line for line in (Path(__file__).resolve().parent / "release.sh").read_text(encoding="utf-8").splitlines() if line.startswith("#"))
        self.assertIn("scripts/publicar_release.sh <versão>", header)
        self.assertFalse(self.r.called("gh release edit"), self.r.calls())


FIXED = "https://github.com/Murkiriel/reau/releases/latest"   # the Release page: where the READMEs lead
DIRECT = "https://github.com/Murkiriel/reau/releases/latest/download/REau.apk"   # the direct file link: the main button of the site
BUTTON = f'<a class="btn p" href="{DIRECT}">APK</a>'
STUCK = "https://github.com/Murkiriel/reau/releases/download/v0.3.0/REau-0.3.0.apk"
DEV = "https://github.com/Murkiriel/reau/releases/download/dev-build/REau-Dev.apk"


class DownloadLinksTest(ReleaseCase):
    """Step 2c: the download links of the site and of the READMEs are right: the button of the home and install pages downloads the APK, the READMEs lead to the Release page, none is stuck to a version, none naming another version's APK."""

    def write(self, name: str, text: str) -> None:
        path = self.r.repo / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
        self.r.git("add", "-A")
        self.r.git("commit", "-q", "-m", "links")
        self.r.git("tag", "-f", "-a", "v0.3.1", "-m", "REau 0.3.1")

    def test_the_release_page_link_with_the_dev_and_tag_links_and_the_apk_names_in_the_text_passes(self):
        self.write("docs/pt/index.html", f'{BUTTON} <a href="https://github.com/Murkiriel/reau/releases">Releases</a> '
                   '<a href="https://github.com/Murkiriel/reau/releases/tag/v0.3.0">notas</a> <a href="https://github.com/Murkiriel/reau/releases">todas</a>')
        self.write("README.md", f"Install the [APK]({FIXED}). Install `REau.apk`.\n")
        done = self.r.run("0.3.1")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("ok: os links de baixar do site e dos READMEs estão certos: o botão do site baixa o APK direto, os READMEs levam à página da release, nenhum preso a uma versão", done.stdout)

    def test_a_tree_with_no_site_and_no_readme_has_nothing_to_check(self):
        done = self.r.run("0.3.1")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("ok: os links de baixar", done.stdout)

    def test_the_link_of_the_dev_pre_release_is_not_a_link_stuck_to_a_version(self):
        self.write("docs/en/install.html", f'{BUTTON} <a href="{DEV}">REau-Dev.apk</a> <a href="https://github.com/Murkiriel/reau/releases/tag/dev-build">Dev</a>')
        self.write("README.md", f"[APK]({FIXED}) and [Dev]({DEV}).\n")
        done = self.r.run("0.3.1")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)

    def test_a_link_stuck_to_an_old_version_stops_before_the_build_and_says_the_file_and_the_fix(self):
        self.write("docs/en/install.html", f'<p><a class="btn p" href="{STUCK}">Download the APK</a></p>')
        done = self.r.run("0.3.1")
        self.assertStopped(done, "há link de download preso a uma versão")
        self.assertIn("docs/en/install.html:1:", done.stderr)
        self.assertIn(f"Troque por {FIXED} (no botão do site, {DIRECT}) com:", done.stderr)
        self.assertIn("sed -i -E", done.stderr)
        self.assertIn(f"#{FIXED}#g", done.stderr)

    def test_the_sed_it_suggests_turns_the_stuck_link_into_the_release_page_one_and_leaves_the_dev_link(self):
        self.write("docs/en/install.html", f'<a class="btn p" href="{STUCK}">b</a> <a href="{STUCK}">x</a> <a href="{DEV}">y</a> <a href="https://github.com/Murkiriel/reau/releases/download/v1.2.3/REau.apk">z</a>')
        done = self.r.run("0.3.1")
        command = next(line for line in done.stderr.splitlines() if "sed -i -E" in line)
        expression = command.split("sed -i -E '", 1)[1].split("' docs/", 1)[0]
        page = self.r.repo / "docs/en/install.html"
        subprocess.run(["sed", "-i", "-E", expression, str(page)], check=True)
        self.assertEqual(f'<a class="btn p" href="{DIRECT}">b</a> <a href="{FIXED}">x</a> <a href="{DEV}">y</a> <a href="{FIXED}">z</a>', page.read_text(encoding="utf-8"))

    def test_a_readme_that_promises_the_direct_file_link_stops_and_the_sed_it_suggests_fixes_it(self):
        for name in ("README.md", "README.es.md"):
            with self.subTest(name=name):
                self.r.log.unlink(missing_ok=True)
                self.write(name, f'<a href="{FIXED}">ok</a> <a class="btn p" href="{DIRECT}">Baixar o APK</a>\n')
                done = self.r.run("0.3.1")
                self.assertStopped(done, "há README que promete o download direto")
                self.assertIn(f"{name}:1:", done.stderr)
                command = next(line for line in done.stderr.splitlines() if "sed -i -E" in line and "latest/download" in line)
                expression = command.split("sed -i -E '", 1)[1].split("' README", 1)[0]
                page = self.r.repo / name
                subprocess.run(["sed", "-i", "-E", expression, str(page)], check=True)
                self.assertEqual(f'<a href="{FIXED}">ok</a> <a class="btn p" href="{FIXED}">Baixar o APK</a>\n', page.read_text(encoding="utf-8"))
                self.write(name, f'<a href="{FIXED}">ok</a>\n')

    def test_the_direct_file_link_in_a_page_other_than_the_site_and_the_readmes_is_not_the_script_s_business(self):
        self.write("README.md", f"[APK]({FIXED})\n")
        self.write("CONTRIBUTING.md", f"The app's button uses {DIRECT}.\n")
        self.assertEqual(0, self.r.run("0.3.1").returncode)

    def test_a_link_stuck_to_the_version_being_released_stops_too(self):
        # the fixed link is what stays valid in the next release: a link to this version's file would be old as soon as the next one is out
        self.write("README.es.md", "Instala el [APK](https://github.com/Murkiriel/reau/releases/download/v0.3.1/REau-0.3.1.apk).\n")
        self.assertStopped(self.r.run("0.3.1"), "há link de download preso a uma versão")

    def test_every_stuck_link_of_a_language_or_a_readme_is_found(self):
        for name in ("docs/es/faq.html", "docs/index.html", "README.pt-br.md", "docs/pt/pod.html"):
            with self.subTest(name=name):
                self.r.log.unlink(missing_ok=True)
                self.write(name, f"[x]({STUCK})\n")
                self.assertStopped(self.r.run("0.3.1"), "há link de download preso a uma versão")
                self.write(name, f"[x]({FIXED})\n")

    def test_the_readmes_must_carry_the_release_page_link(self):
        for name in ("README.md", "README.pt-br.md", "README.es.md"):
            with self.subTest(name=name):
                self.r.log.unlink(missing_ok=True)
                self.write(name, "<p>sem o link de baixar</p>\n")
                done = self.r.run("0.3.1")
                self.assertStopped(done, f"{name} não traz o link da página da release {FIXED}")
                self.write(name, f"<a href='{FIXED}'>baixar</a>\n")
        self.assertEqual(0, self.r.run("0.3.1").returncode)

    def test_the_main_button_of_the_home_and_install_pages_must_download_the_apk(self):
        for name in ("docs/pt/index.html", "docs/en/index.html", "docs/es/install.html"):
            for text in ("<p>sem o botão</p>", f'<a class="btn p" href="{FIXED}">Baixar o APK</a> <a href="{DIRECT}">aqui</a>'):
                with self.subTest(name=name, text=text):
                    self.r.log.unlink(missing_ok=True)
                    self.write(name, text + "\n")
                    self.assertStopped(self.r.run("0.3.1"), f"{name} não tem o botão que baixa o APK direto, {DIRECT}")
            self.write(name, BUTTON + "\n")
        self.assertEqual(0, self.r.run("0.3.1").returncode)

    def test_the_release_page_link_with_a_trailing_slash_counts_as_the_page_link(self):
        for ending in ("/", "/'", "/ ", "/)"):
            with self.subTest(ending=ending):
                self.r.log.unlink(missing_ok=True)
                self.write("README.md", f"[APK]({FIXED}{ending}\n")
                done = self.r.run("0.3.1")
                self.assertEqual(0, done.returncode, done.stdout + done.stderr)

    def test_a_link_into_latest_download_or_a_longer_name_does_not_count_as_the_page_link(self):
        self.write("README.md", f"[APK]({FIXED}/download/REau.apk)\n")
        self.assertStopped(self.r.run("0.3.1"), "há README que promete o download direto")
        for name, link in (("download of the sums", f"{FIXED}/download/SHA256SUMS"),
                           ("longer name", f"{FIXED}-x"), ("trailing slash then a name", f"{FIXED}/x"), ("double slash", f"{FIXED}//")):
            with self.subTest(name=name):
                self.r.log.unlink(missing_ok=True)
                self.write("README.md", f"[APK]({link}) [Dev]({DEV})\n")
                self.assertStopped(self.r.run("0.3.1"), "README.md não traz o link da página da release")

    def test_a_link_to_a_file_of_the_release_does_not_stand_for_the_release_page(self):
        self.write("README.md", "[APK](https://github.com/Murkiriel/reau/releases/latest/download/SHA256SUMS) [Dev](" + DEV + ")\n")
        self.assertStopped(self.r.run("0.3.1"), "README.md não traz o link da página da release")

    def test_a_page_that_does_not_offer_the_apk_needs_no_link(self):
        self.write("docs/pt/faq.html", "<p>perguntas</p>")
        self.write("docs/pt/privacidade.html", "<p>texto</p>")
        self.assertEqual(0, self.r.run("0.3.1").returncode)

    def test_an_apk_name_with_a_version_in_the_text_stops(self):
        self.write("docs/pt/install.html", f'<p>Baixe o arquivo <code>REau-0.3.0.apk</code>. {BUTTON}</p>')
        done = self.r.run("0.3.1")
        self.assertStopped(done, "citam um APK com a versão no nome")
        self.assertIn("docs/pt/install.html:1:REau-0.3.0.apk", done.stderr)

    def test_the_fixed_name_is_fine(self):
        self.write("docs/pt/install.html", f'<p>REau.apk {BUTTON}</p>')
        self.assertEqual(0, self.r.run("0.3.1").returncode)

    def test_the_name_with_this_very_version_or_a_longer_one_stops_too(self):
        for name in ("REau-&lt;version&gt;.apk", "REau-<versão>.apk", "REau-0.3.1.apk", "REau-10.3.1.apk", "REau-0.3.10.apk", "REau-0.13.1.apk"):
            with self.subTest(name=name):
                self.r.log.unlink(missing_ok=True)
                self.write("docs/pt/install.html", f'<p>{name} {BUTTON}</p>')
                self.assertStopped(self.r.run("0.3.1"), "citam um APK com a versão no nome")

    def test_the_dry_run_lists_it_as_a_pending_item_and_goes_on(self):
        self.write("README.md", f"[APK]({STUCK})\n")
        done = self.r.run("0.3.1", "--ensaio")
        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertIn("PENDÊNCIA (a publicação de verdade pararia aqui): há link de download preso a uma versão", done.stderr)
        self.assertIn("README.md não traz o link da página da release", done.stderr)
        self.assertTrue(self.r.called("gradlew"))


class ShellcheckTest(unittest.TestCase):
    def test_shellcheck_passes_when_it_is_installed(self):
        done = subprocess.run(["shellcheck", "-S", "warning", str(SCRIPT)], capture_output=True, text=True) if _has("shellcheck") else None
        if done is None:
            self.skipTest("shellcheck is not installed")
        self.assertEqual(0, done.returncode, done.stdout)


def _has(command: str) -> bool:
    return any((Path(p) / command).is_file() for p in os.environ.get("PATH", "").split(os.pathsep))


if __name__ == "__main__":
    unittest.main()
