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

def CARREGADOR_2():
    return linha("10:06:34.500", "system", "charger in (usb)")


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
        bloco = ler_registro.projecoes(lido(projecao(linha("10:04:55.100", "system", "usb disconnected"), FECHOU, linha("10:05:02.000", "system", "usb disconnected"))))[0]
        fim = next(x for x in bloco if "session ended" in x.texto)
        achada = quedas.troca_de_usb(bloco, fim)
        self.assertEqual("usb disconnected", achada.texto)  # 4,9 s antes: dentro; o `usb disconnected` a 2,0 s depois também, mas o primeiro da fila vale
        depois = ler_registro.projecoes(lido(projecao(FECHOU, linha("10:05:01.500", "system", "usb disconnected"))))[0]
        self.assertEqual("usb disconnected", quedas.troca_de_usb(depois, next(x for x in depois if "session ended" in x.texto)).texto)  # 1,5 s depois: dentro dos 2 s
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
        for texto in ("charger in (ac)", "charger in (wireless)", "charger in (dock)", "charger in", "charger out", "charger out (usb)", "charger out (ac)"):
            t = linha_do_tempo(linha("10:04:59.000", "system", texto), FECHOU)
            self.assertIn("queda (Android Auto caiu)", t, texto)
            self.assertNotIn("USB", t, texto)

    def test_o_carregador_usb_o_enlace_e_a_linha_do_app_contam(self):
        for texto in ("charger in (usb)", "usb connected, configured, adb, host_connected=false", "usb disconnected"):
            self.assertIn("troca de USB", linha_do_tempo(linha("10:04:59.000", "system", texto), FECHOU), texto)

    ESPERA = linha("10:00:10.000", "aa", "[AA] AaReceiver: the USB changed 300 ms ago: no dial until it has been quiet for 3000 ms (2700 ms to go)")

    def test_num_registro_com_o_mecanismo_do_app_vale_a_linha_do_app_e_nao_o_carregador_perto(self):
        # a build que tem o mecanismo (aqui, a linha da espera pelo USB em outro ponto da projeção) escreve `ended N ms after the USB changed` quando o fim vem a menos de 1 s da troca:
        # sem a linha dela, o carregador que estava perto não fechou a sessão
        t = linha_do_tempo(self.ESPERA, CARREGADOR, FECHOU)
        self.assertIn("queda (Android Auto caiu)", t)
        self.assertNotIn("USB", t.replace("o USB", ""))  # nenhuma frase de troca de USB (a linha da espera não entra na linha do tempo)
        # com a linha do app na janela dela (1 s da linha do fim da sessão), vale
        self.assertIn("queda (Android Auto caiu por troca de USB)", linha_do_tempo(self.ESPERA, FECHOU, DO_APP))

    def test_a_linha_do_app_fora_da_janela_de_1_s_nao_conta_no_registro_do_mecanismo(self):
        longe = linha("10:05:01.500", "aa", "[AA] AaReceiver: the Android Auto session ended 105 ms after the USB changed (Android Auto closes its sessions on every USB change)")
        perto = linha("10:05:00.900", "aa", "[AA] AaReceiver: the Android Auto session ended 105 ms after the USB changed (Android Auto closes its sessions on every USB change)")
        self.assertNotIn("troca de USB", linha_do_tempo(FECHOU, longe))
        self.assertIn("troca de USB", linha_do_tempo(FECHOU, perto))

    def test_sem_o_mecanismo_do_app_a_janela_do_leitor_vale_e_com_ele_nao(self):
        bloco = ler_registro.projecoes(lido(projecao(CARREGADOR, FECHOU)))[0]
        fim = next(x for x in bloco if "session ended" in x.texto)
        self.assertEqual("charger in (usb)", quedas.troca_de_usb(bloco, fim).texto)
        com = ler_registro.projecoes(lido(projecao(self.ESPERA, CARREGADOR, FECHOU)))[0]
        self.assertIsNone(quedas.troca_de_usb(com, next(x for x in com if "session ended" in x.texto)))

    def test_cada_linha_do_mecanismo_do_app_o_liga(self):
        for texto in ("[AA] AaReceiver: the USB changed again during the wait: the count of 3000 ms starts over (2000 ms to go)", "[AA] AaReceiver: the USB has settled after a wait of 2900 ms: dialling now",
                      "[AA] AaReceiver: the USB has not stopped changing for 30000 ms: dialling Android Auto anyway",
                      "[AA] AaReceiver: waiting 2895 ms before the first dial after the USB end (the USB changed 105 ms before it)"):
            bloco = ler_registro.projecoes(lido(projecao(linha("10:00:10.000", "aa", texto), CARREGADOR, FECHOU)))[0]
            self.assertIsNone(quedas.troca_de_usb(bloco, next(x for x in bloco if "session ended" in x.texto)), texto)

    def test_o_texto_dos_sinais_diz_o_que_o_app_conta(self):
        self.assertEqual(("charger in (usb)", "usb connected", "usb disconnected"), quedas.SINAIS_DE_USB)
        self.assertEqual(1.0, quedas.JANELA_DO_APP_S)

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

    def test_sem_painel_a_outra_queda_do_wifi_depois_diz_que_nao_transmitiu_sem_dizer_que_o_painel_nao_voltou(self):
        t = linha_do_tempo(FECHOU, VOLTOU, QUEDA_DO_WIFI)
        self.assertNotIn("o painel não voltou", t)
        self.assertNotIn("o painel não entra nesta queda", t)
        self.assertIn("a projeção não chegou a transmitir ao painel, então não há imagem perdida", t)

    def test_sem_painel_outro_fim_de_sessao_do_android_auto_depois_nao_e_outra_queda(self):
        # celular-20261201-2121 (projeção com streaming=0s): o Android Auto cai, e de novo por troca de USB; o painel nunca esteve na jogada
        outro = linha("10:06:35.000", "aa", "[AA] AaReceiver: session ended (clean=false, userExit=false)")
        t = linha_do_tempo(FECHOU, VOLTOU, CARREGADOR_2(), outro)
        self.assertIn("sem transmitir ao painel: não há imagem perdida, o painel não entra nesta queda", t)
        self.assertNotIn("o painel não voltou", t)
        _, i = interrupcao(FECHOU, VOLTOU, outro)
        self.assertTrue(i["so_fim_da_sessao"])

    def test_com_o_painel_transmitindo_outro_fim_de_sessao_depois_tambem_nao_e_outra_queda_mas_o_android_auto_de_volta_e(self):
        outro = linha("10:06:35.000", "aa", "[AA] AaReceiver: session ended (clean=false, userExit=false)")
        _, i = interrupcao(STREAMING, FECHOU, outro)
        self.assertTrue(i["so_android_auto"])  # nada de Wi-Fi nem de painel calado depois, e o Android Auto não voltou
        _, i = interrupcao(STREAMING, FECHOU, VOLTOU, outro)
        self.assertFalse(i["so_android_auto"])

    def test_a_queda_do_wifi_junto_com_o_fim_da_sessao_nao_diz_que_o_painel_nao_entra(self):
        wifi = linha("10:05:00.300", "wifi", "W: link lost — reconnecting in 4000ms (after 1005 s on 2452 MHz; rssi -52, last dash packet 0.2 s before)")
        for meio in ((FECHOU, wifi), (wifi, FECHOU)):
            t = linha_do_tempo(*meio)
            self.assertNotIn("o painel não entra nesta queda", t, meio)
            self.assertNotIn("o painel não voltou", t, meio)  # projeção que nunca transmitiu: nunca diz isso
            self.assertIn("a projeção não chegou a transmitir ao painel, então não há imagem perdida", t, meio)
            t = linha_do_tempo(STREAMING, *meio)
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
