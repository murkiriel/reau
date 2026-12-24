"""Tests for scripts/publicar_release.sh, which publishes the DRAFT that scripts/release.sh --publicar created, with the repository's option
"immutable releases" turned on only while it is published (08/12/2026).

The script runs against a `gh` that is a fake on the PATH. It writes its arguments to a log, so a test can say what was NOT run, and it keeps
the state of the option and of the release in files, so a PUT, a DELETE, a publication and the checks see each other. Nothing here touches the
network or a real release. Run from the repo root:  python3 -B -m unittest discover -s scripts -p "test_publicar_release.py" -v
"""
import os
import shutil
import signal
import stat
import subprocess
import tempfile
import time
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent / "publicar_release.sh"

FAKE_GH = r"""#!/usr/bin/env bash
echo "gh $*" >> "$FAKE_LOG"
if [ "$1" = api ]; then
  case "$*" in
    "api -X PUT repos/Murkiriel/reau/immutable-releases")
      if [ -n "${FAKE_PUT_FAILS:-}" ]; then echo "HTTP 403" >&2; exit 1; fi
      [ -n "${FAKE_PUT_NO_EFFECT:-}" ] || echo true > "$FAKE_OPTION" ;;
    "api -X DELETE repos/Murkiriel/reau/immutable-releases")
      if [ -n "${FAKE_DELETE_FAILS:-}" ]; then echo "HTTP 500" >&2; exit 1; fi
      [ -n "${FAKE_DELETE_NO_EFFECT:-}" ] || echo false > "$FAKE_OPTION" ;;
    "api repos/Murkiriel/reau/immutable-releases --jq .enabled")
      if [ -n "${FAKE_READ_FAILS:-}" ]; then exit 1; fi
      cat "$FAKE_OPTION" ;;
    *) exit 95 ;;
  esac
  exit 0
fi
[ "$1" = release ] || exit 98
case "$2" in
  view)
    if [ -n "${FAKE_VIEW_FAILS:-}" ]; then echo "release not found" >&2; exit 1; fi
    case "$*" in
      *assets*) cat "$FAKE_ASSETS" ;;
      *isDraft*) cat "$FAKE_STATE" ;;
      *isImmutable*)
        if [ -n "${FAKE_IMMUTABLE_FAILS:-}" ]; then exit 1; fi
        if [ -n "${FAKE_FORCE_MUTABLE:-}" ]; then echo false; elif [ -n "${FAKE_IMMUTABLE_ANSWER+x}" ]; then echo "$FAKE_IMMUTABLE_ANSWER"; else cat "$FAKE_IMMUTABLE"; fi ;;
      *) exit 97 ;;
    esac ;;
  edit)
    if [ -n "${FAKE_EDIT_SLEEPS:-}" ]; then touch "$FAKE_STARTED"; sleep 30; fi
    if [ -n "${FAKE_EDIT_FAILS:-}" ]; then exit 1; fi
    echo "false false" > "$FAKE_STATE"
    # a release published while the option is on is born immutable
    if [ "$(cat "$FAKE_OPTION")" = true ]; then echo true > "$FAKE_IMMUTABLE"; else echo false > "$FAKE_IMMUTABLE"; fi ;;
  *) exit 96 ;;
esac
"""


def executable(path: Path, text: str) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")
    path.chmod(path.stat().st_mode | stat.S_IXUSR)
    return path


