"""Tests of the repeat of a Gradle run that failed only for the network (gradle_retry.py, and its use in run_unit.py): a failed download repeats, a test that failed,
a compile error or a missing file never does. No Gradle and no network: the runs are fakes."""
import contextlib
import io
import os
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import gradle_retry  # noqa: E402
import run_unit  # noqa: E402

# The failure of the Qualidade slices of 09/12/2026 (run 48371199513), as Gradle printed it, shortened.
HTTP_429 = """> Task :app:testDebugUnitTest FAILED

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':app:testDebugUnitTest'.
> Could not resolve all files for configuration ':app:jacocoAgent'.
   > Could not resolve org.jacoco:org.jacoco.agent:0.8.13.
     Required by:
         project ':app'
      > Repository MavenRepo is disabled due to earlier error below:
         > Could not download org.jetbrains.kotlin.plugin.compose.gradle.plugin-2.2.10.jar (org.jetbrains.kotlin.plugin.compose:org.jetbrains.kotlin.plugin.compose.gradle.plugin:2.2.10)
            > Could not get resource 'https://repo.maven.apache.org/maven2/x.jar'.
               > Could not HEAD 'https://repo.maven.apache.org/maven2/x.jar'. Received status code 429 from server: Too Many Requests

* Try:
> Run with --stacktrace option to get the stack trace.
"""


def failure(reason):
    return f"FAILURE: Build failed with an exception.\n\n* What went wrong:\nExecution failed for task ':app:x'.\n{reason}\n\n* Try:\n> Run with --info.\n"


class NetworkFailureTest(unittest.TestCase):
    def test_the_429_of_the_slices_is_the_network(self):
        self.assertTrue(gradle_retry.network_failure(HTTP_429))

    def test_other_ways_a_download_or_a_connection_fails_are_the_network(self):
        for reason in (
            "> Could not GET 'https://plugins.gradle.org/m2/a.pom'. Received status code 503 from server: Service Unavailable",
            "> Could not GET 'https://x/a.pom'. Received status code 502 from server: Bad Gateway",
            "> Could not HEAD 'https://x/a.jar'.\n   > Read timed out",
            "> Could not GET 'https://x/a.jar'.\n   > Connect timed out",
            "> Could not GET 'https://x/a.jar'.\n   > Connection reset",
            "> Could not GET 'https://x/a.jar'.\n   > repo.maven.apache.org: Temporary failure in name resolution",
            "> Could not GET 'https://x/a.jar'.\n   > java.net.UnknownHostException: services.gradle.org",
            "> Could not GET 'https://x/a.jar'.\n   > Remote host terminated the handshake",
            "> Could not GET 'https://x/a.jar'.\n   > Premature end of Content-Length delimited message body (expected: 100; received: 8)",
        ):
            self.assertTrue(gradle_retry.network_failure(failure(reason)), reason)

    def test_a_plugin_that_could_not_be_resolved_is_the_network(self):
        # What Gradle 9.4 prints, checked on 10/12/2026 with the network out of reach (a proxy that refuses): no cause, only the repositories it searched.
        reason = ("Plugin [id: 'org.gradle.toolchains.foojay-resolver-convention', version: '1.0.0'] was not found in any of the following sources:\n"
                  "- Plugin Repositories (could not resolve plugin artifact 'org.gradle.toolchains.foojay-resolver-convention:x:1.0.0')\n  Searched in the following repositories:\n    Google")
        self.assertTrue(gradle_retry.network_failure("FAILURE: Build failed with an exception.\n\n* What went wrong:\n" + reason + "\n\n* Try:\n> Run with --stacktrace\n"))

    def test_a_403_is_the_network_only_when_the_line_says_the_rate_is_limited(self):
        self.assertTrue(gradle_retry.network_failure(failure("> Could not GET 'https://x/a.jar'. Received status code 403 from server: rate limit exceeded")))
        self.assertTrue(gradle_retry.network_failure(failure("> Could not GET 'https://x/a.jar'. Received status code 403 from server: Too Many Requests")))
        self.assertFalse(gradle_retry.network_failure(failure("> Could not GET 'https://x/a.jar'. Received status code 403 from server: Forbidden")))

    def test_with_several_failures_every_one_has_to_be_the_network(self):
        two = ("FAILURE: Build completed with 2 failures.\n\n1: Task failed with an exception.\n-----------\n* What went wrong:\n{a}\n\n* Try:\n> Run with --stacktrace\n"
               "==============================================================================\n2: Task failed with an exception.\n-----------\n* What went wrong:\n{b}\n\n* Try:\n> Run with --info\n")
        down = "> Could not HEAD 'https://x/a.jar'. Received status code 429 from server: Too Many Requests"
        self.assertTrue(gradle_retry.network_failure(two.format(a=down, b=down)))
        # The network one comes first (what the first block alone said): a lint finding in the second still means no repeat.
        self.assertFalse(gradle_retry.network_failure(two.format(a=down, b="Execution failed for task ':app:lintDebug'.\n> Lint found 2 errors")))
        self.assertFalse(gradle_retry.network_failure(two.format(a="Execution failed for task ':app:lintDebug'.\n> Lint found 2 errors", b=down)))
        # And a failed test anywhere in the output, with every block the network, is still no repeat.
        self.assertFalse(gradle_retry.network_failure("ReleaseApkTest > the check FAILED\n" + two.format(a=down, b=down)))

    def test_a_missing_file_a_corrupt_one_or_the_offline_mode_is_not_the_network(self):
        for reason in (
            "> Could not GET 'https://x/a.jar'. Received status code 404 from server: Not Found",
            "> Could not resolve all files for configuration ':app:jacocoAgent'.\n   > Could not resolve org.jacoco:org.jacoco.agent:0.8.13.",
            "> Could not resolve org.jacoco:org.jacoco.agent:0.8.13.\n   > No cached version of org.jacoco:org.jacoco.agent:0.8.13 available for offline mode.",
            "> Could not download a.jar (x:a:1)\n   > Checksum mismatch",
            "> Dependency verification failed for configuration ':app:jacocoAgent'",
            "> No space left on device",
            "> There were failing tests. See the report at: file:///x/index.html",
        ):
            self.assertFalse(gradle_retry.network_failure(failure(reason)), reason)

    def test_a_failed_test_is_never_repeated_even_with_the_network_in_the_text(self):
        out = "ReleaseApkTest > the check FAILED\n    java.net.SocketException: Connection reset\n" + HTTP_429
        self.assertFalse(gradle_retry.network_failure(out))
        self.assertFalse(gradle_retry.network_failure("> Task :app:test FAILED\nThere were failing tests. See the report\n" + HTTP_429))

    def test_a_compile_error_is_never_repeated_even_with_the_network_in_the_text(self):
        self.assertFalse(gradle_retry.network_failure("e: file:///x.kt:1:1 Unresolved reference 'a'.\n" + HTTP_429))

    def test_the_network_words_outside_the_reason_gradle_gives_do_not_count(self):
        # A line of the build's own output (a log of a test, a warning) is not the reason of the failure.
        out = "WARNING: a request got Connection reset and was retried\n" + failure("> Lint found 2 errors")
        self.assertFalse(gradle_retry.network_failure(out))


