"""O `resumo` do app conta o desligar da moto em `drops dash=` e soma em `streaming=` o tempo entre o último pacote do painel e a parada do vídeo: o leitor diz isso sob a linha."""
import sys
import unittest
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import ler_registro  # noqa: E402
from test_ler_registro import linha, projecao  # noqa: E402
from test_ler_registro_17a import lido  # noqa: E402

RESUMO = ("resumo duration=9m00s streaming=8m00s drops dash={d} aa=0 retries dash=0 watchdogs=0 frames=1700 fps avg=3.5 min=2.8 gap max=0.5s thermal max=none battery 80→80% (0) "
          "marks=0 buttons unknown=0 maneuvers unknown=0 no image=0s")
FIRME = "rssi=-50 dBm tx=72 rx=72 Mbps 2.4 GHz | last 60 s, every 5 s: rssi -50 -50 -51 -50 -50 -50 | tx 72 72 72 72"


def ressalvas(*meio):
    return [x for x in ler_registro.linha_do_tempo(lido(projecao(*meio))) if "ressalva do resumo" in x]


def queda(hora_perda, hora_parada, silencio):
    return [linha(hora_perda, "link", FIRME),
            linha(hora_perda, "error", f"E: link lost — reconnecting (last dash packet {silencio} s before)"),
            linha(hora_parada, "stream", "video loop stop (0 frames held back before a keyframe)")]


class ARessalvaDoResumo(unittest.TestCase):
    def test_o_tempo_depois_do_ultimo_pacote_e_dito_sob_o_resumo(self):
        meio = queda("10:02:00.000", "10:02:00.200", 10.0) + [linha("10:02:30.000", "wifi", "connected 'RE_****34' in 900ms"), linha("10:02:32.000", "session", "→ STREAMING"),
                                                              linha("10:09:00.000", "projection", RESUMO.format(d=1))]
        [achado] = ressalvas(*meio)
        self.assertIn("`streaming=` inclui cerca de 10 s", achado)
        self.assertIn("1 perda", achado)

    def test_a_moto_desligada_contada_em_drops_e_dita(self):
        meio = queda("10:02:00.000", "10:02:00.200", 10.0) + [linha("10:09:00.000", "projection", RESUMO.format(d=1))]
        [achado] = ressalvas(*meio)
        self.assertIn("`drops dash=1` conta também o desligar da moto (1 queda que o leitor lê como moto desligada)", achado)

    def test_o_resumo_novo_nao_leva_ressalva(self):
        for volta in (0, 1):
            novo = RESUMO.format(d=1 - volta).replace("retries dash=0", f"retries dash=0 not back dash={volta}")
            meio = queda("10:02:00.000", "10:02:00.200", 10.0) + [linha("10:09:00.000", "projection", novo)]
            self.assertEqual([], ressalvas(*meio))

    def test_o_dark_do_resumo_novo_ja_nao_tem_a_ultima_e_nada_se_desconta(self):
        novo = RESUMO.format(d=1).replace("retries dash=0", "retries dash=0 not back dash=1 (last heard 2m00s before the end)")
        novo = novo.replace("gap max=0.5s", "gap max=0.5s dark=1/2m00s (max 2m00s)")
        meio = [linha("10:02:00.000", "stream", "video loop stop (0 frames held back before a keyframe)"), linha("10:04:00.000", "session", "→ STREAMING"),
                linha("10:07:00.000", "stream", "video loop stop (0 frames held back before a keyframe)"), linha("10:09:00.000", "projection", novo)]
        [achado] = [p for p in ler_registro.problemas(lido(projecao(*meio)), ()) if "painel sem imagem" in p]
        self.assertIn("1 interrupção, 2m00s no total", achado)
        self.assertNotIn("sem contar a última", achado)

    def test_sem_queda_nao_ha_ressalva(self):
        self.assertEqual([], ressalvas(linha("10:01:00.000", "session", "→ STREAMING"), linha("10:09:00.000", "projection", RESUMO.format(d=0))))


if __name__ == "__main__":
    unittest.main()
