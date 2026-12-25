#!/usr/bin/env bash
# The style check of the scripts (ruff, mypy, shellcheck), in one place: the job "estilo" of ci.yml (main and PRs) and the one of qualidade.yml (dev) both call it,
# so the two cannot drift apart.
# Usage: estilo.sh instalar DIR   installs ruff and mypy (exact versions and hashes, scripts/requirements-estilo.txt) into DIR
#        estilo.sh conferir DIR   runs the three checks with the tools of DIR (shellcheck is the system's); all run, and any finding fails
set -euo pipefail

if [ "$#" -ne 2 ]; then
    echo "usage: $0 instalar|conferir DIR" >&2
    exit 2
fi
acao=$1
dir=$(realpath -m -- "$2")
cd "$(dirname -- "${BASH_SOURCE[0]}")/../.."

case "$acao" in
instalar)
    python3 -m pip install --target "$dir" --require-hashes --no-deps -r scripts/requirements-estilo.txt
    ;;
conferir)
    falhou=0
    echo "== ruff"
    "$dir/bin/ruff" check --no-cache . || falhou=1
    echo "== mypy"
    # One folder at a time, because the scripts import each other from their own folder.
    for pasta in scripts scripts/dev scripts/dev/teste_cego scripts/registro scripts/emu scripts/painel_falso bench; do
        echo "== $pasta"
        (cd "$pasta" && PYTHONPATH="$dir" python3 -m mypy --ignore-missing-imports --no-incremental ./*.py) || falhou=1
    done
    echo "== shellcheck"
    # Only "warning" and above fails.
    git ls-files -z '*.sh' | xargs -0 shellcheck -S warning || falhou=1
    exit "$falhou"
    ;;
*)
    echo "usage: $0 instalar|conferir DIR" >&2
    exit 2
    ;;
esac
