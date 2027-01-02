"""Quando a queda é a moto desligada e o que o leitor diz dela: a causa que o sistema vê e o painel ainda no ar depois da perda deixam a queda como queda, e cada prova que há é dita.

Registros inventados (sem nome de rede, endereço, coordenada, horário ou pessoa reais).

    python3 -B -m unittest test_painel_religou_provas     (a partir de scripts/registro)
"""
import sys
import unittest
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import ler_registro  # noqa: E402
from test_a8_leitor import classe, lido, pasta_de, religou  # noqa: E402
from test_fim_de_viagem import FIRME, coleta, linha, projecao  # noqa: E402
from test_painel_religou_duas_perdas import CANAL, SAIDA, duas_perdas, frases  # noqa: E402
from test_painel_sumiu_das_varreduras import com_o_painel, sem_o_painel  # noqa: E402


def uma_perda(*depois, silencio="0.4"):
    """Perda às 10:01:00 com o sinal firme na linha `[link]` antes da `channel:`, como nos registros; a projeção acaba às 10:09:00."""
    return projecao(
        linha("10:00:20.000", "link", FIRME), linha("10:00:50.000", "link", CANAL),
        linha("10:01:00.000", "wifi", f"W: link lost — reconnecting in 4000ms (after 300 s on 2412 MHz; rssi -55, last dash packet {silencio} s before)"),
        linha("10:01:00.040", "system", "bike network lost"), *depois)


def sistema(motivo):
    return f"StaEventList:\n10-04 10:01:00.050 NETWORK_DISCONNECTION_EVENT local_gen=false reason={motivo} lastRssi=-55 lastFreq=2412\n"


def do_sistema(texto, motivo):
    return lido(coleta(texto, dumpsys=sistema(motivo)))


def no_ar(*horas):
    return "".join(com_o_painel(hora, 1, n=n) for n, hora in enumerate(horas, 1))


def resumo(linhas):
    return next(x for x in ler_registro.linha_do_tempo(linhas) if x.startswith("10:01:00.000  ") and ("queda (" in x or "painel desligou" in x))


class MotoOuPainelTest(unittest.TestCase):
    def test_outra_causa_vista_pelo_sistema_continua_queda(self):
        linhas = do_sistema(uma_perda(silencio="9.9"), "-1:UNSPECIFIED")
        self.assertEqual([("10:01:00", False)], classe(linhas))
        self.assertIn("queda (Wi-Fi da moto)", resumo(linhas))

    def test_o_painel_no_ar_depois_da_perda_continua_queda(self):
        linhas = lido(pasta_de(uma_perda(no_ar("10:01:30.000", "10:01:44.000", "10:01:58.000"), silencio="9.9")))
        self.assertEqual([("10:01:00", False)], classe(linhas))

    def test_o_painel_visto_depois_de_faltar_nas_varreduras_ou_muito_depois_nao_desmente_o_desligamento(self):
        for depois in (sem_o_painel("10:01:04.000") + no_ar("10:02:00.000"), no_ar("10:07:00.000")):
            self.assertEqual([("10:01:00", True)], classe(lido(pasta_de(uma_perda(depois)))), depois)

    def test_o_painel_visto_logo_depois_da_perda_ainda_e_a_lembranca_da_varredura(self):
        self.assertEqual([("10:01:00", True)], classe(lido(pasta_de(uma_perda(no_ar("10:01:10.000"))))))

    def test_a_saida_vista_pelo_sistema_e_dita(self):
        linhas = do_sistema(uma_perda(), "3:DEAUTH_LEAVING")
        self.assertIn("fim de viagem, não queda (Wi-Fi da moto); o sistema registrou a saída do painel (reason 3) às 10:01:00", resumo(linhas))


class ProvasDeQuemReligouTest(unittest.TestCase):
    def test_sem_log_do_sistema_as_varreduras_sao_ditas_mesmo_com_o_sinal_firme(self):
        linhas = lido(pasta_de(duas_perdas()))
        self.assertEqual([True, False], religou(linhas))
        self.assertIn("o painel sumiu das varreduras (2 sem ele", frases(linhas)[0])
        self.assertNotIn("sem o log do sistema", frases(linhas)[0])

    def test_com_a_saida_e_as_varreduras_as_duas_sao_ditas(self):
        primeira = frases(lido(coleta(duas_perdas(), dumpsys="StaEventList:\n" + SAIDA.format(hora="10:00:59.500"))))[0]
        self.assertIn("painel desligou e religou", primeira)
        self.assertIn("(reason 3) às 10:00:59; o painel sumiu das varreduras (2 sem ele", primeira)

    def test_so_com_o_sinal_firme_e_o_que_se_diz(self):
        linhas = lido(pasta_de(duas_perdas(varreduras="")))
        self.assertIn("sem o log do sistema: o Wi-Fi estava firme e sumiu de uma vez", frases(linhas)[0])
        self.assertNotIn("varreduras (", frases(linhas)[0])
        com_saida = frases(lido(coleta(duas_perdas(varreduras=""), dumpsys="StaEventList:\n" + SAIDA.format(hora="10:00:59.500"))))[0]
        self.assertIn("(reason 3) às 10:00:59; a idade", com_saida)


if __name__ == "__main__":
    unittest.main()
