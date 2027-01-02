"""Duas perdas do Wi-Fi do painel antes de a imagem voltar: a primeira é a moto desligada e ligada de novo, a segunda só o Wi-Fi do painel reiniciando com ele ligado.

Cada perda é julgada com o que vem até a seguinte, o histórico do sinal é o da última linha `[link]` que o tem (a `channel:` não tem) e a idade que mostra o painel ligado desde antes
da perda não é religamento. Registros inventados (sem nome de rede, endereço, coordenada, horário ou pessoa reais).

    python3 -B -m unittest test_painel_religou_duas_perdas     (a partir de scripts/registro)
"""
import sys
import unittest
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import ler_registro  # noqa: E402
from test_a8_leitor import classe, lido, pasta_de, religou  # noqa: E402
from test_fim_de_viagem import FIRME, OSCILANDO, coleta, linha, projecao  # noqa: E402
from test_painel_sumiu_das_varreduras import com_o_painel, sem_o_painel  # noqa: E402

CANAL = "channel: dash 2412 MHz; same channel 3 (strongest -60 dBm), overlapping 20 (strongest -61 dBm); cache 5 s old"
SAIDA = "10-04 {hora} NETWORK_DISCONNECTION_EVENT local_gen=false reason=3:DEAUTH_LEAVING lastRssi=-54 lastFreq=2412\n"


def perda(hora):
    return (linha(hora, "wifi", "W: link lost — reconnecting in 4000ms (after 400 s on 2412 MHz; rssi -55, last dash packet 0.3 s before)")
            + linha(hora[:-3] + "040", "system", "bike network lost"))


def uniao(hora, idade):
    return (linha(hora, "wifi", "connected 'RE_****34' in 900ms") + linha(hora, "system", "bike network available")
            + linha(hora[:-3] + "100", "auth", f"dash heartbeat age {idade} s at the first packet"))


VARREDURAS = sem_o_painel("10:01:04.000") + sem_o_painel("10:01:19.000", n=3) + com_o_painel("10:02:17.000", 1, n=4)


def duas_perdas(sinal=FIRME, varreduras=VARREDURAS):
    """Perda às 10:01:00; painel de volta 78 s depois, ligado há 19 s (ligou 59 s depois da perda); nova perda às 10:02:49, antes de a imagem voltar, e volta com ele ligado há 58 s."""
    return projecao(
        linha("10:00:20.000", "link", sinal), linha("10:00:50.000", "link", CANAL), perda("10:01:00.000"),
        varreduras,
        uniao("10:02:18.000", 19), perda("10:02:49.000"), uniao("10:02:58.000", 58),
        linha("10:02:59.000", "session", "AUTHENTICATING → STREAMING"),
        linha("10:02:59.100", "session", "image back: 119.3 s without it since the last dash packet before the loss; with the dash on: 59.0 s (it came on 60.3 s into the loss)"))


def frases(linhas):
    return [x for x in ler_registro.linha_do_tempo(linhas) if "painel desligou" in x or "Wi-Fi do painel reiniciou" in x or "Wi-Fi do painel caiu" in x]


class DuasPerdasAntesDaImagemTest(unittest.TestCase):
    def conferir(self, linhas):
        self.assertEqual([("10:01:00", True), ("10:02:49", False)], classe(linhas))
        self.assertEqual([True, False], religou(linhas))
        primeira, segunda = frases(linhas)
        self.assertIn("10:01:00.000  painel desligou e religou", primeira)
        self.assertNotIn("painel desligou", segunda)

    def test_com_o_sinal_firme_numa_linha_link_antes_da_linha_do_canal(self):
        # Sem as varreduras, só a assinatura do sinal diz que o painel desligou.
        self.conferir(lido(pasta_de(duas_perdas(varreduras=""))))

    def test_sem_a_assinatura_do_sinal_as_varreduras_ate_a_perda_seguinte_dizem_que_desligou(self):
        linhas = lido(pasta_de(duas_perdas(sinal=OSCILANDO)))
        self.conferir(linhas)
        self.assertIn("o painel sumiu das varreduras (2 sem ele", frases(linhas)[0])

    def test_a_segunda_perda_com_varreduras_vazias_e_a_idade_de_antes_dela_nao_e_religamento(self):
        vazias = sem_o_painel("10:02:52.000", n=5) + sem_o_painel("10:02:55.000", n=6)
        texto = duas_perdas(sinal=OSCILANDO).replace(uniao("10:02:58.000", 58), vazias + uniao("10:02:58.000", 58))
        self.conferir(lido(pasta_de(texto)))

    def test_com_o_log_do_sistema_a_segunda_continua_sendo_o_wifi_que_reiniciou(self):
        dumpsys = "StaEventList:\n" + SAIDA.format(hora="10:00:59.500") + SAIDA.format(hora="10:02:48.500")
        self.conferir(lido(coleta(duas_perdas(), dumpsys=dumpsys)))


if __name__ == "__main__":
    unittest.main()
