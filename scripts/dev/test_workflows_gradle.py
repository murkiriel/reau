"""Tests of how the GitHub workflows use Gradle and its cache (read as text, no YAML library: the CI has only the standard library): the dependencies come from a cache that one
job fills (the "aquecer" of qualidade.yml) and the others only restore, every Gradle call goes through the repeat of scripts/dev/gradle_retry.py, and every action is pinned by its commit.
Why: on 09/12 and 10/12/2026 seven to eleven of the 52 slices of the Qualidade failed in every run with "Received status code 429" from Maven Central."""
import os
import re
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
WORKFLOWS = ROOT / ".github" / "workflows"


def text(name):
    return (WORKFLOWS / name).read_text(encoding="utf-8")


def jobs(workflow):
    """{name of the job: its lines}, from the header "  name:" to the next one."""
    lines = workflow.splitlines()
    heads = [i for i, line in enumerate(lines) if re.fullmatch(r"  [a-z][a-z-]*:\s*", line) and i > lines.index("jobs:")]
    return {lines[h].strip().rstrip(":"): "\n".join(lines[h:end]) for h, end in zip(heads, heads[1:] + [len(lines)])}


def code_lines(block):
    """The lines that are not comments."""
    return [line for line in block.splitlines() if not line.lstrip().startswith("#")]


class RetryTest(unittest.TestCase):
    def test_every_gradle_call_of_the_workflows_goes_through_the_repeat(self):
        bare = []
        for path in sorted(WORKFLOWS.glob("*.yml")):
            for line in code_lines(path.read_text(encoding="utf-8")):
                if "./gradlew" in line and "gradle_retry.py ./gradlew" not in line:
                    bare.append(f"{path.name}: {line.strip()}")
        self.assertEqual([], bare)

    def test_every_job_that_runs_gradle_sets_the_network_properties_before_the_first_run(self):
        # The jobs that run Gradle directly or through scripts/dev/mutacoes.py (its run_unit.py repeats the runs by itself).
        for path in sorted(WORKFLOWS.glob("*.yml")):
            for name, block in jobs(path.read_text(encoding="utf-8")).items():
                body = "\n".join(code_lines(block))
                first = min((body.find(m) for m in ("gradle_retry.py ./gradlew", "mutacoes.py") if m in body), default=-1)
                if first < 0:
                    continue
                where = f"{path.name}/{name}"
                self.assertIn("gradle_rede_ci.sh", body, where)
                self.assertLess(body.find("gradle_rede_ci.sh"), first, where)

    def test_the_network_properties_are_written_to_the_gradle_of_the_user_and_not_to_the_repository(self):
        script = (ROOT / "scripts/dev/gradle_rede_ci.sh").read_text(encoding="utf-8")
        for key in ("connectionTimeout", "socketTimeout", "repository.max.retries", "repository.initial.backoff"):
            self.assertRegex(script, rf"systemProp\.org\.gradle\.internal\.\S*{re.escape(key)}=\d+")
        self.assertIn("$home/gradle.properties", script)
        self.assertNotIn("systemProp.org.gradle.internal", (ROOT / "gradle.properties").read_text(encoding="utf-8"))

    def test_the_slices_report_each_repeat_in_the_summary(self):
        for name in ("qualidade.yml", "mutacao-mensal.yml"):
            workflow = text(name)
            self.assertIn("REAU_RETRY_LOG: retries.log", workflow, name)
            self.assertIn("cat retries.log", workflow, name)


