"""A queda do Android Auto que não é do painel: a projeção sem painel que perde a sessão do Android Auto (o cabo, a troca de USB) não é
«painel sem imagem» nem «o painel não voltou (moto desligada?)», e a linha da queda diz que foi troca de USB quando o registro tem o carregador, o enlace USB ou a linha do app
(`the Android Auto session ended N ms after the USB changed`) em volta. Registros sintéticos; as linhas são as reais do registro das 22:35 de 03/12, sem nada pessoal.

    python3 -B -m unittest test_queda_do_android_auto     (from scripts/registro)
"""
import sys
import unittest
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import ler_registro  # noqa: E402
import quedas  # noqa: E402
from test_ler_registro import linha, projecao  # noqa: E402
from test_ler_registro_17a import lido  # noqa: E402

FECHOU = linha("10:05:00.000", "aa", "[AA] AaReceiver: session ended (clean=false, userExit=false)")
CARREGADOR = linha("10:04:59.000", "system", "charger in (usb)")
QUEDA_DO_WIFI = linha("10:09:00.000", "wifi", "W: link lost — reconnecting in 4000ms (after 1005 s on 2452 MHz; rssi -52, last dash packet 0.2 s before)")
VOLTOU = linha("10:05:20.000", "aa", "[AA] Handshake: Status OK sent (8). Handshake successful.")
ENLACE = linha("10:04:59.990", "system", "usb connected, not configured, adb, host_connected=false")
DO_APP = linha("10:05:00.200", "aa", "[AA] AaReceiver: the Android Auto session ended 105 ms after the USB changed (Android Auto closes its sessions on every USB change)")
STREAMING = linha("10:01:00.000", "session", "AUTHENTICATING → STREAMING")


def linha_do_tempo(*meio):
    return "\n".join(ler_registro.linha_do_tempo(lido(projecao(*meio))))


def interrupcao(*meio):
    bloco = ler_registro.projecoes(lido(projecao(*meio)))[0]
    return bloco, quedas.interrupcoes(bloco, ler_registro._grupos_de_queda(bloco))[0]


class SemPainel(unittest.TestCase):
    def test_a_queda_do_android_auto_sem_painel_nao_e_painel_sem_imagem_nem_painel_que_nao_voltou(self):
        t = linha_do_tempo(CARREGADOR, ENLACE, FECHOU, DO_APP)
        self.assertNotIn("sem imagem desde a queda", t)
        self.assertNotIn("o painel não voltou", t)
        self.assertNotIn("moto desligada", t)
        self.assertIn("o Android Auto caiu às 10:05:00 por troca de USB", t)
        self.assertIn("sem transmitir ao painel: não há imagem perdida", t)

    def test_com_os_sinais_de_usb_a_linha_da_queda_diz_troca_de_usb(self):
        for sinais in ((CARREGADOR,), (ENLACE,), (DO_APP,), (CARREGADOR, ENLACE, DO_APP)):
            self.assertIn("queda (Android Auto caiu por troca de USB)", linha_do_tempo(*sinais, FECHOU), sinais)

    def test_sem_nenhum_sinal_de_usb_a_queda_continua_so_android_auto_caiu_e_a_interrupcao_nao_fala_de_usb(self):
        t = linha_do_tempo(FECHOU)
        self.assertIn("queda (Android Auto caiu)", t)
        self.assertNotIn("USB", t)
        self.assertIn("sem transmitir ao painel: não há imagem perdida", t)
        self.assertNotIn("o painel não voltou", t)

    def test_o_sinal_de_usb_longe_demais_nao_conta(self):
        longe = linha("10:04:50.000", "system", "charger in (usb)")
        depois = linha("10:05:03.000", "system", "usb connected, configured, adb, host_connected=false")
        self.assertNotIn("USB", linha_do_tempo(longe, FECHOU, depois))

    def test_a_janela_da_troca_de_usb_e_de_5_s_antes_e_2_s_depois_do_fim_da_sessao(self):
        bloco = ler_registro.projecoes(lido(projecao(linha("10:04:55.100", "system", "charger out (usb)"), FECHOU, linha("10:05:02.000", "system", "usb disconnected"))))[0]
        fim = next(x for x in bloco if "session ended" in x.texto)
        achada = quedas.troca_de_usb(bloco, fim)
        self.assertEqual("charger out (usb)", achada.texto)  # 4,9 s antes: dentro; o `usb disconnected` a 2,0 s depois também, mas o primeiro da fila vale
        so_depois = ler_registro.projecoes(lido(projecao(FECHOU, linha("10:05:02.100", "system", "usb disconnected"))))[0]
        self.assertIsNone(quedas.troca_de_usb(so_depois, next(x for x in so_depois if "session ended" in x.texto)))
        so_antes = ler_registro.projecoes(lido(projecao(linha("10:04:54.900", "system", "charger in (usb)"), FECHOU)))[0]
        self.assertIsNone(quedas.troca_de_usb(so_antes, next(x for x in so_antes if "session ended" in x.texto)))

    def test_a_interrupcao_guarda_o_que_o_texto_precisa(self):
        _, i = interrupcao(CARREGADOR, FECHOU)
        self.assertTrue(i["final"] and i["so_android_auto"] and not i["transmitia"])
        self.assertEqual("charger in (usb)", i["usb"].texto)


