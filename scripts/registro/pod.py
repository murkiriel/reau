"""A projeção no modo Pod (o Tripper Pod por Bluetooth no lugar do painel; só na build de depuração, chave `tripperPod`): a linha do tempo do Pod, o resumo e os problemas conhecidos.

O app escreve, na etiqueta `pod`, as linhas que este módulo lê (o texto é o do app, em inglês):
  - `state A -> B` (IDLE, SCANNING, CONNECTING, HANDSHAKE, PIN_NEEDED, READY, STANDBY, RETRY_WAIT, GAVE_UP): cada mudança do estado do elo;
  - `scan: a pod was found`, `connected, handshake new|resume`, `the pod asks for a PIN (N tries left)`, `PIN refused`, `paired: the pod took the PIN`, `gave up (MOTIVO)`;
  - `the pod's version is 07.05.01`: a versão, uma vez por ligação (as builds de antes a escreviam a cada resposta do ping: aqui só a mudança conta);
  - `pod-stats 5.0s: link=READY frames=5 refused=0 dropped=0 failed=0 maneuver=0x14 dist=30m ringing=no | total frames=12 refused=0 dropped=0 failed=0`: a cada 5 s, o que a janela mandou ao Pod
    (quadros de tela escritos, recusados pela guarda, descartados porque outro mais novo tomou o lugar, escritas que falharam), o estado do elo, a última manobra (o código do ícone) com a
    distância, e se uma chamada está tocando;
  - `nothing to show, looking for it with a light scan`, `not found in 15 s, switched off or far; still looked for, with nothing to show` (ou `found and not linked to N times in a row; ...`) e
    `back after N s with nothing to show (light scans: N)`: sem tela para mostrar o REau procura o Pod com uma busca leve e se liga a ele de novo, calado; o que some assim não é queda (não há
    rota, e a ignição desligada é isso mesmo), e enquanto está sumido não conta como pronto;
  - `lost, and no screen waits for it; still looked for, with nothing to show`: o Pod que caiu com tela (ou que uma rota ou chamada mandou procurar) e cuja tela acabou antes de ele voltar passa à
    busca leve, sem fim; a queda, se houve, já foi contada, e ele segue sumido até ficar pronto. Vem também antes de `state READY -> BLUETOOTH_OFF`, quando o Bluetooth do celular desliga sem tela
    para mostrar: não é queda, e a busca leve começa quando ele voltar;
  - `nothing to show, and the phone's radio says the link is up` (ou `has no answer about the link`, ou `could not be asked about the link`): sem tela para mostrar nada se escreve no Pod, e a
    cada 2 min o REau pergunta ao rádio do celular se a ligação ainda está lá (uma linha por mudança de resposta). Duas perguntas seguidas sem resposta a encerram (`ending the link (no answer
    about it, 2 times in a row)`), e ele volta ao relógio, procurado com a busca leve;
  - `the light scan could not look for it (refused, or the phone's Location is off)`: a janela da busca leve não podia achar nada, então o Pod segue contado como estava (uma linha por sumiço);
  - `summary: ready N time(s), lost N time(s), gave up none|MOTIVO, frames N, ready for N s, last state X`: a última linha do Pod na projeção (as builds de antes não traziam o fim: `gave up`,
    `frames` e `ready for`).
O MAC, o PIN e a série do Pod nunca estão no registro, nem aqui.

Uma projeção é do modo Pod quando tem linhas `pod` e a `settings in use:` dela não diz `tripperPod=false`. A projeção do painel não tem nenhuma.

PROBLEMAS CONHECIDOS (critérios escritos antes de olhar os dados):
1. O Pod desistiu (`gave up`): sempre, com o motivo.
2. Mais de 2 quedas (pronto → espera) em 10 min.
3. Ficou pronto e o app pediu uma manobra de rota (alguma `pod-stats` com `maneuver=` diferente de `none`) sem nenhum quadro de tela escrito no Pod (total 0). Só com a `pod-stats`: sem ela o
   leitor não sabe. O `nav=` do `aa-stats` não serve: ele conta qualquer mensagem do canal, até o status «inativo».
4. Nenhum Pod achado em 60 s de busca (cada busca, a primeira ou a de depois de uma queda) quando a busca acaba porque a sessão desistiu, ou o Pod é achado tarde. A busca que ficou aberta
   quando a projeção acabou não é defeito (o Pod pode estar desligado): só vai ao resumo. Nem a que passou à busca leve porque a tela acabou.
Puro: recebe as linhas de uma projeção (objetos com `etiqueta`, `texto`, `hora` e `segundos`); não lê arquivo.
"""
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import tempo  # noqa: E402

