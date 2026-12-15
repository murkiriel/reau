"""A saída do vídeo ao painel parada (a build de 15/12/2026 em diante): o envio que travou com o compositor desenhando, lido das linhas do registro.

Em 14/12/2026 o painel ficou ~24 s com a imagem velha: o Android Auto mandava imagem e o compositor desenhava, mas a thread de saída do codificador ficou presa dentro do envio (~13 s e depois ~11 s) e o
poll do laço de vídeo ficou preso atrás dela, de modo que o resumo disse `no image=0s`. A build nova mede e escreve:
  - nas linhas `video fps` de 5 s, entre `keygap_max=` e `idrcap=`, cada campo só quando há o que dizer: `send_max=1.2ms` (o maior `rtpSocket.send` da janela), `rec_max=0.4ms` (a maior escrita da gravação do
    vídeo, só com a gravação ligada) e `out_stall=13.3s` (o maior tempo em que nada saiu do codificador ao painel enquanto o compositor desenhava e o painel estava vivo; ausente quando a saída não parou);
  - `output stalled 2.5 s: …` (aviso, uma vez por episódio, com as pilhas das threads `DashEncoderOut`, `video-loop`, `dash-compositor` e `main`), `output resumed after 14.1 s` quando a saída volta e
    `output still stalled when the stream ended, after 5.0 s` quando o fluxo acabou com ela parada;
  - no `resumo`, `no image=` agora soma esse tempo e a linha termina com `output stalled=24s` quando houve.
O leitor conta os episódios e o maior tempo parado, mostra o maior envio ao socket e a maior escrita da gravação, e AVISA (nos problemas) quando algum dos três passa de 2 s: um envio de 2 s ou mais, uma
escrita da gravação de 2 s ou mais, e a saída parada. Registro de antes dos campos não tem nada disso: nada é dito. Puro: recebe as linhas de uma projeção; não lê arquivo.
"""
import re

import tempo

LIMITE_S = 2.0  # a partir deste tempo (inclusive) o envio, a escrita da gravação ou a saída parada vira aviso
ENVIO = re.compile(r"\bsend_max=([\d.]+)ms")
GRAVACAO = re.compile(r"\brec_max=([\d.]+)ms")
PARADO = re.compile(r"\bout_stall=([\d.]+)s")
PARADA = re.compile(r"^output stalled ([\d.]+) s: ")
VOLTOU = re.compile(r"^output resumed after ([\d.]+) s")
FIM = re.compile(r"^output still stalled when the stream ended, after ([\d.]+) s")
PERDA = re.compile(r"^output stall ended by the loss of the dash, after ([\d.]+) s")
RESUMO = re.compile(r"\boutput stalled=(\d+m\d+s|\d+s)\b")


def analise(bloco):
    """None sem nenhum dos campos nem das linhas; senão {janelas, envio_ms, gravacao_ms, parada_s, episodios, voltou_s, fim_s, resumo_s, pilha}.
    `envio_ms`/`gravacao_ms`/`parada_s`: o maior valor de uma janela (None sem o campo); `episodios`: as linhas `output stalled` (cada uma é um episódio, o app escreve uma por episódio);
    `voltou_s`: o tempo de cada `output resumed`; `fim_s`: o do episódio que o fim do fluxo encontrou parado; `perda_s`: o de cada episódio fechado pela perda do painel; `fechos`: os três, na ordem do registro (um por episódio); `resumo_s`: o `output stalled=` do resumo da projeção; `pilha`: o texto das pilhas
    da primeira linha de episódio."""
    janelas = []
    episodios, voltou, fim, perda, fechos = [], [], [], [], []
    resumo = None
    for x in bloco:
        t = x.texto
        if t.startswith("video fps target="):
            envio, gravacao, parado = ENVIO.search(t), GRAVACAO.search(t), PARADO.search(t)
            if envio or gravacao or parado:
                janelas.append((x, float(envio.group(1)) if envio else 0.0, float(gravacao.group(1)) if gravacao else None, float(parado.group(1)) if parado else 0.0))
            continue
        m = PARADA.match(t)
        if m:
            episodios.append((x, float(m.group(1))))
            continue
        m = VOLTOU.match(t)
        if m:
            voltou.append(float(m.group(1)))
            fechos.append(float(m.group(1)))
            continue
        m = FIM.match(t)
        if m:
            fim.append(float(m.group(1)))
            fechos.append(float(m.group(1)))
            continue
        m = PERDA.match(t)
        if m:
            perda.append(float(m.group(1)))
            fechos.append(float(m.group(1)))
            continue
        if t.startswith("resumo "):
            m = RESUMO.search(t)
            if m:
                resumo = tempo.duracao_s(m.group(1))
    if not (janelas or episodios or fechos or resumo is not None):
        return None
    gravacoes = [g for _, _, g, _ in janelas if g is not None]
    return {"janelas": janelas, "envio_ms": max((e for _, e, _, _ in janelas), default=None), "gravacao_ms": max(gravacoes, default=None),
            "parada_s": max((p for _, _, _, p in janelas), default=None), "episodios": episodios, "voltou_s": voltou, "fim_s": fim, "perda_s": perda, "fechos": fechos, "resumo_s": resumo,
            "pilha": episodios[0][0].texto.split("; ")[-1] if episodios else None}


