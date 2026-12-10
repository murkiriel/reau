"""Runs a Gradle command and runs it again when it failed only because the network did.

Usage:  python3 -B scripts/dev/gradle_retry.py ./gradlew [Gradle arguments ...]
The output goes through as it comes and the exit code is the one of the last attempt. This is for the GitHub workflows (qualidade.yml, ci.yml, mutacao-mensal.yml),
where a build that downloads from Maven Central or the Plugin Portal fails now and then with "Received status code 429" (the 55 parallel jobs of the Qualidade share
the addresses of the runners) or a timeout; Gradle then disables the repository for the rest of the build, so every download after the first one fails too. A plain
second run passes. A run that failed in any other way is never repeated: a test that failed, an "e:" compile error, a lint finding or a mutation that survived are
the answer, not noise. run_unit.py uses the same test (network_failure) for the Gradle runs of the mutation test.
"""
import os
import re
import subprocess
import sys
import time

# Three tries (two repeats) with a wait before each repeat: the slices all start together, so the second try should not hit the server at the same second.
ATTEMPTS = 3
WAITS_S = (30, 90)

# What a failed download or a dropped connection looks like in the text of the failure. A 404 is NOT here (a file that is not there will not be there on the second try),
# nor is "Could not resolve ..." or "Could not download ..." alone (they also say a dependency is missing or a file is corrupt): only the words of the transport.
TRANSPORT = re.compile(
    r"Received status code (?:408|429|5\d\d)\b"
    # A 403 only when the same line says the server is limiting the rate (a plain 403 is a forbidden file, which a second try does not change).
    r"|Received status code 403[^\n]*(?:rate[ -]?limit|too many requests)"
    r"|Too Many Requests|Bad Gateway|Service Unavailable|Gateway Time-?out"
    r"|(?:Read|Connect|Connection) timed out|Connection (?:reset|refused)|Remote host terminated|Premature end of (?:Content-Length|chunk)"
    r"|Unexpected end of file from server|Software caused connection abort|Network is unreachable"
    r"|UnknownHostException|Temporary failure in name resolution"
    r"|SSLHandshakeException|SSLException"
    # With the Plugin Portal and the other repositories out of reach, Gradle does not say why in the plain output: only that the plugin was not found ("could not resolve plugin
    # artifact", 03/12/2026 with the foojay plugin). A plugin that is really not there says the same, but that fails in the settings, in seconds, and is seen by whoever changed it.
    r"|could not resolve plugin artifact",
    re.IGNORECASE,
)
FAILED_TEST = re.compile(r"^(\w+ > .+) FAILED$", re.MULTILINE)


def went_wrong_blocks(out):
    """Every "What went wrong" block of Gradle (with --continue it prints one per failure, each up to its "* Try:"), or, with none, the last lines of its output as one block."""
    lines = out.splitlines()
    blocks = []
    for i, line in enumerate(lines):
        if line == "* What went wrong:":
            rest = lines[i + 1:]
            blocks.append("\n".join(rest[:rest.index("* Try:")] if "* Try:" in rest else rest))
    return blocks or ["\n".join(lines[-40:])]


def went_wrong(out):
    """The first "What went wrong" block of Gradle (where it says why the build failed), or, with none, the last lines of its output."""
    return went_wrong_blocks(out)[0]


def network_failure(out):
    """Whether a Gradle run that failed (the caller has seen a non-zero exit code) failed only for the network: the reason Gradle gives has the words of a failed
    download or a dropped connection, and no test failed and no file had a compile error. With several failures (--continue) EVERY one has to be the network: one that is not
    (a lint finding next to a download that failed) is a real answer, and repeating would only hide it behind the wait."""
    if FAILED_TEST.search(out) or "There were failing tests" in out:
        return False
    if any(line.startswith("e: ") for line in out.splitlines()):
        return False
    return all(TRANSPORT.search(block) is not None for block in went_wrong_blocks(out))


def note(message):
    """Says that a try is being repeated: on the error stream (the workflows show it in the log) and, with REAU_RETRY_LOG set, as one line in that file
    (the Qualidade slices put it in the summary, where a repeat that passed would otherwise leave no trace)."""
    print(message, file=sys.stderr, flush=True)
    path = os.environ.get("REAU_RETRY_LOG")
    if path:
        with open(path, "a", encoding="utf-8") as log:
            log.write(message + "\n")


def reason(out):
    """The first line of the network error, for the note."""
    found = TRANSPORT.search(went_wrong(out))
    return found.group(0) if found else "rede"


def again(out, attempt):
    """Whether to run again after the [attempt]-th try (0-based) failed with [out]; when yes, it has said so and waited."""
    if attempt + 1 >= ATTEMPTS or not network_failure(out):
        return False
    wait = WAITS_S[min(attempt, len(WAITS_S) - 1)]
    note(f"Gradle falhou só por causa da rede ({reason(out)}): tentativa {attempt + 2} de {ATTEMPTS} em {wait} s.")
    time.sleep(wait)
    return True


def main(command):
    if not command:
        print(__doc__, file=sys.stderr)
        return 2
    code = 1
    for attempt in range(ATTEMPTS):
        lines = []
        with subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace",
                              stdin=subprocess.DEVNULL) as process:
            assert process.stdout is not None
            for line in process.stdout:
                sys.stdout.write(line)
                sys.stdout.flush()
                lines.append(line)
        code = process.returncode
        if code == 0 or not again("".join(lines), attempt):
            break
    return code


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")  # type: ignore[union-attr]  # a TextIOWrapper, from a terminal or a pipe
    sys.exit(main(sys.argv[1:]))
