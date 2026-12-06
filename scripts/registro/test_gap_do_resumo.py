"""O `gap max=1.7s` do resumo da projeção de 91 min de 04/12/2026 (a linha de PROBLEMAS «buraco de 1.7 s sem quadro») não está em nenhuma janela de 5 s. O `gap max` do app
(`RideSummary.frames`, chamado a cada 250 ms por `VideoLoop.poll`) é o maior intervalo entre duas olhadas do laço que acharam quadros novos: uma olhada atrasada o levanta sem quadro nenhum
faltar. O leitor confere com as janelas `video fps` que provam (as sem repetição de quadro, onde cada tique desenhou um quadro novo) e diz se o buraco é de verdade."""
import sys
import unittest
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import ler_registro  # noqa: E402
from test_ler_registro import linha, projecao  # noqa: E402
from test_ler_registro_17a import lido  # noqa: E402

RESUMO_TEXTO = ("resumo duration=9m00s streaming=8m00s drops dash=0 aa=0 retries dash=0 watchdogs=0 frames=1700 fps avg=3.5 min=2.8 gap max={gap}s thermal max=none battery 80→80% (0) "
                "marks=0 buttons unknown=0 maneuvers unknown=0 no image=0s")


def partida(hora, tique_ms=333):
    return [linha(hora, "stream", "video loop start: 3 fps (ceiling 6)"), linha(hora, "stream", f"pace: a tick every {tique_ms} ms, a repeat every {tique_ms * 2} ms")]


def janela(hora, quadros, alvo=3, repetidas=0, largura=5.1):
    return linha(hora, "stream", f"video fps target={alvo} sent={quadros / largura:.1f} ({quadros}frames/{largura}s) composed=3.0 kbps=90 set=200k frame=3500B source=152 "
                                 f"drawn={quadros - repetidas} repeated={repetidas} compose=2.4ms encode=11.0ms late=0 tickwait=300/320/320ms full=false")


def buraco_do_resumo(*meio, gap="1.7"):
    bloco = list(meio) + [linha("10:09:00.000", "projection", RESUMO_TEXTO.format(gap=gap))]
    return [p for p in ler_registro.problemas(lido(projecao(*bloco)), ()) if "sem quadro (resumo)" in p]


class OQueAsJanelasDizem(unittest.TestCase):
    def test_janelas_com_o_ritmo_inteiro_nao_confirmam_o_buraco_e_o_texto_diz_o_que_mais_o_levanta(self):
        [achado] = buraco_do_resumo(*partida("10:00:00.000"), janela("10:00:05.100", 15), janela("10:00:10.200", 15), janela("10:00:15.300", 15))
        self.assertIn("buraco de 1.7 s sem quadro (resumo)", achado)
        self.assertIn("as janelas de 5 s não o confirmam: 3 das 3 provam", achado)
        self.assertIn("uma olhada atrasada", achado)
        self.assertNotIn("confirma:", achado)

    def test_uma_janela_sem_repeticao_que_perdeu_1_7_s_de_quadros_o_confirma(self):
        # 3 fps: 15,3 quadros esperados; 10 quadros são 1,8 s a menos.
        [achado] = buraco_do_resumo(*partida("10:00:00.000"), janela("10:00:05.100", 15), janela("10:00:10.200", 10), janela("10:00:15.300", 15))
        self.assertIn("a janela de 5 s das 10:00:10 (sem repetição de quadro) confirma: 10 quadros contra 15 do ritmo dela (1.8 s a menos)", achado)

    def test_a_janela_com_repeticao_nao_prova_nada_porque_o_laco_pode_dar_menos(self):
        [achado] = buraco_do_resumo(*partida("10:00:00.000"), janela("10:00:05.100", 15), janela("10:00:10.200", 8, repetidas=8), janela("10:00:15.300", 15))
        self.assertNotIn("confirma:", achado)
        self.assertIn("2 das 3 provam", achado)

    def test_a_troca_de_ritmo_no_meio_da_janela_nao_e_buraco(self):
        # 3 fps for 2,3 s and 6 fps for 2,8 s: 23,8 frames; the line says target=6 but the first part was 3 fps (07:35:25 of 04/12/2026: 23 frames).
        [achado] = buraco_do_resumo(*partida("10:00:00.000"), janela("10:00:05.100", 15),
                                    linha("10:00:07.800", "stream", "pace: a tick every 167 ms, a repeat every 334 ms"), janela("10:00:10.200", 23, alvo=6), janela("10:00:15.300", 31, alvo=6))
        self.assertNotIn("confirma:", achado)
        self.assertIn("as janelas de 5 s não o confirmam", achado)

    def test_a_primeira_janela_da_sessao_sem_o_ritmo_ainda_dito_fica_de_fora(self):
        # No pace line yet: the window cannot be judged, and with no other window the line stays as it was.
        [achado] = buraco_do_resumo(linha("10:00:00.000", "stream", "video loop start: 3 fps (ceiling 6)"), janela("10:00:05.100", 5))
        self.assertEqual("10:09:00.000: buraco de 1.7 s sem quadro (resumo)", achado)

    def test_sem_nenhuma_janela_a_linha_e_a_de_antes(self):
        [achado] = buraco_do_resumo()
        self.assertEqual("10:09:00.000: buraco de 1.7 s sem quadro (resumo)", achado)

    def test_gap_de_um_segundo_ou_menos_nao_e_problema(self):
        self.assertEqual([], buraco_do_resumo(*partida("10:00:00.000"), janela("10:00:05.100", 15), gap="1.0"))

    def test_o_buraco_menor_que_a_tolerancia_da_olhada_conta_como_confirmado_pela_falta_de_um_quadro_em_tres(self):
        # gap 1,2 s with a window 0,67 s short (2 frames of 3 fps): within 0,6 s of 1,2 s is NOT confirmed (1,2 - 0,6 = 0,6 <= 0,67 → confirmed): the tolerance is the poll's.
        [achado] = buraco_do_resumo(*partida("10:00:00.000"), janela("10:00:05.100", 15), janela("10:00:10.200", 13), gap="1.2")
        self.assertIn("confirma:", achado)

    def test_a_janela_que_atravessa_a_partida_de_uma_sessao_nova_nao_se_julga(self):
        # The window that ends 2 s after a new start began before it: its frames are of two sessions and the rate before the start is not this one's.
        [achado] = buraco_do_resumo(*partida("10:00:00.000"), janela("10:00:05.100", 15), janela("10:00:10.200", 15),
                                    *partida("10:00:12.000", 167), janela("10:00:14.000", 5, alvo=6), janela("10:00:19.100", 31, alvo=6))
        self.assertIn("as janelas de 5 s não o confirmam", achado)
        self.assertIn("3 das 3 provam", achado)  # the straddling window (5 frames) is left out, not taken for a gap


if __name__ == "__main__":
    unittest.main()
