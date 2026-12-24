"""A luz da tela do «Modo de bloqueio do REau» (build de 12/12/2026 em diante): quantas vezes o app reacendeu a tela, quantas na hora e quantas depois da espera de 60 s do caso «o REau não está
na frente», e o maior tempo que a tela ficou apagada, lidos das linhas `[screen-keep]` e `[screen-watch]`. Avisa quando algum tempo apagado passa de 90 s numa projeção com o modo ligado.

O app escreve (`ScreenKeeper`, `ScreenKeepWait`, etiqueta `screen-keep`):
  - `wake reason=screenoff after=Ns`: a tela foi reacesa, e N é o tempo REAL que ela estava apagada (60 s no caso da espera; 0 s na hora);
  - `light wait not-front 60s`: uma vez por apagar, o reacender foi adiado porque o REau não estava na frente (a tela apagada fica apagada até completar 60 s);
  - `light late after=Ns`: o reacender depois da espera veio com a tela apagada há mais de 66 s (o app promete uns 66 s: 60 s mais a tolerância do tique); o resumo conta quantos (`late=`);
  - `light summary now=N waited=M late=L longest=Ss`: ao desligar a função, os reacenderes na hora (N), os depois da espera (M), os atrasados (L) e o maior tempo apagado (S, em segundos).
`[screen-watch] display state=OFF|DOZE|ON ...` dá os apagares e acendimentos do display, de onde sai o tempo apagado mesmo quando o app não reacendeu (a proximidade, a pausa do piloto e o painel ausente
seguram o reacender de propósito: o aviso diz quando o registro tem uma dessas linhas). Um apagar sem acender até o fim da projeção (o processo morreu, ou a projeção acabou com a tela apagada) conta até a última linha
do bloco. O modo ligado segue as mudanças no meio da projeção: `lockMode=` da `settings in use:`, `setting lockMode: a -> b` do `ui` e a linha `on mode=…` do `screen-keep`; um tempo apagado de tela só vale para o aviso
se o modo estava ligado no começo e no fim dele.
Registro de antes da espera não tem as duas primeiras linhas nem o resumo: o leitor conta só os reacenderes e o tempo apagado do display, e diz isso.
Puro: recebe as linhas de uma projeção (objetos com `texto`, `etiqueta`, `hora`, `segundos`); não lê arquivo.
"""
import re

LIMITE_APAGADA_S = 90  # o app promete no máximo ~66 s (60 s mais a tolerância do tique); acima disso, aviso
REACENDEU = re.compile(r"^wake reason=(\w+) after=(\d+)s")
ESPERA = re.compile(r"^light wait not-front (\d+)s")
ATRASO = re.compile(r"^light late after=(\d+)s")
RESUMO = re.compile(r"^light summary now=(\d+) waited=(\d+)(?: late=(\d+))? longest=(\d+)s")
DISPLAY = re.compile(r"^display state=(\w+)\b")
CHAVE = re.compile(r"\blockMode=(true|false)\b")
MUDOU = re.compile(r"^setting lockMode: (true|false) -> (true|false)\b")
SEGUROU = re.compile(r"^nothing trigger=screenoff reason=(proximity|paused|no-panel)\b")
FONTE_ABERTA = "o fim da projeção com a tela apagada"