def texto(bloco):
    """As linhas do resumo de uma projeção: vazio sem nada a dizer (nenhum campo, nenhum episódio, e a saída nunca parou nem as medições passaram de 2 s)."""
    a = analise(bloco)
    if a is None:
        return []
    saida = []
    if a["janelas"]:
        partes = [f"maior envio ao socket {tempo.dec(a['envio_ms'])} ms"]
        partes.append(f"maior escrita da gravação {tempo.dec(a['gravacao_ms'])} ms" if a["gravacao_ms"] is not None else "sem gravação")
        partes.append(f"saída parada no máximo {tempo.dec(a['parada_s'])} s numa janela")
        saida.append(f"saída do vídeo ao painel ({len(a['janelas'])} janelas): " + ", ".join(partes))
    if a["episodios"] or a["fim_s"]:
        total = len(a["episodios"])
        quanto = a["fechos"]
        saida.append(f"saída do vídeo parada com o compositor desenhando e o painel vivo: {total} {'episódio' if total == 1 else 'episódios'}"
                     + (f", o maior {tempo.dec(max(quanto))} s" if quanto else "")
                     + (f"; {len(a['perda_s'])} {'fechado' if len(a['perda_s']) == 1 else 'fechados'} pela perda do painel" if a["perda_s"] else "")
                     + (f"; {len(a['fim_s'])} {'ainda parado' if len(a['fim_s']) == 1 else 'ainda parados'} quando o fluxo acabou" if a["fim_s"] else ""))
    return saida


def problemas(bloco, rotulo):
    """Os avisos (nos problemas): cada janela com envio ao socket ou escrita da gravação de [LIMITE_S] s ou mais, e cada episódio de saída parada; [rotulo] diz de que projeção."""
    a = analise(bloco)
    if a is None:
        return []
    saida = []
    for x, envio, gravacao, parada in a["janelas"]:
        if envio >= LIMITE_S * 1000:
            saida.append(f"{x.hora}: um envio ao socket do vídeo levou {tempo.dec(envio / 1000)} s numa janela de 5 s ({rotulo})")
        if gravacao is not None and gravacao >= LIMITE_S * 1000:
            saida.append(f"{x.hora}: uma escrita da gravação do vídeo levou {tempo.dec(gravacao / 1000)} s numa janela de 5 s ({rotulo})")
    if not (a["episodios"] or a["fim_s"]):
        # The app's own line of the episode says it better; without it (a log that lost it) the window's number is all there is.
        saida += [f"{x.hora}: a saída do vídeo ao painel ficou parada {tempo.dec(parada)} s numa janela de 5 s, com o compositor desenhando e o painel vivo ({rotulo})"
                  for x, _, _, parada in a["janelas"] if parada >= LIMITE_S]
    voltas = iter(a["fechos"])
    for x, parou in a["episodios"]:
        total = next(voltas, None)
        fim = f"; ficou parada {tempo.dec(total)} s no total" if total is not None else "; a projeção acabou sem a linha de volta"
        saida.append(f"{x.hora}: a saída do vídeo ao painel parou com o compositor desenhando e o painel vivo ({tempo.dec(parou)} s quando o app avisou{fim}) ({rotulo})")
    return saida
