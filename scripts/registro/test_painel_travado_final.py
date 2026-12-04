"""04/12/2026, 08:57:03 do ride das 07:29: o painel calou com o Wi-Fi unido, o celular o viu de novo na varredura (-48 a -60 dBm) e todas as associações terminaram sem COMPLETED.
A última interrupção dizia «o painel não voltou (moto desligada?)»: errado, a moto ligada e o painel travado. Agora diz «painel travado (recusou as associações)»; sem o painel na
varredura, ou com poucas associações, ou com uma que completou, o texto é o de antes."""
import sys
import unittest
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import ler_registro  # noqa: E402
import quedas  # noqa: E402
from test_ler_registro import linha, projecao  # noqa: E402
from test_ler_registro_17a import lido  # noqa: E402

STREAMING = linha("10:00:00.000", "session", "AUTHENTICATING → STREAMING")
CALOU = linha("10:05:00.000", "error", "E: RX watchdog: dash silent 4s → link lost")
WIFI_CAIU = linha("10:05:13.000", "wifi", "W: link lost — reconnecting in 4000ms (after 4572 s on 2457 MHz; rssi -67, last dash packet 17.8 s before, screen=on)")
APARECEU = linha("10:05:38.000", "wifi", "the dash showed up in the scan 24902 ms after the Wi-Fi was lost, and the phone is joining the dash's Wi-Fi 'RE_****30' (ASSOCIATING) in request #16: leaving it to be answered")
OLHADA = linha("10:05:45.000", "wifi", "scan look: the dash is in the list, its newest result 9 s old, 31302 ms after the Wi-Fi was lost; asking again after request #16")


def recusa(hora, depois="ASSOCIATING, DISCONNECTED +455 ms"):
    return linha(hora, "blackbox", f"wifi join ended in DISCONNECTED after 455 ms: {depois}")


def completa(hora):
    return linha(hora, "blackbox", "wifi join ended in COMPLETED after 730 ms: ASSOCIATING, COMPLETED +730 ms")


def bloco(*meio):
    return ler_registro.projecoes(lido(projecao(*meio)))[0]


def final(*meio):
    b = bloco(*meio)
    return b, quedas.interrupcoes(b, ler_registro._grupos_de_queda(b))[-1]


RECUSAS = [recusa(f"10:06:{s:02d}.000") for s in (0, 10, 20)]


class UltimaInterrupcaoComOPainelNaVarredura(unittest.TestCase):
    def test_o_painel_na_varredura_que_recusou_varias_associacoes_e_painel_travado_e_nao_moto_desligada(self):
        _, i = final(STREAMING, CALOU, WIFI_CAIU, APARECEU, *RECUSAS)
        self.assertTrue(i["final"])
        self.assertEqual(3, i["recusas"])
        self.assertTrue(i["recusada"])
        t = quedas.texto_da_interrupcao(i)
        self.assertIn("painel travado (recusou as associações)", t)
        self.assertIn("3 associações terminaram sem chegar a COMPLETED", t)
        self.assertIn("não é a moto desligada", t)
        self.assertNotIn("o painel não voltou (moto desligada?)", t)
        self.assertIn("a última interrupção, que o resumo não conta", t)

    def test_a_olhada_da_varredura_tambem_prova_que_o_painel_estava_na_lista(self):
        _, i = final(STREAMING, CALOU, WIFI_CAIU, OLHADA, *RECUSAS)
        self.assertTrue(i["recusada"])

    def test_sem_o_painel_na_varredura_e_a_moto_desligada_como_antes(self):
        # Joins that end in DISCONNECTED with no sign of the dash in the list (the phone trying the remembered network) do not say the dash is hung.
        _, i = final(STREAMING, CALOU, WIFI_CAIU, *RECUSAS)
        self.assertFalse(i["recusada"])
        self.assertIn("o painel não voltou (moto desligada?)", quedas.texto_da_interrupcao(i))

    def test_so_duas_associacoes_nao_bastam(self):
        _, i = final(STREAMING, CALOU, WIFI_CAIU, APARECEU, *RECUSAS[:2])
        self.assertEqual(2, i["recusas"])
        self.assertFalse(i["recusada"])
        self.assertEqual(3, quedas.RECUSAS_MIN)

    def test_uma_associacao_que_completou_nao_e_painel_que_recusa(self):
        _, i = final(STREAMING, CALOU, WIFI_CAIU, APARECEU, *RECUSAS, completa("10:06:30.000"))
        self.assertFalse(i["recusada"])

    def test_a_interrupcao_que_voltou_nunca_e_recusada(self):
        b = bloco(STREAMING, CALOU, WIFI_CAIU, APARECEU, *RECUSAS, linha("10:07:00.000", "session", "AUTHENTICATING → STREAMING"))
        i = quedas.interrupcoes(b, ler_registro._grupos_de_queda(b))[-1]
        self.assertFalse(i["final"])
        self.assertFalse(i["recusada"])

    def test_o_painel_unido_ao_wifi_continua_sendo_o_texto_do_unido(self):
        _, i = final(STREAMING, CALOU, WIFI_CAIU, APARECEU, *RECUSAS, linha("10:06:40.000", "wifi", "connected 'RE_****30' in 900ms"))
        self.assertIn("o painel voltou ao Wi-Fi às 10:06:40", quedas.texto_da_interrupcao(i))

    def test_a_linha_do_tempo_traz_o_texto_novo(self):
        t = "\n".join(ler_registro.linha_do_tempo(lido(projecao(STREAMING, CALOU, WIFI_CAIU, APARECEU, *RECUSAS))))
        self.assertIn("painel travado (recusou as associações)", t)
        self.assertNotIn("o painel não voltou (moto desligada?)", t)


PARA1 = linha("10:01:00.000", "stream", "video loop stop (0 frames held back before a keyframe, 0 keyframes withheld for lack of SPS/PPS)")
VOLTA1 = linha("10:01:40.000", "session", "DASH → STREAMING")
PARA2 = linha("10:06:00.000", "stream", "video loop stop (0 frames held back before a keyframe, 0 keyframes withheld for lack of SPS/PPS)")
RESUMO = linha("10:09:00.000", "projection", "resumo duration=9m00s streaming=5m00s drops dash=2 aa=0 retries dash=3 watchdogs=1 (dash-rx=1) frames=900 fps avg=3.5 min=2.8 gap max=0.5s "
                                           "dark=2/3m40s (max 3m00s) thermal max=none battery 80→80% (0) marks=0 buttons unknown=0 maneuvers unknown=0 no image=3m40s")


class ProblemasDoResumo(unittest.TestCase):
    """A linha «painel sem imagem» do resumo diz o que foi a última interrupção, a que o resumo do app conta mas o leitor tira da conta."""

    def linha(self, *meio):
        return next(x for x in ler_registro.problemas(lido(projecao(STREAMING, PARA1, VOLTA1, *meio, PARA2, RESUMO)), ()) if "painel sem imagem" in x)

    def test_a_ultima_do_painel_travado_nao_e_dita_com_a_moto_desligada(self):
        t = self.linha(CALOU, WIFI_CAIU, APARECEU, *RECUSAS)
        self.assertIn("sem contar a última, de 3 min 00 s, do painel travado (recusou as associações)", t)
        self.assertNotIn("moto desligada", t)

    def test_sem_o_painel_na_varredura_a_ultima_continua_com_a_moto_desligada(self):
        t = self.linha(CALOU, WIFI_CAIU)
        self.assertIn("sem contar a última, de 3 min 00 s, com a moto desligada", t)


if __name__ == "__main__":
    unittest.main()
