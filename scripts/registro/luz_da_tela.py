"""A luz da tela do «Modo de bloqueio do REau» (build de 12/12/2026 em diante): quantas vezes o app reacendeu a tela, quantas na hora e quantas depois da espera de 60 s do caso «o REau não está
na frente», e o maior tempo que a tela ficou apagada, lidos das linhas `[screen-keep]` e `[screen-watch]`. Avisa quando algum tempo apagado passa de 90 s numa projeção com o modo ligado.

O app escreve (`ScreenKeeper`, `ScreenKeepWait`, etiqueta `screen-keep`):
  - `wake reason=screenoff after=Ns`: a tela foi reacesa, e N é o tempo REAL que ela estava apagada (60 s no caso da espera; 0 s na hora);
  - `light wait not-front 60s`: uma vez por apagar, o reacender foi adiado porque o REau não estava na frente (a tela apagada fica apagada até completar 60 s);
  - `light summary now=N waited=M longest=Ss`: ao desligar a função, os reacenderes na hora (N), os depois da espera (M) e o maior tempo apagado (S, em segundos).
`[screen-watch] display state=OFF|ON ...` dá os apagares e acendimentos do display, de onde sai o tempo apagado mesmo quando o app não reacendeu (a proximidade, a pausa do piloto e o painel ausente
seguram o reacender de propósito: o aviso diz quando o registro tem uma dessas linhas). O modo ligado: `lockMode=true` da `settings in use:`, ou a linha `on mode=…` do `screen-keep` sem a chave.
Registro de antes da espera não tem as duas primeiras linhas nem o resumo: o leitor conta só os reacenderes e o tempo apagado do display, e diz isso.
Puro: recebe as linhas de uma projeção (objetos com `texto`, `etiqueta`, `hora`, `segundos`); não lê arquivo.
"""
import re

LIMITE_APAGADA_S = 90  # o app promete no máximo ~66 s (60 s mais a tolerância do tique); acima disso, aviso
REACENDEU = re.compile(r"^wake reason=(\w+) after=(\d+)s")
ESPERA = re.compile(r"^light wait not-front (\d+)s")
RESUMO = re.compile(r"^light summary now=(\d+) waited=(\d+) longest=(\d+)s")
DISPLAY = re.compile(r"^display state=(\w+)\b")
CHAVE = re.compile(r"\blockMode=(true|false)\b")
SEGUROU = re.compile(r"^nothing trigger=screenoff reason=(proximity|paused|no-panel)\b")


def analise(bloco):
    """None sem nenhuma linha da luz da tela; senão {ligado, reacendeu, espera, na_hora, depois, maior_s, de_onde, de_proposito}. `ligado`: True/False/None (o modo da `settings in use:`, ou a linha
    `on mode=` do app); `reacendeu`: quantas linhas `wake reason=`; `espera`: quantas linhas `light wait`; `na_hora`/`depois`: do resumo (None sem ele); `maior_s`: o maior tempo apagado visto
    (resumo, `wake after=` e display OFF→ON); `de_onde`: de qual fonte; `de_proposito`: os motivos de `nothing trigger=screenoff` que o registro tem."""
    ligado = None
    reacendeu = espera = 0
    na_hora = depois = None
    maior, de_onde = 0.0, ""
    desde = None
    de_proposito = set()
    visto = False

    def vale(s, fonte):
        nonlocal maior, de_onde
        if s > maior:
            maior, de_onde = s, fonte

    for x in bloco:
        t = x.texto
        if x.etiqueta == "settings" and t.startswith("settings in use:"):
            c = CHAVE.search(t)
            if c:
                ligado = c.group(1) == "true"
        elif x.etiqueta == "screen-keep":
            if t.startswith("on mode=") and ligado is None:
                ligado = True
            m = REACENDEU.match(t)
            if m:
                visto = True
                reacendeu += 1
                if m.group(1) == "screenoff":
                    vale(int(m.group(2)), "o reacender (`wake after=`)")
                continue
            m = ESPERA.match(t)
            if m:
                visto = True
                espera += 1
                continue
            m = RESUMO.match(t)
            if m:
                visto = True
                na_hora, depois = int(m.group(1)), int(m.group(2))
                vale(int(m.group(3)), "o resumo ao desligar")
                continue
            m = SEGUROU.match(t)
            if m:
                de_proposito.add(m.group(1))
        elif x.etiqueta == "screen-watch":
            m = DISPLAY.match(t)
            if m:
                if m.group(1) == "OFF" and desde is None:
                    desde = x.segundos
                elif m.group(1) == "ON" and desde is not None:
                    vale(max(0.0, x.segundos - desde), "o display (OFF→ON do `screen-watch`)")
                    desde = None
    if not visto:
        return None
    return {"ligado": ligado, "reacendeu": reacendeu, "espera": espera, "na_hora": na_hora, "depois": depois,
            "maior_s": maior, "de_onde": de_onde, "de_proposito": sorted(de_proposito)}


def texto(bloco):
    """A linha do resumo de uma projeção (vazio sem nenhuma linha da luz da tela): os reacenderes, as esperas e o maior tempo apagado."""
    a = analise(bloco)
    if a is None:
        return []
    partes = [f"{a['reacendeu']} reacendimentos"]
    if a["na_hora"] is not None:
        partes.append(f"{a['na_hora']} na hora, {a['depois']} depois da espera de 60 s")
    if a["espera"]:
        partes.append(f"{a['espera']} apagares com o reacender adiado (o REau não estava na frente)")
    partes.append(f"maior tempo apagado {a['maior_s']:.0f} s")
    if a["na_hora"] is None and not a["espera"]:
        partes.append("registro sem a espera de 60 s: tudo reacendeu na hora")
    return ["luz da tela (modo de bloqueio): " + "; ".join(partes)]


def avisos(bloco):
    """O aviso da projeção com o modo de bloqueio ligado e algum tempo apagado acima de `LIMITE_APAGADA_S`, ou nada. O modo desligado, ou que o registro não diz, não avisa."""
    a = analise(bloco)
    if a is None or not a["ligado"] or a["maior_s"] <= LIMITE_APAGADA_S:
        return []
    motivo = ""
    if a["de_proposito"]:
        motivo = f" (o registro tem `nothing trigger=screenoff reason={'|'.join(a['de_proposito'])}`: o app segura o reacender de propósito nesses casos)"
    return [f"projeção de {bloco[0].hora} ({bloco[0].arquivo}): a tela ficou apagada por {a['maior_s']:.0f} s com o modo de bloqueio ligado, pelo {a['de_onde']}; "
            f"o app promete no máximo uns 66 s{motivo}"]
