"""Tests for scripts/apk_commit.py: the commit the build wrote in an APK is read from the dex (BuildConfig.GIT_COMMIT) and from the
META-INF/version-control-info.textproto, and nothing else (not the path of the build machine).

The APKs here are small zips; the SDK's dexdump is replaced by a script that prints, for a "dex" whose content is the name of a sample,
the text the real tool prints (the layout of its listing of a class, with its static fields and their values).

Run from the repo root:  python3 -I -m unittest discover -s scripts -p "test_apk_commit.py" -v
"""
import contextlib
import io
import os
import stat
import sys
import tempfile
import unittest
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import apk_commit  # noqa: E402

BUILD_CONFIG = """Processing 'classes.dex'...
Class #0            -
  Class descriptor  : 'Lcom/reau/app/BuildConfig;'
  Access flags      : 0x0011 (PUBLIC FINAL)
  Static fields     -
    #0              : (in Lcom/reau/app/BuildConfig;)
      name          : 'APPLICATION_ID'
      type          : 'Ljava/lang/String;'
      access        : 0x0019 (PUBLIC STATIC FINAL)
      value         : "com.reau.app"
    #1              : (in Lcom/reau/app/BuildConfig;)
      name          : 'GIT_COMMIT'
      type          : 'Ljava/lang/String;'
      access        : 0x0019 (PUBLIC STATIC FINAL)
      value         : "%s"
    #2              : (in Lcom/reau/app/BuildConfig;)
      name          : 'VERSION_NAME'
      type          : 'Ljava/lang/String;'
      access        : 0x0019 (PUBLIC STATIC FINAL)
      value         : "0.5.0"
"""
OTHER_CLASS = """Class #1            -
  Class descriptor  : 'Lorg/conscrypt/BuildConfig;'
  Static fields     -
    #0              : (in Lorg/conscrypt/BuildConfig;)
      name          : 'GIT_COMMIT'
      type          : 'Ljava/lang/String;'
      access        : 0x0019 (PUBLIC STATIC FINAL)
      value         : "libraryaaaa"
"""
NO_FIELD = """Class #0            -
  Class descriptor  : 'Lcom/reau/app/BuildConfig;'
  Static fields     -
    #0              : (in Lcom/reau/app/BuildConfig;)
      name          : 'VERSION_NAME'
      type          : 'Ljava/lang/String;'
      access        : 0x0019 (PUBLIC STATIC FINAL)
      value         : "0.5.0"
"""
NO_VALUE = """Class #0            -
  Class descriptor  : 'Lcom/reau/app/BuildConfig;'
  Static fields     -
    #0              : (in Lcom/reau/app/BuildConfig;)
      name          : 'GIT_COMMIT'
      type          : 'Ljava/lang/String;'
      access        : 0x0019 (PUBLIC STATIC FINAL)
    #1              : (in Lcom/reau/app/BuildConfig;)
      name          : 'VERSION_NAME'
      type          : 'Ljava/lang/String;'
      access        : 0x0019 (PUBLIC STATIC FINAL)
      value         : "0.5.0"
"""
COMMIT = "4d0520918cd6"
REVISION = "4d0520918cd68e6d42eb2eb7decd09d06550d7d3"
TEXTPROTO = f'repositories {{\n  system: GIT\n  local_root_path: "/casa/quem/projeto"\n  revision: "{REVISION}"\n}}\n'
NO_GIT = "generate_error_reason: NO_VALID_GIT_FOUND\n"


def sample(name: str) -> str:
    return {
        "app": BUILD_CONFIG % COMMIT,
        "unknown": BUILD_CONFIG % "?",
        "other-first": OTHER_CLASS + BUILD_CONFIG % COMMIT,
        "other-only": OTHER_CLASS,
        "no-field": NO_FIELD,
        "no-value": NO_VALUE,
        "nothing": "Class #0 -\n  Class descriptor  : 'Lcom/x/Y;'\n",
    }[name]


