"""Tests for scripts/dev/publicar_dev.sh, which puts a REau Dev on the fixed pre-release `dev-latest` (07/12/2026).

The script runs against a `gh` and a `git` that are fakes on the PATH: both write their arguments to a log, so a test can say what was NOT
run (nothing is written to GitHub when a check fails). The fake `gh` keeps the release's files in a file, so an upload, a deletion and the
final check see each other; the fake `git` answers `rev-parse` with the real git of a temporary repository and only logs the `push`. Nothing
here touches the network, a real release or a real tag. Run from the repo root:  python3 -B -m unittest discover -s scripts/dev -p "test_publicar_dev.py" -v
"""
import json
import os
import re
import shutil
import stat
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent / "publicar_dev.sh"
GIT_ENV = {"GIT_AUTHOR_NAME": "t", "GIT_AUTHOR_EMAIL": "t@example.com", "GIT_COMMITTER_NAME": "t", "GIT_COMMITTER_EMAIL": "t@example.com",
           "GIT_CONFIG_GLOBAL": "/dev/null", "GIT_CONFIG_SYSTEM": "/dev/null"}

FAKE_GH = r"""#!/usr/bin/env bash
echo "gh $*" >> "$FAKE_LOG"
[ "$1" = release ] || exit 98
case "$2" in
  view)
    if [ -n "${FAKE_VIEW_FAILS:-}" ]; then echo "release not found" >&2; exit 1; fi
    case "$*" in
      *assets*) cat "$FAKE_ASSETS" ;;
      *isImmutable*) echo "${FAKE_STATE-true false false}" ;;
      *) exit 97 ;;
    esac ;;
  upload)
    if [ -n "${FAKE_UPLOAD_FAILS:-}" ]; then exit 1; fi
    for arg in "${@:4}"; do
      case "$arg" in --*) break ;; esac
      name="$(basename "$arg")"
      case " ${FAKE_UPLOAD_SKIPS:-} " in *" $name "*) continue ;; esac
      grep -vxF "$name" "$FAKE_ASSETS" > "$FAKE_ASSETS.new" || true
      echo "$name" >> "$FAKE_ASSETS.new"
      mv "$FAKE_ASSETS.new" "$FAKE_ASSETS"
      cmp -s "$arg" "$FAKE_SENT/$name" 2>/dev/null || cp "$arg" "$FAKE_SENT/$name"
    done ;;
  delete-asset)
    if [ -n "${FAKE_DELETE_FAILS:-}" ]; then exit 1; fi
    grep -vxF "$4" "$FAKE_ASSETS" > "$FAKE_ASSETS.new" || true
    mv "$FAKE_ASSETS.new" "$FAKE_ASSETS" ;;
  edit)
    if [ -n "${FAKE_EDIT_FAILS:-}" ]; then exit 1; fi ;;
  *) exit 96 ;;
esac
"""

