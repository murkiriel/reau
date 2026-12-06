"""O vídeo do painel por dentro, as linhas novas da build de teste da 0.4.1 (02/12/2026): a numeração dos quadros (`frame_num`), as chaves do codificador, o «Recuperar imagem do painel»
e a chave de teste do vídeo leve. Serve ao caso da imagem congelada com o codificador MediaTek do celular (02/12/2026): o leitor não sabe QUANDO a imagem congelou, mas mostra o que há de errado na
numeração do fluxo e o que aconteceu em volta de cada buraco.

As linhas que o app escreve (o texto final manda; o código é `FrameNumWatch.kt`, `EncoderKeys.kt`, `PanelRecovery.kt`):

- `sps: log2_max_frame_num=16 poc_type=2 num_ref_frames=1 gaps_allowed=1` (o SPS do fluxo, na primeira vez e quando muda);
- `frame_num gap: 41 -> 44 (2 missing) in a P frame, 12.3 s into the stream, gaps_allowed=1`, às vezes com `(+N more gaps not written)` no fim (os buracos que o app só contou desde a linha
  anterior; ele escreve no máximo uma linha a cada 5 s), e `frame_num repeated/backwards: 41 -> 41 in a P frame, ...` (o número repetido ou para trás: não é quadro pulado);
- `frame_num gaps=K` (e ` repeated/backwards=B` quando há) no fim das linhas `video shape:` e `video loop stop (...)`: o total do fluxo até ali, que o app conta mesmo sem escrever a linha;
- `encoder keys: c2.mtk.avc.encoder: vendor parameters: 3 of 41 match [a, b, c]; qp-bounds=yes, intra-refresh=no` (as chaves do fabricante que mexem na taxa e na qualidade; também
  `vendor parameters: not available below API 31` e `vendor parameters: could not be read`);
- `[recover] picture recovery at 21:24:41: video before: ...; steps: video held, 06 05=AA sent, 05 56=AA sent, wait 2000 ms, ...` (o uso do botão e os passos; `not run, the dash is not
  receiving`; `the rider's exit held the projection; released, ...`) e `picture recovery of 21:24:41: result=returned|not returned|no answer (por quê)` (a resposta do piloto);
- a chave de teste «vídeo leve 200/100 kbps»: `light video 200/100 kbps (debug switch)` nas linhas `encoder:` e `video loop start`, e `lightVideo=true|false` na `settings in use`, mais a linha
  `encoder rate asked again after start: 200 kbps (light video 200/100 kbps (debug switch))` logo depois do start do codec. Formato CONFERIDO com o código (`LightVideo.TEXT`,
  `LightVideo.suffix`, `LightVideo.reaskLine`, `SettingsInUse`); o leitor continua tolerante (`light video` com os números em qualquer ponto das linhas `encoder:` e `video loop start`,
  e qualquer chave da `settings in use` cujo nome tenha «light» e «video», com true/false, on/off ou sim/não);
- o `encoder in use:` já existente (o codificador que abriu), mostrado na mesma seção.

A correlação: para cada linha de buraco, os eventos de até `JANELA_S` (30) s antes e depois: a mudança da tela do Android Auto (`aa-screen:`, sem as confirmações pela imagem), o `nav profile:`,
a reconexão (`→ STREAMING`), a queda (`RX watchdog`, `link lost`, `bike network lost`) e o uso do Recuperar. Só mostra a vizinhança; não diz que um causou o outro.

Registro de build anterior (nenhuma dessas linhas) que transmitiu: «sem dados (build anterior)», sem erro; projeção que nunca transmitiu (`streaming=0s frames=0` no resumo): «sem vídeo nesta projeção (não transmitiu)». Puro: recebe as linhas de uma projeção (qualquer objeto com `hora`, `segundos`, `etiqueta`,
`texto`); não lê arquivo.
"""
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import codificador  # noqa: E402
import tempo  # noqa: E402

