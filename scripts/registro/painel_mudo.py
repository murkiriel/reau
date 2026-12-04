"""O que o app faz quando o painel cala com o Wi-Fi ainda unido (a build de 04/12/2026 em diante), lido das linhas do registro, para medir o custo nas viagens.

O app escreve (`SilenceHold`, `VideoLoop`):
  - `dash silent 2 s with the Wi-Fi joined: video paused, heartbeat kept`: o painel calou há N s e o vídeo foi segurado (o batimento continua); sem `with the Wi-Fi joined` o Wi-Fi do
    celular também tinha caído, e a conta é a da queda, não a da retenção;
  - `dash spoke again after the video was held 4 s: video resumes with a small keyframe, no reconnection`: o painel falou de novo, o vídeo recomeça sem refazer a conexão (a retomada);
  - `video held: N frames dropped, whole ones`: os quadros inteiros que a retenção descartou (somados por projeção);
  - `stream restart: the keyframes start at 40 % of the bitrate and climb`: o fluxo recomeça com quadros-chave pequenos (a rampa); `stream restart (<motivo>): keyframe requested, output
    held until it comes` é o pedido do quadro-chave de cada reinício, contado por motivo;
  - `reaction to a quiet dash: new (video held from 2 s, heartbeat kept, the session redone after 10 s of silence)` ou `… old (video not held, the session redone after 4 s of silence)`: a
    reação ao painel mudo que valia (`SilenceHold.reactionLine`), no começo de cada sessão e quando a chave muda; a `settings in use:` traz `quietReaction=true|false` (a build de depuração
    segura o vídeo; a de produção fica sempre na antiga). Sem nenhuma das duas o relatório diz que o registro não traz a reação.
Por projeção o relatório conta as retenções (e quantas com o Wi-Fi unido), as retomadas, o tempo segurado (a soma dos `held N s` das retomadas; a retenção sem retomada vai até a linha que
a encerra: a conexão refeita, o fluxo parado ou o fim da projeção) e a parte do tempo transmitindo que isso foi, e os reinícios de fluxo com a rampa. Nada de linha, nada de texto.
Puro: recebe as linhas de uma projeção (qualquer objeto com `hora`, `segundos`, `etiqueta`, `texto`); não lê arquivo.
"""
import re

import tempo

PAUSA = re.compile(r"^dash silent (\d+) s( with the Wi-Fi joined)?: video paused, heartbeat kept")
RETOMADA = re.compile(r"^dash spoke again after the video was held (\d+) s: video resumes with a small keyframe, no reconnection")
RAMPA = re.compile(r"^stream restart: the keyframes start at (\d+) % of the bitrate and climb")
DESCARTADOS = re.compile(r"^video held: (\d+) frames dropped, whole ones")
REINICIO = re.compile(r"^stream restart \(([^)]*)\): keyframe requested")
# A reação ao painel mudo que vale: a linha própria do app e, na falta dela, a chave da `settings in use:`.
REACAO = re.compile(r"^reaction to a quiet dash: (new|old)(?: \((.*)\))?")
REACAO_CHAVE = re.compile(r"\bquietReaction=(true|false)\b")
NOME_DA_REACAO = {"new": "nova", "old": "antiga"}
# O que encerra uma retenção sem retomada: a conexão refeita, o fluxo parado, a sessão que falhou ou o fim da projeção.
ENCERRA = ("video loop stop", "session fail", "RX watchdog", "projeção desligada")
STREAMING = re.compile(r"\bstreaming=(\d+m\d+s|\d+s)\b")


def _segundos_de(a, b):
    return tempo.dif(b.segundos, a.segundos)


