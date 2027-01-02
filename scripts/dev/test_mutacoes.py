"""Tests of the mutation tooling itself: the list is well formed and its snippets are still in the code (no Gradle needed), the slices
split it exactly, and a file left mutated by a killed run is put back."""
import contextlib
import io
import re
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import mutacoes  # noqa: E402
import mutate  # noqa: E402
import run_unit  # noqa: E402


class ListaTest(unittest.TestCase):
    # The list had 13,081 entries on 31/12/2026, 13,573 on 01/01/2027 and 13,906 on 02/01/2027. A merge of an old copy of mutacoes.py had taken some 300 out in one commit (8bff2eb83) and nothing said so: every
    # other test here looks at what is in the list, not at what left it. So the list may not fall under this floor. Taking a mutation out with the code it was of is
    # normal; when that brings the count under the floor, lower it in the same commit, saying why.
    FEWEST = 13_700

    def test_the_list_did_not_lose_a_whole_block(self):
        self.assertGreaterEqual(len(mutacoes.MUTATIONS), self.FEWEST, "mutations were lost (a merge over an old copy?): compare by name with the commit before")

    def test_the_floor_follows_the_list(self):
        self.assertLess(len(mutacoes.MUTATIONS) - self.FEWEST, 300, "the list grew: raise FEWEST, or a block as big as the lost one could go unseen")

    def test_every_entry_has_five_parts_and_a_unique_name(self):
        names = [m[0] for m in mutacoes.MUTATIONS]
        for m in mutacoes.MUTATIONS:
            self.assertEqual(5, len(m), m[0])
            self.assertTrue(m[4] and all(isinstance(c, str) for c in m[4]), f"{m[0]}: needs the test classes")
            self.assertNotEqual(m[2], m[3], f"{m[0]}: the mutation changes nothing")
        self.assertEqual([], sorted({n for n in names if names.count(n) > 1}), "names must be unique (the filter picks by name)")

    def test_every_snippet_is_in_its_file_exactly_once(self):
        stale = []
        for name, rel, old, _new, _classes in mutacoes.MUTATIONS:
            text = (mutate.ROOT / rel).read_text(encoding="utf-8")
            count = max(text.count(old), text.count(old.replace("\n", "\r\n")) if "\n" in old else 0)
            if count != 1:
                stale.append(f"{name}: {count}x in {rel}")
        self.assertEqual([], stale, "update the snippet after a refactor")


class IncrementalRetryTest(unittest.TestCase):
    """08/12/2026: a compile error with no failed test is tried once more from scratch (-Pkotlin.incremental=false), because Kotlin's incremental compile lost the other files of
    the package after a one-line mutation of DashWifiManager.kt ("Unresolved reference"); a mutation that does not compile at all still says so."""

    class Done:
        def __init__(self, code, text=""):
            self.returncode, self.stdout, self.stderr = code, text, ""

    def run_main(self, results):
        seen = []

        def fake(command, **kw):
            seen.append(command)
            return results[len(seen) - 1]

        out = io.StringIO()
        with mock.patch.object(run_unit.subprocess, "run", fake), contextlib.redirect_stdout(out):
            code = run_unit.main(["SunPlaceTest"])
        return code, seen, out.getvalue()

    def test_a_compile_error_the_scratch_build_does_not_have_runs_the_tests(self):
        code, seen, said = self.run_main([self.Done(1, "e: file:///x.kt:1:1 Unresolved reference 'a'."), self.Done(0)])
        self.assertEqual(0, code)
        self.assertEqual(2, len(seen))
        self.assertNotIn("-Pkotlin.incremental=false", seen[0])
        self.assertIn("-Pkotlin.incremental=false", seen[1])
        self.assertIn("VERDE", said)

    def test_a_compile_error_that_stays_is_still_not_compiled(self):
        code, seen, said = self.run_main([self.Done(1, "e: file:///x.kt:1:1 boom"), self.Done(1, "e: file:///x.kt:1:1 boom")])
        self.assertEqual(2, code)
        self.assertEqual(2, len(seen))
        self.assertIn("NÃO COMPILOU", said)

    def test_a_failed_test_is_not_tried_again(self):
        code, seen, said = self.run_main([self.Done(1, "FooTest > bar FAILED\n")])
        self.assertEqual(1, code)
        self.assertEqual(1, len(seen))
        self.assertIn("FALHOU: FooTest > bar", said)

    def test_a_failure_with_no_compile_error_is_not_tried_again(self):
        code, seen, _ = self.run_main([self.Done(1, "no disk")])
        self.assertEqual(2, code)
        self.assertEqual(1, len(seen))