JANELA_S = 30
EVENTOS_POR_BURACO = 10
LISTA_MAX = 40  # buracos listados por projeção; o resto é contado
SEM_DADOS = "sem dados (build anterior)"
# A projeção que nunca transmitiu (sem painel, a moto desligada: `resumo ... streaming=0s frames=0`) não tem vídeo a descrever: dizer «build anterior» dela seria falso (03/12/2026, a build nova).
NAO_TRANSMITIU = "sem vídeo nesta projeção (não transmitiu)"
RESUMO = re.compile(r"^resumo duration=\S+ streaming=(\S+) .*?\bframes=(\d+)")
LINHAS_DE_VIDEO = ("video loop start", "video shape:", "sps:", "encoder:", "frame_num ")

SPS = re.compile(r"^sps: log2_max_frame_num=(\d+) poc_type=(\d+) num_ref_frames=(\d+) gaps_allowed=([01])\b")
BURACO = re.compile(
    r"^frame_num (?:gap: (\d+) -> (\d+) \((\d+) missing\)|repeated/backwards: (\d+) -> (\d+)) in (?:an? )?(\w+) frame, ([\d.]+) s into the stream, gaps_allowed=([01])"
    r"(?: \(\+(\d+) more gaps? not written\))?"
)
TOTAL = re.compile(r"\bframe_num gaps=(\d+)(?: repeated/backwards=(\d+))?")
CHAVES = re.compile(r"^encoder keys: ([^:]+): vendor parameters: (.*)$")
CHAVES_BATEM = re.compile(r"^(\d+) of (\d+) match \[(.*)\]$")
USO_DO_RECUPERAR = re.compile(r"^picture recovery at (\d\d:\d\d:\d\d): (.*)$")
RESULTADO_DO_RECUPERAR = re.compile(r"^picture recovery of (\d\d:\d\d:\d\d): result=(returned|not returned|no answer)(?: \((.*)\))?$")
# A chave de teste do vídeo leve: o formato combinado, `light video 200/100 kbps (debug switch)`; tolerante a pequenas variações.
VIDEO_LEVE = re.compile(r"light[ _-]?video\D{0,12}?(\d+)\s*/\s*(\d+)\s*(?:kbps)?", re.IGNORECASE)
CHAVE_LEVE_NA_CONFIGURACAO = re.compile(r"\b(\w*(?:light\w*video|video\w*light)\w*)=(\S+)", re.IGNORECASE)
LIGADO = {"true", "on", "yes", "sim", "1", "enabled"}
DESLIGADO = {"false", "off", "no", "não", "nao", "0", "disabled", "none"}
KBPS = re.compile(r"\bkbps=(\d+)\b")

TELA_AA = re.compile(r"^aa-screen: (nav|menu|apps)\b")
TELA_NOME = {"nav": "mapa", "menu": "menu", "apps": "apps"}
QUEDAS = ("RX watchdog", "link lost — reconnecting", "bike network lost")

CODIFICADOR_NOME = {"PHONE": "PHONE (o do celular)", "SOFTWARE": "SOFTWARE (o de software do Android)"}

PASSOS = (
    (re.compile(r"^video held$"), "vídeo parado"),
    (re.compile(r"^(\d\d \d\d=\w\w) sent$"), r"\1 enviado"),
    (re.compile(r"^(\d\d \d\d=\w\w) NOT SENT$"), r"\1 NÃO ENVIADO"),
    (re.compile(r"^wait (\d+) ms$"), r"espera \1 ms"),
    (re.compile(r"^exit held: dash left alone$"), "o Sair do piloto segurava a projeção: painel deixado em paz"),
    (re.compile(r"^route card sent$"), "cartão de rota enviado"),
    (re.compile(r"^route card NOT SENT$"), "cartão de rota NÃO ENVIADO"),
    (re.compile(r"^no navigation: no (\d\d \d\d=\w\w)$"), r"sem navegação: sem \1"),
    (re.compile(r"^no route card$"), "sem cartão de rota"),
    (re.compile(r"^video restarted .*$"), "vídeo recomeçado (SPS, PPS e quadro-chave primeiro)"),
    (re.compile(r"^video resumed as the exit allows$"), "vídeo retomado como o Sair permitir"),
)
PORQUE = {
    "answered": "o piloto respondeu",
    "pressed again within 60 s": "apertou de novo em até 60 s",
    "never answered": "nunca respondeu",
    "the projection ended": "a projeção acabou antes da resposta",
}
RESPOSTA = {"returned": "a imagem VOLTOU", "not returned": "a imagem NÃO voltou", "no answer": "sem resposta do piloto"}


