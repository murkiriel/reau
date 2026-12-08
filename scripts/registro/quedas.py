"""O que o registro diz de cada queda da imagem do painel: quanto tempo ficou sem imagem (no total e com o painel ligado) e quanto o painel levou, depois de ligado,
para ser unido e para transmitir. Puro: recebe as linhas de uma projeção (qualquer objeto com `hora`, `segundos`, `etiqueta` e `texto`) e os grupos de queda que
`ler_registro` já separou; não lê arquivo.

O app escreve, desde 08/11/2026, uma linha quando a imagem volta (`image back: 223.4 s without it since the last dash packet before the loss; with the dash on: 86.5 s
(it came on 136.9 s into the loss)`); sem ela (registro de antes) o tempo sai calculado, da queda (o último pacote do painel, que a linha `link lost` traz) ao `→ STREAMING` seguinte, e o
tempo com o painel ligado da idade dele no primeiro pacote (`dash heartbeat age N s at the first packet`: o painel ligou N s antes). O contador dá a volta aos 256 s: numa queda mais
longa o tempo do painel é "pelo menos". O mesmo vale para o "unido X depois de ligar" (`ligado_unido`): ver `_volta_do_contador`.

Desde 30/11/2026 o tempo em que o painel está sem imagem DE PROPÓSITO (analógico; «Sair da navegação»: ver `proposito.py`) sai da conta: o `total` e o `com_painel` de cada interrupção
não o trazem, e a linha diz quanto foi (`analógico 108,5 s`, `fora do mapa pelo piloto 40,0 s`). O `bruto` é o tempo todo desde a queda: é com ele que se vê se o contador do painel deu a volta.
"""
import math
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import numeracao  # noqa: E402
import proposito  # noqa: E402
import tempo  # noqa: E402

IDADE = re.compile(r"dash heartbeat age (\d+) s at the first packet")
ULTIMO_PACOTE = re.compile(r"last dash packet ([\d.]+) s before")
IMAGEM_VOLTOU = re.compile(r"image back: ([\d.]+) s without it since the last dash packet before the loss; with the dash on: "
                           r"(?:(at least )?([\d.]+) s(?: \(it (stayed on|came on ([\d.]+) s into the loss)\))?|unknown)")
CONTADOR_VOLTA_S = 256
# A queda em que o painel já estava ligado e a imagem levou mais que isto para voltar (a partida média é de 22 s) é um problema; abaixo disso é informação.
COM_PAINEL_LONGO_S = 60.0
UNIDO = ("connected ", "using already-connected WiFi")
JANELA_IDADE_S = 30.0
# A idade do painel (o contador de 8 bits do batimento) a partir da qual uma leitura plausível pode ser o resto de uma volta: `DashReadiness.READY_COUNT` do app. Abaixo dela o próprio app
# já avisa na linha da idade que o contador pode ter dado a volta; daí para cima nada avisa, e sem prova do painel desligado antes a leitura é só um mínimo.
LEITURA_PRONTA_S = 26
# The dash in a scan (`the dash: 'RE_****30' -48 dBm 2452 MHz seen 269 s ago`: the Android saw its Wi-Fi up to then) and the scans that did not find it.
PAINEL_VISTO = re.compile(r"the dash: '[^']*' -?\d+ dBm \d+ MHz seen (\d+) s ago")
PAINEL_AUSENTE = ("the dash not among them", "→ not found")
# `(newest result N s old)` in the same line: the scan can be N s older than the line that tells of it (Android throttles the apps' scans), so the proof of «the dash was off» is from N s earlier.
RESULTADO_VELHO = re.compile(r"newest result (\d+) s old")
# The dash in the list but not taking the phone (04/12/2026, 08:57:03 of the ride of 07:29): the dash went silent with its Wi-Fi joined, the phone left it and then saw it again in the scan
# at -48 to -60 dBm, and every join ended in DISCONNECTED (`[blackbox] wifi join ended in DISCONNECTED after 6892 ms: ASSOCIATING, ASSOCIATED +3047 ms, DISCONNECTED +3845 ms`: none got to COMPLETED,
# the 4-way never passed). 30 of them in 4 min 35 s; the old text called that «o painel não voltou (moto desligada?)». A bike that is off is not in the scan: it is not what this is.
JUNCAO_RECUSADA = re.compile(r"wifi join ended in DISCONNECTED after \d+ ms")
JUNCAO_COMPLETA = re.compile(r"wifi join ended in COMPLETED after \d+ ms")
PAINEL_NA_LISTA = ("the dash showed up in the scan", "scan look: the dash is in the list", "seenInScan=true")
RECUSAS_MIN = 3  # joins that ended without COMPLETED, with the dash in the scan, to say «recusou as associações»