ESTADO = re.compile(r"^state (\w+) -> (\w+)")
VERSAO = re.compile(r"^the pod's version is (\S+)")
PIN_PEDIDO = re.compile(r"^the pod asks for a PIN \((\d+) tries left\)")
DESISTIU = re.compile(r"^gave up \((\w+)\)")
APERTO = re.compile(r"^connected, handshake (new|resume)")
BUSCA_LEVE = "nothing to show, looking for it with a light scan"
SUMIU = re.compile(r"^(?:not found in (\d+) s, switched off or far|found and not linked to (\d+) times in a row); still looked for, with nothing to show")
TELA_ACABOU = "lost, and no screen waits for it; still looked for, with nothing to show"
BUSCA_CEGA = "the light scan could not look for it (refused, or the phone's Location is off)"
VOLTOU = re.compile(r"^back after (\d+) s with nothing to show \(light scans: (\d+)\)")
ESTATISTICA = re.compile(
    r"^pod-stats ([\d.]+)s: link=(\w+) frames=(\d+) refused=(\d+) dropped=(\d+) failed=(\d+) maneuver=(\S+) dist=(\S+) ringing=(yes|no)"
    r"(?: \| total frames=(\d+) refused=(\d+) dropped=(\d+) failed=(\d+))?")
RESUMO_DO_POD = re.compile(
    r"^summary: ready (\d+) time\(s\), lost (\d+) time\(s\)(?:, gave up (\S+), frames (\d+), ready for (\d+) s)?, last state (\w+)")
SETTINGS = "settings in use:"
CHAVE_DO_POD = re.compile(r"\btripperPod=(true|false)\b")
BUSCA_MAXIMA_S = 60.0
QUEDAS_MAXIMAS = 2
JANELA_DAS_QUEDAS_S = 600.0

# O que cada mudança de estado diz na linha do tempo (a de `RETRY_WAIT` e a de `IDLE`, que é o desligar, vão à parte).
PRONTO = ("READY", "STANDBY")


def eh_do_pod(bloco):
    """Se a projeção é do modo Pod: tem linhas da etiqueta `pod` e a `settings in use:` dela não desliga a chave."""
    if not any(x.etiqueta == "pod" for x in bloco):
        return False
    chave = [m.group(1) for x in bloco if x.texto.startswith(SETTINGS) for m in [CHAVE_DO_POD.search(x.texto)] if m]
    return not chave or chave[-1] == "true"


def _do_pod(bloco):
    return [x for x in bloco if x.etiqueta == "pod"]