def _dec(valor, casas=1):
    return tempo.dec(float(valor), casas)


def _separa_passos(texto):
    """Os passos de `steps: a, b (c, d), e` separados pelas vírgulas de fora dos parênteses."""
    passos, atual, fundo = [], "", 0
    for c in texto:
        if c == "(":
            fundo += 1
        elif c == ")":
            fundo = max(0, fundo - 1)
        if c == "," and fundo == 0:
            passos.append(atual.strip())
            atual = ""
        else:
            atual += c
    if atual.strip():
        passos.append(atual.strip())
    return passos


def _passo_em_portugues(passo):
    for regra, troca in PASSOS:
        if regra.match(passo):
            return regra.sub(troca, passo)
    return passo


def _uso(x, m):
    """Um uso do Recuperar: {linha, hora, relogio, tipo, passos, estado, resultado, porque}. `tipo`: `sequencia` (os passos), `sair` (liberou o Sair do piloto), `nao_rodou` (o painel não recebia)."""
    corpo = m.group(2)
    uso = {"linha": x, "hora": x.hora, "relogio": m.group(1), "passos": [], "estado": "", "tipo": "sequencia", "resultado": None, "porque": "", "interrompido": False}
    if corpo.startswith("not run"):
        uso["tipo"] = "nao_rodou"
        uso["passos"] = [corpo]
        return uso
    if corpo.startswith("the rider's exit held the projection"):
        uso["tipo"] = "sair"
        return uso
    estado, _, passos = corpo.partition("; steps: ")
    uso["estado"] = estado.removeprefix("video before: ")
    uso["interrompido"] = "INTERRUPTED" in passos
    uso["passos"] = _separa_passos(passos.split("; INTERRUPTED")[0])
    return uso


def _leve_nas_linhas(bloco):
    """(ligada?, (alto, baixo) em kbps): `light video 200/100 kbps` numa linha `encoder:` ou `video loop start` da projeção. None sem nenhuma."""
    for x in bloco:
        if x.texto.startswith(("encoder:", "video loop start")):
            m = VIDEO_LEVE.search(x.texto)
            if m:
                return int(m.group(1)), int(m.group(2))
    return None


def leve_da_configuracao(texto):
    """`ligada`, `desligada` ou None: o que a linha `settings in use:` diz da chave do vídeo leve (qualquer chave com «light» e «video» no nome; valor true/false, on/off, sim/não).
    None sem a chave (build anterior à chave) ou com um valor que o leitor não entende."""
    if not texto:
        return None
    for m in CHAVE_LEVE_NA_CONFIGURACAO.finditer(texto):
        valor = m.group(2).strip().lower().rstrip(",;")
        if valor in LIGADO:
            return "ligada"
        if valor in DESLIGADO:
            return "desligada"
    return None


def _totais(bloco):
    """(buracos, repetidos/para trás) somados dos fluxos da projeção, ou None sem nenhum `frame_num gaps=`. Cada fluxo (um `video loop start` ao `video loop stop`) tem o seu contador, que só
    cresce: vale o último valor dele (o do `video loop stop`, ou o do último `video shape:` quando o fluxo não chegou ao stop); um valor que diminui é outro fluxo."""
    soma_g = soma_r = 0
    atual = None
    achou = False
    for x in bloco:
        t = x.texto
        if t.startswith("video loop start") and atual:
            soma_g, soma_r, atual = soma_g + atual[0], soma_r + atual[1], None
        if not t.startswith(("video shape:", "video loop stop")):
            continue
        m = TOTAL.search(t)
        if m:
            achou = True
            g, r = int(m.group(1)), int(m.group(2) or 0)
            if atual and (g < atual[0] or r < atual[1]):
                soma_g, soma_r = soma_g + atual[0], soma_r + atual[1]
            atual = (g, r)
        if t.startswith("video loop stop") and atual:
            soma_g, soma_r, atual = soma_g + atual[0], soma_r + atual[1], None
    if atual:
        soma_g, soma_r = soma_g + atual[0], soma_r + atual[1]
    return (soma_g, soma_r) if achou else None


