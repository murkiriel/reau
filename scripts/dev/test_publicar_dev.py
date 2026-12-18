"""Tests for scripts/dev/publicar_dev.sh, which puts a REau Dev on the fixed pre-release `dev-build`: ONE file, `REau-Dev.apk`, with the commit in its label (08/12/2026).

The script runs against a `gh` and a `git` that are fakes on the PATH: both write their arguments to a log, so a test can say what was NOT
run (nothing is written to GitHub when a check fails). The fake `gh` keeps the release's files and their labels in a file (one `name<TAB>label`
per line), so an upload, a deletion and the final check see each other, and answers the repository's "immutable releases" option; the fake `git` answers `rev-parse` with the real git of a temporary repository and only logs the `push`. Nothing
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
TAB=$'\t'
if [ "$1" = api ]; then
  case "$*" in
    *immutable-releases*)
      if [ -n "${FAKE_OPTION_FAILS:-}" ]; then echo "HTTP 403" >&2; exit 1; fi
      echo "${FAKE_OPTION-false}" ;;
    *) exit 95 ;;
  esac
  exit 0
fi
[ "$1" = release ] || exit 98
case "$2" in
  view)
    if [ -n "${FAKE_VIEW_FAILS:-}" ]; then echo "release not found" >&2; exit 1; fi
    case "$*" in
      *"--json body"*)
        if [ -n "${FAKE_BODY_FAILS:-}" ]; then echo "no" >&2; exit 1; fi
        if [ -n "${FAKE_BODY_CRLF:-}" ]; then sed 's/$/\r/' "$FAKE_BODY"; else cat "$FAKE_BODY"; fi ;;
      *assets*)
        case "$*" in
          *label*) cat "$FAKE_ASSETS" ;;
          *) cut -f1 "$FAKE_ASSETS" ;;
        esac ;;
      *isPrerelease*) echo "${FAKE_STATE-true false false}" ;;
      *isImmutable*)
        if [ -n "${FAKE_AFTER_FAILS:-}" ]; then echo "no" >&2; exit 1; fi
        echo "${FAKE_IMMUTABLE_AFTER-false}" ;;
      *) exit 97 ;;
    esac ;;
  upload)
    if [ -n "${FAKE_UPLOAD_FAILS:-}" ]; then exit 1; fi
    for arg in "${@:4}"; do
      case "$arg" in --*) break ;; esac
      file="${arg%%#*}"
      label=""
      case "$arg" in *"#"*) label="${arg#*#}" ;; esac
      [ -z "${FAKE_LABEL_DROPPED:-}" ] || label=""
      name="$(basename "$file")"
      case " ${FAKE_UPLOAD_SKIPS:-} " in *" $name "*) continue ;; esac
      grep -v "^$name$TAB" "$FAKE_ASSETS" > "$FAKE_ASSETS.new" || true
      printf '%s\t%s\n' "$name" "$label" >> "$FAKE_ASSETS.new"
      mv "$FAKE_ASSETS.new" "$FAKE_ASSETS"
      cmp -s "$file" "$FAKE_SENT/$name" 2>/dev/null || cp "$file" "$FAKE_SENT/$name"
    done ;;
  delete-asset)
    if [ -n "${FAKE_DELETE_FAILS:-}" ]; then exit 1; fi
    grep -v "^$4$TAB" "$FAKE_ASSETS" > "$FAKE_ASSETS.new" || true
    mv "$FAKE_ASSETS.new" "$FAKE_ASSETS" ;;
  edit)
    if [ -n "${FAKE_EDIT_FAILS:-}" ]; then exit 1; fi
    previous=""
    for arg in "$@"; do
      if [ "$previous" = "--notes-file" ] && [ -z "${FAKE_BODY_DROPPED:-}" ]; then cp "$arg" "$FAKE_BODY"; fi
      previous="$arg"
    done ;;
  *) exit 96 ;;
esac
"""

