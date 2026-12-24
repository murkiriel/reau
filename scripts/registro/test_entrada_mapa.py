"""A sequência da entrada no modo mapa que cada conexão usou (`nav entry: fast|normal (...)` e a chave `fastNavEntry=`), lida do registro. Linhas sintéticas, no texto que o app escreve
(`DashSession.navEntryLine`)."""
import sys
import re
import unittest
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import entrada_mapa  # noqa: E402
import ler_registro  # noqa: E402
from test_ler_registro import linha, projecao  # noqa: E402
from test_ler_registro_17a import lido  # noqa: E402

STREAMING = linha("10:00:00.000", "session", "AUTHENTICATING → STREAMING")
RAPIDA = "nav entry: fast (4×100 ms)"
NORMAL = "nav entry: normal (100/500/500/500 ms)"
PLANO_B = "nav entry: normal (100/500/500/500 ms), the old pace, after a quick entry whose session fell"
QUEDA = "nav entry: the quick entry's session fell 3.2 s after it, before STREAMING (Lost connection to dash — socket error); the next connection enters at the old pace (100/500/500/500 ms)"
CHAVE = "Entrada rápida no modo mapa"


def entrada(hora, texto):
    return linha(hora, "session", texto)


def chave(hora, valor):
    return linha(hora, "settings", f"settings in use: density=200 strongerVideo=false fastNavEntry={valor} videoEncoder=SOFTWARE")


def bloco(*meio):
    return ler_registro.projecoes(lido(projecao(STREAMING, *meio)))[0]