def _buracos(bloco):
    """As linhas de buraco, pela ordem: [{linha, hora, de, para, faltando, repetido, tipo, no_fluxo_s, permite, nao_escritos}]. `faltando` é None no número repetido ou para trás."""
    saida = []
    for x in bloco:
        m = BURACO.match(x.texto)
        if not m:
            continue
        repetido = m.group(1) is None
        g = m.groups()
        saida.append({
            "linha": x, "hora": x.hora, "repetido": repetido,
            "de": int(g[3] if repetido else g[0]), "para": int(g[4] if repetido else g[1]), "faltando": None if repetido else int(g[2]),
            "tipo": g[5], "no_fluxo_s": float(g[6]), "permite": g[7] == "1", "nao_escritos": int(g[8] or 0),
        })
    return saida


def _spss(bloco):
    """Os SPS diferentes da projeção, na ordem em que apareceram: [{linha, log2, poc, refs, permite}]."""
    saida = []
    for x in bloco:
        m = SPS.match(x.texto)
        if m:
            sps = {"linha": x, "log2": int(m.group(1)), "poc": int(m.group(2)), "refs": int(m.group(3)), "permite": m.group(4) == "1"}
            if not saida or {k: v for k, v in sps.items() if k != "linha"} != {k: v for k, v in saida[-1].items() if k != "linha"}:
                saida.append(sps)
    return saida


def _chaves(bloco):
    """As linhas `encoder keys:` da projeção: [{linha, codec, texto, batem, de, nomes, recursos}]; `batem` é None quando a linha diz que não deu para ler."""
    saida = []
    for x in bloco:
        m = CHAVES.match(x.texto)
        if not m:
            continue
        vendor, _, recursos = m.group(2).rpartition("; ")
        b = CHAVES_BATEM.match(vendor)
        saida.append({
            "linha": x, "codec": m.group(1), "vendor": vendor, "recursos": recursos,
            "batem": int(b.group(1)) if b else None, "de": int(b.group(2)) if b else None,
            "nomes": [n.strip() for n in b.group(3).split(",") if n.strip()] if b else [],
        })
    return saida


def _usos_do_recuperar(bloco):
    """Os usos do Recuperar, com o resultado de cada um (a linha `picture recovery of HH:MM:SS: result=` do mesmo relógio, a primeira ainda sem resposta)."""
    usos = []
    for x in bloco:
        if x.etiqueta != "recover":
            continue
        m = USO_DO_RECUPERAR.match(x.texto)
        if m:
            usos.append(_uso(x, m))
            continue
        r = RESULTADO_DO_RECUPERAR.match(x.texto)
        if r:
            alvo = next((u for u in usos if u["relogio"] == r.group(1) and u["resultado"] is None), None)
            if alvo is not None:
                alvo["resultado"], alvo["porque"] = r.group(2), r.group(3) or ""
    return usos


def _codificador_em_uso(bloco):
    for x in bloco:
        if x.etiqueta == codificador.ETIQUETA and codificador.EM_USO.match(x.texto):
            return codificador.eventos(x.texto)[0]
    return None


def kbps_medio(bloco):
    """A média do `kbps=` das linhas `video fps target=` (as janelas de 5 s) da projeção; None sem nenhuma."""
    valores = [int(m.group(1)) for x in bloco if x.etiqueta == "stream" and x.texto.startswith("video fps target=") for m in [KBPS.search(x.texto)] if m]
    return sum(valores) / len(valores) if valores else None