class Case(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.tmp = Path(self._tmp.name)
        self.bin = self.tmp / "bin"
        self.log = self.tmp / "calls.log"
        self.option = self.tmp / "option.txt"
        self.state = self.tmp / "state.txt"
        self.immutable = self.tmp / "immutable.txt"
        self.assets = self.tmp / "assets.txt"
        self.started = self.tmp / "started"
        self.option.write_text("false\n", encoding="utf-8")
        self.state.write_text("true false\n", encoding="utf-8")  # a draft that is not a pre-release
        self.immutable.write_text("false\n", encoding="utf-8")
        self.assets.write_text("REau.apk\nSHA256SUMS\n", encoding="utf-8")
        executable(self.bin / "gh", FAKE_GH)

    def env(self, extra: dict | None = None) -> dict:
        return {
            **os.environ, "PATH": f"{self.bin}{os.pathsep}{os.environ['PATH']}", "HOME": str(self.tmp / "home"), "FAKE_LOG": str(self.log),
            "FAKE_OPTION": str(self.option), "FAKE_STATE": str(self.state), "FAKE_IMMUTABLE": str(self.immutable), "FAKE_ASSETS": str(self.assets),
            "FAKE_STARTED": str(self.started), **(extra or {}),
        }

    def run_script(self, *args: str, env: dict | None = None):
        return subprocess.run(["bash", str(SCRIPT), *args], env=self.env(env), capture_output=True, text=True, cwd=self.tmp)

    def calls(self) -> list[str]:
        return self.log.read_text(encoding="utf-8").splitlines() if self.log.exists() else []

    def called(self, prefix: str) -> bool:
        return any(c.startswith(prefix) for c in self.calls())

    def written(self) -> list[str]:
        """Every call that changes the option or the release."""
        return [c for c in self.calls() if c.startswith(("gh api -X", "gh release edit"))]

    def option_is(self) -> str:
        return self.option.read_text(encoding="utf-8").strip()

    def assertStopped(self, done, message: str, written: bool = False):
        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertIn(message, done.stderr)
        self.assertEqual(written, bool(self.written()), self.calls())


API = "gh api -X {} repos/Murkiriel/reau/immutable-releases"


class PublishTest(Case):
    def test_it_turns_the_option_on_publishes_the_draft_as_the_latest_checks_it_is_immutable_and_turns_the_option_off(self):
        done = self.run_script("0.5.0")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual([API.format("PUT"), "gh release edit v0.5.0 --draft=false --latest --repo Murkiriel/reau", API.format("DELETE")], self.written())
        self.assertEqual("false", self.option_is())
        self.assertEqual("true", self.immutable.read_text(encoding="utf-8").strip())
        self.assertEqual("false false", self.state.read_text(encoding="utf-8").strip())
        self.assertIn("publicada e imutável", done.stdout)
        self.assertIn("a opção \"immutable releases\" do repositório está desligada de novo", done.stdout)

    def test_the_option_is_confirmed_on_before_the_publication_and_confirmed_off_at_the_end(self):
        self.assertEqual(0, self.run_script("0.5.0").returncode)
        calls = self.calls()
        read = "gh api repos/Murkiriel/reau/immutable-releases --jq .enabled"
        put = calls.index(API.format("PUT"))
        edit = next(i for i, c in enumerate(calls) if c.startswith("gh release edit"))
        delete = calls.index(API.format("DELETE"))
        self.assertEqual(read, calls[put + 1])
        self.assertLess(put + 1, edit)
        self.assertLess(edit, delete)
        self.assertEqual(read, calls[-1], calls)
        immutable = next(i for i, c in enumerate(calls) if "isImmutable" in c)
        self.assertTrue(edit < immutable < delete, calls)

    def test_the_checks_come_before_anything_is_written(self):
        self.assertEqual(0, self.run_script("0.5.0").returncode)
        calls = self.calls()
        first_write = min(i for i, c in enumerate(calls) if c.startswith(("gh api -X", "gh release edit")))
        views = [i for i, c in enumerate(calls) if c.startswith("gh release view")]
        self.assertEqual(2, len([v for v in views if v < first_write]), calls)

    def test_it_never_creates_or_deletes_a_release_or_a_file_or_a_tag(self):
        self.assertEqual(0, self.run_script("0.5.0").returncode)
        for forbidden in ("release create", "release delete", "release upload", "git "):
            self.assertFalse(self.called("gh " + forbidden) or self.called(forbidden), self.calls())

    def test_a_draft_that_publishes_mutable_is_a_loud_error_that_says_what_to_do_and_the_option_is_still_turned_off(self):
        done = self.run_script("0.5.0", env={"FAKE_FORCE_MUTABLE": "1"})
        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertIn("A PRODUÇÃO SAIU MUTÁVEL", done.stderr)
        self.assertIn("gh release edit v0.5.0 --draft=true", done.stderr)
        self.assertIn("scripts/release.sh 0.5.0 --publicar", done.stderr)
        self.assertEqual("false", self.option_is())
        self.assertEqual(API.format("DELETE"), self.written()[-1])
        self.assertNotIn("publicada e imutável", done.stdout)

    def test_anything_but_true_is_a_publication_that_came_out_mutable(self):
        for answer in ("null", "", "maybe"):
            with self.subTest(answer=answer):
                self.state.write_text("true false\n", encoding="utf-8")
                done = self.run_script("0.5.0", env={"FAKE_IMMUTABLE_ANSWER": answer})
                self.assertEqual(1, done.returncode, done.stdout + done.stderr)
                self.assertIn("A PRODUÇÃO SAIU MUTÁVEL", done.stderr)
                self.assertEqual("false", self.option_is())

    def test_an_option_that_did_not_turn_on_stops_before_the_publication(self):
        done = self.run_script("0.5.0", env={"FAKE_PUT_NO_EFFECT": "1"})
        self.assertStopped(done, "a opção não ficou ligada", written=True)
        self.assertFalse(self.called("gh release edit"), self.calls())
        self.assertEqual("false", self.option_is())
        self.assertTrue(self.called(API.format("DELETE")), "it is turned off anyway")

    def test_a_put_that_fails_stops_before_the_publication_and_still_tries_to_turn_the_option_off(self):
        done = self.run_script("0.5.0", env={"FAKE_PUT_FAILS": "1"})
        self.assertStopped(done, "o gh não ligou a opção", written=True)
        self.assertFalse(self.called("gh release edit"), self.calls())
        self.assertTrue(self.called(API.format("DELETE")), self.calls())

    def test_an_option_that_cannot_be_read_back_stops_before_the_publication(self):
        done = self.run_script("0.5.0", env={"FAKE_READ_FAILS": "1"})
        self.assertStopped(done, "não leu a opção depois de ligá-la", written=True)
        self.assertFalse(self.called("gh release edit"), self.calls())
        self.assertEqual("false", self.option_is())

    def test_the_option_is_turned_off_even_when_the_publication_fails(self):
        done = self.run_script("0.5.0", env={"FAKE_EDIT_FAILS": "1"})
        self.assertStopped(done, "o gh não publicou o rascunho v0.5.0", written=True)
        self.assertEqual("false", self.option_is())
        self.assertEqual([API.format("PUT"), "gh release edit v0.5.0 --draft=false --latest --repo Murkiriel/reau", API.format("DELETE")], self.written())
        self.assertIn("a opção está desligada", done.stdout)

    def test_the_option_is_turned_off_when_the_immutability_cannot_be_read(self):
        done = self.run_script("0.5.0", env={"FAKE_IMMUTABLE_FAILS": "1"})
        self.assertStopped(done, "não disse se a release v0.5.0 saiu imutável", written=True)
        self.assertEqual("false", self.option_is())

    def test_the_option_is_turned_off_when_the_script_is_interrupted_in_the_middle(self):
        env = self.env({"FAKE_EDIT_SLEEPS": "1"})
        proc = subprocess.Popen(["bash", str(SCRIPT), "0.5.0"], env=env, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, cwd=self.tmp, start_new_session=True)
        for _ in range(100):
            if self.started.exists():
                break
            time.sleep(0.05)
        self.assertTrue(self.started.exists(), "the publication never started")
        self.assertEqual("true", self.option_is())
        os.killpg(proc.pid, signal.SIGINT)  # what Ctrl-C does: the script and the fake gh get it
        out, err = proc.communicate(timeout=20)
        self.assertEqual(130, proc.returncode, out + err)
        self.assertEqual("false", self.option_is())
        self.assertTrue(self.called(API.format("DELETE")), self.calls())

    def test_an_option_that_cannot_be_turned_off_is_a_loud_error_with_the_command_even_after_a_good_publication(self):
        done = self.run_script("0.5.0", env={"FAKE_DELETE_FAILS": "1"})
        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertIn("gh api -X DELETE repos/Murkiriel/reau/immutable-releases", done.stderr)
        self.assertIn("ERRO GRAVE", done.stderr)  # the trap tries again and says it loudly
        self.assertIn("continua LIGADA", done.stderr)
        self.assertEqual("true", self.option_is())

    def test_a_failed_delete_of_an_option_that_is_already_off_is_not_a_grave_error(self):
        # the PUT failed before turning it on, so the trap's DELETE fails too, but the option is off: nothing to shout about
        done = self.run_script("0.5.0", env={"FAKE_PUT_FAILS": "1", "FAKE_DELETE_FAILS": "1"})
        self.assertStopped(done, "o gh não ligou a opção", written=True)
        self.assertNotIn("ERRO GRAVE", done.stderr)
        self.assertIn("a opção já está desligada", done.stdout)
        self.assertEqual("false", self.option_is())

    def test_a_failed_delete_that_cannot_be_checked_is_a_grave_error_that_says_it_could_not_check(self):
        done = self.run_script("0.5.0", env={"FAKE_READ_FAILS": "1", "FAKE_DELETE_FAILS": "1"})
        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertIn("ERRO GRAVE", done.stderr)
        self.assertIn("não deu para conferir", done.stderr)
        self.assertNotIn("continua LIGADA", done.stderr)
        self.assertEqual("true", self.option_is())

    def test_an_option_that_stays_on_after_the_delete_is_a_loud_error(self):
        done = self.run_script("0.5.0", env={"FAKE_DELETE_NO_EFFECT": "1"})
        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertIn("a opção continua ligada", done.stderr)


class RefusedTest(Case):
    def test_a_release_that_is_not_there_stops_before_anything_is_written(self):
        self.assertStopped(self.run_script("0.5.0", env={"FAKE_VIEW_FAILS": "1"}), "o gh não achou a release v0.5.0")
        self.assertFalse(self.called("gh api"), self.calls())

    def test_a_release_that_is_already_published_stops_and_the_option_is_never_touched(self):
        self.state.write_text("false false\n", encoding="utf-8")
        done = self.run_script("0.5.0")
        self.assertStopped(done, "já está publicada")
        self.assertFalse(self.called("gh api"), self.calls())

    def test_a_pre_release_stops(self):
        self.state.write_text("true true\n", encoding="utf-8")
        self.assertStopped(self.run_script("0.5.0"), "é uma pré-release")

    def test_an_answer_that_does_not_say_whether_it_is_a_draft_stops(self):
        for state in ("", "null false", "maybe false"):
            with self.subTest(state=state):
                self.log.unlink(missing_ok=True)
                self.state.write_text(state + "\n", encoding="utf-8")
                self.assertStopped(self.run_script("0.5.0"), "não consegui saber se a release v0.5.0 é um rascunho")

    def test_a_missing_file_stops_and_names_it(self):
        for missing in ("REau.apk", "SHA256SUMS"):
            with self.subTest(missing=missing):
                self.log.unlink(missing_ok=True)
                names = [n for n in ("REau.apk", "SHA256SUMS") if n != missing]
                self.assets.write_text("\n".join(names) + "\n", encoding="utf-8")
                done = self.run_script("0.5.0")
                self.assertStopped(done, f"não tem o arquivo {missing}")
                self.assertFalse(self.called("gh api"), self.calls())

    def test_a_file_that_is_not_one_of_the_two_stops_and_is_named(self):
        for extra in ("REau-0.5.0.apk", "xREau.apk", "REau.apk.zip"):
            with self.subTest(extra=extra):
                self.log.unlink(missing_ok=True)
                self.assets.write_text(f"REau.apk\n{extra}\nSHA256SUMS\n", encoding="utf-8")
                self.assertStopped(self.run_script("0.5.0"), f"traz arquivo a mais ({extra})")
                self.assertFalse(self.called("gh api"), self.calls())

    def test_a_name_that_only_contains_the_expected_one_does_not_count(self):
        self.assets.write_text("REau-0.5.0.apk\nREau.apk.zip\nSHA256SUMS.txt\n", encoding="utf-8")
        self.assertStopped(self.run_script("0.5.0"), "não tem o arquivo")


class DryRunTest(Case):
    def test_the_dry_run_checks_and_prints_what_it_would_do_but_writes_nothing(self):
        done = self.run_script("0.5.0", "--ensaio")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], self.written(), self.calls())
        self.assertFalse(self.called("gh api"), "the dry run does not even read the option")
        self.assertIn("[ensaio] faria: gh api -X PUT repos/Murkiriel/reau/immutable-releases", done.stdout)
        self.assertIn("[ensaio] faria: gh release edit v0.5.0 --draft=false --latest --repo Murkiriel/reau", done.stdout)
        self.assertIn("[ensaio] faria: gh api -X DELETE repos/Murkiriel/reau/immutable-releases", done.stdout)
        self.assertEqual("false", self.option_is())
        self.assertEqual("true false", self.state.read_text(encoding="utf-8").strip())

    def test_the_dry_run_still_stops_at_what_is_wrong_with_the_release(self):
        self.state.write_text("false false\n", encoding="utf-8")
        self.assertStopped(self.run_script("0.5.0", "--ensaio"), "já está publicada")
        self.state.write_text("true false\n", encoding="utf-8")
        self.assets.write_text("REau.apk\n", encoding="utf-8")
        self.assertStopped(self.run_script("0.5.0", "--ensaio"), "não tem o arquivo")