# The signs that the USB changed around the end of an Android Auto session (it closes its sessions on every USB change, `UsbSessionEnd` of the app). The reader takes the ones the app
# itself counts as a USB change (`SystemEvents.changesTheUsb`: the data link, `usb connected`/`usb disconnected`, and a charger plugged in as a USB one, `charger in (usb)`); the
# charger taken out (`charger out`, `charger out (usb)`) is not one of them for the app, nor is a charger of another kind (`(ac)`, `(wireless)`, `(dock)`) or an older build's that
# does not say the kind. The window is the reader's own, for a log whose build does not write the line below: seconds before and after the line that says the session ended.
SINAIS_DE_USB = ("charger in (usb)", "usb connected", "usb disconnected")
USB_ANTES_S = 5.0
USB_DEPOIS_S = 2.0
# The app's own line, when the session ended within `UsbSessionEnd.WINDOW_MS` (1 s) of a change of the USB: `the Android Auto session ended N ms after the USB changed`. A build that has
# the mechanism writes it (and, around a change, the lines of the wait: `the USB changed N ms ago: no dial ...`, `the USB has settled ...`), so for such a log it is the app's
# own word, in the app's own window, that tells a USB change: a charger line near that the app did not follow with its line was not one (the reader's window is not used).
USB_MUDOU = "after the USB changed"
USB_DO_APP = ("AaReceiver: the USB changed", "AaReceiver: the USB has settled", "AaReceiver: the USB has not stopped changing", "before the first dial after the USB end")
JANELA_DO_APP_S = 1.0
SESSAO_AA_FECHOU = "AaReceiver: session ended"
# The Android Auto session answered again (the same text as `ler_registro.NEGOCIACAO_OK`, which a test keeps equal): after it the Android Auto was back, so a later end of the image is not its drop.
NEGOCIACAO_OK = "Handshake successful"
# The first sign that the dash got video: the `→ STREAMING` or the video loop starting (what `numeracao.transmitiu` also takes, without the resumo, which speaks of the whole projection).
PRIMEIRO_VIDEO = "video loop start"
# The Android Auto asked for the projection again and the dash got its first keyframe (`[stream] focus back (Android Auto asked for the projection): the first keyframe to the dash 41 ms after it`):
# the picture of the Android Auto is back on a dash that never left (no `→ STREAMING` comes, the session of the dash did not end). Without that line (an older build) the answered handshake is the return.
FOCO_VOLTOU = "focus back (Android Auto asked for the projection)"


def troca_de_usb(bloco, linha):
    """A linha que mostra a troca de USB perto de `linha` (o fim da sessão do Android Auto); None sem nenhuma. Num registro de build que tem o mecanismo do app (alguma linha de
    `USB_DO_APP` ou `ended N ms after the USB changed` na projeção) vale só a linha do app, a de `ended N ms after the USB changed`, até `JANELA_DO_APP_S` s da linha do fim da sessão: o
    app a escreve quando o fim vem a menos de 1 s de uma troca, e sem ela o carregador perto não foi o que fechou a sessão. Sem o mecanismo (build antiga), a janela do leitor:
    `SINAIS_DE_USB` até `USB_ANTES_S` s antes ou `USB_DEPOIS_S` s depois. Só a hora do registro, nada de dado pessoal."""
    do_app = any(USB_MUDOU in y.texto or any(m in y.texto for m in USB_DO_APP) for y in bloco)
    for y in bloco:
        passou = tempo.assinado(y.segundos, linha.segundos)
        if do_app:
            if abs(passou) <= JANELA_DO_APP_S and USB_MUDOU in y.texto:
                return y
        elif -USB_ANTES_S <= passou <= USB_DEPOIS_S and (y.texto.startswith(SINAIS_DE_USB) or USB_MUDOU in y.texto):
            return y
    return None