def transmitiu(bloco):
    """A projeção chegou a mandar vídeo ao painel. O `resumo` do app manda (`streaming=0s frames=0`: não); sem ele (registro cortado), qualquer `→ STREAMING` ou linha do próprio
    fluxo de vídeo (`video loop start`, `video shape:`, o SPS, o `encoder:`, os buracos de frame_num)."""
    resumo = next((m for x in bloco for m in [RESUMO.match(x.texto)] if m), None)
    if resumo:
        return tempo.duracao_s(resumo.group(1)) > 0 or int(resumo.group(2)) > 0
    return any("→ STREAMING" in x.texto or x.texto.startswith(LINHAS_DE_VIDEO) for x in bloco)


def analise(bloco, leve_da_config=None):
    """Tudo o que as linhas novas dizem de uma projeção. `leve_da_config`: o `leve_da_configuracao` da linha `settings in use:` dela (ab.configuracao_por_projecao); None sem a chave.
    `leve` é {estado: ligada|desligada|None, kbps: (alto, baixo)|None}; `buracos_total` é None sem o contador do app (sem dados, ou o registro cortado antes do primeiro `video shape`)."""
    buracos = _buracos(bloco)
    totais = _totais(bloco)
    spss = _spss(bloco)
    chaves = _chaves(bloco)
    usos = _usos_do_recuperar(bloco)
    nas_linhas = _leve_nas_linhas(bloco)
    estado = "ligada" if nas_linhas else leve_da_config
    leve = {"estado": estado, "kbps": nas_linhas}
    return {
        "codificador": _codificador_em_uso(bloco), "spss": spss, "buracos": buracos, "totais": totais,
        "buracos_total": totais[0] if totais else None, "repetidos_total": totais[1] if totais else None,
        "chaves": chaves, "recuperar": usos, "leve": leve,
        "tem_dados": bool(spss or buracos or totais or chaves or usos or estado),
        "transmitiu": transmitiu(bloco),
    }


# ── a correlação ──────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────

def _evento(x):
    """O texto de um evento que interessa à vizinhança de um buraco, ou None."""
    t = x.texto
    if x.etiqueta == "aa-screen":
        m = TELA_AA.match(t)
        if m and "confirmed by the picture" not in t:
            return f"tela do AA muda: {TELA_NOME[m.group(1)]} ({t[len('aa-screen: '):][:70]})"
        return None
    if t.startswith("nav profile:"):
        return t[:90]
    if "→ STREAMING" in t:
        return "reconexão (→ STREAMING)"
    if any(q in t for q in QUEDAS):
        return f"queda: {t[:70]}"
    if x.etiqueta == "recover" and USO_DO_RECUPERAR.match(t):
        return "Recuperar imagem do painel usado"
    return None


def vizinhanca(bloco, buraco):
    """Os eventos de até `JANELA_S` s antes e depois da linha do buraco: [(segundos a partir do buraco, texto)], do mais antigo ao mais novo."""
    achados = []
    for x in bloco:
        d = tempo.assinado(x.segundos, buraco["linha"].segundos)
        if abs(d) > JANELA_S:
            continue
        e = _evento(x)
        if e:
            achados.append((d, e))
    return sorted(achados)


# ── o texto ───────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────

def _texto_do_buraco(b):
    if b["repetido"]:
        mexeu = f"número repetido ou para trás {b['de']} -> {b['para']}"
    else:
        mexeu = f"{b['de']} -> {b['para']} ({b['faltando']} faltando)"
    extra = f"; mais {b['nao_escritos']} não escritos desde a linha anterior" if b["nao_escritos"] else ""
    permite = "o SPS permite buracos" if b["permite"] else "o SPS NÃO permite buracos"
    return f"{b['hora'][:8]}  frame_num {mexeu} em quadro {b['tipo']}, {_dec(b['no_fluxo_s'])} s no fluxo ({permite}){extra}"


