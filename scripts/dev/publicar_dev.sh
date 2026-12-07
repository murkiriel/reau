#!/usr/bin/env bash
# Publica uma REau Dev (07/12/2026) na pré-release FIXA do GitHub, a de tag dev-latest e título "REau Dev", que é criada uma vez, à mão, e muda
# a cada versão de teste. Dois arquivos do mesmo APK ficam nela:
#   REau-Dev.apk            nome fixo: o link https://github.com/Murkiriel/reau/releases/download/dev-latest/REau-Dev.apk baixa sempre a mais nova
#                           (é o que o site, os testadores e o botão "Baixar" da REau Dev abrem);
#   REau-Dev-<hash8>.apk    com os 8 primeiros caracteres do commit no nome: é de onde a REau Dev tira o commit da versão (DevRelease.kt).
# O que faz, nesta ordem, parando no primeiro problema (as conferências vêm antes de qualquer escrita):
#   1. o hash é de um commit que existe aqui e que já está em algum ramo do remoto (a tag levaria para o GitHub um commit que ninguém publicou);
#      o remoto (git remote get-url) é o MESMO repositório que o gh usa (Murkiriel/reau, por https ou ssh, com ou sem .git, dono em qualquer caixa):
#      senão a tag iria para um lugar e os arquivos para outro; o APK é um arquivo ZIP não vazio; o arquivo das notas existe e não está vazio;
#   2. a release dev-latest EXISTE, é PRÉ-release, não é rascunho e NÃO é imutável (gh release view --json isImmutable): numa release imutável
#      os arquivos não podem ser trocados nem a tag movida, e o script para sem tocar em nada;
#   3. sobe REau-Dev.apk e REau-Dev-<hash8>.apk (gh release upload --clobber: o que tiver o mesmo nome é trocado);
#   4. apaga os outros REau-Dev-<hash>.apk (a versão anterior): fica um só arquivo com commit no nome;
#   5. move a tag dev-latest para o commit, com push forçado SÓ da tag (git push --force REMOTO COMMIT:refs/tags/dev-latest); nenhum ramo é tocado;
#   6. troca o texto da release pelo do arquivo das notas (gh release edit --notes-file);
#   7. confere que a release agora tem os dois arquivos, e só um com commit no nome.
# NÃO cria a release (isso é feito uma vez, à mão, com a imutabilidade desligada), NÃO mexe em outra tag nem em release de versão, não assina nem compila nada.
# Se um passo de escrita falhar no meio (3 a 6), rode o script de novo: ele é idempotente (o --clobber troca o que já subiu, o apagar só tira o que
# sobrou, a tag é movida para o mesmo commit e o texto é o mesmo). Sem segredos: usa o gh e o git já autenticados do mantenedor.
#
# Uso:  scripts/dev/publicar_dev.sh <hash> <apk> --notas ARQUIVO [--ensaio]
#   <hash>          o commit de que o APK foi montado (7 a 40 caracteres em hexadecimal; vale o que o git resolve para um commit).
#   <apk>           o APK da REau Dev (a build de debug).
#   --notas ARQUIVO o texto da release.
#   --ensaio        só as conferências (leituras): o que escreveria no GitHub é impresso como "[ensaio] faria: <comando>".
# Variáveis de ambiente (para teste): GIT e GH (os executáveis), REMOTO (o remoto do git; padrão: origin).
# Sai com 0 se publicou (ou, no ensaio, se as conferências passaram); 1 se uma conferência falhou ou um passo deu erro; 2 se o uso estiver errado.
set -euo pipefail

REPO="Murkiriel/reau"
TAG="dev-latest"
GIT="${GIT:-git}"
GH="${GH:-gh}"
REMOTO="${REMOTO:-origin}"

uso() { sed -n '/^# Uso:/,/^# Variáveis/p' "$0" | sed '$d;s/^# \{0,1\}//' >&2; }
falha() { echo "ERRO: $1" >&2; exit 1; }
RECOMECAR="rode o script de novo (ele é idempotente: o que já foi feito é refeito sem estrago)"
passo() { echo "== $1"; }