def _com_o_painel(fim_s, perda_s, idade_s, depois_da_queda_s):
    """Quanto da queda o painel esteve ligado: (segundos, quanto depois da queda ele ligou ou None se já estava ligado). `idade_s` é a idade no primeiro pacote, lido
    em `depois_da_queda_s` depois da queda."""
    liga = depois_da_queda_s - idade_s  # o painel ligou `liga` s depois da queda (negativo: já estava ligado)
    total = tempo.dif(fim_s, perda_s)
    return (total - max(liga, 0.0), liga if liga > 0 else None)


def _volta_do_android_auto(linhas):
    """A linha em que o Android Auto, depois de cair, voltou a dar imagem ao painel que seguiu unido: o primeiro `FOCO_VOLTOU` depois do aperto de mão respondido (`NEGOCIACAO_OK`), ou o
    próprio aperto de mão se o registro não tem a linha do foco; None se o Android Auto não voltou em `linhas`."""
    conectou = next((k for k, x in enumerate(linhas) if NEGOCIACAO_OK in x.texto), None)
    if conectou is None:
        return None
    return next((x for x in linhas[conectou:] if FOCO_VOLTOU in x.texto), linhas[conectou])


def interrupcoes(bloco, grupos, periodos_=None, presos_=None):
    """Uma entrada por interrupção da imagem de uma projeção, pela ordem: a queda (`grupos`) até o próximo `→ STREAMING`, ou até o fim da projeção (a última, com a moto
    desligada). As quedas que começam antes de a imagem voltar são a mesma interrupção. A queda só do Android Auto (o painel transmitindo e unido o tempo todo) não tem `→ STREAMING`:
    acaba na volta do Android Auto (`_volta_do_android_auto`), antes da queda seguinte (`tipo` `android_auto`; os outros são `painel`). Cada uma: {queda, voltou (a linha `→ STREAMING`, a
    da volta do Android Auto ou None), tipo, total, com_painel (s ou
    None), religou (s depois da queda em que o painel ligou, ou None se ficou ligado), idade (s no primeiro pacote ou None), origem (`app` ou `calculado`), final, bruto (o total
    com o tempo de propósito dentro), proposito ({tipo: s} do que o analógico e o «Sair» cobrem da interrupção; vazio se nada), fora (s de propósito, no total)}. `periodos_`: os de
    `proposito.periodos(bloco)` (calculados aqui sem eles); `presos_`: os de `proposito.presos(bloco)`, o «Sair» preso através das reconexões (defeito da build antiga: NÃO sai da conta,
    só é dito): `preso` é quantos segundos da interrupção caem nele."""
    if periodos_ is None:
        periodos_ = proposito.periodos(bloco)
    if presos_ is None:
        presos_ = proposito.presos(bloco)
    saida, fim_anterior = [], None
    # The position of each line (by identity: two equal lines are not the same one), and where the dash first transmitted: the Android Auto's own return only counts for a dash that
    # had a picture to lose AT THE TIME of its fall (a `→ STREAMING` that comes after it, minutes later, does not make the dash joined before: 15/11/2026, 06:11, the dash only joined at 06:19).
    posicao = {id(x): k for k, x in enumerate(bloco)}
    primeiro_video = next((k for k, x in enumerate(bloco) if "→ STREAMING" in x.texto or x.texto.startswith(PRIMEIRO_VIDEO)), len(bloco))
    inicios = [posicao[id(o[0])] for o in grupos]
    for g in grupos:
        inicio = g[0]
        if fim_anterior is not None and tempo.assinado(inicio.segundos, fim_anterior) < 0:
            continue  # inside the interruption before (the Wi-Fi lost again while the image had not come back)
        # The `last dash packet N s before` is counted from the line that says it, not from the first line of the group (the watchdog's can come seconds earlier:
        # 13:02:03.759 against 13:02:06.071 made 98,3 s of what was ~96 s, 08/11/2026).
        ancora = next(((x, float(m.group(1))) for x in g for m in [ULTIMO_PACOTE.search(x.texto)] if m), None)
        perda = tempo.dif(ancora[0].segundos, ancora[1]) if ancora else inicio.segundos
        ultima = posicao[id(g[-1])]
        depois = bloco[ultima + 1:]
        voltou = next((x for x in depois if "→ STREAMING" in x.texto), None)
        fechos = [x for x in g if SESSAO_AA_FECHOU in x.texto]
        # A fall of the Android Auto ALONE (the group is only the end of its session) on a dash that was transmitting: the dash did not leave, so no `→ STREAMING` comes for it, and the
        # next one of the log (the return of a LATER fall of the dash, hours on, 05/12/2026) is not its end. Its image is back when the Android Auto is (`_volta_do_android_auto`), looked for only
        # up to the next fall: and a `→ STREAMING` that comes first (the dash did restart) is still the end, as before.
        tipo = "painel"
        if fechos and len(fechos) == len(g) and primeiro_video < posicao[id(inicio)]:
            corte = min((k for k in inicios if k > ultima), default=len(bloco))
            volta_aa = _volta_do_android_auto(bloco[ultima + 1:corte])
            if volta_aa is not None and (voltou is None or posicao[id(volta_aa)] < posicao[id(voltou)]):
                voltou, tipo = volta_aa, "android_auto"
        fim = voltou if voltou is not None else bloco[-1]
        fim_anterior = fim.segundos
        entre = depois[:depois.index(voltou)] if voltou is not None else depois
        idade = next(((int(m.group(1)), x) for x in reversed(entre) for m in [IDADE.search(x.texto)] if m), None)
        unido = next((x for x in entre if x.etiqueta == "wifi" and x.texto.startswith(UNIDO)), None)
        item = {"queda": inicio, "voltou": voltou, "final": voltou is None, "total": tempo.dif(fim.segundos, perda), "com_painel": None, "religou": None,
                "idade": None, "origem": "calculado", "perda": perda, "unido": unido, "minimo": False, "tipo": tipo}
        # A queda do Android Auto sem painel: a projeção que nunca transmitiu não tinha imagem para perder, e o painel não é o assunto; a sessão do Android Auto que fecha com a troca de
        # USB é dita pelo que é (a mesma, com o painel transmitindo, não é «o painel não voltou»). `transmitia` é a mesma conta do alarme do classificador (`numeracao.transmitiu`: o
        # resumo, ou o `→ STREAMING`/as linhas do vídeo): só pesa na última interrupção, e nela nada transmitiu depois da queda. `so_fim_da_sessao`: o grupo é só o fim da sessão do Android
        # Auto (nenhuma linha de Wi-Fi da moto nem de painel calado junto). `so_android_auto`: além disso nada veio depois dentro da interrupção, nem outra queda (do Wi-Fi da moto ou do painel calado: outro fim de sessão do Android Auto não conta) nem o Android Auto de volta
        # (`Handshake successful`), senão o fim da imagem pode ser de outra coisa (a moto desligada depois) e o texto antigo vale. Sem painel ter transmitido, só a outra queda impede o texto
        # «não há imagem perdida» (o Android Auto de volta não muda que o painel nunca recebeu vídeo).
        ids_de_outras_quedas = {id(x) for outro in grupos if outro is not g for x in outro if SESSAO_AA_FECHOU not in x.texto}
        outra_queda_depois = any(id(x) in ids_de_outras_quedas for x in entre)
        android_auto_voltou = any(NEGOCIACAO_OK in x.texto for x in entre)
        item["transmitia"] = numeracao.transmitiu(bloco)
        item["so_fim_da_sessao"] = bool(fechos) and len(fechos) == len(g) and not outra_queda_depois
        item["so_android_auto"] = item["so_fim_da_sessao"] and not android_auto_voltou and tipo == "painel"
        # The dash that stays in the scan and refuses every join: only in the last interruption (the image never came back) and only with no join that completed after the drop.
        item["recusas"] = sum(1 for x in depois if JUNCAO_RECUSADA.search(x.texto))
        item["recusada"] = (voltou is None and item["recusas"] >= RECUSAS_MIN and not any(JUNCAO_COMPLETA.search(x.texto) for x in depois)
                            and any(p in x.texto for x in depois for p in PAINEL_NA_LISTA))
        item["usb"] = next((u for x in fechos for u in [troca_de_usb(bloco, x)] if u is not None), None)
        if idade is not None:
            n, linha_idade = idade
            item["idade"] = n
            item["com_painel"], item["religou"] = _com_o_painel(fim.segundos, perda, n, tempo.dif(linha_idade.segundos, perda))
        if voltou is not None and tipo == "painel":
            do_app = next((m for x in depois[depois.index(voltou):depois.index(voltou) + 6] for m in [IMAGEM_VOLTOU.search(x.texto)] if m), None)
            if do_app:
                item["total"], item["origem"] = float(do_app.group(1)), "app"
                if do_app.group(3):
                    item["com_painel"] = float(do_app.group(3))
                    item["minimo"] = bool(do_app.group(2))  # `at least N s`: the counter wrapped, the app says so and the figure is a lower bound
                    item["religou"] = float(do_app.group(5)) if do_app.group(5) else None
        item["bruto"] = item["total"]
        item["proposito"] = proposito.por_tipo(periodos_, perda, fim.segundos)
        item["fora"] = 0.0
        preso = proposito.sobreposicao(presos_, perda, fim.segundos)
        item["preso"] = preso if preso >= proposito.SOBREPOSICAO_MIN_S else 0.0
        if item["proposito"]:  # (only the types that cover at least `SOBREPOSICAO_MIN_S`: a stray fraction of a second is the two clocks, not on purpose)
            do_tipo = [p for p in periodos_ if p["tipo"] in item["proposito"]]
            item["fora"] = min(item["bruto"], proposito.sobreposicao(do_tipo, perda, fim.segundos))
            item["total"] = item["bruto"] - item["fora"]
            if item["com_painel"] is not None:
                item["com_painel"] = max(0.0, item["com_painel"] - item["fora"])
        saida.append(item)
    return saida