class WarningsFlagTest(unittest.TestCase):
    """The build fails on a Kotlin warning; the runner of the mutation tests has to turn that off, or a mutation that leaves a variable unused
    would count as "did not compile" instead of being run."""

    def test_the_runner_passes_the_property_the_build_reads(self):
        here = Path(__file__).resolve().parent
        root = here.parents[1]
        self.assertIn("reauAllowWarnings", (root / "app" / "build.gradle.kts").read_text(encoding="utf-8"))
        self.assertIn("-PreauAllowWarnings", (here / "run_unit.py").read_text(encoding="utf-8"))


class OfflineTest(unittest.TestCase):
    """03/12/2026: on GitHub each mutation took 2 min 35 s waiting on the network at every Gradle start. With REAU_GRADLE_OFFLINE=1 the Gradle of the mutations runs
    --offline, but the baseline (the first Gradle, which downloads everything) does not; without the variable nothing changes."""

    class Done:
        returncode, stdout, stderr = 0, "", ""

    def gradle_command(self, value):
        """The command run_unit.main builds, with the variable [value] (None: not defined)."""
        seen = []
        with mock.patch.dict(run_unit.os.environ, {} if value is None else {"REAU_GRADLE_OFFLINE": value}, clear=False):
            if value is None:
                run_unit.os.environ.pop("REAU_GRADLE_OFFLINE", None)
            with mock.patch.object(run_unit.subprocess, "run", lambda command, **kw: seen.append(command) or self.Done()):
                with contextlib.redirect_stdout(io.StringIO()):
                    run_unit.main(["SunPlaceTest"])
        return seen[0]

    def test_offline_enters_only_with_the_variable_set_to_1(self):
        self.assertIn("--offline", self.gradle_command("1"))
        self.assertNotIn("--offline", self.gradle_command(None))
        self.assertNotIn("--offline", self.gradle_command("0"))
        self.assertNotIn("--offline", self.gradle_command(""))

    def test_with_1_all_is_offline_and_after_baseline_leaves_the_baseline_online(self):
        """mutacoes.main: what the baseline and the mutations find in the variable (run_unit.py adds --offline only for "1")."""
        seen = {}

        def preflight(wanted):
            seen["baseline"] = mutate.ENV.get("REAU_GRADLE_OFFLINE")
            return True

        def run(mutations, command):
            seen["mutation"] = mutate.ENV.get("REAU_GRADLE_OFFLINE")
            return 1

        def go(variable):
            seen.clear()
            keep = dict(mutate.ENV)
            mutate.ENV.pop("REAU_GRADLE_OFFLINE", None)
            if variable is not None:
                mutate.ENV["REAU_GRADLE_OFFLINE"] = variable
            try:
                with mock.patch.object(mutacoes, "MUTATIONS", [("a", "x.kt", "1", "2", ["ATest"])]), \
                        mock.patch.object(mutacoes, "preflight", preflight), mock.patch.object(mutate, "run", run), \
                        mock.patch.object(mutate, "recover", lambda: 0), contextlib.redirect_stdout(io.StringIO()) as said:
                    code = mutacoes.main([])
            finally:
                mutate.ENV.clear()
                mutate.ENV.update(keep)
            return code, dict(seen), said.getvalue()

        code, got, said = go("1")
        self.assertEqual(0, code)
        self.assertEqual({"baseline": "1", "mutation": "1"}, got)
        self.assertIn("Gradle offline", said)
        code, got, said = go("after-baseline")
        self.assertEqual({"baseline": "after-baseline", "mutation": "1"}, got)
        self.assertNotIn("--offline", self.gradle_command("after-baseline"))
        self.assertIn("Tempo médio por mutação", said)
        self.assertIn("Gradle offline", said)
        code, got, said = go(None)
        self.assertEqual({"baseline": None, "mutation": None}, got)
        self.assertNotIn("Gradle offline", said)


class OnlyARunPutsFilesBackTest(unittest.TestCase):
    """28/12/2026: --lista during a run in the same worktree restored the file that run had mutated."""

    def restores(self, argv):
        asked = []
        with mock.patch.object(mutacoes, "MUTATIONS", [("a", "x.py", "1", "2", ["test_a.py"])]), mock.patch.object(mutate, "run", lambda *a: 1), \
                mock.patch.object(mutate, "recover", lambda: asked.append(1) or 0), contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(0, mutacoes.main(argv))
        return len(asked)

    def test_listing_restores_nothing(self):
        self.assertEqual(0, self.restores(["--lista"]))
        self.assertEqual(0, self.restores(["--fatia", "1/1", "--lista", "a"]))

    def test_a_run_restores_what_an_interrupted_one_left(self):
        self.assertEqual(1, self.restores([]))