def _linhas_dos_buracos(bloco, a):
    buracos = a["buracos"]
    saida = []
    for b in buracos[:LISTA_MAX]:
        saida.append(_texto_do_buraco(b))
        eventos = vizinhanca(bloco, b)
        if not eventos:
            saida.append(f"    nada em volta (±{JANELA_S} s): sem mudança de tela, nav profile, reconexão, queda nem Recuperar")
        for d, e in eventos[:EVENTOS_POR_BURACO]:
            saida.append(f"    {'+' if d >= 0 else '-'}{_dec(abs(d))} s  {e}")
        if len(eventos) > EVENTOS_POR_BURACO:
            saida.append(f"    (mais {len(eventos) - EVENTOS_POR_BURACO} eventos não listados)")
    if len(buracos) > LISTA_MAX:
        saida.append(f"(mais {len(buracos) - LISTA_MAX} linhas de buraco não listadas)")
    return saida


def _resumo_dos_buracos(a):
    buracos, totais = a["buracos"], a["totais"]
    escritos = len(buracos)
    nao = sum(b["nao_escritos"] for b in buracos)
    if totais is None:
        if not buracos:
            return "buracos de frame_num: sem o total (nenhum `video shape` nem `video loop stop` com `frame_num gaps=` e nenhuma linha de buraco)"
        return (f"buracos de frame_num: pelo menos {escritos} linhas escritas, e o total do app não está no registro (a projeção acabou antes do primeiro `video shape`); "
                f"não escritos ({nao}) soma os «+N more»")
    gaps, rep = totais
    base = f"buracos de frame_num: {gaps} no total (contador do app, `frame_num gaps=`)"
    if rep:
        base += f", mais {rep} com o número repetido ou para trás"
    if not escritos and not gaps and not rep:
        return base + ": nenhum"
    return base + f"; {escritos} linhas escritas, {nao} buracos não escritos (a soma dos «+N more gaps not written», já com os repetidos)"


def _recuperar(u):
    if u["tipo"] == "nao_rodou":
        base = "não rodou: o painel não estava recebendo"
    elif u["tipo"] == "sair":
        base = "o Sair do piloto segurava a projeção: o botão a soltou e abriu a projeção de novo (sem a sequência de desligar e ligar)"
    else:
        passos = ", ".join(_passo_em_portugues(p) for p in u["passos"])
        base = f"{'INTERROMPIDO; ' if u['interrompido'] else ''}vídeo antes: {u['estado']}; passos: {passos}"
    if u["tipo"] == "nao_rodou":
        return f"{u['relogio']}  {base}"
    if u["resultado"] is None:
        resposta = "resposta do piloto: nenhuma no registro (o registro acabou antes, ou a build não perguntou)"
    else:
        porque = f" ({PORQUE.get(u['porque'], u['porque'])})" if u["porque"] else ""
        resposta = f"resposta do piloto: {RESPOSTA[u['resultado']]}{porque}"
    return f"{u['relogio']}  {base}; {resposta}"


def _chave_leve(leve):
    """A linha da chave do vídeo leve, ou None quando o registro não diz nada dela: o vídeo leve saiu do app, então «sem dados (build anterior)» (a linha de toda projeção de hoje) ficou velha e não se escreve mais."""
    if leve["estado"] == "ligada":
        k = f" ({leve['kbps'][0]}/{leve['kbps'][1]} kbps)" if leve["kbps"] else ""
        return f"chave do vídeo leve 200/100 kbps: LIGADA{k}"
    if leve["estado"] == "desligada":
        return "chave do vídeo leve 200/100 kbps: desligada"
    return None


def _texto_da_chave(c):
    if c["batem"] is None:
        return f"{c['codec']}: parâmetros do fabricante: {c['vendor']} (o app não leu); {c['recursos']}"
    nomes = ", ".join(c["nomes"]) or "nenhum"
    recursos = c["recursos"].replace("=yes", "=sim").replace("=no", "=não").replace("=unknown", "=não se sabe")
    return f"{c['codec']}: {c['batem']} de {c['de']} parâmetros do fabricante tratam de taxa e qualidade [{nomes}]; {recursos}"


