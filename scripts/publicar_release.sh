#!/usr/bin/env bash
# Publica o RASCUNHO que scripts/release.sh --publicar criou, de um jeito que a release saia IMUTÁVEL (08/12/2026).
# A opção "immutable releases" do repositório fica DESLIGADA no dia a dia (ligada, ela travaria para sempre a pré-release do REau Dev, a dev-build,
# que troca de arquivo e de tag a cada versão de teste: scripts/dev/publicar_dev.sh se recusa a escrever com ela ligada). Uma release só nasce imutável
# se a opção estiver ligada NO MOMENTO em que o rascunho é publicado: por isso a release de produção não se publica com o botão "Publish" do site, e sim aqui.
# O que faz, nesta ordem, parando no primeiro problema (as conferências vêm antes de qualquer escrita):
#   1. a release v<versão> EXISTE, é RASCUNHO, não é pré-release, e traz os arquivos REau.apk e SHA256SUMS, e nenhum outro (depois de publicada não dá para tirar);
#   2. instala um trap que SEMPRE desliga a opção ao sair (por sucesso, por erro ou por Ctrl-C): gh api -X DELETE repos/Murkiriel/reau/immutable-releases;
#   3. liga a opção (gh api -X PUT repos/Murkiriel/reau/immutable-releases) e confere que ficou enabled=true;
#   4. publica o rascunho como a mais nova (gh release edit v<versão> --draft=false --latest);
#   5. confere que a release saiu imutável (isImmutable=true); senão, erro alto: a produção saiu MUTÁVEL, e diz o que fazer;
#   6. desliga a opção e confere que ficou enabled=false.
# NÃO cria a release, NÃO cria nem move tag, NÃO mexe em arquivo, não compila nada. Sem segredos: usa o gh já autenticado do mantenedor (que precisa de
# permissão de administrador do repositório para ligar a opção). Se o script morrer sem conseguir desligar a opção (a rede caiu, por exemplo), ele diz alto:
# desligue na mão (gh api -X DELETE repos/Murkiriel/reau/immutable-releases) antes de publicar um REau Dev.
#
# Uso:  scripts/publicar_release.sh <versão> [--ensaio]
#   <versão>        três números, por exemplo 0.5.0 (sem o "v"): a release v<versão>, já criada como rascunho.
#   --ensaio        só as conferências (leituras): o que escreveria no GitHub é impresso como "[ensaio] faria: <comando>".
# Variáveis de ambiente (para teste): GH (o executável do gh).
# Sai com 0 se publicou (ou, no ensaio, se as conferências passaram); 1 se uma conferência falhou ou um passo deu erro; 2 se o uso estiver errado.
set -euo pipefail

REPO="Murkiriel/reau"
GH="${GH:-gh}"
OPCAO_API="repos/$REPO/immutable-releases"

uso() { sed -n '/^# Uso:/,/^# Variáveis/p' "$0" | sed '$d;s/^# \{0,1\}//' >&2; }
falha() { echo "ERRO: $1" >&2; exit 1; }
passo() { echo "== $1"; }

ENSAIO=0
VERSAO=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --ensaio) ENSAIO=1; shift ;;
    -h | --help) uso; exit 0 ;;
    -*) echo "ERRO: opção desconhecida: $1" >&2; uso; exit 2 ;;
    *)
      [ -z "$VERSAO" ] || { echo "ERRO: mais de uma versão: $VERSAO e $1" >&2; exit 2; }
      VERSAO="$1"; shift ;;
  esac