class CommandForTest(unittest.TestCase):
    def test_python_test_files_run_with_unittest_and_jvm_classes_with_gradle(self):
        py = mutacoes.command_for(["test_apk_audit.py"])
        self.assertEqual(["-m", "unittest", "discover"], py[2:5] if py[1] == "-B" else py[1:4])
        self.assertIn("test_apk_audit.py", py)
        self.assertTrue(mutacoes.command_for(["SunPlaceTest"])[1].endswith("run_unit.py"))
        self.assertEqual("SunPlaceTest", mutacoes.command_for(["SunPlaceTest"])[-1])

    def test_a_python_test_in_a_folder_runs_from_that_folder_and_a_bare_name_from_scripts(self):
        bare = mutacoes.command_for(["test_apk_audit.py"])
        self.assertEqual(["-s", "scripts", "-t", "scripts", "-p", "test_apk_audit.py"], bare[bare.index("-s"):])
        nested = mutacoes.command_for(["registro/test_chaves.py", "registro/test_olhadas.py"])
        self.assertEqual(["-s", "scripts/registro", "-t", "scripts/registro", "-p", "test_chaves.py", "-p", "test_olhadas.py"], nested[nested.index("-s"):])

    def test_test_files_of_one_mutation_in_two_folders_are_refused(self):
        with self.assertRaises(ValueError):
            mutacoes.command_for(["registro/test_chaves.py", "test_apk_audit.py"])

    def test_every_python_test_named_in_the_list_exists(self):
        faltam = [f"{m[0]}: {c}" for m in mutacoes.MUTATIONS for c in m[4] if c.endswith(".py") and not (mutate.ROOT / "scripts" / c).is_file()]
        self.assertEqual([], faltam)


    def test_every_jvm_test_class_named_in_the_list_exists(self):
        """A class that is gone (or renamed) makes Gradle fail with "No tests found for given includes", and the mutation reads as invalid."""
        sources = " ".join(p.read_text(encoding="utf-8") for folder in ("test", "sharedTest") for p in (mutate.ROOT / "app" / "src" / folder).rglob("*.kt"))
        declared = set(re.findall(r"^\s*(?:internal |private |open |abstract )*class (\w+)", sources, flags=re.MULTILINE))
        faltam = [f"{m[0]}: {c}" for m in mutacoes.MUTATIONS for c in m[4] if not c.endswith(".py") and c not in declared]
        self.assertEqual([], faltam)

    def test_no_mutation_aims_at_a_file_that_is_gone(self):
        faltam = [f"{m[0]}: {m[1]}" for m in mutacoes.MUTATIONS if not (mutate.ROOT / m[1]).is_file()]
        self.assertEqual([], faltam)


class CauseTest(unittest.TestCase):
    """What run_unit says when Gradle fails with no compile error and no failed test."""

    def test_the_what_went_wrong_block_is_said_without_the_hints_after_it(self):
        out = "> Task :app:testDebugUnitTest FAILED\n\nFAILURE: Build failed with an exception.\n\n* What went wrong:\nExecution failed for task ':app:testDebugUnitTest'.\n> No tests found for given includes: [*.GoneTest] (--tests filter)\n\n* Try:\n> Run with --scan\n"
        said = run_unit.cause(out)
        self.assertIn("No tests found for given includes: [*.GoneTest]", said)
        self.assertIn("Execution failed for task", said)
        self.assertNotIn("--scan", said)

    def test_without_that_block_the_end_of_the_output_is_said(self):
        said = run_unit.cause("\n".join(f"line {n}" for n in range(40)))
        self.assertIn("line 39", said)
        self.assertNotIn("line 10\n", said)
        self.assertIn("(nenhuma saída)", run_unit.cause(""))