class SinaisDeUsb(unittest.TestCase):
    """Os sinais são os que o app conta (`SystemEvents.changesTheUsb`): o carregador de outro tipo, ou o de uma build que não diz o tipo, não é troca de USB."""

    def test_o_carregador_que_nao_e_usb_nao_conta(self):
        for texto in ("charger in (ac)", "charger in (wireless)", "charger in (dock)", "charger in", "charger out", "charger out (ac)"):
            t = linha_do_tempo(linha("10:04:59.000", "system", texto), FECHOU)
            self.assertIn("queda (Android Auto caiu)", t, texto)
            self.assertNotIn("USB", t, texto)

    def test_o_carregador_usb_o_enlace_e_a_linha_do_app_contam(self):
        for texto in ("charger in (usb)", "charger out (usb)", "usb connected, configured, adb, host_connected=false", "usb disconnected"):
            self.assertIn("troca de USB", linha_do_tempo(linha("10:04:59.000", "system", texto), FECHOU), texto)

    def test_varios_fins_de_sessao_no_mesmo_grupo_dizem_uma_causa_so(self):
        outro = linha("10:05:08.000", "aa", "[AA] AaReceiver: session ended (clean=false, userExit=false)")
        t = linha_do_tempo(CARREGADOR, FECHOU, outro)
        self.assertIn("queda (Android Auto caiu por troca de USB)", t)
        self.assertNotIn("Android Auto caiu 8 s depois", t)
        self.assertNotIn("troca de USB, Android Auto", t)

    def test_a_troca_de_usb_renomeia_so_a_causa_do_android_auto_e_nao_a_do_wifi(self):
        wifi = linha("10:05:00.300", "wifi", "W: link lost — reconnecting in 4000ms (after 1005 s on 2452 MHz; rssi -52, last dash packet 0.2 s before)")
        t = linha_do_tempo(CARREGADOR, FECHOU, wifi)
        causa = next(x for x in t.split("\n") if "Android Auto caiu por troca de USB" in x)
        self.assertIn("Wi-Fi da moto", causa)
        self.assertEqual(1, causa.count("por troca de USB"))
        self.assertNotIn("Wi-Fi da moto por troca de USB", causa)

    def test_a_constante_da_negociacao_e_a_do_leitor(self):
        self.assertEqual(ler_registro.NEGOCIACAO_OK, quedas.NEGOCIACAO_OK)