done
if [ -z "$VERSAO" ]; then echo "ERRO: faltou a versão (por exemplo 0.5.0)" >&2; uso; exit 2; fi
if ! [[ "$VERSAO" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "ERRO: a versão são três números separados por ponto, sem o \"v\" (por exemplo 0.5.0); veio: $VERSAO" >&2; exit 2
fi
TAG="v$VERSAO"

# Todo comando que escreve no GitHub passa por aqui: roda, ou (no ensaio) só é impresso.
fazer() {
  if [ "$ENSAIO" -eq 1 ]; then
    printf '[ensaio] faria:'; printf ' %q' "$@"; echo
    return 0
  fi
  "$@"
}

# --- 1. o rascunho ---------------------------------------------------------------------------------------------------------------
passo "1. o rascunho $TAG"
ESTADO="$("$GH" release view "$TAG" --repo "$REPO" --json isDraft,isPrerelease --jq '"\(.isDraft) \(.isPrerelease)"')" \
  || falha "o gh não achou a release $TAG (rode antes scripts/release.sh $VERSAO --publicar --notas ARQUIVO, que cria o rascunho)"
read -r RASCUNHO PRE <<< "$ESTADO"
case "$RASCUNHO" in
  true) ;;
  false) falha "a release $TAG já está publicada (não é rascunho): este script só publica um rascunho, e uma release já publicada, com a opção desligada, não ganha imutabilidade depois" ;;
  *) falha "não consegui saber se a release $TAG é um rascunho (o gh disse: $ESTADO)" ;;
esac
[ "$PRE" = "false" ] || falha "a release $TAG é uma pré-release (o gh disse: $ESTADO): a produção não é; corrija no rascunho antes de publicar"
NOMES="$("$GH" release view "$TAG" --repo "$REPO" --json assets --jq '.assets[].name')" || falha "o gh não listou os arquivos da release $TAG"
for esperado in "REau.apk" "SHA256SUMS"; do
  grep -qxF "$esperado" <<< "$NOMES" || falha "o rascunho $TAG não tem o arquivo $esperado (uma release publicada não aceita arquivo novo): refaça o rascunho com scripts/release.sh"
done
A_MAIS="$(grep -vxF -e "REau.apk" -e "SHA256SUMS" <<< "$NOMES" || true)"
[ -z "$A_MAIS" ] || falha "o rascunho $TAG traz arquivo a mais (${A_MAIS//$'\n'/, }): a release leva só REau.apk e SHA256SUMS, e depois de publicada não dá para tirar; apague-o do rascunho, na página dele no GitHub"
echo "ok: $TAG é um rascunho, não é pré-release, e traz só REau.apk e SHA256SUMS"

# --- 2. o trap que desliga a opção -----------------------------------------------------------------------------------------------
# Instalado ANTES de ligar a opção: qualquer saída (sucesso, erro, Ctrl-C, kill) a desliga. LIGADA vale 1 desde antes do PUT (que pode ter ligado
# e falhado depois) até a conferência do passo 6.
LIGADA=0
desligar_ao_sair() {
  local codigo=$?
  trap - EXIT INT TERM
  if [ "$LIGADA" -eq 1 ]; then
    echo "== desligando a opção \"immutable releases\" do repositório"
    if "$GH" api -X DELETE "$OPCAO_API" >/dev/null; then
      LIGADA=0
      echo "ok: a opção está desligada"
    else
      # O DELETE falhou: a opção pode já estar desligada (o PUT nem chegou a ligá-la). Só é erro grave se ela continua ligada, ou se não deu para conferir.
      AGORA="$("$GH" api "$OPCAO_API" --jq .enabled 2>/dev/null)" || AGORA="?"
      if [ "$AGORA" = "false" ]; then
        LIGADA=0
        echo "ok: o DELETE falhou, mas a opção já está desligada"
      else
        if [ "$AGORA" = "true" ]; then
          echo "ERRO GRAVE: não consegui DESLIGAR a opção \"immutable releases\" do repositório, e ela continua LIGADA. Desligue agora, na mão: gh api -X DELETE $OPCAO_API" >&2
        else
          echo "ERRO GRAVE: não consegui DESLIGAR a opção \"immutable releases\" do repositório, e não deu para conferir se ela está ligada. Confira e desligue na mão: gh api -X DELETE $OPCAO_API" >&2
        fi
        echo "  (ligada, ela travaria o REau Dev para sempre; não publique um REau Dev antes)" >&2
        [ "$codigo" -ne 0 ] || codigo=1
      fi
    fi
  fi
  exit "$codigo"
}
if [ "$ENSAIO" -eq 0 ]; then
  trap desligar_ao_sair EXIT
  trap 'exit 130' INT
  trap 'exit 143' TERM