class PreflightTest(unittest.TestCase):
    """The check before the first Gradle mutation: a Gradle that does not end green with nothing mutated stops the run, with the cause said."""

    class Done:
        def __init__(self, code, out):
            self.returncode, self.stdout, self.stderr = code, out, ""

    def go(self, wanted, code, out):
        asked = []

        def run(command, **kwargs):
            asked.append(command)
            return self.Done(code, out)

        said = io.StringIO()
        with contextlib.redirect_stdout(said):
            ok = mutacoes.preflight(wanted, run=run)
        return ok, said.getvalue(), asked

    def test_a_green_gradle_goes_on_and_the_test_runs_the_classes_of_the_first_jvm_mutation(self):
        wanted = [("a", "x.py", "1", "2", ["test_a.py"]), ("b", "x.kt", "1", "2", ["BTest", "CTest"])]
        ok, said, asked = self.go(wanted, 0, "VERDE")
        self.assertTrue(ok)
        self.assertEqual(1, len(asked))
        self.assertEqual(["BTest", "CTest"], asked[0][-2:])
        self.assertIn("VERDE", said)

    def test_a_gradle_that_breaks_stops_the_run_and_says_why(self):
        ok, said, _ = self.go([("b", "x.kt", "1", "2", ["BTest"])], 2, "NÃO COMPILOU\nsem erro de compilação nem teste que falhou; o Gradle diz:\nNo space left on device")
        self.assertFalse(ok)
        self.assertIn("nenhuma mutação foi rodada", said)
        self.assertIn("No space left on device", said)

    def test_a_baseline_that_does_not_end_in_time_stops_the_run_and_says_so(self):
        def run(command, **kwargs):
            raise mutacoes.subprocess.TimeoutExpired(command, kwargs["timeout"])

        said = io.StringIO()
        with contextlib.redirect_stdout(said):
            ok = mutacoes.preflight([("b", "x.kt", "1", "2", ["BTest"])], run=run)
        self.assertFalse(ok)
        self.assertIn("não terminou", said.getvalue())
        self.assertIn("nenhuma mutação foi rodada", said.getvalue())

    def test_only_python_tests_need_no_gradle(self):
        ok, _, asked = self.go([("a", "x.py", "1", "2", ["test_a.py"])], 1, "")
        self.assertTrue(ok)
        self.assertEqual([], asked)


class FatiaTest(unittest.TestCase):
    def test_slices_cover_the_list_once(self):
        items = list(range(23))
        for total in (1, 2, 5, 6, 23, 30):
            parts = [mutacoes.fatia(items, i, total) for i in range(1, total + 1)]
            self.assertEqual(items, sorted(x for p in parts for x in p), total)
            self.assertLessEqual(max(map(len, parts)) - min(map(len, parts)), 1, total)

    def test_the_command_line(self):
        self.assertEqual(((2, 6), True, ["Once"]), mutacoes.parse(["--fatia", "2/6", "--lista", "Once"]))
        self.assertEqual((None, False, []), mutacoes.parse([]))
        with self.assertRaises(SystemExit):
            mutacoes.parse(["--list", "dono/"])  # 26/11/2026: a typo of --lista ran mutations as if it were a filter
        with self.assertRaises(SystemExit):
            mutacoes.parse(["--fatia", "7/6"])


class RunTest(unittest.TestCase):
    """mutate.run against a test command that is a small Python program: it reads the mutated file and decides how the "tests" end."""

    def run_one(self, program, old="1 + 1", new="1 + 2", source="x = 1 + 1\n", timeout=None):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "a.py").write_text(source, encoding="utf-8")
            keep = mutate.ROOT, mutate.PENDING, mutate.TIMEOUT_S
            mutate.ROOT, mutate.PENDING = root, root / "build" / "pendentes"
            if timeout is not None:
                mutate.TIMEOUT_S = timeout
            out = io.StringIO()
            try:
                with contextlib.redirect_stdout(out):
                    caught = mutate.run([("uma", "a.py", old, new)], [sys.executable, "-c", program])
            finally:
                mutate.ROOT, mutate.PENDING, mutate.TIMEOUT_S = keep
            pending = list((root / "build" / "pendentes").iterdir()) if (root / "build" / "pendentes").exists() else []
            return caught, out.getvalue(), (root / "a.py").read_text(encoding="utf-8"), pending

    def test_a_mutation_the_tests_fail_on_is_caught_and_the_file_is_put_back(self):
        program = "import sys; sys.exit(1 if '1 + 2' in open('a.py').read() else 0)"
        caught, said, after, pending = self.run_one(program)
        self.assertEqual(1, caught)
        self.assertIn("uma: PEGA", said)
        self.assertEqual("x = 1 + 1\n", after)
        self.assertEqual([], pending)

    def test_a_mutation_the_tests_pass_with_is_not_caught(self):
        caught, said, after, _ = self.run_one("print('VERDE')")
        self.assertEqual(0, caught)
        self.assertIn("uma: NÃO PEGA  VERDE", said)
        self.assertEqual("x = 1 + 1\n", after)

    def test_a_build_that_broke_is_not_a_caught_mutation(self):
        caught, said, _, _ = self.run_one("import sys; print('NÃO COMPILOU'); sys.exit(1)")
        self.assertEqual(0, caught)
        self.assertIn("uma: NÃO COMPILOU", said)

    def test_a_snippet_that_is_not_in_the_file_exactly_once_runs_nothing(self):
        for source in ("x = 2\n", "x = 1 + 1\ny = 1 + 1\n"):
            caught, said, after, _ = self.run_one("import sys; sys.exit(1)", source=source)
            self.assertEqual(0, caught)
            self.assertIn("uma: TRECHO NÃO ACHADO", said)
            self.assertEqual(source, after)

    def test_a_test_run_that_hangs_is_not_caught_and_the_file_is_put_back(self):
        caught, said, after, pending = self.run_one("import time; time.sleep(30)", timeout=1)
        self.assertEqual(0, caught)
        self.assertIn("uma: NÃO TERMINOU em 1 s", said)
        self.assertEqual("x = 1 + 1\n", after)
        self.assertEqual([], pending)

    def test_the_real_limit_is_a_quarter_of_an_hour(self):
        self.assertEqual(900, mutate.TIMEOUT_S)