def texto_da_interrupcao(i):
    """A linha do tempo de uma interrupção: `sem imagem 223,4 s desde a queda das 17:44:06 … (86,5 s com o painel ligado: o painel religou 136,9 s depois da queda)`."""
    hora = i["queda"].hora[:8]
    de_proposito = proposito.texto_dos_tipos(i["proposito"])
    preso = f"; {proposito.SAIR_PRESO_NOME} {tempo.segundos_texto(i['preso'])}, que continuam contando como sem imagem" if i["preso"] else ""
    if i["final"]:
        fora = f"; fora da conta, de propósito: {de_proposito}, de {tempo.segundos_texto(i['bruto'])} desde a queda" if de_proposito else ""
        usb = " por troca de USB (o Android Auto fecha a sessão a cada troca de USB)" if i["usb"] is not None else ""
        if not i["transmitia"] and i["so_fim_da_sessao"]:
            return (f"o Android Auto caiu às {hora}{usb} e a projeção seguiu até o fim ({tempo.segundos_texto(i['total'])}) sem transmitir ao painel: não há imagem perdida, "
                    f"o painel não entra nesta queda (a última interrupção, que o resumo não conta{fora}{preso})")
        if not i["transmitia"]:
            # A projeção que nunca transmitiu nunca diz «o painel não voltou»: não havia imagem para voltar (a queda é do Wi-Fi da moto, ou do Android Auto com outra coisa junto).
            no_wifi = f"; o painel voltou ao Wi-Fi às {i['unido'].hora[:8]}" if i["unido"] is not None else ""
            return (f"a queda das {hora} até o fim da projeção ({tempo.segundos_texto(i['total'])}): a projeção não chegou a transmitir ao painel, então não há imagem perdida{no_wifi} "
                    f"(a última interrupção, que o resumo não conta{fora}{preso})")
        if i["so_android_auto"]:
            return (f"sem imagem desde a queda do Android Auto das {hora}{usb} até o fim da projeção ({tempo.segundos_texto(i['total'])}): a sessão do Android Auto não voltou, "
                    f"o fim da imagem não é do painel (a última interrupção, que o resumo não conta{fora}{preso})")
        if i["unido"] is not None:
            return (f"sem imagem desde a queda das {hora} até o fim da projeção ({tempo.segundos_texto(i['total'])}): o painel voltou ao Wi-Fi às {i['unido'].hora[:8]} mas a imagem não voltou "
                    f"(a última interrupção, que o resumo não conta{fora}{preso})")
        if i["recusada"]:
            return (f"sem imagem desde a queda das {hora} até o fim da projeção ({tempo.segundos_texto(i['total'])}): painel travado (recusou as associações): ele estava na varredura e "
                    f"{i['recusas']} associações terminaram sem chegar a COMPLETED, não é a moto desligada (a última interrupção, que o resumo não conta{fora}{preso})")
        return (f"sem imagem desde a queda das {hora} até o fim da projeção ({tempo.segundos_texto(i['total'])}): o painel não voltou (moto desligada?) "
                f"(a última interrupção, que o resumo não conta{fora}{preso})")
    if i["tipo"] == "android_auto":
        # The Android Auto alone fell and came back; the dash was joined and receiving all the while (nothing else fell between), with the last picture repeated until the new one.
        usb = " por troca de USB" if i["usb"] is not None else ""
        propositais = f"; {de_proposito} de propósito, que não entra na conta" if de_proposito else ""
        return (f"sem imagem {tempo.segundos_texto(i['total'])} desde a queda do Android Auto das {hora}{usb} (o painel seguiu unido, só a sessão do Android Auto caiu e voltou: "
                f"{i['voltou'].hora[:8]}, a imagem fica repetida até lá{propositais}) [calculado do registro]")
    longa = i["bruto"] >= CONTADOR_VOLTA_S
    if i["com_painel"] is None:
        painel = "tempo com o painel ligado: não sai (sem a idade do painel no primeiro pacote)"
    elif i["religou"] is None:
        pelo_menos = "pelo menos " if i["minimo"] else ""
        painel = f"{pelo_menos}{tempo.segundos_texto(i['com_painel'])} com o painel ligado: o painel ficou ligado, só o Wi-Fi caiu e voltou"
    else:
        pelo_menos = "pelo menos " if (longa and i["origem"] == "calculado") or i["minimo"] else ""
        painel = f"{pelo_menos}{tempo.segundos_texto(i['com_painel'])} com o painel ligado: o painel religou {tempo.segundos_texto(i['religou'])} depois da queda"
        if i["idade"] is not None:
            painel += f" (idade {i['idade']} s no primeiro pacote)"
    origem = "linha do app" if i["origem"] == "app" else "calculado do registro"
    if de_proposito:
        # The time without the picture on purpose is told apart, and is not in the figure of `sem imagem`.
        painel += f"; fora da conta, de propósito: {de_proposito}, de {tempo.segundos_texto(i['bruto'])} desde a queda"
    painel += preso
    return f"sem imagem {tempo.segundos_texto(i['total'])} desde a queda das {hora} ({painel}) [{origem}]"