class DepoisDaQueda(unittest.TestCase):
    """O fim da imagem que vem DEPOIS da queda do Android Auto (ele voltou e a moto desligou) não é do Android Auto: o texto antigo vale."""

    def test_o_android_auto_que_cai_volta_e_o_wifi_da_moto_cai_depois_nao_diz_que_a_sessao_nao_voltou(self):
        t = linha_do_tempo(STREAMING, CARREGADOR, FECHOU, VOLTOU, QUEDA_DO_WIFI)
        self.assertIn("o painel não voltou (moto desligada?)", t)
        self.assertNotIn("a sessão do Android Auto não voltou", t)
        self.assertNotIn("o fim da imagem não é do painel", t)

    def test_a_outra_queda_sem_o_android_auto_voltar_tambem_mantem_o_texto_antigo(self):
        t = linha_do_tempo(STREAMING, FECHOU, QUEDA_DO_WIFI)
        self.assertNotIn("a sessão do Android Auto não voltou", t)
        self.assertIn("o painel não voltou (moto desligada?)", t)

    def test_so_o_android_auto_que_cai_e_nao_volta_diz_que_a_sessao_nao_voltou(self):
        _, i = interrupcao(STREAMING, FECHOU)
        self.assertTrue(i["so_android_auto"])
        _, i = interrupcao(STREAMING, FECHOU, VOLTOU)
        self.assertFalse(i["so_android_auto"])
        _, i = interrupcao(STREAMING, FECHOU, QUEDA_DO_WIFI)
        self.assertFalse(i["so_android_auto"])

    def test_sem_painel_o_android_auto_de_volta_nao_traz_o_painel_de_volta_ao_texto(self):
        # a projeção que nunca transmitiu: o Android Auto cai, volta, e a projeção segue sem vídeo até o fim: não há imagem perdida, e o painel não entra
        t = linha_do_tempo(CARREGADOR, FECHOU, VOLTOU)
        self.assertIn("sem transmitir ao painel: não há imagem perdida", t)
        self.assertNotIn("o painel não voltou", t)
        _, i = interrupcao(FECHOU, VOLTOU)
        self.assertTrue(i["so_fim_da_sessao"])
        self.assertFalse(i["so_android_auto"])  # (com o painel transmitindo, o Android Auto de volta tira o «não voltou»)

    def test_sem_painel_a_outra_queda_depois_mantem_o_texto_antigo(self):
        t = linha_do_tempo(FECHOU, VOLTOU, QUEDA_DO_WIFI)
        self.assertNotIn("não há imagem perdida", t)
        self.assertIn("o painel não voltou (moto desligada?)", t)

    def test_a_queda_do_wifi_junto_com_o_fim_da_sessao_nao_diz_que_o_painel_nao_entra(self):
        wifi = linha("10:05:00.300", "wifi", "W: link lost — reconnecting in 4000ms (after 1005 s on 2452 MHz; rssi -52, last dash packet 0.2 s before)")
        for meio in ((FECHOU, wifi), (wifi, FECHOU)):
            t = linha_do_tempo(*meio)
            self.assertNotIn("o painel não entra nesta queda", t, meio)
            self.assertNotIn("não há imagem perdida", t, meio)
            self.assertIn("o painel não voltou (moto desligada?)", t, meio)


class AMesmaContaDeTransmitiu(unittest.TestCase):
    """`transmitia` é a `numeracao.transmitiu` (a do alarme do classificador): o resumo do app manda, e sem ele o `→ STREAMING`."""

    RESUMO_COM = linha("10:08:00.000", "session", "resumo duration=8m streaming=5m frames=900 drops dash=0 aa=1")
    RESUMO_SEM = linha("10:08:00.000", "session", "resumo duration=8m streaming=0s frames=0 drops dash=0 aa=1")

    def test_o_resumo_que_diz_que_transmitiu_vale_mesmo_sem_a_linha_streaming(self):
        _, i = interrupcao(FECHOU, self.RESUMO_COM)
        self.assertTrue(i["transmitia"])
        self.assertIn("a sessão do Android Auto não voltou", "\n".join(ler_registro.linha_do_tempo(lido(projecao(FECHOU, self.RESUMO_COM)))))

    def test_o_resumo_que_diz_que_nao_transmitiu_vale_mesmo_com_a_linha_streaming(self):
        _, i = interrupcao(STREAMING, FECHOU, self.RESUMO_SEM)
        self.assertFalse(i["transmitia"])


class ComPainel(unittest.TestCase):
    def test_o_android_auto_que_cai_por_usb_com_o_painel_transmitindo_nao_diz_que_o_painel_nao_voltou(self):
        t = linha_do_tempo(STREAMING, CARREGADOR, FECHOU, DO_APP)
        self.assertIn("sem imagem desde a queda do Android Auto das 10:05:00 por troca de USB", t)
        self.assertIn("a sessão do Android Auto não voltou", t)
        self.assertNotIn("o painel não voltou", t)
        self.assertNotIn("não há imagem perdida", t)

    def test_a_queda_do_wifi_da_moto_sem_voltar_continua_dizendo_que_o_painel_nao_voltou(self):
        queda = linha("10:05:00.000", "wifi", "W: link lost — reconnecting in 4000ms (after 1005 s on 2452 MHz; rssi -52, last dash packet 0.2 s before)")
        t = linha_do_tempo(STREAMING, queda)
        self.assertIn("o painel não voltou (moto desligada?)", t)
        self.assertNotIn("troca de USB", t)

    def test_a_queda_do_wifi_perto_de_um_carregador_nao_vira_troca_de_usb(self):
        queda = linha("10:05:00.000", "wifi", "W: link lost — reconnecting in 4000ms (after 1005 s on 2452 MHz; rssi -52, last dash packet 0.2 s before)")
        t = linha_do_tempo(STREAMING, CARREGADOR, queda)
        self.assertNotIn("troca de USB", t)
        self.assertIn("o painel não voltou (moto desligada?)", t)


if __name__ == "__main__":
    unittest.main()