FAKE_GIT = """#!/usr/bin/env bash
echo "git $*" >> "$FAKE_LOG"
case "$1" in
  rev-parse) exec {real} "$@" ;;
  branch)
    if [ -n "${{FAKE_NO_REMOTE_BRANCH:-}}" ]; then exit 0; fi
    echo "  origin/dev" ;;
  push)
    if [ -n "${{FAKE_PUSH_FAILS:-}}" ]; then exit 1; fi ;;
  remote)
    if [ -n "${{FAKE_REMOTE_FAILS:-}}" ]; then echo "fatal: No such remote" >&2; exit 2; fi
    echo "${{FAKE_REMOTE_URL-https://github.com/Murkiriel/reau.git}}" ;;
  *) echo "PROIBIDO git $*" >> "$FAKE_LOG"; exit 99 ;;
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
        self.repo = self.tmp / "repo"
        self.repo.mkdir()
        self.bin = self.tmp / "bin"
        self.log = self.tmp / "calls.log"
        self.assets = self.tmp / "assets.txt"
        self.sent = self.tmp / "sent"
        self.sent.mkdir()
        self.assets.write_text("REau-Dev.apk\nREau-Dev-0123abcd.apk\n", encoding="utf-8")
        executable(self.bin / "gh", FAKE_GH)
        executable(self.bin / "git", FAKE_GIT.format(real=shutil.which("git")))
        self.git("init", "-q", "-b", "dev")
        (self.repo / "a.txt").write_text("a", encoding="utf-8")
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "um")
        self.commit = self.git("rev-parse", "HEAD")
        self.apk = self.tmp / "app-debug.apk"
        self.apk.write_bytes(b"PK\x03\x04 um apk de mentira")
        self.notes = self.tmp / "notas.md"
        self.notes.write_text("REau Dev, feita do commit tal.\n", encoding="utf-8")

    def git(self, *args: str) -> str:
        return subprocess.run([shutil.which("git") or "git", *args], cwd=self.repo, env={**os.environ, **GIT_ENV}, capture_output=True, text=True, check=True).stdout.strip()

    def run_script(self, *args: str, env: dict | None = None):
        full = {
            **os.environ, **GIT_ENV, "PATH": f"{self.bin}{os.pathsep}{os.environ['PATH']}", "HOME": str(self.tmp / "home"),
            "FAKE_LOG": str(self.log), "FAKE_ASSETS": str(self.assets), "FAKE_SENT": str(self.sent), **(env or {}),
        }
        return subprocess.run(["bash", str(SCRIPT), *args], env=full, capture_output=True, text=True, cwd=self.repo)

    def publish(self, *extra: str, env: dict | None = None, hash_: str | None = None):
        return self.run_script(hash_ or self.commit[:12], str(self.apk), "--notas", str(self.notes), *extra, env=env)

    def calls(self) -> list[str]:
        return self.log.read_text(encoding="utf-8").splitlines() if self.log.exists() else []

    def called(self, prefix: str) -> bool:
        return any(c.startswith(prefix) for c in self.calls())

    def written(self) -> list[str]:
        """Every call that changes the release or the repository."""
        return [c for c in self.calls() if c.startswith(("gh release upload", "gh release delete-asset", "gh release edit", "git push"))]

    def release_files(self) -> list[str]:
        return sorted(self.assets.read_text(encoding="utf-8").split())

    def assertStopped(self, done, message: str, written: bool = False):
        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertIn(message, done.stderr)
        self.assertEqual(written, bool(self.written()), self.calls())


class PublishTest(Case):
    def test_it_sends_both_files_deletes_the_old_versioned_one_moves_the_tag_and_sets_the_notes(self):
        done = self.publish()
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        h8 = self.commit[:8]
        self.assertEqual(sorted(["REau-Dev.apk", f"REau-Dev-{h8}.apk"]), self.release_files())
        calls = self.written()
        self.assertEqual(4, len(calls), calls)
        self.assertRegex(calls[0], rf"^gh release upload dev-latest .*/REau-Dev\.apk .*/REau-Dev-{h8}\.apk --clobber --repo Murkiriel/reau$")
        self.assertEqual("gh release delete-asset dev-latest REau-Dev-0123abcd.apk --yes --repo Murkiriel/reau", calls[1])
        self.assertEqual(f"git push --force origin {self.commit}:refs/tags/dev-latest", calls[2])
        self.assertEqual(f"gh release edit dev-latest --notes-file {self.notes} --repo Murkiriel/reau", calls[3])
        self.assertIn("https://github.com/Murkiriel/reau/releases/download/dev-latest/REau-Dev.apk", done.stdout)

    def test_both_files_are_the_very_apk_that_was_given(self):
        self.assertEqual(0, self.publish().returncode)
        for name in ("REau-Dev.apk", f"REau-Dev-{self.commit[:8]}.apk"):
            self.assertEqual(self.apk.read_bytes(), (self.sent / name).read_bytes(), name)

    def test_the_commit_in_the_name_is_the_first_eight_characters_of_the_full_commit_whatever_the_hash_given(self):
        for given in (self.commit, self.commit[:7], self.commit[:20]):
            with self.subTest(given=given):
                self.log.unlink(missing_ok=True)
                self.assets.write_text("", encoding="utf-8")
                self.assertEqual(0, self.publish(hash_=given).returncode)
                self.assertEqual(sorted(["REau-Dev.apk", f"REau-Dev-{self.commit[:8]}.apk"]), self.release_files())
                self.assertIn(f"git push --force origin {self.commit}:refs/tags/dev-latest", self.calls())

    def test_the_same_commit_again_replaces_its_files_and_deletes_nothing(self):
        self.assets.write_text(f"REau-Dev.apk\nREau-Dev-{self.commit[:8]}.apk\n", encoding="utf-8")
        self.assertEqual(0, self.publish().returncode)
        self.assertFalse(self.called("gh release delete-asset"), self.calls())
        self.assertEqual(sorted(["REau-Dev.apk", f"REau-Dev-{self.commit[:8]}.apk"]), self.release_files())

    def test_only_the_files_named_for_a_commit_are_deleted_never_the_checksums_or_anything_else(self):
        self.assets.write_text(
            "REau-Dev.apk\nREau-Dev-0123abcd.apk\nREau-Dev-0123abcdef01.apk\nREau.apk\nSHA256SUMS\nREau-Dev-xyz.apk\nREau-Dev-abc123.apk\nnotas.txt\n", encoding="utf-8",
        )
        self.assertEqual(0, self.publish().returncode)
        deleted = sorted(c.split()[4] for c in self.calls() if c.startswith("gh release delete-asset"))
        self.assertEqual(["REau-Dev-0123abcd.apk", "REau-Dev-0123abcdef01.apk"], deleted)
        self.assertIn("REau.apk", self.release_files())
        self.assertIn("SHA256SUMS", self.release_files())
        self.assertIn("REau-Dev-abc123.apk", self.release_files(), "a name with too short a hash is not a Dev file")

    def test_the_tag_is_pushed_alone_never_a_branch_and_never_without_the_force_of_the_tag(self):
        self.assertEqual(0, self.publish(env={"REMOTO": "meu-remoto"}).returncode)
        pushes = [c for c in self.calls() if c.startswith("git push")]
        self.assertEqual([f"git push --force meu-remoto {self.commit}:refs/tags/dev-latest"], pushes)
        self.assertFalse(any(c.startswith("git tag") for c in self.calls()), self.calls())

    def test_it_never_creates_the_release(self):
        self.assertEqual(0, self.publish().returncode)
        self.assertFalse(self.called("gh release create"), self.calls())

    def test_the_order_is_check_upload_delete_tag_notes_and_the_checks_come_first(self):
        self.assertEqual(0, self.publish().returncode)
        calls = self.calls()
        first_write = min(i for i, c in enumerate(calls) if c.startswith(("gh release upload", "gh release delete-asset", "gh release edit", "git push")))
        view = next(i for i, c in enumerate(calls) if c.startswith("gh release view dev-latest") and "isImmutable" in c)
        self.assertLess(view, first_write)
        kinds = [c.split()[0] + " " + c.split()[2] if c.startswith("gh") else "git push" for c in self.written()]
        self.assertEqual(["gh upload", "gh delete-asset", "git push", "gh edit"], kinds)


class DryRunTest(Case):
    def test_the_dry_run_checks_and_prints_what_it_would_do_but_writes_nothing(self):
        done = self.publish("--ensaio")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], self.written(), self.calls())
        self.assertIn("[ensaio] faria: " + "git push --force origin " + f"{self.commit}:refs/tags/dev-latest", done.stdout)
        self.assertIn("[ensaio] faria: gh release upload dev-latest", done.stdout)
        self.assertIn("[ensaio] faria: gh release delete-asset dev-latest REau-Dev-0123abcd.apk --yes", done.stdout)
        self.assertEqual(["REau-Dev-0123abcd.apk", "REau-Dev.apk"], self.release_files())

    def test_the_dry_run_still_stops_at_an_immutable_release(self):
        self.assertStopped(self.publish("--ensaio", env={"FAKE_STATE": "true false true"}), "IMUTÁVEL")


class RefusedTest(Case):
    def test_an_immutable_release_stops_before_anything_is_written_and_says_how_to_fix_it(self):
        done = self.publish(env={"FAKE_STATE": "true false true"})
        self.assertStopped(done, "a release dev-latest é IMUTÁVEL")
        self.assertIn("recrie a release", done.stderr)
        self.assertEqual(["REau-Dev-0123abcd.apk", "REau-Dev.apk"], self.release_files())

    def test_a_release_that_is_not_there_stops_and_is_not_created(self):
        done = self.publish(env={"FAKE_VIEW_FAILS": "1"})
        self.assertStopped(done, "o gh não achou a release dev-latest")
        self.assertIn("este script não a cria", done.stderr)
        self.assertFalse(self.called("gh release create"), self.calls())

    def test_a_release_that_is_not_a_pre_release_stops(self):
        self.assertStopped(self.publish(env={"FAKE_STATE": "false false false"}), "não é uma pré-release")

    def test_a_draft_stops(self):
        self.assertStopped(self.publish(env={"FAKE_STATE": "true true false"}), "é um rascunho")

    def test_an_answer_that_does_not_say_whether_it_is_immutable_stops(self):
        for state in ("true false", "true false null", "true false ", ""):
            with self.subTest(state=state):
                self.log.unlink(missing_ok=True)
                self.assertStopped(self.publish(env={"FAKE_STATE": state}), "não consegui saber se a release dev-latest é imutável")

    def test_a_commit_that_git_does_not_know_stops(self):
        self.assertStopped(self.publish(hash_="deadbeefdeadbeef"), "não conhece um commit")
        self.assertFalse(self.called("gh"), self.calls())

    def test_a_commit_in_no_branch_of_the_remote_stops_before_anything_is_written(self):
        done = self.publish(env={"FAKE_NO_REMOTE_BRANCH": "1"})
        self.assertStopped(done, "não está em nenhum ramo do remoto")
        self.assertIn("faça o push do ramo antes", done.stderr)

    def test_an_apk_that_is_missing_empty_or_not_a_zip_stops(self):
        self.apk.unlink()
        self.assertStopped(self.publish(), "o APK não é um arquivo")
        self.apk.write_bytes(b"")
        self.assertStopped(self.publish(), "o APK está vazio")
        self.apk.write_bytes(b"MZ not an apk")
        self.assertStopped(self.publish(), "não é um APK")

    def test_notes_that_are_missing_or_empty_stop(self):
        self.notes.write_text("", encoding="utf-8")
        self.assertStopped(self.publish(), "o arquivo das notas está vazio")
        self.notes.unlink()
        self.assertStopped(self.publish(), "o arquivo das notas não existe")

    def test_a_failed_upload_stops_before_the_old_file_is_deleted_and_before_the_tag_moves(self):
        done = self.publish(env={"FAKE_UPLOAD_FAILS": "1"})
        self.assertEqual(1, done.returncode)
        self.assertIn("o gh não subiu os arquivos", done.stderr)
        self.assertFalse(self.called("gh release delete-asset") or self.called("git push") or self.called("gh release edit"), self.calls())

    def test_every_failed_write_says_to_run_the_script_again_because_it_is_idempotent(self):
        for variable, message in (("FAKE_UPLOAD_FAILS", "o gh não subiu os arquivos"), ("FAKE_DELETE_FAILS", "o gh não apagou REau-Dev-0123abcd.apk"),
                                  ("FAKE_PUSH_FAILS", "o git não moveu a tag dev-latest"), ("FAKE_EDIT_FAILS", "o gh não trocou o texto da release")):
            with self.subTest(variable=variable):
                self.assets.write_text("REau-Dev.apk\nREau-Dev-0123abcd.apk\n", encoding="utf-8")
                done = self.publish(env={variable: "1"})
                self.assertEqual(1, done.returncode, done.stdout)
                self.assertIn(message, done.stderr)
                self.assertIn("rode o script de novo (ele é idempotente", done.stderr)

    def test_running_it_again_after_a_failure_in_the_middle_finishes_the_job(self):
        self.assertEqual(1, self.publish(env={"FAKE_PUSH_FAILS": "1"}).returncode)
        again = self.publish()
        self.assertEqual(0, again.returncode, again.stdout + again.stderr)
        self.assertEqual(sorted(["REau-Dev.apk", f"REau-Dev-{self.commit[:8]}.apk"]), self.release_files())

    def test_a_failed_push_stops_before_the_notes_and_says_so(self):
        done = self.publish(env={"FAKE_PUSH_FAILS": "1"})
        self.assertEqual(1, done.returncode)
        self.assertIn("o git não moveu a tag dev-latest", done.stderr)
        self.assertFalse(self.called("gh release edit"), self.calls())

    def test_a_release_that_ends_with_two_commit_files_is_not_called_published(self):
        # a delete that did not happen (the fake keeps the file): the Dev would read the wrong commit, so the script says so
        gh = self.bin / "gh"
        gh.write_text(gh.read_text(encoding="utf-8").replace('grep -vxF "$4" "$FAKE_ASSETS" > "$FAKE_ASSETS.new" || true\n    mv "$FAKE_ASSETS.new" "$FAKE_ASSETS" ;;', ":;;"), encoding="utf-8")
        done = self.publish()
        self.assertEqual(1, done.returncode, done.stdout)
        self.assertIn("deveria ter UM arquivo com commit no nome e tem 2", done.stderr)


    def test_a_release_that_lacks_one_of_the_two_files_after_the_upload_is_not_called_published(self):
        for missing, message in (("REau-Dev.apk", "não tem REau-Dev.apk"), (f"REau-Dev-{self.commit[:8]}.apk", f"não tem REau-Dev-{self.commit[:8]}.apk")):
            with self.subTest(missing=missing):
                self.assets.write_text("", encoding="utf-8")
                done = self.publish(env={"FAKE_UPLOAD_SKIPS": missing})
                self.assertEqual(1, done.returncode, done.stdout)
                self.assertIn(message, done.stderr)


class RemoteTest(Case):
    def test_the_remotes_that_are_the_repository_of_the_gh_pass_whatever_the_form_and_the_case(self):
        for url in ("https://github.com/Murkiriel/reau.git", "https://github.com/Murkiriel/reau", "https://github.com/Murkiriel/reau/", "https://github.com/murkiriel/REAU.git",
                    "https://MURKIRIEL@github.com/Murkiriel/reau.git", "https://x-access-token:abc@github.com/Murkiriel/reau.git", "git@github.com:Murkiriel/reau.git",
                    "git@github.com:murkiriel/reau", "ssh://git@github.com/Murkiriel/reau.git"):
            with self.subTest(url=url):
                self.log.unlink(missing_ok=True)
                self.assertEqual(0, self.publish("--ensaio", env={"FAKE_REMOTE_URL": url}).returncode)

    def test_a_remote_that_is_another_repository_stops_before_anything_else_is_asked(self):
        for url in ("https://github.com/Someone/reau.git", "https://github.com/Murkiriel/reau-other.git", "https://github.com/Murkiriel/reau.git.evil", "https://github.com.evil.example/Murkiriel/reau",
                    "https://evil.example/github.com/Murkiriel/reau", "git@gitlab.com:Murkiriel/reau.git", "git@github.com:Someone/else.git", "https://github.com/xMurkiriel/reau.git",
                    "http://github.com/Murkiriel/reau.git", "x-https://github.com/Murkiriel/reau.git", "evil-git@github.com:Murkiriel/reau.git", "/tmp/um/clone/local", "", "https://github.com/Murkiriel/reau.git/extra"):
            with self.subTest(url=url):
                self.log.unlink(missing_ok=True)
                done = self.publish(env={"FAKE_REMOTE_URL": url})
                self.assertStopped(done, "não aponta para o repositório Murkiriel/reau do gh")
                self.assertFalse(self.called("gh"), self.calls())

    def test_a_remote_that_git_does_not_know_stops(self):
        self.assertStopped(self.publish(env={"FAKE_REMOTE_FAILS": "1"}), "o git não conhece o remoto origin")
        self.assertFalse(self.called("gh"), self.calls())

    def test_the_chosen_remote_is_the_one_checked(self):
        done = self.publish(env={"REMOTO": "outro"})
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("git remote get-url outro", self.calls())
        self.assertIn(f"git push --force outro {self.commit}:refs/tags/dev-latest", self.calls())


class UsageTest(Case):
    def test_missing_arguments_or_a_bad_hash_or_an_unknown_option_are_usage_errors_before_any_call(self):
        for args in ([], [self.commit[:12]], [self.commit[:12], str(self.apk)], ["xyz", str(self.apk), "--notas", str(self.notes)],
                     [self.commit[:4], str(self.apk), "--notas", str(self.notes)], [self.commit[:12].upper(), str(self.apk), "--notas", str(self.notes)],
                     [self.commit[:12], str(self.apk), "--notas", str(self.notes), "--forca"], [self.commit[:12], str(self.apk), "--notas"],
                     [self.commit[:12], str(self.apk), "extra", "--notas", str(self.notes)]):
            with self.subTest(args=args):
                done = self.run_script(*args)
                self.assertEqual(2, done.returncode, done.stdout + done.stderr)
                self.assertIn("Uso:", done.stderr)
                self.assertEqual([], self.calls())

    def test_an_unknown_option_is_named(self):
        done = self.run_script("--forca", self.commit[:12], str(self.apk), "--notas", str(self.notes))
        self.assertEqual(2, done.returncode)
        self.assertIn("opção desconhecida: --forca", done.stderr)
        self.assertEqual([], self.calls())

    def test_the_help_prints_the_usage_and_succeeds(self):
        done = self.run_script("--help")
        self.assertEqual(0, done.returncode)
        self.assertIn("scripts/dev/publicar_dev.sh <hash> <apk> --notas ARQUIVO", done.stderr)


class ShapeTest(unittest.TestCase):
    def test_shellcheck_passes_when_it_is_installed(self):
        if shutil.which("shellcheck") is None:
            self.skipTest("shellcheck is not installed")
        done = subprocess.run(["shellcheck", "-S", "warning", str(SCRIPT)], capture_output=True, text=True)
        self.assertEqual(0, done.returncode, done.stdout)

    def test_the_jq_expressions_given_to_gh_read_what_gh_prints(self):
        # the fake gh does not run jq: here the two expressions of the script run on the shape of `gh release view --json`
        if shutil.which("jq") is None:
            self.skipTest("jq is not installed")
        text = SCRIPT.read_text(encoding="utf-8")
        state = re.search(r"--json isPrerelease,isDraft,isImmutable --jq '([^']+)'", text)
        names = re.search(r"--json assets --jq '([^']+)'", text)
        self.assertTrue(state and names)
        answer = json.dumps({"isPrerelease": True, "isDraft": False, "isImmutable": False, "assets": [{"name": "REau-Dev.apk"}, {"name": "REau-Dev-0123abcd.apk"}]})
        run = lambda expression: subprocess.run(["jq", "-r", expression], input=answer, capture_output=True, text=True, check=True).stdout  # noqa: E731
        self.assertEqual("true false false\n", run(state.group(1)))
        self.assertEqual("REau-Dev.apk\nREau-Dev-0123abcd.apk\n", run(names.group(1)))

    def test_the_script_never_creates_a_release_a_tag_or_touches_a_branch(self):
        code = "\n".join(line for line in SCRIPT.read_text(encoding="utf-8").splitlines() if not line.lstrip().startswith("#"))
        for forbidden in ("release create", "git tag", "push origin", "--delete", "git checkout", "git reset", "release delete "):
            self.assertNotIn(forbidden, code)

    def test_it_is_executable(self):
        self.assertTrue(os.access(SCRIPT, os.X_OK))


if __name__ == "__main__":
    unittest.main()