def problemas_das_interrupcoes(interrupcoes_):
    """Uma interrupção com o painel ligado por `COM_PAINEL_LONGO_S` s ou mais é lenta demais (a partida de 07/11 levou 11,7 a 27,9 s do painel ligado ao unido, 22 s até transmitir)."""
    saida = []
    for i in interrupcoes_:
        if not i["final"] and i["com_painel"] is not None and i["com_painel"] >= COM_PAINEL_LONGO_S:
            saida.append(f"{i['voltou'].hora}: o painel ficou {tempo.segundos_texto(i['com_painel'])} ligado e sem imagem depois da queda das {i['queda'].hora[:8]} "
                         f"(a partida leva ~22 s): {texto_da_interrupcao(i)}")
    return saida


RESPOSTA_AO_PEDIDO = re.compile(r"(?<!not )the answer to REau's request #(\d+)")
UNIDO_PELO_CELULAR = "joined by the phone itself"


def _quem_uniu(texto):
    """O que dizer de uma união que o app não viu na varredura: de quem foi, pelo que a linha `connected` diz (`the answer to REau's request #4`: foi o pedido do REau, o painel
    só não estava na última varredura do app; `joined by the phone itself`: o celular o uniu sozinho; nada disso, uma build que não dizia: o texto de antes)."""
    if UNIDO_PELO_CELULAR in texto:  # first: that line also says `not the answer to REau's request #N`
        return "o app não viu o painel na varredura antes de ele ser unido (o celular o uniu sozinho, por sugestão ou rede salva)"
    pedido = RESPOSTA_AO_PEDIDO.search(texto)
    if pedido:
        return (f"o app não viu o painel na última varredura antes de ele ser unido, mas a união foi a resposta ao pedido #{pedido.group(1)} do REau "
                "(não foi o Android sozinho)")
    # Only a line that says it is "the phone itself": this one says nothing of who asked, so it does not say "alone" (it may well have been REau's own request).
    return "o app não viu o painel na varredura antes de ele ser unido (a linha `connected` não diz de quem foi a união: pode ter sido o pedido do REau ou o celular sozinho)"