def eventos(bloco):
    """{id da linha: [texto da linha do tempo, ...]} do Pod da projeção, em português; a versão só aparece quando muda (e na primeira vez)."""
    saida, versao, sumido, estado = {}, None, False, None

    def diz(x, texto):
        saida.setdefault(id(x), []).append(texto)

    for x in _do_pod(bloco):
        t = x.texto
        m = ESTADO.match(t)
        sumido = bool(SUMIU.match(t)) or t.startswith(TELA_ACABOU) or sumido and not (m and m.group(2) == "READY")
        if m:
            antes, depois = m.groups()
            estado = depois
            if depois == "SCANNING":
                diz(x, "Pod: procurando o Pod" + (" de novo (depois da queda)" if antes == "RETRY_WAIT" else ""))
            elif depois == "CONNECTING":
                if antes != "SCANNING":
                    diz(x, "Pod: conectando ao Pod que já conhece")
            elif depois == "HANDSHAKE" and antes == "CONNECTING":
                diz(x, "Pod: conectou (aperto de mão)")
            elif depois == "HANDSHAKE":
                diz(x, "Pod: aperto de mão de novo (PIN aceito pelo app)")
            elif depois == "READY":
                diz(x, "Pod: pronto" + (" (de volta depois de ficar no relógio)" if antes == "STANDBY" else ""))
            elif depois == "STANDBY" and not sumido:
                diz(x, "Pod: no relógio dele (sem tela para mostrar)")
            elif depois == "RETRY_WAIT":
                diz(x, "Pod: perdido" if antes in PRONTO else "Pod: a ligação caiu antes de ficar pronto")
            continue
        if t.startswith("scan: a pod was found"):
            diz(x, "Pod: achado na busca")
            continue
        m = APERTO.match(t)
        if m:
            diz(x, "Pod: retomou o pareamento (sem PIN)" if m.group(1) == "resume" else "Pod: aperto de mão novo (vai pedir o PIN)")
            continue
        m = PIN_PEDIDO.match(t)
        if m:
            diz(x, f"Pod: PIN pedido ({m.group(1)} {'tentativa restante' if m.group(1) == '1' else 'tentativas restantes'})")
            continue
        if t.startswith("PIN refused"):
            diz(x, "Pod: PIN recusado")
            continue
        if t.startswith(BUSCA_LEVE):
            diz(x, "Pod: sem tela para mostrar, procurando com a busca leve")
            continue
        m = SUMIU.match(t)
        if m:
            porque = f"não apareceu em {m.group(1)} s: desligado ou longe" if m.group(1) else f"achado, e a ligação falhou {m.group(2)} vezes seguidas"
            diz(x, f"Pod: sumiu sem tela para mostrar ({porque}); a busca leve continua")
            continue
        if t.startswith(TELA_ACABOU):
            diz(x, "Pod: perdido, sem tela que espere por ele; a busca leve continua" if estado == "READY" else "Pod: segue perdido, e nenhuma tela espera mais por ele; a busca leve continua")
            continue
        if t.startswith(BUSCA_CEGA):
            diz(x, "Pod: a busca leve não tinha como achá-lo (recusada, ou com a Localização do celular desligada); segue contado como estava")
            continue
        m = VOLTOU.match(t)
        if m:
            diz(x, f"Pod: voltou sem tela para mostrar, depois de {tempo.duracao_texto(int(m.group(1)))} ({m.group(2)} {'busca leve' if m.group(2) == '1' else 'buscas leves'})")
            continue
        if t.startswith("paired: the pod took the PIN"):
            diz(x, "Pod: PIN aceito (pareado)")
            continue
        if t.startswith("not kept as paired"):
            diz(x, "Pod: seguiu sem a confirmação do PIN (pareamento não guardado)")
            continue
        m = DESISTIU.match(t)
        if m:
            diz(x, f"Pod: desistiu ({m.group(1)})")
            continue
        m = VERSAO.match(t)
        if m and m.group(1) != versao:
            versao = m.group(1)
            diz(x, f"Pod: versão {versao}")
    return saida


def estatisticas(bloco):
    """As janelas `pod-stats` da projeção: [{"s", "link", "quadros", "recusados", "descartados", "falhas", "manobra", "distancia", "tocando", "total"}], `total` None sem a parte dos totais."""
    saida = []
    for x in _do_pod(bloco):
        m = ESTATISTICA.match(x.texto)
        if m:
            saida.append({"s": float(m.group(1)), "link": m.group(2), "quadros": int(m.group(3)), "recusados": int(m.group(4)), "descartados": int(m.group(5)),
                          "falhas": int(m.group(6)), "manobra": m.group(7), "distancia": m.group(8), "tocando": m.group(9) == "yes",
                          "total": int(m.group(10)) if m.group(10) is not None else None, "linha": x})
    return saida


def _estados(bloco):
    """[(linha, antes, depois)] das mudanças de estado do Pod, em ordem."""
    return [(x, m.group(1), m.group(2)) for x in _do_pod(bloco) for m in [ESTADO.match(x.texto)] if m]