ENSAIO=0
NOTAS=""
POSICIONAIS=()
while [ "$#" -gt 0 ]; do
  case "$1" in
    --notas)
      [ "$#" -ge 2 ] || { echo "ERRO: --notas pede um arquivo" >&2; uso; exit 2; }
      NOTAS="$2"; shift 2 ;;
    --ensaio) ENSAIO=1; shift ;;
    -h | --help) uso; exit 0 ;;
    -*) echo "ERRO: opção desconhecida: $1" >&2; uso; exit 2 ;;
    *) POSICIONAIS+=("$1"); shift ;;
  esac
done
if [ "${#POSICIONAIS[@]}" -ne 2 ] || [ -z "$NOTAS" ]; then
  echo "ERRO: faltou o hash, o APK ou --notas" >&2; uso; exit 2
fi
HASH="${POSICIONAIS[0]}"
APK="${POSICIONAIS[1]}"
if ! [[ "$HASH" =~ ^[0-9a-f]{7,40}$ ]]; then
  echo "ERRO: o hash deve ter de 7 a 40 caracteres em hexadecimal minúsculo: $HASH" >&2; uso; exit 2
fi

# Todo comando que escreve no GitHub passa por aqui: roda, ou (no ensaio) só é impresso.
fazer() {
  if [ "$ENSAIO" -eq 1 ]; then
    printf '[ensaio] faria:'; printf ' %q' "$@"; echo
    return 0
  fi
  "$@"
}