def _volta_do_contador(janela, linha_idade, n):
    """Se a idade `n` do primeiro pacote pode ter dado a volta aos 256 s: `("certa", segundos_visto)` se o painel foi visto ligado (`seen N s ago` da varredura) há mais tempo
    que a idade diz, e então a idade vale só como resto; `("exata", None)` se o último sinal do painel ausente (varredura sem ele) é de 256 s ou menos antes do pacote (o painel
    ligou depois dele), contando a idade da varredura (`newest result N s old`: a prova é de N s antes da linha, então a distância da linha ao pacote mais N tem de caber nos 256 s;
    `→ not found` não traz idade e vale pela hora da linha); `("possivel", None)` se o registro não diz nem uma coisa nem outra. `janela`: as linhas desde a união anterior até a da idade; o painel visto antes do
    último sinal de ausente é de outra vez que ele ligou."""
    ausente = max((k for k, y in enumerate(janela) if any(a in y.texto for a in PAINEL_AUSENTE)), default=-1)
    vistos = [tempo.assinado(linha_idade.segundos, y.segundos) + int(m.group(1)) for y in janela[ausente + 1:] for m in [PAINEL_VISTO.search(y.texto)] if m]
    if vistos and max(vistos) > n + 1:  # +1: the age and the `seen N s ago` are whole seconds
        return "certa", max(vistos)
    if ausente >= 0:
        velho = RESULTADO_VELHO.search(janela[ausente].texto)
        if tempo.assinado(linha_idade.segundos, janela[ausente].segundos) + (int(velho.group(1)) if velho else 0) <= CONTADOR_VOLTA_S:
            return "exata", None
    return "possivel", None