def fatos(bloco):
    """O que a projeção do Pod mostra: quando buscou, achou e ficou pronto, as quedas, a desistência, os quadros e o resumo que o app escreveu; None onde o registro não diz."""
    estados = _estados(bloco)
    inicio = bloco[0].segundos
    busca = next((x for x, _, depois in estados if depois == "SCANNING"), None)
    pronto = next((x for x, _, depois in estados if depois == "READY"), None)
    quedas = [x for x, antes, depois in estados if depois == "RETRY_WAIT" and antes in PRONTO]
    desistiu = next((m.group(1) for x in _do_pod(bloco) for m in [DESISTIU.match(x.texto)] if m), None)
    if desistiu is None and any(depois == "GAVE_UP" for _, _, depois in estados):
        desistiu = "motivo não registrado"
    janelas = estatisticas(bloco)
    do_app = next((m for x in reversed(_do_pod(bloco)) for m in [RESUMO_DO_POD.match(x.texto)] if m), None)
    pronto_s = None
    if do_app and do_app.group(5) is not None:
        pronto_s = int(do_app.group(5))
    elif estados:
        pronto_s = _tempo_pronto(bloco)
    return {
        "busca": busca, "pronto": pronto, "quedas": quedas, "desistiu": desistiu, "janelas": janelas, "inicio": inicio, "pronto_s": pronto_s,
        "sumiu": sum(1 for x in _do_pod(bloco) if SUMIU.match(x.texto)),
        "do_app": do_app,
        "tempo_ate_pronto": tempo.dif(pronto.segundos, busca.segundos) if busca is not None and pronto is not None else None,
        "pediu_pin": any(PIN_PEDIDO.match(x.texto) for x in _do_pod(bloco)),
    }


def _tempo_pronto(bloco):
    """Os segundos em que o estado foi `READY` (ou `STANDBY`, menos o do Pod que sumiu sem tela para mostrar, até ficar `READY` outra vez), pelas mudanças de estado; o que ainda estava pronto no
    fim conta até a última linha da projeção."""
    total, desde, sumido = 0.0, None, False
    for x in _do_pod(bloco):
        m = ESTADO.match(x.texto)
        if m is None and not SUMIU.match(x.texto) and not x.texto.startswith(TELA_ACABOU):
            continue
        sumido = m is None or sumido and m.group(2) != "READY"
        pronto = not sumido and m.group(2) in PRONTO
        if pronto and desde is None:
            desde = x.segundos
        elif not pronto and desde is not None:
            total += tempo.dif(x.segundos, desde)
            desde = None
    if desde is not None:
        total += tempo.dif(bloco[-1].segundos, desde)
    return int(total)


def quadros(fato):
    """O total de quadros de tela escritos no Pod: o último `total` da `pod-stats`, ou a soma das janelas, ou o do resumo do app; None sem nenhum dos três."""
    janelas = fato["janelas"]
    totais = [j["total"] for j in janelas if j["total"] is not None]
    if totais:
        return totais[-1]
    if janelas:
        return sum(j["quadros"] for j in janelas)
    do_app = fato["do_app"]
    if do_app and do_app.group(4) is not None:
        return int(do_app.group(4))
    return None


def _por_minuto(janelas):
    """Quadros por minuto nas janelas em que o elo estava pronto; None sem janela assim."""
    prontas = [j for j in janelas if j["link"] in PRONTO]
    segundos = sum(j["s"] for j in prontas)
    return sum(j["quadros"] for j in prontas) * 60.0 / segundos if segundos > 0 else None


def texto(bloco):
    """As linhas do resumo do Pod de uma projeção (a que desliga a escreve): o tempo até ficar pronto, as quedas, os quadros e o que o app disse no fim."""
    f = fatos(bloco)
    saida = []
    if f["busca"] is None and f["pronto"] is None:
        saida.append("Pod: o registro não traz a busca nem o estado do Pod")
    elif f["pronto"] is None:
        saida.append("Pod: nunca ficou pronto" + (f" (desistiu: {f['desistiu']})" if f["desistiu"] else ""))
    else:
        com_pin = " (com o PIN)" if f["pediu_pin"] else ""
        ate = f"{tempo.dec(f['tempo_ate_pronto'])} s desde a busca{com_pin}" if f["tempo_ate_pronto"] is not None else "o registro não traz a busca"
        saida.append(f"Pod: ficou pronto em {ate}")
    n = len(f["quedas"])
    partes = [f"{n} {'queda' if n == 1 else 'quedas'} depois de pronto"]
    if f["sumiu"]:
        partes.append(f"sumiu {f['sumiu']} {'vez' if f['sumiu'] == 1 else 'vezes'} sem tela para mostrar")
    if f["pronto_s"] is not None:
        partes.append(f"pronto por {tempo.duracao_texto(f['pronto_s'])}")
    total = quadros(f)
    if total is None:
        partes.append("sem a linha pod-stats nem o resumo com os quadros (build anterior)")
    else:
        taxa = _por_minuto(f["janelas"])
        partes.append(f"{total} quadros de tela" + (f", {tempo.dec(taxa)} por minuto pronto" if taxa is not None else ""))
        recusados = sum(j["recusados"] for j in f["janelas"])
        descartados = sum(j["descartados"] for j in f["janelas"])
        falhas = sum(j["falhas"] for j in f["janelas"])
        if recusados or descartados or falhas:
            partes.append(f"{recusados} recusados, {descartados} descartados, {falhas} escritas que falharam")
    saida.append("Pod: " + "; ".join(partes))
    if f["desistiu"] and f["pronto"] is not None:
        saida.append(f"Pod: desistiu ({f['desistiu']})")
    for comeco, fim, como in _buscas(bloco):
        espera = tempo.dif(fim.segundos, comeco.segundos)
        if como == "aberta" and espera > BUSCA_MAXIMA_S:
            saida.append(f"Pod: a projeção acabou com o Pod ainda sem ser achado, {tempo.duracao_texto(espera)} de busca (sem defeito: o Pod pode estar desligado)")
    return saida


