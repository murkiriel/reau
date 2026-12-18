"""A sequência da entrada no modo mapa que cada conexão usou (a build de 09/12/2026 em diante), lida das linhas do registro, para comparar a chave experimental «Entrada rápida no modo mapa» (que existiu de 09 a 15/12/2026: desde 16/12/2026 a entrada rápida é nativa, sem chave).

O app escreve (`DashSession.navEntryLine`, etiqueta `session`), a cada conexão, no começo da entrada no modo mapa:
  - `nav entry: normal (100/500/500/500 ms)`: as pausas de sempre entre os quatro cartões de rota (cerca de 1,86 s de pausas na entrada toda);
  - `nav entry: fast (4×100 ms)`: 100 ms entre cada um dos quatro (cerca de 1,2 s a menos por conexão); o resto da sequência é o mesmo. É a que as builds de 16/12/2026 em diante escrevem
    na conexão comum; com a chave ligada (as builds de 09 a 15/12/2026) era esta também;
  - o plano B (18/12/2026): `nav entry: the quick entry's session fell N s after it, before|in STREAMING (motivo); the next connection enters at the old pace (100/500/500/500 ms)` quando uma sessão da
    entrada rápida cai nos primeiros 20 s, e na conexão seguinte `nav entry: normal (100/500/500/500 ms), the old pace, after a quick entry whose session fell`: o ritmo antigo, só depois dessa queda.
    O resumo a conta à parte («depois da queda da rápida»), para não se confundir com o `normal` das builds de antes de 16/12/2026, e conta as quedas.
A `settings in use:` das builds de 09 a 15/12/2026 traz `fastNavEntry=true|false` (a build de depuração; a de produção ficava sempre desligada), e vale quando o registro não tem a linha da entrada; as de 16/12/2026 em diante não trazem a chave.
Por projeção o relatório diz quais sequências as conexões usaram e quantas vezes cada uma. Nada de linha nem de chave, nada de texto (registro de antes da chave).
Puro: recebe as linhas de uma projeção (qualquer objeto com `texto`); não lê arquivo.
"""
import re

ENTRADA = re.compile(r"^nav entry: (fast|normal) \(([^)]*)\)")
# A linha do ritmo antigo do plano B (`DashSession.NAV_ENTRY_OLD_LINE`) e a da queda que a pede (`NavEntryPace.fell`).
PLANO_B = re.compile(r"^nav entry: normal \([^)]*\), the old pace, after a quick entry whose session fell")
QUEDA = re.compile(r"^nav entry: the quick entry's session fell ([0-9.]+) s after it, (before STREAMING|in STREAMING)")
CHAVE = re.compile(r"\bfastNavEntry=(true|false)\b")
NOME = {"fast": "rápida", "normal": "normal"}


def analise(bloco):
    """{entradas: {"rápida (4×100 ms)": n, ...} na ordem em que apareceram, chave: True/False/None (a última `fastNavEntry=` da `settings in use:`), quedas: n (as quedas do plano B)}; None sem nenhuma das três."""
    entradas, chave, quedas = {}, None, 0
    for x in bloco:
        m = ENTRADA.match(x.texto)
        if m:
            nome = f"{NOME[m.group(1)]} ({m.group(2)})"
            if PLANO_B.match(x.texto):
                nome += " depois da queda da rápida"
            entradas[nome] = entradas.get(nome, 0) + 1
        elif QUEDA.match(x.texto):
            quedas += 1
        elif x.texto.startswith("settings in use:"):
            c = CHAVE.search(x.texto)
            if c:
                chave = c.group(1) == "true"
    if not entradas and chave is None and not quedas:
        return None
    return {"entradas": entradas, "chave": chave, "quedas": quedas}


def texto(bloco):
    """A linha do resumo de uma projeção (vazio sem a linha da entrada nem a chave): a sequência de cada conexão, ou só o que a chave diz."""
    a = analise(bloco)
    if a is None:
        return []
    quando = {True: "ligada", False: "desligada", None: "sem a linha da chave, que não existe mais desde 16/12/2026"}[a["chave"]]
    quedas = f"; quedas da entrada rápida (plano B, a conexão seguinte entra no ritmo antigo): {a['quedas']}" if a["quedas"] else ""
    if not a["entradas"]:
        return [f"entrada no modo mapa: o registro não diz a sequência; chave experimental «Entrada rápida no modo mapa» {quando}{quedas}"]
    usadas = ", ".join(f"{nome} ×{n}" for nome, n in a["entradas"].items())
    return [f"entrada no modo mapa: {usadas} (chave experimental «Entrada rápida no modo mapa» {quando}){quedas}"]