class BytecodeTest(unittest.TestCase):
    """11/11/2026: a .pyc written from a mutated source outlived the restore (same size, same second), and the mutated code kept being loaded."""

    def run_recording(self, program):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "a.py").write_text("ok = 1 != 2\n", encoding="utf-8")
            keep = mutate.ROOT, mutate.PENDING
            mutate.ROOT, mutate.PENDING = root, root / "build" / "pendentes"
            try:
                with contextlib.redirect_stdout(io.StringIO()):
                    caught = mutate.run([("uma", "a.py", "!=", "==")], [sys.executable, "-c", program])
            finally:
                mutate.ROOT, mutate.PENDING = keep
            seen = (root / "seen.txt").read_text(encoding="utf-8") if (root / "seen.txt").exists() else ""
            return caught, seen, (root / "a.py").stat().st_mtime, (root / "a.py").read_text(encoding="utf-8")

    def test_the_tests_of_a_run_and_their_children_write_no_bytecode(self):
        program = "import os, sys; open('seen.txt', 'w').write(os.environ.get('PYTHONDONTWRITEBYTECODE', '')); sys.exit(1)"
        caught, seen, _, after = self.run_recording(program)
        self.assertEqual(1, caught)
        self.assertEqual("1", seen)
        self.assertEqual("ok = 1 != 2\n", after)

    def test_each_run_reads_bytecode_only_from_an_empty_cache_of_its_own(self):
        program = ("import os, sys; c = os.environ.get('PYTHONPYCACHEPREFIX', ''); "
                   "open('seen.txt', 'w').write(repr((c, os.path.isdir(c) and not os.listdir(c), os.path.abspath(c).startswith(os.getcwd())))); sys.exit(1)")
        caught, seen, _, after = self.run_recording(program)
        self.assertEqual(1, caught)
        cache, empty, inside_root = eval(seen)
        self.assertTrue(cache)
        self.assertTrue(empty)
        self.assertFalse(inside_root)
        self.assertEqual("ok = 1 != 2\n", after)

    def test_an_original_pyc_of_the_same_size_and_second_does_not_hide_the_mutation(self):
        """The case that hid three mutations: a .pyc of the original next to a mutated source of the same size and the same whole second."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "a.py").write_text("ok = 1 != 2\n", encoding="utf-8")
            import py_compile
            py_compile.compile(str(root / "a.py"), doraise=True)
            keep = mutate.ROOT, mutate.PENDING
            mutate.ROOT, mutate.PENDING = root, root / "build" / "pendentes"
            stamp = (root / "a.py").stat().st_mtime
            program = ("import os, sys; os.utime('a.py', (" + repr(stamp) + ", " + repr(stamp) + ")); sys.path.insert(0, '.'); "
                       "import a; sys.exit(1 if a.ok is False else 0)")
            try:
                with contextlib.redirect_stdout(io.StringIO()):
                    caught = mutate.run([("uma", "a.py", "!=", "==")], [sys.executable, "-c", program])
            finally:
                mutate.ROOT, mutate.PENDING = keep
            self.assertEqual(1, caught)


    def test_a_script_run_with_dash_i_leaves_no_bytecode_of_the_mutated_source(self):
        """`python3 -I` ignores PYTHONDONTWRITEBYTECODE and the cache prefix: the .pyc it writes of the mutation must not outlive the run."""
        program = ("import subprocess, sys; subprocess.run([sys.executable, '-I', '-c', 'import sys; sys.path.insert(0, \".\"); import a'], "
                   "cwd='.', check=True); sys.exit(1)")
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "a.py").write_text("ok = 1 != 2\n", encoding="utf-8")
            keep = mutate.ROOT, mutate.PENDING
            mutate.ROOT, mutate.PENDING = root, root / "build" / "pendentes"
            try:
                with contextlib.redirect_stdout(io.StringIO()):
                    caught = mutate.run([("uma", "a.py", "!=", "==")], [sys.executable, "-c", program])
            finally:
                mutate.ROOT, mutate.PENDING = keep
            self.assertEqual(1, caught)
            self.assertEqual([], list((root / "__pycache__").glob("a.*.pyc")) if (root / "__pycache__").exists() else [])


class RecoverTest(unittest.TestCase):
    def test_a_file_left_mutated_is_put_back_and_the_trace_goes(self):
        with tempfile.TemporaryDirectory() as tmp:
            root, pending = Path(tmp), Path(tmp) / "build" / "pendentes"
            pending.mkdir(parents=True)
            target = root / "src" / "A.kt"
            target.parent.mkdir()
            target.write_text("mutated", encoding="utf-8")
            (pending / "src__A.kt.orig").write_bytes(b"original")
            (pending / "src__A.kt.path").write_text("src/A.kt", encoding="utf-8")
            self.assertEqual(1, mutate.recover(root, pending))
            self.assertEqual("original", target.read_text(encoding="utf-8"))
            self.assertEqual([], list(pending.iterdir()))
            self.assertEqual(0, mutate.recover(root, pending), "nothing left to restore")

    def test_a_trace_cut_short_restores_nothing_and_does_not_touch_the_root(self):
        with tempfile.TemporaryDirectory() as tmp:
            root, pending = Path(tmp), Path(tmp) / "build" / "pendentes"
            pending.mkdir(parents=True)
            (root / "keep.txt").write_text("intact", encoding="utf-8")
            (pending / "a.orig").write_bytes(b"")   # the run died writing the backup
            (pending / "a.path").write_text("", encoding="utf-8")
            self.assertEqual(0, mutate.recover(root, pending))
            self.assertEqual("intact", (root / "keep.txt").read_text(encoding="utf-8"))
            self.assertEqual([], list(pending.iterdir()))

    def test_no_pending_folder_is_nothing_to_do(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.assertEqual(0, mutate.recover(Path(tmp), Path(tmp) / "absent"))


class TimeoutVariableTest(unittest.TestCase):
    """REAU_MUTATE_TIMEOUT_S is optional: unset, empty or a number (an empty variable must not break the import)."""

    def timeout_with(self, value):
        import importlib
        env = {} if value is None else {"REAU_MUTATE_TIMEOUT_S": value}
        with mock.patch.dict("os.environ", env, clear=False):
            if value is None:
                import os
                os.environ.pop("REAU_MUTATE_TIMEOUT_S", None)
            try:
                return importlib.reload(mutate).TIMEOUT_S
            finally:
                pass

    def tearDown(self):
        import importlib
        with mock.patch.dict("os.environ", {}, clear=False):
            import os
            os.environ.pop("REAU_MUTATE_TIMEOUT_S", None)
            importlib.reload(mutate)

    def test_unset_and_empty_are_900_and_a_number_is_taken(self):
        self.assertEqual(900, self.timeout_with(None))
        self.assertEqual(900, self.timeout_with(""))
        self.assertEqual(7200, self.timeout_with("7200"))


class TheScriptRunsLastTest(unittest.TestCase):
    def test_nothing_comes_after_the_block_that_runs_the_script(self):
        """Mutations written after it exist for whoever imports the module, and never run from the command line."""
        import ast
        body = ast.parse((Path(__file__).parent / "mutacoes.py").read_text(encoding="utf-8")).body
        blocks = [i for i, node in enumerate(body) if isinstance(node, ast.If) and "__main__" in ast.dump(node.test)]
        self.assertEqual([len(body) - 1], blocks)


if __name__ == "__main__":
    unittest.main()