def analise(bloco):
    """{pausas, pausas_com_wifi, retomadas, segurado_s, maior_s, sem_retomada, rampas, reinicios, reacoes, transmitindo_s}; None quando o registro não traz nenhuma das linhas."""
    pausas, retomadas, rampas, reinicios, reacoes = [], [], [], {}, []
    segurado, maior, sem_retomada, aberta = 0.0, 0.0, 0, None
    transmitindo = None
    descartados = 0
    for x in bloco:
        t = x.texto
        if aberta is not None and any(t.startswith(p) or p in t for p in ENCERRA):
            sem_retomada += 1
            duracao = _segundos_de(aberta, x)
            segurado, maior = segurado + duracao, max(maior, duracao)
            aberta = None
        m = PAUSA.match(t)
        if m:
            pausas.append((x, int(m.group(1)), bool(m.group(2))))
            aberta = x
            continue
        m = RETOMADA.match(t)
        if m:
            retomadas.append((x, int(m.group(1))))
            segurado, maior = segurado + int(m.group(1)), max(maior, float(m.group(1)))
            aberta = None
            continue
        m = RAMPA.match(t)
        if m:
            rampas.append((x, int(m.group(1))))
            continue
        m = DESCARTADOS.match(t)
        if m:
            descartados += int(m.group(1))
            continue
        m = REINICIO.match(t)
        if m:
            reinicios[m.group(1)] = reinicios.get(m.group(1), 0) + 1
            continue
        if t.startswith("resumo "):
            s = STREAMING.search(t)
            transmitindo = tempo.duracao_s(s.group(1)) if s else transmitindo
        m = REACAO.match(t)
        valor = f"{NOME_DA_REACAO[m.group(1)]}" + (f" ({m.group(2)})" if m.group(2) else "") if m else None
        if valor is None:
            c = REACAO_CHAVE.search(t) if t.startswith("settings in use:") else None
            valor = ("nova" if c.group(1) == "true" else "antiga") + " (pela chave quietReaction)" if c else None
        if valor is not None:
            # Só muda se o valor (nova ou antiga) for outro: a chave dos ajustes e a linha do app que dizem a mesma reação são uma só, e a linha do app, que diz mais, fica.
            if reacoes and reacoes[-1].split(" ")[0] == valor.split(" ")[0]:
                if "(pela chave quietReaction)" in reacoes[-1] and "(pela chave quietReaction)" not in valor:
                    reacoes[-1] = valor
            else:
                reacoes.append(valor)
    if aberta is not None:  # a retenção que a projeção deixou aberta: até a última linha
        sem_retomada += 1
        duracao = _segundos_de(aberta, bloco[-1])
        segurado, maior = segurado + duracao, max(maior, duracao)
    if not (pausas or retomadas or rampas or reinicios or reacoes):
        return None
    return {"pausas": len(pausas), "pausas_com_wifi": sum(1 for p in pausas if p[2]), "retomadas": len(retomadas), "segurado_s": segurado, "maior_s": maior,
            "sem_retomada": sem_retomada, "descartados": descartados, "rampas": [p for _, p in rampas], "reinicios": reinicios, "reacoes": reacoes, "transmitindo_s": transmitindo}


def _v(valor, casas=1):
    return tempo.dec(valor, casas)


def texto(bloco):
    """As linhas do resumo de uma projeção (vazio sem nenhuma das linhas do app): a retenção do vídeo, o tempo segurado e o custo, a rampa e a reação que valia."""
    a = analise(bloco)
    if a is None:
        return []
    saida = []
    if a["reacoes"]:
        saida.append("reação ao painel mudo que valia: " + " → ".join(a["reacoes"]) + (" (mudou durante a projeção)" if len(a["reacoes"]) > 1 else ""))
    else:
        saida.append("reação ao painel mudo: o registro não diz qual valia (linha da chave ausente)")
    if a["pausas"] or a["retomadas"]:
        parte = ""
        if a["transmitindo_s"]:
            parte = f", {_v(100.0 * a['segurado_s'] / a['transmitindo_s'], 2)} % dos {tempo.duracao_texto(a['transmitindo_s'])} transmitindo"
        quadros = f"; {a['descartados']} quadros inteiros descartados na retenção" if a["descartados"] else ""
        sem = f"; {a['sem_retomada']} sem retomada (a conexão refez, o fluxo parou ou a projeção acabou)" if a["sem_retomada"] else ""
        saida.append(f"painel mudo: {a['pausas']} {'retenção' if a['pausas'] == 1 else 'retenções'} do vídeo ({a['pausas_com_wifi']} com o Wi-Fi unido), "
                     f"{a['retomadas']} {'retomada' if a['retomadas'] == 1 else 'retomadas'} sem refazer a conexão; vídeo segurado {tempo.duracao_texto(a['segurado_s'])} no total, "
                     f"o maior {tempo.duracao_texto(a['maior_s'])}{parte}{quadros}{sem}")
    if a["rampas"] or a["reinicios"]:
        rampa = f"{len(a['rampas'])} {'rampa' if len(a['rampas']) == 1 else 'rampas'} de quadros-chave pequenos (partindo de {', '.join(str(p) + ' %' for p in sorted(set(a['rampas'])))} da taxa)" if a["rampas"] else "nenhuma rampa de quadros-chave"
        por = ", ".join(f"{m} ×{n}" for m, n in sorted(a["reinicios"].items(), key=lambda kv: (-kv[1], kv[0])))
        saida.append(f"reinícios do fluxo: {sum(a['reinicios'].values())}" + (f" ({por})" if por else "") + f"; {rampa}")
    return saida