def _manobra_pedida(janelas):
    """Se alguma `pod-stats` diz uma manobra (`maneuver=` diferente de `none`): o app pediu uma tela de rota à sessão do Pod."""
    return any(j["manobra"] != "none" for j in janelas)


def _buscas(bloco):
    """[(linha de começo, linha em que acabou, como)] de cada busca do Pod; como é `achou`, `desistiu`, `largada` (a tela acabou antes, e a busca leve tomou o lugar dela) ou `aberta` (a projeção acabou
    com a busca ainda aberta: a linha é a última do bloco)."""
    saida, aberta = [], None
    for x in _do_pod(bloco):
        m = ESTADO.match(x.texto)
        if m and m.group(2) == "SCANNING":
            aberta = [x, None, None]
            saida.append(aberta)
        elif aberta is not None and aberta[1] is None:
            if x.texto.startswith("scan: a pod was found") or (m and m.group(1) == "SCANNING" and m.group(2) == "CONNECTING"):
                aberta[1], aberta[2] = x, "achou"
            elif m and m.group(1) == "SCANNING" and m.group(2) == "GAVE_UP":
                aberta[1], aberta[2] = x, "desistiu"
            elif m and m.group(1) == "SCANNING" and m.group(2) == "STANDBY":
                aberta[1], aberta[2] = x, "largada"
            elif m and m.group(1) == "SCANNING":
                aberta[1], aberta[2] = x, "aberta"  # parada de fora (o desligar): a projeção acabou
    for busca in saida:
        if busca[1] is None:
            busca[1], busca[2] = bloco[-1], "aberta"
    return [tuple(b) for b in saida]


def problemas(bloco, inicio):
    """Os problemas conhecidos de uma projeção do Pod (os critérios no começo do módulo); [inicio] é o texto que abre cada um (`projeção de 20:04:22 (arquivo)`)."""
    f = fatos(bloco)
    saida = []
    if f["desistiu"]:
        saida.append(f"{inicio}: o Pod desistiu ({f['desistiu']}): a sessão do Pod parou de tentar e só um desligar e ligar do REau a refaz")
    horas = [x.segundos for x in f["quedas"]]
    pior = 0
    for i, a in enumerate(horas):
        pior = max(pior, sum(1 for b in horas[i:] if tempo.dif(b, a) <= JANELA_DAS_QUEDAS_S))
    if pior > QUEDAS_MAXIMAS:
        saida.append(f"{inicio}: o Pod caiu {pior} vezes em 10 min (mais de {QUEDAS_MAXIMAS})")
    total = quadros(f)
    if f["pronto"] is not None and total == 0 and _manobra_pedida(f["janelas"]):
        saida.append(f"{inicio}: o Pod ficou pronto e o app pediu uma manobra de rota (maneuver na pod-stats), mas nenhum quadro de tela foi escrito no Pod")
    for comeco, fim, como in _buscas(bloco):
        espera = tempo.dif(fim.segundos, comeco.segundos)
        if espera <= BUSCA_MAXIMA_S or como in ("aberta", "largada"):
            continue  # a busca que ficou aberta quando a projeção acabou, ou que já não tinha o que mostrar, não é defeito: o Pod pode estar desligado (a primeira vai ao resumo)
        saida.append(f"{comeco.hora}: " + (f"o Pod só foi achado {tempo.duracao_texto(espera)} depois de a busca começar" if como == "achou"
                                              else f"nenhum Pod achado em {tempo.duracao_texto(espera)} de busca (a sessão desistiu)"))
    return saida
