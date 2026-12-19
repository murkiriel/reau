#!/usr/bin/env bash
# Publica um REau Dev (07/12/2026; um arquivo só, com o commit no rótulo, 08/12/2026; rótulo escrito como o nome do arquivo, 09/12/2026) na pré-release FIXA do GitHub, a de tag dev-build e título "REau Dev",
# que é criada uma vez, à mão, e muda a cada versão de teste. UM arquivo fica nela:
#   REau-Dev.apk   nome fixo: o link https://github.com/Murkiriel/reau/releases/download/dev-build/REau-Dev.apk baixa sempre a mais nova
#                  (é o que o site, os testadores e o botão "Baixar" do REau Dev abrem); o commit vai no RÓTULO do arquivo (o "label" que o GitHub
#                  devolve na API), exatamente "REau-Dev.apk (<hash8>)" (os 8 primeiros caracteres do commit): é de onde o REau Dev tira o commit da
#                  versão (DevRelease.kt). O gh define o rótulo com "arquivo#rótulo" no gh release upload.
# A tag dev-latest das versões até a d7e74fbe ficou IMUTÁVEL (a opção "immutable releases" estava ligada): não se mexe mais nela e este script não a lê.
# O rótulo antigo, "REau Dev <hash8>" (dos Devs até o 71fff794), não é mais lido pelo REau Dev: quem tem um deles instalado precisa da primeira instalação à mão.
# O que faz, nesta ordem, parando no primeiro problema (as conferências vêm antes de qualquer escrita):
#   1. o hash é de um commit que existe aqui e que já está em algum ramo do remoto (a tag levaria para o GitHub um commit que ninguém publicou);
#      o remoto (git remote get-url) é o MESMO repositório que o gh usa (Murkiriel/reau, por https ou ssh, com ou sem .git, dono em qualquer caixa):
#      senão a tag iria para um lugar e os arquivos para outro; o APK é um arquivo ZIP não vazio; o arquivo das notas existe e não está vazio; o texto da release (as notas sem a linha antiga, mais a do commit: item 6) é montado já aqui, e um arquivo de notas ilegível para tudo antes de escrever;
#   2. a opção "immutable releases" DO REPOSITÓRIO está DESLIGADA (gh api repos/Murkiriel/reau/immutable-releases --jq .enabled dá false): ligada, a
#      release deixaria de poder trocar arquivo e mover tag para sempre, e o script para sem escrever nada (a opção fica ligada só durante
#      scripts/publicar_release.sh, que a desliga ao sair); e a release dev-build EXISTE, é PRÉ-release, não é rascunho e NÃO é imutável
#      (gh release view --json isImmutable);
#   3. sobe REau-Dev.apk com o rótulo "REau-Dev.apk (<hash8>)" (gh release upload --clobber: o arquivo e o rótulo anteriores são trocados);
#   4. apaga qualquer outro REau-Dev-<hash>.apk que sobrar (os de antes de 08/12/2026): fica um só arquivo;
#   5. move a tag dev-build para o commit, com push forçado SÓ da tag (git push --force REMOTO COMMIT:refs/tags/dev-build); nenhum ramo é tocado;
#   6. troca o texto da release pelo do arquivo das notas (gh release edit --notes-file), com UMA linha a mais no fim, invisível na página (comentário HTML),
#      de formato fixo: "<!-- reau-dev-commit: <hash completo, 40 caracteres> <hora do commit em milissegundos desde 1970> -->" (a hora vem de git show -s --no-show-signature --format=%ct, para a assinatura do commit não entrar na saída).
#      É por ela que o REau Dev compara COMMIT com COMMIT (a hora em que o arquivo foi publicado não diz qual commit é mais novo: um Dev feito na mesa pode ser mais novo
#      que o publicado). O rótulo do arquivo NÃO muda (os REau Dev já instalados o leem inteiro, e qualquer texto a mais os faria nunca mais achar atualização);
#      qualquer linha "reau-dev-commit" que já esteja no arquivo das notas é tirada, para sobrar uma só;
#   7. confere que a release tem exatamente UM arquivo .apk, REau-Dev.apk, com o rótulo "REau-Dev.apk (<hash8>)", que o texto da release TEM a linha do commit
#      publicado (hash e hora), e que continua NÃO imutável.
# NÃO cria a release (isso é feito uma vez, à mão, com a opção desligada), NÃO mexe em outra tag nem em release de versão, não assina nem compila nada.
# Se um passo de escrita falhar no meio (3 a 6), rode o script de novo: ele é idempotente (o --clobber troca o que já subiu, o apagar só tira o que
# sobrou, a tag é movida para o mesmo commit e o texto é o mesmo). Sem segredos: usa o gh e o git já autenticados do mantenedor.
#
# Uso:  scripts/dev/publicar_dev.sh <hash> <apk> --notas ARQUIVO [--ensaio]
#   <hash>          o commit de que o APK foi montado (7 a 40 caracteres em hexadecimal; vale o que o git resolve para um commit).
#   <apk>           o APK do REau Dev (a build de debug).
#   --notas ARQUIVO o texto da release.
#   --ensaio        só as conferências (leituras): o que escreveria no GitHub é impresso como "[ensaio] faria: <comando>".
# Variáveis de ambiente (para teste): GIT e GH (os executáveis), REMOTO (o remoto do git; padrão: origin).
# Sai com 0 se publicou (ou, no ensaio, se as conferências passaram); 1 se uma conferência falhou ou um passo deu erro; 2 se o uso estiver errado.
set -euo pipefail

