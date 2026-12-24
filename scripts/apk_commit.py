"""Lê do APK o commit de onde ele foi montado, para o release.sh conferir contra a tag (R24, 06/12/2026).

O build grava o commit em dois lugares, e o script lê os dois:
  - `BuildConfig.GIT_COMMIT` (classes*.dex): os 12 primeiros caracteres do commit, ou `?` se o Gradle não achou o git;
  - `META-INF/version-control-info.textproto` (só no release): `revision: "<40 hex>"`, ou `generate_error_reason: NO_VALID_GIT_FOUND`
    quando o build rodou fora de um clone completo (num worktree, por exemplo). Aí não há commit gravado e o script diz "nenhum".

O valor de GIT_COMMIT sai do `dexdump` do SDK (build-tools, ao lado do apksigner), que lista os campos estáticos de cada classe;
nada é executado do APK. O caminho local que o textproto também guarda (local_root_path) nunca é impresso.

Uso:
    python3 scripts/apk_commit.py APK --dexdump CAMINHO_DO_DEXDUMP
Imprime duas linhas: `git_commit=<12 caracteres ou ?>` e `revision=<40 hex ou vazio>`.
Sai com 0 se leu o GIT_COMMIT; 1 se o APK não o tem; 2 se o uso estiver errado, o APK não abrir ou o dexdump faltar.
"""
from __future__ import annotations

import os
import re
import subprocess
import sys
import tempfile
import zipfile

BUILD_CONFIG = "Class descriptor  : 'Lcom/reau/app/BuildConfig;'"
TEXTPROTO = "META-INF/version-control-info.textproto"
DEX_NAME = re.compile(r"^classes\d*\.dex$")
REVISION = re.compile(r'revision:\s*"([0-9a-fA-F]{40})"')
VALUE = re.compile(r'^\s*value\s*:\s*"([^"]*)"')


class Unreadable(Exception):
    pass


def git_commit_in(dump: str) -> str | None:
    """O valor de BuildConfig.GIT_COMMIT na saída do dexdump de um dex (None se a classe ou o campo não estão nele)."""
    in_class = False
    in_field = False
    for line in dump.splitlines():
        stripped = line.strip()
        if stripped.startswith("Class #"):
            in_class = False
            in_field = False
        elif stripped.startswith("Class descriptor"):
            in_class = BUILD_CONFIG in line
        elif in_class and stripped.startswith("name") and "'GIT_COMMIT'" in line:
            in_field = True
        elif in_class and in_field:
            found = VALUE.match(line)
            if found:
                return found.group(1)
            if stripped.startswith("name"):
                in_field = False
    return None


def revision_in(textproto: str) -> str:
    """O commit (40 hex, minúsculas) que o textproto diz, ou "" quando ele só traz o motivo de não ter achado o git."""
    found = REVISION.search(textproto)
    return found.group(1).lower() if found else ""


def read(apk: str, dexdump: str) -> tuple[str | None, str]:
    try:
        archive = zipfile.ZipFile(apk)
    except (OSError, zipfile.BadZipFile) as erro:
        raise Unreadable(f"não consegui abrir o APK: {erro}") from erro
    with archive:
        revision = ""
        if TEXTPROTO in archive.namelist():
            revision = revision_in(archive.read(TEXTPROTO).decode("utf-8", errors="replace"))
        commit = None
        with tempfile.TemporaryDirectory() as tmp:
            for name in sorted(n for n in archive.namelist() if DEX_NAME.match(n)):
                path = os.path.join(tmp, name)
                with open(path, "wb") as out:
                    out.write(archive.read(name))
                try:
                    dump = subprocess.run([dexdump, path], capture_output=True, text=True, errors="replace", check=False).stdout
                except OSError as erro:
                    raise Unreadable(f"não consegui rodar o dexdump ({dexdump}): {erro}") from erro
                commit = git_commit_in(dump)
                os.unlink(path)
                if commit is not None:
                    break
    return commit, revision


def main(argv: list[str]) -> int:
    if len(argv) != 3 or argv[1] != "--dexdump":
        print(__doc__.split("Uso:")[1].split("Imprime")[0].strip(), file=sys.stderr)
        return 2
    try:
        commit, revision = read(argv[0], argv[2])
    except Unreadable as erro:
        print(f"ERRO: {erro}", file=sys.stderr)
        return 2
    if commit is None:
        print("ERRO: o APK não tem BuildConfig.GIT_COMMIT", file=sys.stderr)
        return 1
    print(f"git_commit={commit}")
    print(f"revision={revision}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