class Case(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.tmp = self._tmp.name
        self.dexdump = os.path.join(self.tmp, "dexdump")
        with open(self.dexdump, "w", encoding="utf-8") as f:
            f.write("#!/usr/bin/env python3\nimport sys\nsys.stdout.write(open(sys.argv[1]).read())\n")
        os.chmod(self.dexdump, os.stat(self.dexdump).st_mode | stat.S_IXUSR)

    def apk(self, dexes: dict[str, str], textproto: str | None = None) -> str:
        path = os.path.join(self.tmp, "a.apk")
        with zipfile.ZipFile(path, "w") as z:
            z.writestr("AndroidManifest.xml", "x")
            for name, text in dexes.items():
                z.writestr(name, sample(text))
            if textproto is not None:
                z.writestr(apk_commit.TEXTPROTO, textproto)
        return path

    def run_main(self, apk: str, *extra: str) -> tuple[int, str, str]:
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = apk_commit.main([apk, "--dexdump", self.dexdump, *extra])
        return code, out.getvalue(), err.getvalue()


class ReadTest(Case):
    def test_the_commit_and_the_revision_of_a_release_are_read(self):
        code, out, _ = self.run_main(self.apk({"classes.dex": "app"}, TEXTPROTO))
        self.assertEqual(0, code)
        self.assertEqual(f"git_commit={COMMIT}\nrevision={REVISION}\n", out)

    def test_a_build_outside_a_clone_has_a_commit_in_the_dex_and_no_revision(self):
        code, out, _ = self.run_main(self.apk({"classes.dex": "app"}, NO_GIT))
        self.assertEqual(0, code)
        self.assertEqual(f"git_commit={COMMIT}\nrevision=\n", out)

    def test_a_debug_apk_has_no_textproto_and_that_is_an_empty_revision(self):
        self.assertEqual(f"git_commit={COMMIT}\nrevision=\n", self.run_main(self.apk({"classes.dex": "app"}))[1])

    def test_a_question_mark_is_what_the_build_wrote_when_it_found_no_git(self):
        self.assertEqual("git_commit=?\nrevision=\n", self.run_main(self.apk({"classes.dex": "unknown"}))[1])

    def test_the_class_is_found_in_a_later_dex_and_a_library_buildconfig_is_not_taken_for_it(self):
        apk = self.apk({"classes.dex": "other-only", "classes2.dex": "nothing", "classes3.dex": "other-first"})
        self.assertEqual(f"git_commit={COMMIT}\nrevision=\n", self.run_main(apk)[1])

    def test_a_library_buildconfig_alone_is_not_the_apps(self):
        code, out, err = self.run_main(self.apk({"classes.dex": "other-only"}))
        self.assertEqual((1, ""), (code, out))
        self.assertIn("não tem BuildConfig.GIT_COMMIT", err)

    def test_an_app_buildconfig_without_the_field_is_not_a_commit(self):
        self.assertEqual(1, self.run_main(self.apk({"classes.dex": "no-field"}))[0])

    def test_a_commit_field_with_no_value_is_not_the_next_fields_value(self):
        self.assertEqual(1, self.run_main(self.apk({"classes.dex": "no-value"}))[0])

    def test_the_first_dex_that_has_it_is_enough(self):
        apk = self.apk({"classes.dex": "app", "classes2.dex": "nothing"})
        self.assertEqual(f"git_commit={COMMIT}\nrevision=\n", self.run_main(apk)[1])

    def test_the_build_machine_path_in_the_textproto_is_never_printed(self):
        code, out, err = self.run_main(self.apk({"classes.dex": "app"}, TEXTPROTO))
        self.assertEqual(0, code)
        self.assertNotIn("/casa/quem", out + err)

    def test_the_revision_is_lowercase_and_only_a_full_hash_counts(self):
        self.assertEqual(REVISION, apk_commit.revision_in(f'revision: "{REVISION.upper()}"'))
        self.assertEqual("", apk_commit.revision_in('revision: "4d052091"'))
        self.assertEqual("", apk_commit.revision_in(NO_GIT))

    def test_only_dex_files_of_the_classes_family_are_read(self):
        apk = self.apk({"assets/classes.dex": "app", "classes.dex.bak": "app"})
        self.assertEqual(1, self.run_main(apk)[0])


class UsageTest(Case):
    def test_a_file_that_is_not_an_apk_is_a_usage_error_not_a_traceback(self):
        path = os.path.join(self.tmp, "nao.apk")
        with open(path, "wb") as f:
            f.write(b"nao e zip")
        code, _, err = self.run_main(path)
        self.assertEqual(2, code)
        self.assertIn("não consegui abrir o APK", err)

    def test_a_missing_dexdump_is_a_usage_error(self):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = apk_commit.main([self.apk({"classes.dex": "app"}), "--dexdump", os.path.join(self.tmp, "nada")])
        self.assertEqual(2, code)
        self.assertIn("dexdump", err.getvalue())

    def test_wrong_arguments_print_the_usage(self):
        err = io.StringIO()
        with contextlib.redirect_stderr(err):
            self.assertEqual(2, apk_commit.main(["so-o-apk"]))
        self.assertIn("--dexdump", err.getvalue())


if __name__ == "__main__":
    unittest.main()