REPO="Murkiriel/reau"
TAG="dev-build"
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
HORA_COMMIT_S="$("$GIT" show -s --no-show-signature --format=%ct "$COMMIT" 2>/dev/null)" || falha "o git não disse a hora do commit $HASH8 (git show -s --no-show-signature --format=%ct)"
[[ "$HORA_COMMIT_S" =~ ^[0-9]{1,12}$ ]] && [ "$HORA_COMMIT_S" -gt 0 ] || falha "a hora do commit $HASH8 não é um instante válido: $HORA_COMMIT_S"
LINHA_COMMIT="<!-- reau-dev-commit: $COMMIT $((HORA_COMMIT_S * 1000)) -->"
PASTA="$(mktemp -d)"
trap 'rm -rf "$PASTA"' EXIT
# O texto da release (as notas sem a linha do commit que já tivessem, mais a linha deste commit) é montado já aqui, antes de qualquer escrita no GitHub.
NOTAS_PUBLICADAS="$PASTA/notas-publicadas.md"
# grep -v sai com 1 quando não sobra nenhuma linha (notas só com a linha antiga: serve); com 2 é erro de leitura: para.
grep -v '^<!-- reau-dev-commit:' "$NOTAS" > "$NOTAS_PUBLICADAS" || [ "$?" -eq 1 ] || falha "não consegui ler o arquivo das notas: $NOTAS"
printf '\n%s\n' "$LINHA_COMMIT" >> "$NOTAS_PUBLICADAS"
echo "ok: commit $COMMIT, APK $(wc -c < "$APK") bytes, notas $NOTAS"

# --- 2. a opção do repositório e a release fixa ---------------------------------------------------------------------------------
passo "2. a opção do repositório e a pré-release $TAG"
OPCAO="$("$GH" api "repos/$REPO/immutable-releases" --jq .enabled 2>/dev/null)" \
  || falha "não consegui ler a opção \"immutable releases\" do repositório (gh api repos/$REPO/immutable-releases): sem saber se ela está desligada, nada é escrito"
if [ "$OPCAO" = "true" ]; then
  falha "a opção \"immutable releases\" do repositório está LIGADA: a release $TAG ficaria imutável para sempre (arquivo fixo, tag que não se move). Ela fica ligada só durante scripts/publicar_release.sh (que a desliga ao sair): desligue-a nas configurações do repositório e rode de novo"
fi
[ "$OPCAO" = "false" ] || falha "não consegui saber se a opção \"immutable releases\" está desligada (o gh disse: $OPCAO)"
ESTADO="$("$GH" release view "$TAG" --repo "$REPO" --json isPrerelease,isDraft,isImmutable --jq '"\(.isPrerelease) \(.isDraft) \(.isImmutable)"')" \
  || falha "o gh não achou a release $TAG (ela é criada uma vez, à mão, como pré-release, com a opção desligada; este script não a cria)"
read -r PRE RASCUNHO IMUTAVEL <<< "$ESTADO"
if [ "$IMUTAVEL" = "true" ]; then
  falha "a release $TAG é IMUTÁVEL: seu arquivo não troca e a tag não se move. Apague-a e recrie-a, como pré-release, com a opção desligada"
fi
[ "$IMUTAVEL" = "false" ] || falha "não consegui saber se a release $TAG é imutável (o gh disse: $ESTADO)"
[ "$PRE" = "true" ] || falha "a release $TAG não é uma pré-release (o gh disse: $ESTADO)"
[ "$RASCUNHO" = "false" ] || falha "a release $TAG é um rascunho (o gh disse: $ESTADO)"
echo "ok: a opção está desligada; $TAG existe, é pré-release e não é imutável"