class EntradaMapa(unittest.TestCase):
    def test_a_linha_do_app_diz_a_sequencia_de_cada_conexao(self):
        a = entrada_mapa.analise(bloco(entrada("10:00:01.000", RAPIDA)))
        self.assertEqual({"rápida (4×100 ms)": 1}, a["entradas"])
        a = entrada_mapa.analise(bloco(entrada("10:00:01.000", NORMAL)))
        self.assertEqual({"normal (100/500/500/500 ms)": 1}, a["entradas"])

    def test_varias_conexoes_da_mesma_projecao_sao_contadas_por_sequencia(self):
        b = bloco(entrada("10:00:01.000", RAPIDA), entrada("10:05:01.000", RAPIDA), entrada("10:10:01.000", NORMAL))
        self.assertEqual({"rápida (4×100 ms)": 2, "normal (100/500/500/500 ms)": 1}, entrada_mapa.analise(b)["entradas"])
        self.assertEqual([f"entrada no modo mapa: rápida (4×100 ms) ×2, normal (100/500/500/500 ms) ×1 (chave experimental «{CHAVE}» sem a linha da chave, que não existe mais desde 16/12/2026)"], entrada_mapa.texto(b))

    def test_o_texto_diz_a_sequencia_e_a_chave(self):
        t = entrada_mapa.texto(bloco(chave("10:00:00.500", "true"), entrada("10:00:01.000", RAPIDA)))
        self.assertEqual([f"entrada no modo mapa: rápida (4×100 ms) ×1 (chave experimental «{CHAVE}» ligada)"], t)
        t = entrada_mapa.texto(bloco(chave("10:00:00.500", "false"), entrada("10:00:01.000", NORMAL)))
        self.assertEqual([f"entrada no modo mapa: normal (100/500/500/500 ms) ×1 (chave experimental «{CHAVE}» desligada)"], t)

    def test_sem_a_linha_da_entrada_so_a_chave_fala(self):
        self.assertEqual([f"entrada no modo mapa: o registro não diz a sequência; chave experimental «{CHAVE}» ligada"], entrada_mapa.texto(bloco(chave("10:00:00.500", "true"))))
        self.assertEqual([f"entrada no modo mapa: o registro não diz a sequência; chave experimental «{CHAVE}» desligada"], entrada_mapa.texto(bloco(chave("10:00:00.500", "false"))))

    def test_registro_de_antes_da_chave_nao_tem_texto(self):
        self.assertIsNone(entrada_mapa.analise(bloco()))
        self.assertEqual([], entrada_mapa.texto(bloco(linha("10:00:00.500", "settings", "settings in use: density=200 videoEncoder=SOFTWARE"))))

    def test_outras_linhas_nav_nao_sao_a_entrada(self):
        self.assertIsNone(entrada_mapa.analise(bloco(linha("10:00:01.000", "dash", "Nav mode kick sent"), entrada("10:00:02.000", "nav entry fast"))))

    def test_a_linha_do_tempo_traz_o_texto_antes_de_projecao_desligada(self):
        d = linha("10:20:00.000", "projection", "---- projeção desligada")
        texto = "\n".join(ler_registro.linha_do_tempo(lido(projecao(STREAMING, chave("10:00:00.500", "true"), entrada("10:00:01.000", RAPIDA), d))))
        self.assertIn("entrada no modo mapa: rápida (4×100 ms) ×1", texto)

    def test_registro_sem_as_linhas_nao_muda_a_linha_do_tempo(self):
        texto = "\n".join(ler_registro.linha_do_tempo(lido(projecao(STREAMING))))
        self.assertNotIn("entrada no modo mapa", texto)

    def test_o_plano_b_nao_se_confunde_com_o_normal_de_antes_de_16_12_e_as_quedas_sao_contadas(self):
        b = bloco(entrada("10:00:01.000", RAPIDA), entrada("10:00:20.000", QUEDA), entrada("10:01:01.000", PLANO_B), entrada("10:05:01.000", NORMAL), entrada("10:06:01.000", RAPIDA))
        a = entrada_mapa.analise(b)
        self.assertEqual({"rápida (4×100 ms)": 2, "normal (100/500/500/500 ms) depois da queda da rápida": 1, "normal (100/500/500/500 ms)": 1}, a["entradas"])
        self.assertEqual(1, a["quedas"])
        t = entrada_mapa.texto(b)
        self.assertEqual(1, len(t))
        self.assertIn("normal (100/500/500/500 ms) depois da queda da rápida ×1", t[0])
        self.assertIn("quedas da entrada rápida (plano B, a conexão seguinte entra no ritmo antigo): 1", t[0])

    def test_uma_queda_sem_a_linha_da_entrada_seguinte_ainda_e_dita(self):
        t = entrada_mapa.texto(bloco(entrada("10:00:20.000", QUEDA)))
        self.assertEqual(1, len(t))
        self.assertIn("quedas da entrada rápida (plano B, a conexão seguinte entra no ritmo antigo): 1", t[0])

    def test_sem_quedas_o_texto_nao_muda(self):
        self.assertNotIn("quedas", entrada_mapa.texto(bloco(entrada("10:00:01.000", RAPIDA)))[0])

    def test_o_texto_do_app_e_o_que_o_leitor_espera(self):
        # The line the app writes (`DashSession.NAV_ENTRY_LINE`, since 16/12/2026 the only one; the older builds also wrote `normal`) is the one read here: a change of one without the other fails the Kotlin and this test.
        kt = (AQUI.parent.parent / "app/src/main/java/com/reau/app/dash/DashSession.kt").read_text(encoding="utf-8")
        self.assertIn('internal const val NAV_ENTRY_LINE = "nav entry: fast (4×100 ms)"', kt)
        self.assertTrue(entrada_mapa.ENTRADA.match("nav entry: fast (4×100 ms)"))

    def test_a_linha_do_ritmo_antigo_do_plano_b_e_lida_como_normal(self):
        # Plano B (18/12/2026): a entrada que segue a queda de uma sessão de entrada rápida escreve a linha de antes de 16/12 com o motivo no fim (`DashSession.NAV_ENTRY_OLD_LINE`);
        # a linha da queda (`nav entry: the quick entry's session fell ...`) não é de nenhuma sequência e não conta.
        kt = (AQUI.parent.parent / "app/src/main/java/com/reau/app/dash/DashSession.kt").read_text(encoding="utf-8")
        velha = re.search(r'NAV_ENTRY_OLD_LINE = "([^"]+)"', kt).group(1)
        m = entrada_mapa.ENTRADA.match(velha)
        self.assertTrue(m, velha)
        self.assertEqual("normal", m.group(1))
        self.assertEqual("100/500/500/500 ms", m.group(2))
        # a linha da queda, no texto de `NavEntryPace.fell`, é a que o leitor conta
        pace = (AQUI.parent.parent / "app/src/main/java/com/reau/app/dash/NavEntryPace.kt").read_text(encoding="utf-8")
        self.assertIn('"nav entry: the quick entry\'s session fell ${seconds(afterMs)} s after it, $where ($reason); "', pace)
        self.assertTrue(entrada_mapa.QUEDA.match(QUEDA))
        self.assertTrue(entrada_mapa.PLANO_B.match(velha))
        self.assertIsNone(entrada_mapa.ENTRADA.match("nav entry: the quick entry's session fell 3.2 s after it, before STREAMING (x); the next connection enters at the old pace (100/500/500/500 ms)"))


if __name__ == "__main__":
    unittest.main()