class CacheTest(unittest.TestCase):
    def setUp(self):
        self.workflow = text("qualidade.yml")
        self.jobs = jobs(self.workflow)

    def test_the_jobs_that_use_gradle_wait_for_the_warm_up_and_restore_its_cache(self):
        for name in ("cobertura", "lint", "mutacao"):
            block = self.jobs[name]
            self.assertIn("    needs: aquecer\n", block, name)
            # If the warm-up failed the job still runs (the network may be what failed), downloading by itself.
            self.assertIn("    if: ${{ !cancelled() }}\n", block, name)
            self.assertIn("uses: actions/cache/restore@", block, name)
            # Always restored, even when the warm-up failed (no key in its output): the prefix finds the newest cache there is.
            self.assertIn("key: ${{ needs.aquecer.outputs.chave || format('gradle-v1-{0}-', runner.os) }}", block, name)
            self.assertIn("restore-keys: gradle-v1-${{ runner.os }}-", block, name)
            self.assertNotIn("needs.aquecer.result", block, name)

    def test_only_the_warm_up_saves_the_cache(self):
        saving = [name for name, block in self.jobs.items() if re.search(r"uses: actions/cache@", block)]
        self.assertEqual(["aquecer"], saving)

    def test_the_cache_of_setup_java_is_not_used_in_the_qualidade(self):
        # Its single key is saved by the first job to end, which did not always download what the others use (the JaCoCo agent, the Compose plugin).
        self.assertNotIn("cache: gradle", "\n".join(code_lines(self.workflow)))

    def test_the_warm_up_downloads_for_the_unit_tests_and_for_the_other_configurations(self):
        block = self.jobs["aquecer"]
        self.assertIn(":app:testDebugUnitTest --tests", block)
        self.assertIn("--init-script scripts/dev/resolve-dependencies.init.gradle.kts reauResolveDependencies", block)
        self.assertIn("if: steps.cache.outputs.cache-hit != 'true'", block)
        self.assertTrue((ROOT / "scripts/dev/resolve-dependencies.init.gradle.kts").is_file())

    def test_the_test_class_the_warm_up_runs_exists(self):
        # A filter with no class makes Gradle fail with "No tests found", and the cache would never be filled.
        found = re.search(r"--tests '\*(\w+)'", self.jobs["aquecer"])
        self.assertIsNotNone(found)
        self.assertTrue(list((ROOT / "app/src/test").rglob(f"{found.group(1)}.kt")))  # type: ignore[union-attr]

    def test_the_key_changes_with_the_files_that_say_which_dependencies_the_build_uses(self):
        for name, workflow in (("qualidade.yml", self.workflow), ("mutacao-mensal.yml", text("mutacao-mensal.yml"))):
            key = re.search(r"hashFiles\(([^)]*)\)", workflow)
            self.assertIsNotNone(key, name)
            for part in ("**/*.gradle*", "gradle/libs.versions.toml", "gradle/verification-metadata.xml", "gradle/wrapper/gradle-wrapper.properties",
                         "scripts/dev/resolve-dependencies.init.gradle.kts"):
                self.assertIn(part, key.group(1), name)  # type: ignore[union-attr]

    def test_the_monthly_mutation_restores_the_same_cache_and_does_not_save_it(self):
        monthly = text("mutacao-mensal.yml")
        self.assertIn("uses: actions/cache/restore@", monthly)
        self.assertNotRegex(monthly, r"uses: actions/cache@")
        self.assertNotIn("cache: gradle", "\n".join(code_lines(monthly)))


class StyleTest(unittest.TestCase):
    """The dev (qualidade.yml) checks the style of the scripts exactly as the main (ci.yml) does: on the day of the 0.5.0 the main failed with the dev all green."""

    def steps(self, name):
        block = jobs(text(name))["estilo"]
        return "\n".join(code_lines(block))

    def test_both_workflows_call_the_same_script_in_a_job_that_nothing_can_skip_or_forgive(self):
        for name in ("ci.yml", "qualidade.yml"):
            body = self.steps(name)
            runs = re.findall(r"^\s+run: (.*estilo.*)$", body, flags=re.MULTILINE)
            self.assertEqual(['bash scripts/dev/estilo.sh instalar "$RUNNER_TEMP/estilo"', 'bash scripts/dev/estilo.sh conferir "$RUNNER_TEMP/estilo"'], runs, name)
            self.assertIn("    runs-on: ubuntu-24.04\n", body, name)
            for word in ("if:", "needs:", "continue-on-error"):
                self.assertNotIn(word, body, name)

    def test_no_workflow_has_its_own_copy_of_the_commands(self):
        for path in sorted(WORKFLOWS.glob("*.yml")):
            body = "\n".join(line for line in code_lines(path.read_text(encoding="utf-8")) if "name:" not in line)
            self.assertNotRegex(body, r"ruff\S* check|-m mypy|shellcheck -|requirements-estilo", path.name)

    def run_the_check(self, failing):
        """scripts/dev/estilo.sh with fake ruff, python3 (mypy) and shellcheck: (exit code, the tools that ran)."""
        with tempfile.TemporaryDirectory() as tmp:
            (Path(tmp) / "bin").mkdir()
            for tool in ("ruff", "python3", "shellcheck"):
                fake = Path(tmp) / "bin" / tool
                fake.write_text(f'#!/bin/sh\necho {tool} >> "{tmp}/ran"\nexit {int(tool == failing)}\n', encoding="utf-8")
                fake.chmod(0o755)
            done = subprocess.run(["bash", str(ROOT / "scripts/dev/estilo.sh"), "conferir", tmp], capture_output=True,
                                  env={**os.environ, "PATH": f"{tmp}/bin{os.pathsep}{os.environ['PATH']}"})
            return done.returncode, set((Path(tmp) / "ran").read_text(encoding="utf-8").split())

    def test_a_finding_of_any_of_the_three_fails_the_check_and_the_others_still_run(self):
        everything = {"ruff", "python3", "shellcheck"}
        self.assertEqual((0, everything), self.run_the_check(None))
        for tool in sorted(everything):
            self.assertEqual((1, everything), self.run_the_check(tool), tool)


class PinnedTest(unittest.TestCase):
    def test_every_action_of_every_workflow_is_pinned_by_a_full_commit(self):
        for path in sorted(WORKFLOWS.glob("*.yml")):
            uses = re.findall(r"^\s*(?:-\s*)?uses:\s*(\S+)", path.read_text(encoding="utf-8"), flags=re.MULTILINE)
            self.assertTrue(uses, path.name)
            for action in uses:
                self.assertRegex(action, r"^[\w./-]+@[0-9a-f]{40}$", f"{path.name}: {action}")


if __name__ == "__main__":
    unittest.main()
