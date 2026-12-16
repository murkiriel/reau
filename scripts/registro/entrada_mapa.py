"""A sequência da entrada no modo mapa que cada conexão usou (a build de 09/12/2026 em diante), lida das linhas do registro, para comparar a chave experimental «Entrada rápida no modo mapa» (que existiu de 09 a 15/12/2026: desde 16/12/2026 a entrada rápida é nativa, sem chave).

O app escreve (`DashSession.navEntryLine`, etiqueta `session`), a cada conexão, no começo da entrada no modo mapa:
  - `nav entry: normal (100/500/500/500 ms)`: as pausas de sempre entre os quatro cartões de rota (cerca de 1,86 s de pausas na entrada toda);
  - `nav entry: fast (4×100 ms)`: 100 ms entre cada um dos quatro (cerca de 1,2 s a menos por conexão); o resto da sequência é o mesmo. É a única que as builds de 16/12/2026 em diante escrevem;
    com a chave ligada (as builds de 09 a 15/12/2026) era esta também.
A `settings in use:` das builds de 09 a 15/12/2026 traz `fastNavEntry=true|false` (a build de depuração; a de produção ficava sempre desligada), e vale quando o registro não tem a linha da entrada; as de 16/12/2026 em diante não trazem a chave.
Por projeção o relatório diz quais sequências as conexões usaram e quantas vezes cada uma. Nada de linha nem de chave, nada de texto (registro de antes da chave).
Puro: recebe as linhas de uma projeção (qualquer objeto com `texto`); não lê arquivo.
"""
import re

ENTRADA = re.compile(r"^nav entry: (fast|normal) \(([^)]*)\)")
CHAVE = re.compile(r"\bfastNavEntry=(true|false)\b")
NOME = {"fast": "rápida", "normal": "normal"}


def analise(bloco):
    """{entradas: {"rápida (4×100 ms)": n, ...} na ordem em que apareceram, chave: True/False/None (a última `fastNavEntry=` da `settings in use:`)}; None sem nenhuma das duas."""
    entradas, chave = {}, None
    for x in bloco:
        m = ENTRADA.match(x.texto)
        if m:
            nome = f"{NOME[m.group(1)]} ({m.group(2)})"
            entradas[nome] = entradas.get(nome, 0) + 1
        elif x.texto.startswith("settings in use:"):
            c = CHAVE.search(x.texto)
            if c:
                chave = c.group(1) == "true"
    if not entradas and chave is None:
        return None
    return {"entradas": entradas, "chave": chave}


def texto(bloco):
    """A linha do resumo de uma projeção (vazio sem a linha da entrada nem a chave): a sequência de cada conexão, ou só o que a chave diz."""
    a = analise(bloco)
    if a is None:
        return []
    quando = {True: "ligada", False: "desligada", None: "sem a linha da chave, que não existe mais desde 16/12/2026"}[a["chave"]]
    if not a["entradas"]:
        return [f"entrada no modo mapa: o registro não diz a sequência; chave experimental «Entrada rápida no modo mapa» {quando}"]
    usadas = ", ".join(f"{nome} ×{n}" for nome, n in a["entradas"].items())
    return [f"entrada no modo mapa: {usadas} (chave experimental «Entrada rápida no modo mapa» {quando})"]