def analise(bloco):
    """None sem nenhuma linha da luz da tela nem do display; senão {visto, ligado, reacendeu, espera, atrasos, na_hora, depois, maior_s, maior_ligado_s, de_onde, aberto_s, de_proposito}.
    `visto`: o app escreveu alguma linha da luz (reacender, espera, resumo); sem ela o processo pode ter morrido e só o display fala. `ligado`: o modo no fim do bloco (True/False/None; segue as
    mudanças); `reacendeu`: linhas `wake reason=`; `espera`: linhas `light wait`; `atrasos`: reacenderes depois da espera com mais de 66 s apagada (o resumo, ou as linhas `light late`);
    `na_hora`/`depois`: do resumo (None sem ele); `maior_s`: o maior tempo apagado visto (resumo, `wake after=`, display OFF/DOZE→ON e o apagar aberto até o fim do bloco), sem os do modo desligado;
    `maior_ligado_s`/`de_onde`: o maior que vale para o aviso (a luz do app, ou o display com o modo ligado no começo e no fim); `aberto_s`: quanto a tela estava apagada no fim do bloco, ou None;
    `de_proposito`: os motivos de `nothing trigger=screenoff` que o registro tem."""
    ligado = None
    visto = False
    display = False
    reacendeu = espera = linhas_atraso = 0
    na_hora = depois = atrasos_resumo = None
    maior = maior_ligado = 0.0
    de_onde = ""
    desde = None  # (instante, o modo ligado nesse instante)
    de_proposito = set()

    def vale(s, fonte, ligada):
        nonlocal maior, maior_ligado, de_onde
        maior = max(maior, s)
        if ligada and s > maior_ligado:
            maior_ligado, de_onde = s, fonte

    def fecha(fim, ligado_no_fim, fonte):
        nonlocal desde
        inicio, ligado_no_inicio = desde
        desde = None
        s = max(0.0, fim - inicio)
        if ligado_no_inicio is False or ligado_no_fim is False:
            return s
        vale(s, fonte, ligado_no_inicio is True and ligado_no_fim is True)
        return s

    for x in bloco:
        t = x.texto
        if x.etiqueta == "settings" and t.startswith("settings in use:"):
            c = CHAVE.search(t)
            if c:
                ligado = c.group(1) == "true"
        elif x.etiqueta == "ui":
            m = MUDOU.match(t)
            if m:
                ligado = m.group(2) == "true"
        elif x.etiqueta == "screen-keep":
            if t.startswith("on mode="):
                ligado = True
            m = REACENDEU.match(t)
            if m:
                visto = True
                reacendeu += 1
                if m.group(1) == "screenoff":
                    vale(int(m.group(2)), "o reacender (`wake after=`)", True)
                continue
            if ESPERA.match(t):
                visto = True
                espera += 1
                continue
            if ATRASO.match(t):
                visto = True
                linhas_atraso += 1
                continue
            m = RESUMO.match(t)
            if m:
                visto = True
                na_hora, depois = int(m.group(1)), int(m.group(2))
                atrasos_resumo = int(m.group(3)) if m.group(3) is not None else None
                vale(int(m.group(4)), "o resumo ao desligar", True)
                continue
            m = SEGUROU.match(t)
            if m:
                de_proposito.add(m.group(1))
        elif x.etiqueta == "screen-watch":
            m = DISPLAY.match(t)
            if m:
                display = True
                if m.group(1) == "ON":
                    if desde is not None:
                        fecha(x.segundos, ligado, "o display (apagou e acendeu no `screen-watch`)")
                elif m.group(1) != "UNKNOWN" and desde is None:
                    desde = (x.segundos, ligado)  # OFF, DOZE, DOZE_SUSPEND, ON_SUSPEND: the screen is not lit
    aberto = None
    if desde is not None and bloco:
        aberto = fecha(bloco[-1].segundos, ligado, FONTE_ABERTA)
    if not visto and not display:
        return None
    atrasos = atrasos_resumo if atrasos_resumo is not None else linhas_atraso
    return {"visto": visto, "ligado": ligado, "reacendeu": reacendeu, "espera": espera, "atrasos": atrasos, "na_hora": na_hora, "depois": depois,
            "maior_s": maior, "maior_ligado_s": maior_ligado, "de_onde": de_onde, "aberto_s": aberto, "de_proposito": sorted(de_proposito)}


def texto(bloco):
    """A linha do resumo de uma projeção (vazio sem nenhuma linha da luz do app): os reacenderes, as esperas, os atrasos e o maior tempo apagado."""
    a = analise(bloco)
    if a is None or not a["visto"]:
        return []
    partes = [f"{a['reacendeu']} reacendimentos"]
    if a["na_hora"] is not None:
        partes.append(f"{a['na_hora']} na hora, {a['depois']} depois da espera de 60 s")
    if a["espera"]:
        partes.append(f"{a['espera']} apagares com o reacender adiado (o REau não estava na frente)")
    if a["atrasos"]:
        partes.append(f"{a['atrasos']} reacendimentos depois da espera vieram com mais de 66 s apagada (o app promete uns 66 s)")
    partes.append(f"maior tempo apagado {a['maior_s']:.0f} s")
    if a["na_hora"] is None and not a["espera"]:
        partes.append("registro sem a espera de 60 s: tudo reacendeu na hora")
    return ["luz da tela (modo de bloqueio): " + "; ".join(partes)]


def avisos(bloco):
    """O aviso da projeção com algum tempo apagado acima de `LIMITE_APAGADA_S` com o modo de bloqueio ligado (a luz do app, ou o display com o modo ligado no começo e no fim), ou nada. A projeção
    que terminou com a tela apagada diz «terminou com a tela apagada há N s». O modo desligado, ou que o registro não diz, não avisa."""
    a = analise(bloco)
    if a is None or a["maior_ligado_s"] <= LIMITE_APAGADA_S:
        return []
    motivo = ""
    if a["de_proposito"]:
        motivo = f" (o registro tem `nothing trigger=screenoff reason={'|'.join(a['de_proposito'])}`: o app segura o reacender de propósito nesses casos)"
    quem = f"projeção de {bloco[0].hora} ({bloco[0].arquivo})"
    if a["de_onde"] == FONTE_ABERTA:
        return [f"{quem}: a projeção terminou com a tela apagada há {a['maior_ligado_s']:.0f} s com o modo de bloqueio ligado (sem nenhuma linha de reacender: o app pode ter morrido); o app promete no máximo uns 66 s{motivo}"]
    return [f"{quem}: a tela ficou apagada por {a['maior_ligado_s']:.0f} s com o modo de bloqueio ligado, pelo {a['de_onde']}; o app promete no máximo uns 66 s{motivo}"]