class UsageTest(Case):
    def test_a_missing_or_bad_version_or_an_unknown_option_is_a_usage_error_before_any_call(self):
        for args in ([], ["v0.5.0"], ["0.5"], ["0.5.0.1"], ["abc"], ["0.5.0", "--forca"], ["0.5.0", "0.5.1"], ["--ensaio"]):
            with self.subTest(args=args):
                done = self.run_script(*args)
                self.assertEqual(2, done.returncode, done.stdout + done.stderr)
                self.assertIn("ERRO", done.stderr)
                self.assertEqual([], self.calls())
        self.assertIn("opção desconhecida: --forca", self.run_script("--forca").stderr)

    def test_the_help_prints_the_usage_and_succeeds(self):
        done = self.run_script("--help")
        self.assertEqual(0, done.returncode)
        self.assertIn("scripts/publicar_release.sh <versão> [--ensaio]", done.stderr)
        self.assertEqual([], self.calls())


class ShapeTest(unittest.TestCase):
    def test_shellcheck_passes_when_it_is_installed(self):
        if shutil.which("shellcheck") is None:
            self.skipTest("shellcheck is not installed")
        done = subprocess.run(["shellcheck", "-S", "warning", str(SCRIPT)], capture_output=True, text=True)
        self.assertEqual(0, done.returncode, done.stdout)

    def test_it_is_executable(self):
        self.assertTrue(os.access(SCRIPT, os.X_OK))

    def test_the_trap_is_installed_before_the_option_is_turned_on(self):
        code = "\n".join(line for line in SCRIPT.read_text(encoding="utf-8").splitlines() if not line.lstrip().startswith("#"))
        self.assertLess(code.index("trap desligar_ao_sair EXIT"), code.index('"$GH" api -X PUT'))

    def test_it_publishes_only_a_draft_and_never_creates_anything(self):
        code = "\n".join(line for line in SCRIPT.read_text(encoding="utf-8").splitlines() if not line.lstrip().startswith("#"))
        for forbidden in ("release create", "release delete", "release upload", "git tag", "git push", "--prerelease"):
            self.assertNotIn(forbidden, code)


if __name__ == "__main__":
    unittest.main()