# --- 1. o commit, o APK e as notas -----------------------------------------------------------------------------------------------
passo "1. o commit, o APK e as notas"
COMMIT="$("$GIT" rev-parse --verify --quiet "$HASH^{commit}")" || falha "o git não conhece um commit $HASH (faça o fetch)"
HASH8="${COMMIT:0:8}"
[ -f "$APK" ] || falha "o APK não é um arquivo: $APK"
[ -s "$APK" ] || falha "o APK está vazio: $APK"
[ "$(head -c 2 "$APK")" = "PK" ] || falha "o arquivo não é um APK (não é um ZIP): $APK"
[ -f "$NOTAS" ] || falha "o arquivo das notas não existe: $NOTAS"
[ -s "$NOTAS" ] || falha "o arquivo das notas está vazio: $NOTAS"
EM_RAMOS="$("$GIT" branch -r --contains "$COMMIT" 2>/dev/null | head -1 || true)"
[ -n "$EM_RAMOS" ] || falha "o commit $HASH8 não está em nenhum ramo do remoto: faça o push do ramo antes (a tag levaria o commit para o GitHub sem ramo)"
URL_REMOTO="$("$GIT" remote get-url "$REMOTO" 2>/dev/null)" || falha "o git não conhece o remoto $REMOTO"
URL_MINUSCULAS="${URL_REMOTO,,}"
REPO_MINUSCULAS="${REPO,,}"
[[ "$URL_MINUSCULAS" =~ ^(https://([^@/]+@)?github\.com/|ssh://git@github\.com/|git@github\.com:)${REPO_MINUSCULAS}(\.git)?/?$ ]] \
  || falha "o remoto $REMOTO não aponta para o repositório $REPO do gh (aponta para $URL_REMOTO): a tag iria para um lugar e os arquivos para outro. Use REMOTO=<o remoto certo>"
echo "ok: commit $COMMIT, APK $(wc -c < "$APK") bytes, notas $NOTAS"

# --- 2. a release fixa -----------------------------------------------------------------------------------------------------------
passo "2. a pré-release $TAG"
ESTADO="$("$GH" release view "$TAG" --repo "$REPO" --json isPrerelease,isDraft,isImmutable --jq '"\(.isPrerelease) \(.isDraft) \(.isImmutable)"')" \
  || falha "o gh não achou a release $TAG (ela é criada uma vez, à mão, como pré-release, com a imutabilidade desligada; este script não a cria)"
read -r PRE RASCUNHO IMUTAVEL <<< "$ESTADO"
if [ "$IMUTAVEL" = "true" ]; then
  falha "a release $TAG é IMUTÁVEL: seus arquivos não trocam e a tag não se move. Desligue a imutabilidade nas configurações do repositório e recrie a release, como pré-release"
fi
[ "$IMUTAVEL" = "false" ] || falha "não consegui saber se a release $TAG é imutável (o gh disse: $ESTADO)"
[ "$PRE" = "true" ] || falha "a release $TAG não é uma pré-release (o gh disse: $ESTADO)"
[ "$RASCUNHO" = "false" ] || falha "a release $TAG é um rascunho (o gh disse: $ESTADO)"
echo "ok: $TAG existe, é pré-release e não é imutável"

# --- 3. os arquivos --------------------------------------------------------------------------------------------------------------
passo "3. REau-Dev.apk e REau-Dev-$HASH8.apk"
PASTA="$(mktemp -d)"
trap 'rm -rf "$PASTA"' EXIT
cp -f "$APK" "$PASTA/REau-Dev.apk"
cp -f "$APK" "$PASTA/REau-Dev-$HASH8.apk"
fazer "$GH" release upload "$TAG" "$PASTA/REau-Dev.apk" "$PASTA/REau-Dev-$HASH8.apk" --clobber --repo "$REPO" || falha "o gh não subiu os arquivos (pode ter subido só um): $RECOMECAR"

# --- 4. o versionado antigo ------------------------------------------------------------------------------------------------------
passo "4. os arquivos com outro commit no nome"
NOMES="$("$GH" release view "$TAG" --repo "$REPO" --json assets --jq '.assets[].name')" || falha "o gh não listou os arquivos da release"
while IFS= read -r nome; do
  if [[ "$nome" =~ ^REau-Dev-[0-9a-f]{7,40}\.apk$ ]] && [ "$nome" != "REau-Dev-$HASH8.apk" ]; then
    fazer "$GH" release delete-asset "$TAG" "$nome" --yes --repo "$REPO" || falha "o gh não apagou $nome: $RECOMECAR"
  fi
done <<< "$NOMES"

# --- 5. a tag --------------------------------------------------------------------------------------------------------------------
passo "5. a tag $TAG no commit $HASH8"
fazer "$GIT" push --force "$REMOTO" "$COMMIT:refs/tags/$TAG" || falha "o git não moveu a tag $TAG: $RECOMECAR"

# --- 6. as notas -----------------------------------------------------------------------------------------------------------------
passo "6. o texto da release"
fazer "$GH" release edit "$TAG" --notes-file "$NOTAS" --repo "$REPO" || falha "o gh não trocou o texto da release: $RECOMECAR"

# --- 7. a conferência ------------------------------------------------------------------------------------------------------------
passo "7. conferência"
if [ "$ENSAIO" -eq 1 ]; then
  echo "[ensaio] nada foi escrito: as conferências 1 e 2 passaram."
  exit 0
fi
DEPOIS="$("$GH" release view "$TAG" --repo "$REPO" --json assets --jq '.assets[].name')" || falha "o gh não listou os arquivos da release depois"
grep -qx "REau-Dev.apk" <<< "$DEPOIS" || falha "a release não tem REau-Dev.apk depois da subida"
grep -qx "REau-Dev-$HASH8.apk" <<< "$DEPOIS" || falha "a release não tem REau-Dev-$HASH8.apk depois da subida"
COM_COMMIT="$(grep -Ecx 'REau-Dev-[0-9a-f]{7,40}\.apk' <<< "$DEPOIS" || true)"
[ "$COM_COMMIT" = "1" ] || falha "a release deveria ter UM arquivo com commit no nome e tem $COM_COMMIT: a REau Dev leria o commit errado"
cat <<EOF
ok: REau Dev $HASH8 publicada em https://github.com/$REPO/releases/tag/$TAG
  link fixo: https://github.com/$REPO/releases/download/$TAG/REau-Dev.apk
EOF