# --- 3. o arquivo ----------------------------------------------------------------------------------------------------------------
ROTULO="REau-Dev.apk ($HASH8)"
passo "3. REau-Dev.apk com o rótulo \"$ROTULO\""
cp -f "$APK" "$PASTA/REau-Dev.apk"
fazer "$GH" release upload "$TAG" "$PASTA/REau-Dev.apk#$ROTULO" --clobber --repo "$REPO" || falha "o gh não subiu o arquivo: $RECOMECAR"

# --- 4. o que sobrar -------------------------------------------------------------------------------------------------------------
passo "4. os outros arquivos .apk"
NOMES="$("$GH" release view "$TAG" --repo "$REPO" --json assets --jq '.assets[].name')" || falha "o gh não listou os arquivos da release"
while IFS= read -r nome; do
  if [[ "$nome" =~ ^REau-Dev-[0-9a-f]{7,40}\.apk$ ]]; then
    fazer "$GH" release delete-asset "$TAG" "$nome" --yes --repo "$REPO" || falha "o gh não apagou $nome: $RECOMECAR"
  fi
done <<< "$NOMES"

# --- 5. a tag --------------------------------------------------------------------------------------------------------------------
passo "5. a tag $TAG no commit $HASH8"
fazer "$GIT" push --force "$REMOTO" "$COMMIT:refs/tags/$TAG" || falha "o git não moveu a tag $TAG: $RECOMECAR"

# --- 6. as notas -----------------------------------------------------------------------------------------------------------------
passo "6. o texto da release"
fazer "$GH" release edit "$TAG" --notes-file "$NOTAS_PUBLICADAS" --repo "$REPO" || falha "o gh não trocou o texto da release: $RECOMECAR"

# --- 7. a conferência ------------------------------------------------------------------------------------------------------------
passo "7. conferência"
if [ "$ENSAIO" -eq 1 ]; then
  echo "[ensaio] nada foi escrito: as conferências 1 e 2 passaram."
  exit 0
fi
# Uma linha "nome<TAB>rótulo" por arquivo da release; só pode haver um .apk, REau-Dev.apk, e o rótulo tem de ser o desta versão.
TAB=$'\t'
DEPOIS="$("$GH" release view "$TAG" --repo "$REPO" --json assets --jq '.assets[] | "\(.name)\t\(.label // "")"')" || falha "o gh não listou os arquivos da release depois"
APKS="$(grep -E "^[^$TAB]*\.apk$TAB" <<< "$DEPOIS" || true)"
if [ -z "$APKS" ] || [ "$(wc -l <<< "$APKS")" != "1" ]; then
  falha "a release deveria ter UM arquivo .apk e tem: ${APKS:-nenhum}"
fi
[ "$APKS" = "REau-Dev.apk$TAB$ROTULO" ] || falha "o arquivo .apk da release deveria ser REau-Dev.apk com o rótulo \"$ROTULO\" e é: $APKS (o REau Dev leria o commit errado)"
TEXTO_DEPOIS="$("$GH" release view "$TAG" --repo "$REPO" --json body --jq .body)" || falha "o gh não leu o texto da release depois"
if ! tr -d '\r' <<< "$TEXTO_DEPOIS" | grep -Fxq -- "$LINHA_COMMIT"; then
  falha "o texto da release não tem a linha do commit publicado ($LINHA_COMMIT): o REau Dev compararia pela hora da publicação do arquivo, como antes. $RECOMECAR"
fi
IMUTAVEL_DEPOIS="$("$GH" release view "$TAG" --repo "$REPO" --json isImmutable --jq .isImmutable)" || falha "o gh não disse se a release ficou imutável"
[ "$IMUTAVEL_DEPOIS" = "false" ] || falha "a release $TAG ficou IMUTÁVEL (isImmutable: $IMUTAVEL_DEPOIS): a próxima Dev não poderia trocar o arquivo nem mover a tag. Veja se a opção \"immutable releases\" do repositório está ligada, desligue-a e recrie a release"
cat <<EOF
ok: REau Dev $HASH8 publicado em https://github.com/$REPO/releases/tag/$TAG
  link fixo: https://github.com/$REPO/releases/download/$TAG/REau-Dev.apk
  linha do commit nas notas: $LINHA_COMMIT
EOF
