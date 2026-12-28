"""Runs REau's JVM unit tests, optionally only some classes, and says plainly how it ended.

Usage:  python scripts/dev/run_unit.py [TestClass ...]
Gradle needs a JDK 21: JAVA_HOME set, or java on the PATH.
REAU_GRADLE_OFFLINE=1 in the environment adds --offline to Gradle. With "after-baseline" mutacoes.py leaves its baseline run online and sets 1 for the mutation runs.
A Gradle run that fails only because a download failed (HTTP 429, a timeout: gradle_retry.network_failure) is run again, up to three tries; one that has a failed test or a compile error never is.
Exit code 0 = green. Prints "NÃO COMPILOU" when the build broke before any test ran (a mutation runner must not
count that as a test catching the change), then the "e:" lines or, with none, what Gradle says went wrong, or one "FALHOU: <test>" line per failed test.
"""
import os
import re
import subprocess
import sys
from pathlib import Path

import gradle_retry

ROOT = Path(__file__).resolve().parents[2]
ENV = dict(os.environ)
GRADLEW = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
sys.stdout.reconfigure(encoding="utf-8", errors="replace")  # type: ignore[union-attr]  # a TextIOWrapper, from a terminal or a pipe


def cause(out, limit=1500):
    """Why a build failed that had no compile error and no failed test: the "What went wrong" block of Gradle, or the end of its output."""
    lines = out.splitlines()
    if "* What went wrong:" in lines:
        block = lines[lines.index("* What went wrong:") + 1:]
        block = block[:block.index("* Try:")] if "* Try:" in block else block
        text = "\n".join(line.rstrip() for line in block if line.strip())
    else:
        text = "\n".join(line.rstrip() for line in lines[-15:] if line.strip())
    return ("sem erro de compilação nem teste que falhou; o Gradle diz:\n" + (text or "(nenhuma saída)"))[:limit]


def gradle(command):
    """One Gradle run, repeated (gradle_retry) while it fails only for the network; the output of the last try."""
    attempt = 0
    while True:
        done = subprocess.run(command, cwd=ROOT, env=ENV, capture_output=True, text=True, encoding="utf-8",
                              errors="replace", stdin=subprocess.DEVNULL)
        out = done.stdout + done.stderr
        if done.returncode == 0 or not gradle_retry.again(out, attempt):
            return done, out
        attempt += 1


def main(classes):
    # One app (no editions): a single test task.
    # -PreauAllowWarnings: the build fails on a compiler warning (app/build.gradle.kts), and a mutation may leave one by itself.
    command = [str(GRADLEW), ":app:testDebugUnitTest", "--console=plain", "-PreauAllowWarnings"]
    # 03/12/2026: on GitHub each mutation took 2 min 35 s (it used to take 8 s), with the Plugin Portal failing to answer for the foojay toolchain plugin: Gradle
    # waits on the network at every start. Offline it uses what the baseline run already downloaded. Without the variable nothing changes.
    if os.environ.get("REAU_GRADLE_OFFLINE") == "1":
        command.append("--offline")
    for name in classes:
        command += ["--tests", f"*.{name}"]
    # Several worktrees on one machine: REAU_GRADLE_FLOCK=<lock file> puts each Gradle run behind that lock, one run at a time (without the variable nothing changes).
    if os.environ.get("REAU_GRADLE_FLOCK"):
        command = ["flock", os.environ["REAU_GRADLE_FLOCK"]] + command
    done, out = gradle(command)
    failed = re.findall(r"^(\w+ > .+) FAILED$", out, flags=re.MULTILINE)
    if done.returncode != 0 and not failed and any(line.startswith("e: ") for line in out.splitlines()):
        # A compile error with no failed test: either the code does not compile or Kotlin's incremental compile lost sight of the other files of the package after a one-line
        # change ("Unresolved reference" to top-level declarations of the same package, seen on 08/12/2026 with a mutation of DashWifiManager.kt). Once more, from scratch
        # (-Pkotlin.incremental=false): a mutation that really does not compile fails the same way, one the incremental compile got wrong runs.
        done, out = gradle(command + ["-Pkotlin.incremental=false"])
        failed = re.findall(r"^(\w+ > .+) FAILED$", out, flags=re.MULTILINE)
    if done.returncode == 0:
        print("VERDE")
        return 0
    if not failed:
        print("NÃO COMPILOU")
        errors = [line for line in out.splitlines() if line.startswith("e: ")]
        # No "e:" line and no failed test: the build broke for a reason that is neither (a task, a download, a missing test class, no disk).
        # Say it: "NÃO COMPILOU" alone made 84 mutations of a CI slice look invalid with no hint of why (20/11/2026).
        print("\n".join(errors)[:1500] if errors else cause(out))
        return 2
    for name in failed:
        print(f"FALHOU: {name}")
    return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