def ligado_unido(bloco, interrupcoes_):
    """{id da linha `connected`: texto} de `painel ligado → unido`, pela idade do painel no primeiro pacote: quanto o painel levou, desde que ligou, para ser unido e para transmitir;
    e de que partida ou queda é: a partida, o painel que religou (a idade zera) ou o Wi-Fi que caiu e voltou com o painel ligado. Só os `connected` com a idade lida até
    `JANELA_IDADE_S` s depois."""
    saida, anterior = {}, bloco[0]
    for k, x in enumerate(bloco):
        if x.etiqueta != "wifi" or not x.texto.startswith(UNIDO):
            continue
        achada = next(((int(m.group(1)), y) for y in bloco[k + 1:k + 400] for m in [IDADE.search(y.texto)]
                       if m and 0 <= tempo.assinado(y.segundos, x.segundos) <= JANELA_IDADE_S), None)
        if achada is None:
            anterior = x
            continue
        n, linha_idade = achada
        liga_antes = n - tempo.assinado(linha_idade.segundos, x.segundos)  # o painel ligou `liga_antes` s antes do `connected`
        streaming = next((y for y in bloco[k + 1:] if "→ STREAMING" in y.texto), None)
        queda = next((i for i in interrupcoes_ if i["voltou"] is not None and i["tipo"] == "painel" and tempo.assinado(x.segundos, i["perda"]) >= 0
                      and tempo.assinado(i["voltou"].segundos, x.segundos) >= 0), None)
        religou_depois = False
        if queda is None:
            contexto = "partida"
        else:
            depois_da_queda = tempo.dif(x.segundos, queda["perda"]) - liga_antes
            religou_depois = depois_da_queda > 0
            contexto = (f"o painel religou {tempo.segundos_texto(depois_da_queda)} depois da queda das {queda['queda'].hora[:8]}" if religou_depois
                        else f"o painel ficou ligado: o Wi-Fi caiu às {queda['queda'].hora[:8]} e voltou")
            if tempo.dif(x.segundos, queda["perda"]) >= CONTADOR_VOLTA_S:
                contexto += " (queda de 256 s ou mais: o contador dá a volta, a idade é um mínimo)"
        # The age wraps at 256 s: the sentence says so unless the log shows the dash came on less than 256 s before (a queda it came on after, shorter than that, or a scan without it).
        pelo_menos, nota = "", ""
        if not religou_depois:  # (a dash that came on after a fall has the age right if the fall was shorter than 256 s, and says so in its brackets if not)
            volta, visto_s = _volta_do_contador(bloco[bloco.index(anterior):bloco.index(linha_idade) + 1], linha_idade, n)
            if volta == "certa":
                # The age is the remainder: the least time that fits it and the sighting (`visto_s` s before the first packet) is `liga_antes` plus whole turns of the counter.
                liga_antes += CONTADOR_VOLTA_S * math.ceil((visto_s - n) / CONTADOR_VOLTA_S)
                pelo_menos = "pelo menos "
                nota = f"; o painel foi visto ligado {tempo.segundos_texto(visto_s)} antes do pacote e o contador dá a volta aos 256 s"
            elif volta == "possivel":
                nota = "; módulo 256 s, sem prova do painel desligado antes"
                if n >= LEITURA_PRONTA_S:
                    pelo_menos = "pelo menos "
                    nota += ": a leitura é um mínimo"
        partes = [f"unido {pelo_menos}{tempo.segundos_texto(liga_antes)} depois de ligar (idade {n} s no primeiro pacote{nota})"]
        if streaming is not None:
            partes.append(f"transmitindo {pelo_menos}{tempo.segundos_texto(liga_antes + tempo.dif(streaming.segundos, x.segundos))} depois de ligar")
        viu = any(y.etiqueta == "wifi" and ("the dash: '" in y.texto or "showed up in the scan" in y.texto)
                  for y in bloco[bloco.index(anterior):k])
        if not viu:
            partes.append(_quem_uniu(x.texto))
        saida[id(x)] = f"painel ligado → unido: {'; '.join(partes)} [{contexto}]"
        anterior = x
    return saida
