"""O tempo em que o painel está sem imagem DE PROPÓSITO, para os leitores do registro não o contarem como espera (0.4.1, 30/11/2026).

Dois casos, ambos escolha do piloto na moto:
- o painel no modo analógico (`dash screen: analog (no video)`, o `09 07` = 55): ele só mostra os instrumentos e não mostra vídeo; na build de depuração o app ainda para o vídeo e tira o
  foco de vídeo do Android Auto. Até a linha `dash screen: digital (video)` (que traz `after N s of analog`), a imagem não é esperada. No registro do piloto de 29/11 foram 108,5 s, que o
  `time to picture` contou como 115,1 s e o leitor como «painel sem imagem»;
- o «Sair da navegação» (`exit navigation: projection stopped`): o painel sai do mapa e mostra a tela dele. Até uma linha `rider's exit released: …` ou `projection reopened by new
  guidance`. Desde a 0.4.1 (8da3f45) a parada vale só para o enlace em que foi dita: o fim do enlace a solta. Nos registros de antes (o aviso `new link with the projection stopped by the
  rider's exit` aparece nele) a parada atravessava os enlaces e ia até o piloto abrir a navegação ou a projeção acabar: foi o que deixou o painel 17 min «sem imagem» na viagem de 29/11.

Puro: recebe as linhas de uma projeção (qualquer objeto com `hora`, `segundos` e `texto`); não lê arquivo. O relógio é o do registro (a hora do dia): ver `tempo.dif`.
"""
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import tempo  # noqa: E402

ANALOGICO = "dash screen: analog (no video)"
DIGITAL = "dash screen: digital (video)"
VIDEO_VOLTOU = "video back ("  # `[projection] video back (the dash's connection began over): …`, só da build de depuração (a etiqueta não faz parte do texto)
SAIR_PAROU = "exit navigation: projection stopped"
SAIR_SOLTO = ("rider's exit released:", "projection reopened by new guidance")
SAIR_ENLACE_PARADO = "new link with the projection stopped by the rider's exit"
# O fim do enlace com o painel: a primeira destas linhas depois de um período é onde o painel deixou de estar no modo que estava.
FIM_DO_ENLACE = ("link lost — reconnecting", "bike network lost", "session fail:", "RX watchdog:")

# Menos que isto de um período dentro de uma interrupção é a imprecisão das duas horas (a linha de uma queda vem um instante depois do último pacote), não tempo de propósito.
SOBREPOSICAO_MIN_S = 1.0
ANALOGICO_NOME = "analógico"
SAIR_NOME = "fora do mapa pelo piloto"


def _fim_do_enlace(x):
    return any(m in x.texto for m in FIM_DO_ENLACE)


def periodos(bloco):
    """Os períodos de imagem de propósito de uma projeção, pela ordem em que começam: [{tipo, inicio (a linha), fim (a linha em que acabou, ou None se foi até o fim da projeção), duracao (s),
    como (o que o acabou, em palavras)}]. `tipo` é `ANALOGICO_NOME` ou `SAIR_NOME`. Os dois podem se sobrepor (o piloto sai da navegação e o painel vai ao analógico): cada um é o seu."""
    saida = []
    ultima = bloco[-1] if bloco else None
    sair_atravessa_enlaces = any(SAIR_ENLACE_PARADO in x.texto for x in bloco)
    analogico = sair = None
    for x in bloco:
        t = x.texto
        # primeiro o que acaba o período, depois o que começa um (uma linha só faz uma coisa, mas o laço fica simples)
        if analogico is not None:
            como = None
            if DIGITAL in t:
                como = "o painel voltou ao digital"
            elif _fim_do_enlace(x):
                como = "o enlace caiu"
            elif t.startswith(VIDEO_VOLTOU):
                como = "o vídeo voltou"
            if como:
                saida.append(_periodo(ANALOGICO_NOME, analogico, x, como))
                analogico = None
        if sair is not None:
            como = None
            if any(m in t for m in SAIR_SOLTO):
                como = "o piloto abriu a navegação de novo"
            elif not sair_atravessa_enlaces and _fim_do_enlace(x):
                como = "o enlace caiu"
            if como:
                saida.append(_periodo(SAIR_NOME, sair, x, como))
                sair = None
        if ANALOGICO in t and analogico is None:
            analogico = x
        elif SAIR_PAROU in t and sair is None:
            sair = x
    if analogico is not None:
        saida.append(_periodo(ANALOGICO_NOME, analogico, None, "a projeção acabou", ultima))
    if sair is not None:
        saida.append(_periodo(SAIR_NOME, sair, None, "a projeção acabou", ultima))
    return sorted(saida, key=lambda p: bloco.index(p["inicio"]))


