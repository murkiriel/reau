"""O alarme de "painel travado" que o app dá com o Wi-Fi do celular desligado não é prova de trava; a trava de verdade (sessão atrás de sessão sem uma palavra do painel com o Wi-Fi
ainda unido) tem de sair nos PROBLEMAS."""
import sys
import unittest
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import ler_registro  # noqa: E402
from test_ler_registro import linha, projecao  # noqa: E402
from test_ler_registro_17a import lido  # noqa: E402

RECUSA = "W: dash visible and refusing for 300 s since first seen (320 s since the Wi-Fi was lost; 9 tries, -49 dBm) — dash Wi-Fi likely hung; rider told to cycle ignition"
CALADO = "W: the dash has been silent {s} s while its Wi-Fi is still joined (session {n} in a row; the rider is told at 3)"


def problemas(*meio):
    return ler_registro.problemas(lido(projecao(*meio)), ())


def linha_do_tempo(*meio):
    return "\n".join(ler_registro.linha_do_tempo(lido(projecao(*meio))))


class OAvisoComORadioDesligado(unittest.TestCase):
    def test_com_o_radio_desligado_no_intervalo_o_aviso_sai_como_falso_e_nao_como_trava(self):
        meio = (linha("10:01:00.000", "system", "wifi radio disabled"), linha("10:07:00.000", "wifi", RECUSA))
        [achado] = [p for p in problemas(*meio) if "travado" in p]
        self.assertIn("provavelmente falso", achado)
        self.assertIn("desde 10:01:00", achado)
        self.assertIn("há 300 s", achado)
        self.assertNotIn("só desligar e ligar a ignição resolve", achado)
        self.assertIn("aviso provavelmente falso", linha_do_tempo(*meio))
        self.assertNotIn("provavelmente travado", linha_do_tempo(*meio))

    def test_o_radio_desligado_dentro_do_intervalo_e_ja_religado_tambem_vale(self):
        meio = (linha("10:03:00.000", "system", "wifi radio disabled"), linha("10:05:00.000", "system", "wifi radio enabled"), linha("10:07:00.000", "wifi", RECUSA))
        [achado] = [p for p in problemas(*meio) if "travado" in p]
        self.assertIn("provavelmente falso", achado)

    def test_o_radio_religado_antes_do_intervalo_deixa_o_aviso_como_esta(self):
        meio = (linha("10:00:10.000", "system", "wifi radio disabled"), linha("10:00:20.000", "system", "wifi radio enabled"), linha("10:07:00.000", "wifi", RECUSA))
        [achado] = [p for p in problemas(*meio) if "travado" in p]
        self.assertIn("painel travado — visível na varredura", achado)
        self.assertNotIn("falso", linha_do_tempo(*meio))


class APaneDeVerdade(unittest.TestCase):
    def pane(self, meio):
        return [p for p in problemas(*meio) if "painel mudo com o Wi-Fi" in p]

    def test_sessoes_seguidas_sem_o_painel_dizer_nada_com_o_wifi_unido_saem_nos_problemas(self):
        meio = (linha("10:01:04.000", "session", CALADO.format(s=4, n=1)), linha("10:01:20.000", "session", CALADO.format(s=15, n=2)),
                linha("10:01:39.000", "projection", "projection: the dash has gone quiet in session after session with its Wi-Fi up: the rider is told"),
                linha("10:01:39.100", "session", CALADO.format(s=15, n=3)), linha("10:05:39.000", "session", CALADO.format(s=15, n=4)))
        [achado] = self.pane(meio)
        self.assertTrue(achado.startswith("10:01:04"), achado)
        self.assertIn("4 sessões seguidas", achado)
        self.assertIn("até 10:05:39", achado)
        self.assertIn("o app avisou o piloto às 10:01:39", achado)

    def test_um_silencio_so_nao_e_trava(self):
        self.assertEqual([], self.pane((linha("10:01:04.000", "session", CALADO.format(s=4, n=1)),)))

    def test_a_imagem_que_voltou_e_durou_separa_as_series(self):
        meio = (linha("10:01:00.000", "session", CALADO.format(s=15, n=1)), linha("10:01:05.000", "session", "AUTHENTICATING → STREAMING"),
                linha("10:03:00.000", "session", CALADO.format(s=15, n=1)))
        self.assertEqual([], self.pane(meio))

    def test_a_imagem_de_poucos_segundos_nao_separa(self):
        meio = (linha("10:01:00.000", "session", CALADO.format(s=4, n=1)), linha("10:01:05.000", "session", "AUTHENTICATING → STREAMING"),
                linha("10:01:14.000", "session", CALADO.format(s=4, n=2)))
        self.assertEqual(1, len(self.pane(meio)))

    def test_silencios_a_mais_de_cinco_minutos_um_do_outro_nao_somam(self):
        meio = (linha("10:01:00.000", "session", CALADO.format(s=15, n=1)), linha("10:07:00.000", "session", CALADO.format(s=15, n=1)))
        self.assertEqual([], self.pane(meio))


if __name__ == "__main__":
    unittest.main()