FAKE_GIT = """#!/usr/bin/env bash
echo "git $*" >> "$FAKE_LOG"
case "$1" in
  rev-parse | show) exec {real} "$@" ;;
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
        self.body = self.tmp / "body.md"
        self.body.write_text("o texto antigo da release\n", encoding="utf-8")
        self.sent.mkdir()
        self.put_assets(("REau-Dev.apk", "REau-Dev.apk (0123abcd)"), ("REau-Dev-0123abcd.apk", ""))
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
            "FAKE_LOG": str(self.log), "FAKE_ASSETS": str(self.assets), "FAKE_BODY": str(self.body), "FAKE_SENT": str(self.sent), **(env or {}),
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

    def put_assets(self, *assets: tuple[str, str]):
        self.assets.write_text("".join(f"{name}\t{label}\n" for name, label in assets), encoding="utf-8")

    def release_labels(self) -> dict[str, str]:
        return dict(line.split("\t", 1) for line in self.assets.read_text(encoding="utf-8").splitlines())

    def release_files(self) -> list[str]:
        return sorted(self.release_labels())

    def assertStopped(self, done, message: str, written: bool = False):
        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertIn(message, done.stderr)
        self.assertEqual(written, bool(self.written()), self.calls())


class PublishTest(Case):
    def test_it_sends_the_one_file_with_the_commit_in_its_label_deletes_the_old_versioned_one_moves_the_tag_and_sets_the_notes(self):
        done = self.publish()
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        h8 = self.commit[:8]
        self.assertEqual({"REau-Dev.apk": f"REau-Dev.apk ({h8})"}, self.release_labels())
        calls = self.written()
        self.assertEqual(4, len(calls), calls)
        self.assertRegex(calls[0], rf"^gh release upload dev-build .*/REau-Dev\.apk#REau-Dev\.apk \({h8}\) --clobber --repo Murkiriel/reau$")
        self.assertEqual("gh release delete-asset dev-build REau-Dev-0123abcd.apk --yes --repo Murkiriel/reau", calls[1])
        self.assertEqual(f"git push --force origin {self.commit}:refs/tags/dev-build", calls[2])
        self.assertRegex(calls[3], r"^gh release edit dev-build --notes-file \S+/notas-publicadas\.md --repo Murkiriel/reau$")
        self.assertIn("https://github.com/Murkiriel/reau/releases/download/dev-build/REau-Dev.apk", done.stdout)

    def test_it_sends_one_file_only_never_a_second_one_with_the_commit_in_its_name(self):
        self.assertEqual(0, self.publish().returncode)
        upload = next(c for c in self.calls() if c.startswith("gh release upload"))
        self.assertEqual(1, upload.count("/REau-Dev.apk"), upload)
        self.assertNotIn("REau-Dev-", upload)

    def test_the_file_is_the_very_apk_that_was_given(self):
        self.assertEqual(0, self.publish().returncode)
        self.assertEqual(self.apk.read_bytes(), (self.sent / "REau-Dev.apk").read_bytes())
        self.assertEqual(["REau-Dev.apk"], sorted(p.name for p in self.sent.iterdir()))

    def test_the_label_is_REau_Dev_and_the_first_eight_characters_of_the_full_commit_whatever_the_hash_given(self):
        for given in (self.commit, self.commit[:7], self.commit[:20]):
            with self.subTest(given=given):
                self.log.unlink(missing_ok=True)
                self.put_assets()
                self.assertEqual(0, self.publish(hash_=given).returncode)
                self.assertEqual({"REau-Dev.apk": f"REau-Dev.apk ({self.commit[:8]})"}, self.release_labels())
                self.assertIn(f"git push --force origin {self.commit}:refs/tags/dev-build", self.calls())

    def test_the_same_commit_again_replaces_the_file_and_deletes_nothing(self):
        self.put_assets(("REau-Dev.apk", f"REau-Dev.apk ({self.commit[:8]})"))
        self.assertEqual(0, self.publish().returncode)
        self.assertFalse(self.called("gh release delete-asset"), self.calls())
        self.assertEqual({"REau-Dev.apk": f"REau-Dev.apk ({self.commit[:8]})"}, self.release_labels())

    def test_a_new_commit_replaces_the_label_of_the_file_that_was_there(self):
        self.put_assets(("REau-Dev.apk", "REau-Dev.apk (0123abcd)"))
        self.assertEqual(0, self.publish().returncode)
        self.assertEqual({"REau-Dev.apk": f"REau-Dev.apk ({self.commit[:8]})"}, self.release_labels())

    def test_only_the_files_named_for_a_commit_are_deleted_never_the_checksums_or_anything_else(self):
        self.put_assets(
            ("REau-Dev.apk", ""), ("REau-Dev-0123abcd.apk", ""), ("REau-Dev-0123abcdef01.apk", ""), ("REau.apk", ""), ("SHA256SUMS", ""), ("REau-Dev-xyz.apk", ""),
            ("REau-Dev-abc123.apk", ""), ("notas.txt", ""),
        )
        done = self.publish()
        # the other .apk files that remain make the final check fail, but the ones named for a commit are gone and nothing else was deleted
        deleted = sorted(c.split()[4] for c in self.calls() if c.startswith("gh release delete-asset"))
        self.assertEqual(["REau-Dev-0123abcd.apk", "REau-Dev-0123abcdef01.apk"], deleted)
        self.assertIn("REau.apk", self.release_files())
        self.assertIn("SHA256SUMS", self.release_files())
        self.assertIn("REau-Dev-abc123.apk", self.release_files(), "a name with too short a hash is not a Dev file")
        self.assertEqual(1, done.returncode, "the release has other .apk files: it is not called published")

    def test_a_versioned_file_of_the_same_commit_is_deleted_too(self):
        self.put_assets(("REau-Dev.apk", ""), (f"REau-Dev-{self.commit[:8]}.apk", ""))
        self.assertEqual(0, self.publish().returncode)
        self.assertEqual(["REau-Dev.apk"], self.release_files())

    def test_the_tag_is_pushed_alone_never_a_branch_and_never_without_the_force_of_the_tag(self):
        self.assertEqual(0, self.publish(env={"REMOTO": "meu-remoto"}).returncode)
        pushes = [c for c in self.calls() if c.startswith("git push")]
        self.assertEqual([f"git push --force meu-remoto {self.commit}:refs/tags/dev-build"], pushes)
        self.assertFalse(any(c.startswith("git tag") for c in self.calls()), self.calls())

    def test_it_never_creates_the_release_and_never_writes_the_option_of_the_repository(self):
        self.assertEqual(0, self.publish().returncode)
        self.assertFalse(self.called("gh release create"), self.calls())
        self.assertEqual(["gh api repos/Murkiriel/reau/immutable-releases --jq .enabled"], [c for c in self.calls() if c.startswith("gh api")])

    def test_the_order_is_check_upload_delete_tag_notes_and_the_checks_come_first(self):
        self.assertEqual(0, self.publish().returncode)
        calls = self.calls()
        first_write = min(i for i, c in enumerate(calls) if c.startswith(("gh release upload", "gh release delete-asset", "gh release edit", "git push")))
        view = next(i for i, c in enumerate(calls) if c.startswith("gh release view dev-build") and "isImmutable" in c)
        option = next(i for i, c in enumerate(calls) if c.startswith("gh api"))
        self.assertLess(option, view)
        self.assertLess(view, first_write)
        kinds = [c.split()[0] + " " + c.split()[2] if c.startswith("gh") else "git push" for c in self.written()]
        self.assertEqual(["gh upload", "gh delete-asset", "git push", "gh edit"], kinds)

    def test_the_final_check_looks_again_that_the_release_is_not_immutable(self):
        done = self.publish(env={"FAKE_IMMUTABLE_AFTER": "true"})
        self.assertEqual(1, done.returncode, done.stdout)
        self.assertIn("ficou IMUTÁVEL", done.stderr)
        done = self.publish(env={"FAKE_AFTER_FAILS": "1"})
        self.assertEqual(1, done.returncode, done.stdout)
        self.assertIn("não disse se a release ficou imutável", done.stderr)

    def commit_line(self, commit: str | None = None) -> str:
        commit = commit or self.commit
        return f"<!-- reau-dev-commit: {commit} {int(self.git('show', '-s', '--format=%ct', commit)) * 1000} -->"

    def test_the_text_of_the_release_is_the_notes_plus_one_invisible_line_with_the_full_commit_and_its_time_in_milliseconds(self):
        self.assertEqual(0, self.publish().returncode)
        text = self.body.read_text(encoding="utf-8")
        line = self.commit_line()
        self.assertRegex(line, r"^<!-- reau-dev-commit: [0-9a-f]{40} [0-9]{13} -->$")
        self.assertEqual("REau Dev, feita do commit tal.\n\n" + line + "\n", text)
        self.assertEqual(1, text.count("reau-dev-commit"))
        self.assertEqual("REau Dev, feita do commit tal.\n", self.notes.read_text(encoding="utf-8"), "the notes file itself is not touched")

    def test_the_line_is_the_commit_that_was_published_with_its_commit_time_not_the_one_of_the_head_nor_the_author_time(self):
        first = self.commit
        # the second commit is made on another day (the committer's) and with another author date: the line says the COMMITTER's time of the commit that was asked for
        env = {**os.environ, **GIT_ENV, "GIT_COMMITTER_DATE": "2020-01-02T03:04:05Z", "GIT_AUTHOR_DATE": "2019-05-06T07:08:09Z"}
        subprocess.run([shutil.which("git") or "git", "commit", "-q", "--allow-empty", "-m", "dois"], cwd=self.repo, env=env, check=True)
        second = self.git("rev-parse", "HEAD")
        self.assertNotEqual(self.git("show", "-s", "--format=%ct", first), self.git("show", "-s", "--format=%ct", second))
        for asked, other in ((first, second), (second, first)):
            with self.subTest(asked=asked[:8]):
                self.put_assets()
                self.assertEqual(0, self.publish(hash_=asked[:10]).returncode)
                text = self.body.read_text(encoding="utf-8")
                self.assertIn(self.commit_line(asked), text)
                self.assertNotIn(other, text)
        self.assertIn(" 1577934245000 -->", self.body.read_text(encoding="utf-8"), "2020-01-02T03:04:05Z, the committer's time, in milliseconds")

    def test_a_line_that_the_notes_already_have_is_replaced_so_that_only_one_is_left(self):
        self.notes.write_text("REau Dev.\n<!-- reau-dev-commit: " + "a" * 40 + " 1 -->\nfim\n", encoding="utf-8")
        self.assertEqual(0, self.publish().returncode)
        text = self.body.read_text(encoding="utf-8")
        self.assertEqual(1, text.count("reau-dev-commit"), text)
        self.assertNotIn("a" * 40, text)
        self.assertTrue(text.startswith("REau Dev.\nfim\n"), text)

    def test_the_label_of_the_file_does_not_change_with_the_line_in_the_notes(self):
        self.assertEqual(0, self.publish().returncode)
        label = self.release_labels()["REau-Dev.apk"]
        self.assertEqual(f"REau-Dev.apk ({self.commit[:8]})", label)
        self.assertNotIn("reau-dev-commit", label)
        upload = next(c for c in self.calls() if c.startswith("gh release upload"))
        self.assertNotIn("reau-dev-commit", upload)

    def test_the_final_check_reads_the_text_back_and_stops_when_the_line_is_not_there(self):
        done = self.publish(env={"FAKE_BODY_DROPPED": "1"})
        self.assertEqual(1, done.returncode, done.stdout)
        self.assertIn("não tem a linha do commit publicado", done.stderr)
        self.assertIn("rode o script de novo (ele é idempotente", done.stderr)
        done = self.publish(env={"FAKE_BODY_FAILS": "1"})
        self.assertEqual(1, done.returncode, done.stdout)
        self.assertIn("não leu o texto da release depois", done.stderr)

    def test_the_final_check_wants_the_line_of_this_commit_not_another_one_left_in_the_text(self):
        self.body.write_text("<!-- reau-dev-commit: " + "b" * 40 + " 1766000000000 -->\n", encoding="utf-8")
        done = self.publish(env={"FAKE_BODY_DROPPED": "1"})
        self.assertEqual(1, done.returncode, done.stdout)
        self.assertIn("não tem a linha do commit publicado", done.stderr)

    def test_the_final_check_wants_the_line_alone_not_inside_another_text(self):
        for text in (self.commit_line() + " extra\n", "texto " + self.commit_line() + "\n"):
            with self.subTest(text=text):
                self.body.write_text(text, encoding="utf-8")
                done = self.publish(env={"FAKE_BODY_DROPPED": "1"})
                self.assertEqual(1, done.returncode, done.stdout)
                self.assertIn("não tem a linha do commit publicado", done.stderr)

    def test_the_final_check_accepts_the_text_that_comes_back_with_windows_line_ends(self):
        done = self.publish(env={"FAKE_BODY_CRLF": "1"})
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn(self.commit_line(), done.stdout)

    def test_the_commit_time_is_asked_before_anything_is_written_and_a_commit_without_time_stops(self):
        git = self.bin / "git"
        git.write_text(git.read_text(encoding="utf-8").replace("rev-parse | show)", "rev-parse)").replace("  push)", '  show) echo "${FAKE_TIME-}" ;;\n  push)'), encoding="utf-8")
        for bad in ("", "abc", "0", "-5", "1.5"):
            with self.subTest(time=bad):
                self.log.unlink(missing_ok=True)
                self.assertStopped(self.publish(env={"FAKE_TIME": bad}), "hora do commit")
        self.assertEqual(0, self.publish(env={"FAKE_TIME": "1766000000"}).returncode)
        self.assertIn("reau-dev-commit: " + self.commit + " 1766000000000 -->", self.body.read_text(encoding="utf-8"))


    def test_the_commit_time_is_asked_without_the_signature_of_the_commit(self):
        self.assertEqual(0, self.publish().returncode)
        shows = [c for c in self.calls() if c.startswith("git show")]
        self.assertEqual([f"git show -s --no-show-signature --format=%ct {self.commit}"], shows)

    def test_the_notes_without_an_end_of_line_still_get_the_line_on_a_line_of_its_own(self):
        self.notes.write_text("REau Dev, sem quebra de linha final.", encoding="utf-8")
        self.assertEqual(0, self.publish().returncode)
        self.assertEqual("REau Dev, sem quebra de linha final.\n\n" + self.commit_line() + "\n", self.body.read_text(encoding="utf-8"))

    def test_notes_that_are_only_the_old_line_give_a_text_of_just_the_new_line(self):
        self.notes.write_text("<!-- reau-dev-commit: " + "a" * 40 + " 1 -->\n", encoding="utf-8")
        self.assertEqual(0, self.publish().returncode)
        self.assertEqual("\n" + self.commit_line() + "\n", self.body.read_text(encoding="utf-8"))

    @unittest.skipIf(os.geteuid() == 0, "root reads any file")
    def test_notes_that_cannot_be_read_stop_before_anything_is_written(self):
        self.notes.chmod(0)
        self.assertStopped(self.publish(), "não consegui ler o arquivo das notas")
        self.assertEqual([], self.written())


class DryRunTest(Case):
    def test_the_dry_run_checks_and_prints_what_it_would_do_but_writes_nothing(self):
        done = self.publish("--ensaio")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], self.written(), self.calls())
        self.assertIn("[ensaio] faria: " + "git push --force origin " + f"{self.commit}:refs/tags/dev-build", done.stdout)
        self.assertIn("[ensaio] faria: gh release upload dev-build", done.stdout)
        self.assertIn(f"REau-Dev.apk#REau-Dev.apk\\ \\({self.commit[:8]}\\)", done.stdout)
        self.assertIn("[ensaio] faria: gh release delete-asset dev-build REau-Dev-0123abcd.apk --yes", done.stdout)
        self.assertEqual(["REau-Dev-0123abcd.apk", "REau-Dev.apk"], self.release_files())
        self.assertEqual("REau-Dev.apk (0123abcd)", self.release_labels()["REau-Dev.apk"])
        self.assertEqual("o texto antigo da release\n", self.body.read_text(encoding="utf-8"), "the dry run leaves the text alone")

    def test_the_dry_run_still_stops_at_an_immutable_release_and_at_the_option_turned_on(self):
        self.assertStopped(self.publish("--ensaio", env={"FAKE_STATE": "true false true"}), "IMUTÁVEL")
        self.assertStopped(self.publish("--ensaio", env={"FAKE_OPTION": "true"}), "LIGADA")


class RefusedTest(Case):
    def test_an_immutable_release_stops_before_anything_is_written_and_says_how_to_fix_it(self):
        done = self.publish(env={"FAKE_STATE": "true false true"})
        self.assertStopped(done, "a release dev-build é IMUTÁVEL")
        self.assertIn("Apague-a e recrie-a", done.stderr)
        self.assertEqual(["REau-Dev-0123abcd.apk", "REau-Dev.apk"], self.release_files())

    def test_the_option_of_the_repository_turned_on_stops_before_anything_is_written_and_says_why(self):
        done = self.publish(env={"FAKE_OPTION": "true"})
        self.assertStopped(done, "a opção \"immutable releases\" do repositório está LIGADA")
        self.assertIn("imutável para sempre", done.stderr)
        self.assertIn("publicar_release.sh", done.stderr)
        self.assertEqual(["REau-Dev-0123abcd.apk", "REau-Dev.apk"], self.release_files())
        self.assertFalse(self.called("gh release view"), "it stops before it even looks at the release")

    def test_an_option_that_cannot_be_read_or_is_not_false_stops_before_anything_is_written(self):
        self.assertStopped(self.publish(env={"FAKE_OPTION_FAILS": "1"}), "não consegui ler a opção")
        for answer in ("", "null", "maybe"):
            with self.subTest(answer=answer):
                self.assertStopped(self.publish(env={"FAKE_OPTION": answer}), "não consegui saber se a opção")

    def test_a_release_that_is_not_there_stops_and_is_not_created(self):
        done = self.publish(env={"FAKE_VIEW_FAILS": "1"})
        self.assertStopped(done, "o gh não achou a release dev-build")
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
                self.assertStopped(self.publish(env={"FAKE_STATE": state}), "não consegui saber se a release dev-build é imutável")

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
        self.assertIn("o gh não subiu o arquivo", done.stderr)
        self.assertFalse(self.called("gh release delete-asset") or self.called("git push") or self.called("gh release edit"), self.calls())

    def test_every_failed_write_says_to_run_the_script_again_because_it_is_idempotent(self):
        for variable, message in (("FAKE_UPLOAD_FAILS", "o gh não subiu o arquivo"), ("FAKE_DELETE_FAILS", "o gh não apagou REau-Dev-0123abcd.apk"),
                                  ("FAKE_PUSH_FAILS", "o git não moveu a tag dev-build"), ("FAKE_EDIT_FAILS", "o gh não trocou o texto da release")):
            with self.subTest(variable=variable):
                self.put_assets(("REau-Dev.apk", "REau-Dev.apk (0123abcd)"), ("REau-Dev-0123abcd.apk", ""))
                done = self.publish(env={variable: "1"})
                self.assertEqual(1, done.returncode, done.stdout)
                self.assertIn(message, done.stderr)
                self.assertIn("rode o script de novo (ele é idempotente", done.stderr)

    def test_running_it_again_after_a_failure_in_the_middle_finishes_the_job(self):
        self.assertEqual(1, self.publish(env={"FAKE_PUSH_FAILS": "1"}).returncode)
        again = self.publish()
        self.assertEqual(0, again.returncode, again.stdout + again.stderr)
        self.assertEqual({"REau-Dev.apk": f"REau-Dev.apk ({self.commit[:8]})"}, self.release_labels())

    def test_a_failed_push_stops_before_the_notes_and_says_so(self):
        done = self.publish(env={"FAKE_PUSH_FAILS": "1"})
        self.assertEqual(1, done.returncode)
        self.assertIn("o git não moveu a tag dev-build", done.stderr)
        self.assertFalse(self.called("gh release edit"), self.calls())

    def test_a_release_that_ends_with_two_apk_files_is_not_called_published(self):
        # a delete that did not happen (the fake keeps the file): the release would have two .apk, so the script says so
        gh = self.bin / "gh"
        gh.write_text(gh.read_text(encoding="utf-8").replace('grep -v "^$4$TAB" "$FAKE_ASSETS" > "$FAKE_ASSETS.new" || true\n    mv "$FAKE_ASSETS.new" "$FAKE_ASSETS" ;;', ":;;"), encoding="utf-8")
        done = self.publish()
        self.assertEqual(1, done.returncode, done.stdout)
        self.assertIn("deveria ter UM arquivo .apk e tem", done.stderr)
        self.assertIn("REau-Dev-0123abcd.apk", done.stderr)

    def test_a_release_without_the_file_after_the_upload_is_not_called_published(self):
        self.put_assets()
        done = self.publish(env={"FAKE_UPLOAD_SKIPS": "REau-Dev.apk"})
        self.assertEqual(1, done.returncode, done.stdout)
        self.assertIn("deveria ter UM arquivo .apk e tem: nenhum", done.stderr)

    def test_a_release_whose_file_lost_its_label_or_has_another_is_not_called_published(self):
        done = self.publish(env={"FAKE_LABEL_DROPPED": "1"})
        self.assertEqual(1, done.returncode, done.stdout)
        self.assertIn(f'com o rótulo "REau-Dev.apk ({self.commit[:8]})"', done.stderr)
        self.put_assets(("REau-Dev.apk", "REau-Dev.apk (0123abcd)"))
        gh = self.bin / "gh"
        gh.write_text(gh.read_text(encoding="utf-8").replace('printf \'%s\\t%s\\n\' "$name" "$label"', 'printf \'%s\\t%s\\n\' "$name" "REau-Dev.apk (0123abcd)"'), encoding="utf-8")
        done = self.publish()
        self.assertEqual(1, done.returncode, done.stdout)
        self.assertIn("a REau Dev leria o commit errado", done.stderr)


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
        self.assertIn(f"git push --force outro {self.commit}:refs/tags/dev-build", self.calls())


class UsageTest(Case):
    def test_missing_arguments_or_a_bad_hash_or_an_unknown_option_are_usage_errors_before_any_call(self):
        cases = [[], [self.commit[:12]], [self.commit[:12], str(self.apk)], ["xyz", str(self.apk), "--notas", str(self.notes)],
                 [self.commit[:4], str(self.apk), "--notas", str(self.notes)],
                 [self.commit[:12], str(self.apk), "--notas", str(self.notes), "--forca"], [self.commit[:12], str(self.apk), "--notas"],
                 [self.commit[:12], str(self.apk), "extra", "--notas", str(self.notes)]]
        # a hash in capitals is refused; a commit whose first 12 characters are all digits (about 1 in 280) has no capital form, and is a valid hash as it is
        if self.commit[:12].upper() != self.commit[:12]:
            cases.append([self.commit[:12].upper(), str(self.apk), "--notas", str(self.notes)])
        for args in cases:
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
        # the fake gh does not run jq: here the expressions of the script run on the shape of `gh release view --json` and of the API
        if shutil.which("jq") is None:
            self.skipTest("jq is not installed")
        text = SCRIPT.read_text(encoding="utf-8")
        state = re.search(r"--json isPrerelease,isDraft,isImmutable --jq '([^']+)'", text)
        names = re.search(r"--json assets --jq '(\.assets\[\]\.name)'", text)
        labels = re.search(r"--json assets --jq '(\.assets\[\] \|[^']+)'", text)
        self.assertTrue(state and names and labels)
        answer = json.dumps({"isPrerelease": True, "isDraft": False, "isImmutable": False, "assets": [
            {"name": "REau-Dev.apk", "label": "REau-Dev.apk (0123abcd)"}, {"name": "REau-Dev-0123abcd.apk", "label": None}, {"name": "SHA256SUMS"}]})
        run = lambda expression, text=answer: subprocess.run(["jq", "-r", expression], input=text, capture_output=True, text=True, check=True).stdout  # noqa: E731
        self.assertEqual("true false false\n", run(state.group(1)))
        self.assertEqual("REau-Dev.apk\nREau-Dev-0123abcd.apk\nSHA256SUMS\n", run(names.group(1)))
        self.assertEqual("REau-Dev.apk\tREau-Dev.apk (0123abcd)\nREau-Dev-0123abcd.apk\t\nSHA256SUMS\t\n", run(labels.group(1)))
        self.assertEqual("false\n", run(".enabled", json.dumps({"enabled": False})))
        body = re.search(r"--json body --jq (\.body)\)", text)
        self.assertTrue(body)
        self.assertEqual("um\n\n<!-- reau-dev-commit: abc 1 -->\n", run(body.group(1), json.dumps({"body": "um\n\n<!-- reau-dev-commit: abc 1 -->"})))

    def test_the_script_never_creates_a_release_a_tag_or_touches_a_branch(self):
        code = "\n".join(line for line in SCRIPT.read_text(encoding="utf-8").splitlines() if not line.lstrip().startswith("#"))
        for forbidden in ("release create", "git tag", "push origin", "--delete", "git checkout", "git reset", "release delete ", "-X PUT", "-X DELETE", "--method"):
            self.assertNotIn(forbidden, code)

    def test_it_is_executable(self):
        self.assertTrue(os.access(SCRIPT, os.X_OK))


if __name__ == "__main__":
    unittest.main()