fi

# --- 3. liga a opção -------------------------------------------------------------------------------------------------------------
passo "3. ligar a opção \"immutable releases\" do repositório"
LIGADA=1
fazer "$GH" api -X PUT "$OPCAO_API" || falha "o gh não ligou a opção (a conta precisa de permissão de administrador do repositório); nada foi publicado"
if [ "$ENSAIO" -eq 0 ]; then
  LIDA="$("$GH" api "$OPCAO_API" --jq .enabled)" || falha "o gh não leu a opção depois de ligá-la; nada foi publicado"
  [ "$LIDA" = "true" ] || falha "a opção não ficou ligada (enabled: $LIDA); nada foi publicado"
  echo "ok: a opção está ligada"
fi

# --- 4. publica ------------------------------------------------------------------------------------------------------------------
passo "4. publicar o rascunho $TAG como a mais nova"
fazer "$GH" release edit "$TAG" --draft=false --latest --repo "$REPO" || falha "o gh não publicou o rascunho $TAG (a opção será desligada; veja o estado da release e rode de novo)"

# --- 5. a release saiu imutável? -------------------------------------------------------------------------------------------------
passo "5. conferir que a release saiu imutável"
if [ "$ENSAIO" -eq 0 ]; then
  IMUTAVEL="$("$GH" release view "$TAG" --repo "$REPO" --json isImmutable --jq .isImmutable)" || falha "o gh não disse se a release $TAG saiu imutável (a opção será desligada; confira à mão: gh release view $TAG --json isImmutable)"
  if [ "$IMUTAVEL" != "true" ]; then
    falha "A PRODUÇÃO SAIU MUTÁVEL: a release $TAG foi publicada, mas isImmutable é \"$IMUTAVEL\", e uma release publicada não vira imutável depois. Para refazer: volte-a a rascunho (gh release edit $TAG --draft=true --repo $REPO) e rode este script de novo; se o gh não deixar, apague a release e crie o rascunho outra vez com scripts/release.sh $VERSAO --publicar --notas ARQUIVO. A opção do repositório será desligada ao sair"
  fi
  echo "ok: $TAG está publicada e é imutável"
fi

# --- 6. desliga a opção ----------------------------------------------------------------------------------------------------------
passo "6. desligar a opção \"immutable releases\" do repositório"
fazer "$GH" api -X DELETE "$OPCAO_API" || falha "o gh não desligou a opção: desligue na mão (gh api -X DELETE $OPCAO_API) antes de publicar um REau Dev"
if [ "$ENSAIO" -eq 1 ]; then
  echo "[ensaio] nada foi escrito: as conferências do passo 1 passaram."
  exit 0
fi
LIGADA=0
FINAL="$("$GH" api "$OPCAO_API" --jq .enabled)" || { LIGADA=1; falha "o gh não leu a opção depois de desligá-la: confira à mão (gh api $OPCAO_API --jq .enabled)"; }
[ "$FINAL" = "false" ] || { LIGADA=1; falha "a opção continua ligada (enabled: $FINAL): desligue na mão (gh api -X DELETE $OPCAO_API)"; }
cat <<EOF
ok: REau $VERSAO publicada e imutável: https://github.com/$REPO/releases/tag/$TAG
  a opção "immutable releases" do repositório está desligada de novo
Fica com o mantenedor: baixar o que foi publicado e conferir (gh release download $TAG -D conferir && (cd conferir && sha256sum -c SHA256SUMS)).
EOF