def _periodo(tipo, inicio, fim, como, ultima=None):
    ate = fim if fim is not None else ultima
    return {"tipo": tipo, "inicio": inicio, "fim": fim, "duracao": tempo.dif(ate.segundos, inicio.segundos), "como": como}


def sobreposicao(periodos_, de_s, ate_s, tipo=None):
    """Quantos segundos de `[de_s, ate_s]` (horas do dia em segundos) caem em períodos de propósito (do `tipo`, ou de qualquer um). Dois períodos que se sobrepõem contam uma vez só."""
    janela = tempo.dif(ate_s, de_s)
    pedacos = []
    for p in periodos_:
        if tipo is not None and p["tipo"] != tipo:
            continue
        a = tempo.assinado(p["inicio"].segundos, de_s)
        pedacos.append((max(0.0, a), min(janela, a + p["duracao"])))
    total, fim_atual = 0.0, 0.0
    for a, b in sorted(pedacos):
        if b <= a:
            continue
        a = max(a, fim_atual)
        if b > a:
            total += b - a
            fim_atual = b
    return total


def por_tipo(periodos_, de_s, ate_s):
    """{tipo: segundos} do que cada tipo cobre de `[de_s, ate_s]`, só os que cobrem alguma coisa."""
    saida = {}
    for tipo in (ANALOGICO_NOME, SAIR_NOME):
        s = sobreposicao(periodos_, de_s, ate_s, tipo)
        if s >= SOBREPOSICAO_MIN_S:
            saida[tipo] = s
    return saida


def texto_dos_tipos(por_tipo_):
    """`analógico 108,5 s e fora do mapa pelo piloto 40,0 s` (vazio sem nada)."""
    return " e ".join(f"{tipo} {tempo.segundos_texto(s)}" for tipo, s in por_tipo_.items())


def texto_do_periodo(p):
    """A linha da linha do tempo, na hora em que o período começa."""
    ate = f"até {p['fim'].hora[:8]}: {p['como']}" if p["fim"] is not None else p["como"]
    if p["tipo"] == ANALOGICO_NOME:
        return (f"painel {p['tipo']} {tempo.segundos_texto(p['duracao'])} ({ate}): sem imagem de propósito, o tempo não conta como sem imagem nem como demora "
                "para a imagem")
    return (f"{p['tipo']} {tempo.segundos_texto(p['duracao'])} ({ate}): o piloto tirou o painel do mapa, o tempo não conta como sem imagem nem como demora para a imagem")


# `time to picture: 115.1 s (request→network 6.4 s, network→auth 0.4 s, auth→first keyframe 108.4 s)`, e desde a 0.4.1 o app tira o analógico segurado e o diz no fim:
# `…; analog screen 108.4 s not counted)`.
TEMPO_ATE_A_IMAGEM = re.compile(r"^time to picture: ([\d.]+) s")
JA_DESCONTADO = re.compile(r"analog screen ([\d.]+) s not counted")


def tempo_ate_a_imagem(x, periodos_):
    """O texto do `time to picture` de uma linha, com o analógico à parte, ou None se a linha não é essa. A linha termina no primeiro quadro-chave: o tempo começou `N s` antes dela.
    Uma linha da 0.4.1 já traz o analógico fora (`analog screen N s not counted`): só o repete; uma de antes tem o analógico dentro dos N s, e sai daqui descontado. Só o analógico
    conta, não o «Sair»: o `time to picture` é de uma conexão, e o «Sair» vem depois da imagem."""
    m = TEMPO_ATE_A_IMAGEM.match(x.texto)
    if not m:
        return None
    total = float(m.group(1))
    ja = JA_DESCONTADO.search(x.texto)
    if ja:
        analogico = float(ja.group(1))
        return f"tempo até a imagem {tempo.segundos_texto(total)}, sem os {tempo.segundos_texto(analogico)} do painel analógico (o app já os tirou)" if analogico else None
    analogico = sobreposicao(periodos_, tempo.dif(x.segundos, total), x.segundos, ANALOGICO_NOME)
    if analogico < 0.5:
        return None
    return (f"tempo até a imagem {tempo.segundos_texto(max(0.0, total - analogico))} sem o analógico "
            f"(a linha do app diz {tempo.segundos_texto(total)}: {tempo.segundos_texto(analogico)} são do painel analógico, que não mostra vídeo)")