class AgainTest(unittest.TestCase):
    def setUp(self):
        sleep = mock.patch.object(gradle_retry.time, "sleep")
        self.sleep = sleep.start()
        self.addCleanup(sleep.stop)
        patch = mock.patch.object(sys, "stderr", io.StringIO())
        self.err = patch.start()
        self.addCleanup(patch.stop)

    def test_two_repeats_with_a_wait_each_and_then_it_gives_up(self):
        self.assertTrue(gradle_retry.again(HTTP_429, 0))
        self.assertTrue(gradle_retry.again(HTTP_429, 1))
        self.assertFalse(gradle_retry.again(HTTP_429, 2))
        self.assertEqual([mock.call(30), mock.call(90)], self.sleep.call_args_list)
        self.assertIn("tentativa 2 de 3", self.err.getvalue())
        self.assertIn("tentativa 3 de 3", self.err.getvalue())

    def test_a_failure_that_is_not_the_network_does_not_wait(self):
        self.assertFalse(gradle_retry.again(failure("> Lint found 2 errors"), 0))
        self.sleep.assert_not_called()

    def test_the_repeat_is_written_to_the_retry_log_when_there_is_one(self):
        with tempfile.TemporaryDirectory() as folder:
            log = Path(folder) / "retries.log"
            with mock.patch.dict(os.environ, {"REAU_RETRY_LOG": str(log)}):
                gradle_retry.again(HTTP_429, 0)
            self.assertIn("429", log.read_text(encoding="utf-8"))