def texto_da_projecao(bloco, a):
    """As linhas de uma projeção, sem o cabeçalho dela."""
    saida = []
    # Sem vídeo na projeção não há o que faltar da build: o que não existe é dito pelo que é, e «build anterior» fica para a projeção que transmitiu sem as linhas.
    sem = SEM_DADOS if a["transmitiu"] else NAO_TRANSMITIU
    saida.append(f"codificador em uso: {a['codificador'] or ('sem a linha `encoder in use` (build anterior)' if a['transmitiu'] else NAO_TRANSMITIU)}")
    if a["spss"]:
        for s in a["spss"]:
            saida.append(f"SPS ({s['linha'].hora[:8]}): log2_max_frame_num={s['log2']}, poc_type={s['poc']}, num_ref_frames={s['refs']}, "
                         f"permite buracos de frame_num (gaps_allowed): {'SIM' if s['permite'] else 'não'}")
    else:
        saida.append(f"SPS do fluxo: {sem}")
    saida.append(_resumo_dos_buracos(a) if (a["totais"] is not None or a["buracos"] or a["spss"]) else f"buracos de frame_num: {sem}")
    saida += ["  " + t for t in _linhas_dos_buracos(bloco, a)]
    if a["recuperar"]:
        saida.append(f"Recuperar imagem do painel: {len(a['recuperar'])} {'uso' if len(a['recuperar']) == 1 else 'usos'}")
        saida += ["  " + _recuperar(u) for u in a["recuperar"]]
    else:
        saida.append("Recuperar imagem do painel: não usado nesta projeção")
    chave_leve = _chave_leve(a["leve"])
    if chave_leve:
        saida.append(chave_leve)
    if a["chaves"]:
        saida += [f"chaves do codificador: {_texto_da_chave(c)}" for c in a["chaves"]]
    else:
        saida.append(f"chaves do codificador: {sem}")
    return saida


def secao(blocos, configuracoes=None):
    """As linhas da seção «Vídeo do painel: numeração e recuperação», por projeção; `configuracoes` é o `ab.configuracao_por_projecao` (alinhado a `blocos`; o que traz `leve`).
    Vazio sem nenhuma projeção. Projeção sem nenhuma das linhas novas: «sem dados (build anterior)» se transmitiu, «sem vídeo nesta projeção (não transmitiu)» se não (`transmitiu`); sem nenhuma com dados, uma linha só."""
    if not blocos:
        return []
    configuracoes = configuracoes or [{}] * len(blocos)
    feitos = [(b, analise(b, c.get("leve"))) for b, c in zip(blocos, configuracoes)]
    if not any(a["tem_dados"] for _, a in feitos):
        if not any(a["transmitiu"] for _, a in feitos):
            quais = "a projeção não transmitiu" if len(blocos) == 1 else f"nenhuma das {len(blocos)} projeções transmitiu"
            return [f"{NAO_TRANSMITIU}: {quais} vídeo"]
        quais = "a projeção não traz" if len(blocos) == 1 else f"nenhuma das {len(blocos)} projeções traz"
        sem_video = sum(1 for _, a in feitos if not a["transmitiu"])
        # Part of them never transmitted: those are not «build anterior», and the line says how many.
        misto = f" ({sem_video} delas nem transmitiu vídeo: sem vídeo, não é build anterior)" if sem_video else ""
        return [f"{SEM_DADOS}: {quais} as linhas de frame_num, chaves do codificador nem Recuperar{misto}"]
    saida = []
    for b, a in feitos:
        cabeca = f"projeção de {b[0].hora} ({b[0].arquivo})"
        if not a["tem_dados"]:
            saida.append(f"{cabeca}: {SEM_DADOS if a['transmitiu'] else NAO_TRANSMITIU}" + (f"; {a['codificador']}" if a["codificador"] else ""))
            continue
        saida.append(f"{cabeca}:")
        saida += ["  " + t for t in texto_da_projecao(b, a)]
    return saida
