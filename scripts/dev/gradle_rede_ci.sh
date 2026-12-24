#!/usr/bin/env bash
# Network settings of the Gradle in the GitHub workflows (qualidade.yml, ci.yml, mutacao-mensal.yml), written to the user's gradle.properties of the runner
# (a runner is discarded after the job, so nothing of this reaches a computer of the project): a longer wait for a connection and a read (the default is 30 s)
# and more tries, with a longer wait between them, for a download that fails (the Gradle default is 3 tries from 125 ms). On 09/12/2026 the 55 parallel jobs of the
# Qualidade got "Received status code 429" from Maven Central; a failure that is left after these tries is repeated by scripts/dev/gradle_retry.py.
# They are in the file of the user, not in GRADLE_OPTS: the build runs in a daemon, which does not take the system properties of GRADLE_OPTS.
set -euo pipefail
home="${GRADLE_USER_HOME:-$HOME/.gradle}"
mkdir -p "$home"
cat >> "$home/gradle.properties" <<'PROPS'
systemProp.org.gradle.internal.http.connectionTimeout=60000
systemProp.org.gradle.internal.http.socketTimeout=60000
systemProp.org.gradle.internal.repository.max.retries=6
systemProp.org.gradle.internal.repository.initial.backoff=2000
PROPS
echo "Gradle: rede configurada em $home/gradle.properties"