class MainTest(unittest.TestCase):
    """The command line runner, with a real process: a script that fails the first [times] runs with [text] and then passes (a file counts the runs)."""

    def setUp(self):
        sleep = mock.patch.object(gradle_retry.time, "sleep")
        sleep.start()
        self.addCleanup(sleep.stop)
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.counter = Path(folder.name) / "runs"

    def command(self, text, times):
        script = (
            "import pathlib, sys\n"
            f"c = pathlib.Path({str(self.counter)!r})\n"
            "n = int(c.read_text()) + 1 if c.exists() else 1\n"
            "c.write_text(str(n))\n"
            f"if n <= {times}:\n    print({text!r})\n    sys.exit(1)\n"
            "print('verde')\n"
        )
        return [sys.executable, "-c", script]

    def run_main(self, command):
        out = io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(io.StringIO()):
            code = gradle_retry.main(command)
        return code, out.getvalue(), int(self.counter.read_text())

    def test_a_network_failure_runs_again_and_the_second_try_passes(self):
        code, out, runs = self.run_main(self.command(HTTP_429, 1))
        self.assertEqual((0, 2), (code, runs))
        self.assertIn("verde", out)

    def test_a_network_failure_that_never_ends_stops_at_three_tries_with_the_exit_code_of_the_last(self):
        code, _, runs = self.run_main(self.command(HTTP_429, 99))
        self.assertEqual((1, 3), (code, runs))

    def test_a_failed_test_runs_once(self):
        code, out, runs = self.run_main(self.command("ReleaseApkTest > the check FAILED\n" + HTTP_429, 99))
        self.assertEqual((1, 1), (code, runs))
        self.assertIn("the check FAILED", out)

    def test_a_lint_finding_runs_once(self):
        code, _, runs = self.run_main(self.command(failure("> Lint found 2 errors"), 99))
        self.assertEqual((1, 1), (code, runs))

    def test_a_command_that_passes_runs_once(self):
        self.assertEqual((0, 1), self.run_main(self.command("", 0))[::2])

    def test_no_command_is_a_usage_error(self):
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(2, gradle_retry.main([]))


class RunUnitTest(unittest.TestCase):
    """run_unit.py (the Gradle run of each mutation and of the baseline of a slice) repeats only what failed for the network."""

    class Done:
        def __init__(self, code, text=""):
            self.returncode, self.stdout, self.stderr = code, text, ""

    def setUp(self):
        sleep = mock.patch.object(gradle_retry.time, "sleep")
        self.sleep = sleep.start()
        self.addCleanup(sleep.stop)
        err = mock.patch.object(sys, "stderr", io.StringIO())
        err.start()
        self.addCleanup(err.stop)

    def run_main(self, results):
        seen = []

        def fake(command, **kw):
            seen.append(command)
            return results[min(len(seen), len(results)) - 1]

        out = io.StringIO()
        with mock.patch.object(run_unit.subprocess, "run", fake), contextlib.redirect_stdout(out):
            code = run_unit.main(["SunPlaceTest"])
        return code, len(seen), out.getvalue()

    def test_a_download_that_failed_is_run_again_and_the_green_run_counts(self):
        code, runs, said = self.run_main([self.Done(1, HTTP_429), self.Done(0, "BUILD SUCCESSFUL")])
        self.assertEqual((0, 2), (code, runs))
        self.assertIn("VERDE", said)

    def test_a_download_that_keeps_failing_is_reported_as_not_compiled_with_the_reason_after_three_tries(self):
        code, runs, said = self.run_main([self.Done(1, HTTP_429)])
        self.assertEqual((2, 3), (code, runs))
        self.assertIn("NÃO COMPILOU", said)
        self.assertIn("429", said)

    def test_a_failed_test_is_one_run_and_one_line_of_the_test(self):
        code, runs, said = self.run_main([self.Done(1, "SunPlaceTest > the sun rises FAILED\n" + HTTP_429)])
        self.assertEqual((1, 1), (code, runs))
        self.assertIn("FALHOU: SunPlaceTest > the sun rises", said)

    def test_a_failure_that_is_not_the_network_is_one_run(self):
        code, runs, _ = self.run_main([self.Done(1, failure("> No space left on device"))])
        self.assertEqual((2, 1), (code, runs))
        self.sleep.assert_not_called()

    def test_the_run_from_scratch_after_a_compile_error_is_repeated_too(self):
        compile_error = "e: file:///x.kt:1:1 Unresolved reference 'a'."
        code, runs, _ = self.run_main([self.Done(1, compile_error), self.Done(1, HTTP_429), self.Done(0)])
        self.assertEqual((0, 3), (code, runs))


if __name__ == "__main__":
    unittest.main()
