"""The reader's defects found in the log of 05/12/2026 (plan R22): synthetic logs, with the lines of the real ones and nothing personal.

1. A fall of Android Auto alone (the cable, a USB change) with the dash's Wi-Fi up has no `→ STREAMING` after it (the dash never left), so the interruption was taken to the NEXT
   `→ STREAMING` of the log, which belongs to a later fall of the dash: the pairing of one fall with the other's return («o painel religou 3227 s depois da queda das …»,
   «sem imagem 0,0 s»), and, with no later `→ STREAMING` at all, «sem imagem até o fim da projeção: o painel não voltou (moto desligada?)» for a dash that never left.
2. The «painel sem imagem» line of the resumo, with the closed interruptions that are Android Auto's, lost the «(moto desligada)» mark that the dash's own falls earn.
3. The header «N quedas» was not a wrong count (it counted the falls that are not the bike switched off, and the bike has its own count next to it) but a vague word: the falls of
   Android Auto alone by a USB change are now told apart («N quedas do Android Auto (troca de USB)»), and «N quedas» are the falls of the radio.
4. The `video loop stop` of the rider's exit (or of the analog screen) was paired with the `→ STREAMING` of a fall hours later (the loop comes back with a `video loop start` and
   no new session), so the real last interruption (the bike switched off) was kept out of the resumo's `dark=` take-away: a false «painel sem imagem». The loop that starts again closes
   the pair now, and a pair that the rider asked for from end to end is not an interruption (one that only started in the period, with the Wi-Fi lost in the middle, still is).

    python3 -B -m unittest test_leitor_0512     (from scripts/registro)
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

STREAMING = linha("10:00:00.000", "session", "AUTHENTICATING → STREAMING")
FECHOU = linha("10:02:00.000", "aa", "[AA] AaReceiver: session ended (clean=false, userExit=false)")
DO_APP = linha("10:02:00.050", "aa", "[AA] AaReceiver: the Android Auto session ended 105 ms after the USB changed (Android Auto closes its sessions on every USB change)")
VOLTOU = linha("10:02:03.000", "aa", "[AA] Handshake: Status OK sent (8). Handshake successful.")
FOCO = linha("10:02:03.500", "stream", "focus back (Android Auto asked for the projection): the first keyframe to the dash 41 ms after it (asked at 400 ms)")
# The dash's Wi-Fi vanishing with the bike (a steady signal, all at once), 3 min later, and the dash back 2 min after that.
FIRME = linha("10:04:30.000", "link", "rssi=-58 dBm tx=72 rx=72 Mbps 2.4 GHz powersave=on screen=on | last 60 s, every 5 s: rssi -58 -58 -58 -58 -58 | tx 72 72 72 72 72")
MOTO = linha("10:05:00.000", "wifi", "W: link lost — reconnecting in 4000ms (after 300 s on 2447 MHz; rssi -58, last dash packet 0.5 s before)")
MOTO_REDE = linha("10:05:00.003", "system", "bike network lost")
UNIDO = linha("10:07:00.000", "wifi", "connected 'RE_****30' in 900ms")
IDADE = linha("10:07:01.000", "auth", "dash heartbeat age 15 s at the first packet (the counter wraps at 256: it may also be a dash on for 256 s or more)")
STREAMING_2 = linha("10:07:03.000", "session", "AUTHENTICATING → STREAMING")
IMAGEM_VOLTOU = linha("10:07:03.010", "session", "image back: 122.0 s without it since the last dash packet before the loss; with the dash on: 18.0 s (it came on 104.0 s into the loss)")
RESUMO_2 = linha("10:08:30.000", "projection", "resumo duration=8m streaming=6m drops dash=1 aa=1 retries dash=1 watchdogs=0 frames=900 fps avg=5.9 min=0.0 gap max=0.5s "
                                                "dark=1/2m02s (max 2m02s) thermal max=none battery 80→80% (0) marks=0 buttons unknown=0 maneuvers unknown=0 no image=2m02s")


def bloco(*meio):
    return ler_registro.projecoes(lido(projecao(*meio)))[0]


def interrupcoes(*meio):
    b = bloco(*meio)
    return b, quedas.interrupcoes(b, ler_registro._grupos_de_queda(b))


def linha_do_tempo(*meio):
    return "\n".join(ler_registro.linha_do_tempo(lido(projecao(*meio))))


class AndroidAutoCaiESeguiu(unittest.TestCase):
    """Defect 1: the Android Auto fall with the dash up and the projection going on to the end."""

    def test_o_android_auto_que_volta_com_o_painel_unido_nao_e_o_painel_que_nao_voltou(self):
        t = linha_do_tempo(STREAMING, FECHOU, DO_APP, VOLTOU, FOCO)
        self.assertNotIn("o painel não voltou", t)
        self.assertNotIn("moto desligada?", t)
        self.assertNotIn("até o fim da projeção", t)
        self.assertIn("sem imagem 3,5 s desde a queda do Android Auto das 10:02:00 por troca de USB", t)
        self.assertIn("o painel seguiu unido", t)

    def test_a_interrupcao_acaba_na_volta_do_android_auto_e_nao_e_a_ultima(self):
        b, lista = interrupcoes(STREAMING, FECHOU, DO_APP, VOLTOU, FOCO)
        self.assertEqual(1, len(lista))
        i = lista[0]
        self.assertFalse(i["final"])
        self.assertIs(next(x for x in b if "focus back" in x.texto), i["voltou"])
        self.assertAlmostEqual(3.5, i["total"], places=1)
        self.assertEqual("android_auto", i["tipo"])
        self.assertFalse(i["so_android_auto"])
        self.assertIsNone(i["com_painel"])

    def test_sem_a_linha_do_foco_vale_o_aperto_de_mao_do_android_auto(self):
        b, lista = interrupcoes(STREAMING, FECHOU, VOLTOU)
        self.assertFalse(lista[0]["final"])
        self.assertIs(next(x for x in b if "Handshake successful" in x.texto), lista[0]["voltou"])
        self.assertAlmostEqual(3.0, lista[0]["total"], places=1)

    def test_o_android_auto_que_nao_volta_continua_sendo_a_ultima_interrupcao_e_nao_e_do_painel(self):
        _, lista = interrupcoes(STREAMING, FECHOU, DO_APP)
        self.assertTrue(lista[0]["final"])
        self.assertTrue(lista[0]["so_android_auto"])
        self.assertEqual("painel", lista[0]["tipo"])  # (the final one keeps its own text, which already says whose it is)
        self.assertIn("a sessão do Android Auto não voltou", quedas.texto_da_interrupcao(lista[0]))

    def test_a_projecao_que_nunca_transmitiu_nao_ganha_imagem_perdida(self):
        # nothing was on the dash: the Android Auto coming back is not an image coming back
        t = linha_do_tempo(FECHOU, DO_APP, VOLTOU, FOCO)
        self.assertIn("sem transmitir ao painel: não há imagem perdida", t)
        self.assertNotIn("sem imagem 3,5 s", t)

    def test_o_android_auto_que_volta_depois_da_queda_do_painel_nao_fecha_a_interrupcao_dela(self):
        # the fall of the dash comes first, 5 s later the Android Auto session also ends and returns: the group of the dash is one, the Android Auto's end is inside it
        b, lista = interrupcoes(STREAMING, FIRME, MOTO, MOTO_REDE, linha("10:05:05.000", "aa", "[AA] AaReceiver: session ended (clean=false, userExit=false)"),
                                linha("10:05:08.000", "aa", "[AA] Handshake: Status OK sent (8). Handshake successful."))
        self.assertEqual(1, len(lista))
        self.assertEqual("painel", lista[0]["tipo"])
        self.assertTrue(lista[0]["final"])


    def test_o_aperto_de_mao_sozinho_nao_deixa_a_interrupcao_como_so_android_auto(self):
        _, lista = interrupcoes(STREAMING, FECHOU, VOLTOU)
        self.assertFalse(lista[0]["so_android_auto"])

    def test_a_linha_do_foco_de_antes_do_aperto_de_mao_nao_vale(self):
        antes = linha("10:02:01.000", "stream", "focus back (Android Auto asked for the projection): the first keyframe to the dash 41 ms after it (asked at 400 ms)")
        b, lista = interrupcoes(STREAMING, FECHOU, antes, VOLTOU, FOCO)
        self.assertIs(next(x for x in b if x.hora.startswith("10:02:03.500")), lista[0]["voltou"])

    def test_so_o_foco_do_android_auto_vale_e_nao_o_do_fim_do_analogico(self):
        outro = linha("10:02:03.200", "stream", "focus back (the analog screen ended): the first keyframe to the dash 266 ms after it (asked at 400 ms)")
        b, lista = interrupcoes(STREAMING, FECHOU, VOLTOU, outro, FOCO)
        self.assertIs(next(x for x in b if x.hora.startswith("10:02:03.500")), lista[0]["voltou"])

    def test_a_linha_de_imagem_de_volta_de_outra_interrupcao_logo_depois_nao_muda_o_tempo(self):
        depois = linha("10:02:03.600", "session", "image back: 99.0 s without it since the last dash packet before the loss; with the dash on: 9.0 s (it stayed on)")
        _, lista = interrupcoes(STREAMING, FECHOU, VOLTOU, FOCO, depois)
        self.assertAlmostEqual(3.5, lista[0]["total"], places=1)
        self.assertEqual("calculado", lista[0]["origem"])

    def test_o_streaming_que_vem_antes_da_volta_do_android_auto_continua_sendo_o_fim(self):
        # the dash restarted its session (STREAMING) before the Android Auto answered again: the image came back with it, as before
        reiniciou = linha("10:02:02.000", "session", "AUTHENTICATING → STREAMING")
        _, lista = interrupcoes(STREAMING, FECHOU, reiniciou, VOLTOU, FOCO)
        self.assertEqual("10:02:02", lista[0]["voltou"].hora[:8])
        self.assertEqual("painel", lista[0]["tipo"])


class AntesDeOPainelTransmitir(unittest.TestCase):
    """Regression of the first review: the Android Auto falls and comes back BEFORE the dash ever transmitted (the dash joins minutes later): the dash had not been joined, so «o painel
    seguiu unido» is false. The `→ STREAMING` that comes after the fall does not make the projection «transmitting» at the time of it."""

    CHEGOU = linha("10:03:00.000", "session", "AUTHENTICATING → STREAMING")

    def test_a_queda_do_android_auto_antes_do_primeiro_streaming_nao_diz_que_o_painel_seguiu_unido(self):
        b, lista = interrupcoes(FECHOU, DO_APP, VOLTOU, FOCO, self.CHEGOU)
        self.assertEqual("painel", lista[0]["tipo"])
        self.assertEqual("10:03:00", lista[0]["voltou"].hora[:8])
        t = linha_do_tempo(FECHOU, DO_APP, VOLTOU, FOCO, self.CHEGOU)
        self.assertNotIn("o painel seguiu unido", t)
        self.assertNotIn("sem imagem 3,5 s desde a queda do Android Auto", t)

    def test_a_queda_depois_do_primeiro_streaming_continua_android_auto(self):
        _, lista = interrupcoes(self.CHEGOU, FECHOU, DO_APP, VOLTOU, FOCO)
        self.assertEqual("android_auto", lista[0]["tipo"])

    def test_a_linha_do_laco_de_video_antes_da_queda_tambem_diz_que_transmitia(self):
        laco = linha("10:01:00.000", "stream", "video loop start: 6 fps (ceiling 6, profile A 6 fps / 400 kbps)")
        _, lista = interrupcoes(laco, FECHOU, DO_APP, VOLTOU, FOCO)
        self.assertEqual("android_auto", lista[0]["tipo"])

    def test_cada_queda_olha_so_o_que_veio_antes_dela(self):
        # the first fall is before the first STREAMING (not the dash's), the second one is after it
        de_novo = linha("10:04:00.000", "aa", "[AA] AaReceiver: session ended (clean=false, userExit=false)")
        volta = linha("10:04:03.000", "aa", "[AA] Handshake: Status OK sent (8). Handshake successful.")
        _, lista = interrupcoes(FECHOU, VOLTOU, self.CHEGOU, de_novo, volta)
        self.assertEqual(["painel", "android_auto"], [i["tipo"] for i in lista])


class PareamentoDasQuedas(unittest.TestCase):
    """Defect 2: each fall with the return that is its own."""

    SEQUENCIA = (STREAMING, FECHOU, DO_APP, VOLTOU, FOCO, FIRME, MOTO, MOTO_REDE, UNIDO, IDADE, STREAMING_2, IMAGEM_VOLTOU)

    def test_a_queda_do_painel_leva_o_streaming_dela_e_a_do_android_auto_a_volta_dela(self):
        b, lista = interrupcoes(*self.SEQUENCIA)
        self.assertEqual(["10:02:00", "10:05:00"], [i["queda"].hora[:8] for i in lista])
        self.assertEqual(["10:02:03", "10:07:03"], [i["voltou"].hora[:8] for i in lista])
        self.assertEqual(["android_auto", "painel"], [i["tipo"] for i in lista])
        self.assertAlmostEqual(122.0, lista[1]["total"], places=1)
        self.assertEqual("app", lista[1]["origem"])

    def test_a_linha_do_tempo_nao_junta_a_volta_do_painel_com_a_queda_do_android_auto(self):
        t = linha_do_tempo(*self.SEQUENCIA)
        self.assertIn("sem imagem 122,0 s desde a queda das 10:05:00", t)
        self.assertNotIn("desde a queda das 10:02:00 (", t)  # the Android Auto's has its own words
        self.assertNotIn("sem imagem 0,0 s", t)
        unido = next(x for x in t.split("\n") if "painel ligado → unido" in x)
        self.assertIn("depois da queda das 10:05:00", unido)
        self.assertNotIn("10:02:00", unido)

    def test_a_queda_do_android_auto_dentro_da_do_painel_continua_dentro_dela(self):
        # 18:07:02 of the real log: the Android Auto's end while the dash was away, before its image came back
        meio = (STREAMING, FIRME, MOTO, MOTO_REDE, linha("10:06:30.000", "aa", "[AA] AaReceiver: session ended (clean=false, userExit=false)"),
                linha("10:06:33.000", "aa", "[AA] Handshake: Status OK sent (8). Handshake successful."), UNIDO, IDADE, STREAMING_2, IMAGEM_VOLTOU)
        _, lista = interrupcoes(*meio)
        self.assertEqual(1, len(lista))
        self.assertEqual("10:05:00", lista[0]["queda"].hora[:8])

    def test_o_android_auto_que_volta_so_depois_da_queda_do_painel_nao_fecha_a_interrupcao_antes_dela(self):
        # the Android Auto ended at 10:02:00 and its Handshake is only at 10:06 (after the dash's fall of 10:05:00): the fall of the dash is not inside a closed Android Auto interruption
        tarde = linha("10:06:00.000", "aa", "[AA] Handshake: Status OK sent (8). Handshake successful.")
        _, lista = interrupcoes(STREAMING, FECHOU, DO_APP, FIRME, MOTO, MOTO_REDE, tarde, UNIDO, IDADE, STREAMING_2, IMAGEM_VOLTOU)
        self.assertEqual("painel", lista[0]["tipo"])
        self.assertEqual("10:07:03", lista[0]["voltou"].hora[:8])

    def test_a_conexao_ao_wifi_dentro_da_interrupcao_do_android_auto_nao_a_faz_queda_do_painel(self):
        unido = linha("10:02:02.500", "wifi", "connected 'RE_****30' in 900ms")
        idade = linha("10:02:02.600", "auth", "dash heartbeat age 40 s at the first packet (the counter wraps at 256: it may also be a dash on for 256 s or more)")
        t = linha_do_tempo(STREAMING, FECHOU, DO_APP, VOLTOU, unido, idade, FOCO)
        painel = next(x for x in t.split("\n") if "painel ligado → unido" in x)
        self.assertIn("[partida]", painel)
        self.assertNotIn("o Wi-Fi caiu às 10:02:00", painel)

    def test_duas_quedas_do_android_auto_seguidas_sao_duas_interrupcoes(self):
        de_novo = linha("10:03:00.000", "aa", "[AA] AaReceiver: session ended (clean=false, userExit=false)")
        volta = linha("10:03:03.000", "aa", "[AA] Handshake: Status OK sent (8). Handshake successful.")
        _, lista = interrupcoes(STREAMING, FECHOU, VOLTOU, de_novo, volta)
        self.assertEqual(["10:02:00", "10:03:00"], [i["queda"].hora[:8] for i in lista])
        self.assertEqual([False, False], [i["final"] for i in lista])

    def test_o_android_auto_que_nao_voltou_antes_da_queda_do_painel_leva_o_streaming_dela(self):
        # no Handshake after the Android Auto's end: nothing says it came back, and the image only returns with the dash's own STREAMING (as before)
        _, lista = interrupcoes(STREAMING, FECHOU, DO_APP, FIRME, MOTO, MOTO_REDE, UNIDO, IDADE, STREAMING_2, IMAGEM_VOLTOU)
        self.assertEqual("10:02:00", lista[0]["queda"].hora[:8])
        self.assertEqual("10:07:03", lista[0]["voltou"].hora[:8])
        self.assertEqual("painel", lista[0]["tipo"])


class ProblemaDoResumo(unittest.TestCase):
    """The resumo's «painel sem imagem» of a ride with an Android Auto fall and the bike switched off and on."""

    FIM = linha("10:08:30.000", "projection", "resumo duration=8m streaming=6m drops dash=1 aa=2 retries dash=1 watchdogs=0 frames=900 fps avg=5.9 min=0.0 gap max=0.5s "
                                              "dark=1/2m02s (max 2m02s) thermal max=none battery 80→80% (0) marks=0 buttons unknown=0 maneuvers unknown=0 no image=2m02s")

    def test_a_queda_do_android_auto_no_meio_nao_tira_a_marca_da_moto_desligada(self):
        meio = (STREAMING, FECHOU, DO_APP, VOLTOU, FOCO, FIRME, MOTO, MOTO_REDE, UNIDO, IDADE, STREAMING_2, IMAGEM_VOLTOU, self.FIM)
        achados = [x for x in ler_registro.problemas(lido(projecao(*meio)), ()) if "painel sem imagem" in x]
        self.assertEqual(1, len(achados), achados)
        self.assertIn(ler_registro.MOTO_DESLIGADA, achados[0])

    def test_o_mesmo_com_o_android_auto_que_volta_depois_da_moto_e_a_ultima_interrupcao(self):
        # the bike's fall is the last one and the Android Auto came back before it: the count is the dash's, the Android Auto is not in it
        _, lista = interrupcoes(STREAMING, FECHOU, VOLTOU, FOCO, FIRME, MOTO, MOTO_REDE)
        self.assertEqual(["android_auto", "painel"], [i["tipo"] for i in lista])
        self.assertTrue(lista[1]["final"])


class CabecalhoDeQuedas(unittest.TestCase):
    """Defect 3 was the reading of the header, not the count: «N quedas» are the falls of the radio, the falls of Android Auto alone by a USB change and the bike switched off and on each have their own count."""

    def test_o_cabecalho_separa_as_quedas_das_motos_desligadas_e_religadas(self):
        saida = ler_registro._por_data_e_build(lido(projecao(STREAMING, FECHOU, DO_APP, VOLTOU, FOCO, FIRME, MOTO, MOTO_REDE, UNIDO, IDADE, STREAMING_2, IMAGEM_VOLTOU)))
        self.assertEqual(1, len(saida))
        self.assertIn(", 0 quedas, 1 queda do Android Auto (troca de USB), 1 moto desligada e religada", saida[0])

    def test_sem_queda_do_android_auto_o_trecho_nao_aparece(self):
        [saida] = ler_registro._por_data_e_build(lido(projecao(STREAMING, FIRME, MOTO, MOTO_REDE, UNIDO, IDADE, STREAMING_2, IMAGEM_VOLTOU)))
        self.assertNotIn("Android Auto", saida)
        self.assertIn(", 0 quedas, 1 moto desligada e religada", saida)

    def test_o_android_auto_sem_sinal_de_usb_continua_contando_como_queda(self):
        [saida] = ler_registro._por_data_e_build(lido(projecao(STREAMING, FECHOU, VOLTOU, FOCO)))
        self.assertIn(", 1 queda", saida)
        self.assertNotIn("Android Auto", saida)

    def test_as_tres_quedas_juntas_saem_separadas(self):
        # a fall of the radio (a weak signal, back at once: not the bike), two of Android Auto alone by USB and the bike switched off and on again
        radio = linha("10:01:00.000", "wifi", "W: link lost — reconnecting in 4000ms (after 60 s on 2447 MHz; rssi -75, last dash packet 0.5 s before)")
        radio_volta = linha("10:01:09.000", "session", "AUTHENTICATING → STREAMING")
        outra = linha("10:03:00.000", "aa", "[AA] AaReceiver: session ended (clean=false, userExit=false)")
        outra_do_app = linha("10:03:00.050", "aa", "[AA] AaReceiver: the Android Auto session ended 90 ms after the USB changed (Android Auto closes its sessions on every USB change)")
        [saida] = ler_registro._por_data_e_build(lido(projecao(STREAMING, radio, radio_volta, FECHOU, DO_APP, VOLTOU, FOCO, outra, outra_do_app,
                                                               FIRME, MOTO, MOTO_REDE, UNIDO, IDADE, STREAMING_2, IMAGEM_VOLTOU)))
        self.assertIn(", 1 queda, 2 quedas do Android Auto (troca de USB), 1 moto desligada e religada", saida)


class VideoParadoDoPiloto(unittest.TestCase):
    """Defect 4: the stop of the video loop of the rider's exit is not an interruption of the image, and the bike's last one still comes out of the resumo's `dark=`."""

    SAIR = linha("10:03:00.000", "dash", "exit navigation: projection stopped: 06 05 AA and 05 56 AA sent, no flag, no card and no video until a new guidance")
    PAROU = linha("10:03:00.150", "stream", "video loop stop (0 frames held back before a keyframe, 0 keyframes withheld for lack of SPS/PPS, frame_num gaps=0)")
    SOLTO = linha("10:03:19.000", "dash", "rider's exit released: the dash asked to open the navigation (05 56 55, the route card and the video, a keyframe first, go again)")
    RECOMECOU = linha("10:03:19.070", "stream", "video loop start: 6 fps (ceiling 6, profile A 6 fps / 400 kbps)")
    QUEDA = linha("10:07:30.000", "wifi", "W: link lost — reconnecting in 4000ms (after 600 s on 2452 MHz; rssi -63, last dash packet 0.6 s before)")
    PAROU_2 = linha("10:07:40.000", "stream", "video loop stop (0 frames held back before a keyframe, 0 keyframes withheld for lack of SPS/PPS, frame_num gaps=0)")
    FIRME_ANTES = linha("10:07:00.000", "link", "rssi=-58 dBm tx=72 rx=72 Mbps 2.4 GHz powersave=on screen=on | last 60 s, every 5 s: rssi -58 -58 -58 -58 -58 | tx 72 72 72 72 72")
    RESUMO = linha("10:08:59.000", "projection", "resumo duration=9m streaming=7m drops dash=1 aa=0 retries dash=1 watchdogs=0 frames=900 fps avg=5.9 min=0.0 gap max=0.5s "
                                                "dark=1/1m29s (max 1m29s) thermal max=none battery 80→80% (0) marks=0 buttons unknown=0 maneuvers unknown=0 no image=1m32s")

    def achados(self, *meio):
        return [x for x in ler_registro.problemas(lido(projecao(STREAMING, *meio, self.RESUMO)), ()) if "painel sem imagem" in x]

    def test_o_sair_do_piloto_seguido_da_moto_desligada_nao_e_painel_sem_imagem(self):
        self.assertEqual([], self.achados(self.SAIR, self.PAROU, self.SOLTO, self.RECOMECOU, self.FIRME_ANTES, self.QUEDA, self.PAROU_2))

    def pares(self, *meio):
        b = bloco(STREAMING, *meio)
        return [(p.hora[:8], v.hora[:8] if v else None) for p, v in ler_registro._interrupcoes_da_imagem(b)]

    def test_a_parada_do_sair_nao_entra_nas_interrupcoes_da_imagem(self):
        self.assertEqual([("10:07:40", None)], self.pares(self.SAIR, self.PAROU, self.SOLTO, self.RECOMECOU, self.QUEDA, self.PAROU_2))

    def test_o_analogico_do_painel_tambem_nao(self):
        analogico = linha("10:03:00.000", "dash", "dash screen: analog (no video)")
        digital = linha("10:03:40.000", "dash", "dash screen: digital (video), after 40.0 s of analog")
        parou = linha("10:03:00.300", "stream", "video loop stop (0 frames held back before a keyframe)")
        recomecou = linha("10:03:40.100", "stream", "video loop start: 6 fps (ceiling 6, profile A 6 fps / 400 kbps)")
        self.assertEqual([("10:07:40", None)], self.pares(analogico, parou, digital, recomecou, self.QUEDA, self.PAROU_2))

    def test_a_parada_fora_de_qualquer_periodo_de_proposito_continua_valendo(self):
        streaming = linha("10:03:30.000", "session", "AUTHENTICATING → STREAMING")
        self.assertEqual([("10:03:00", "10:03:30"), ("10:07:40", None)], self.pares(self.PAROU, streaming, self.RECOMECOU, self.PAROU_2))

    def test_o_laco_que_volta_sem_sessao_nova_fecha_a_interrupcao_e_a_parada_seguinte_conta(self):
        self.assertEqual([("10:03:00", "10:03:19"), ("10:07:40", None)], self.pares(self.PAROU, self.RECOMECOU, self.PAROU_2))

    def test_a_parada_que_o_laco_fecha_na_hora_nao_vira_de_proposito_sem_periodo(self):
        curta = linha("10:03:00.200", "stream", "video loop start: 6 fps (ceiling 6, profile A 6 fps / 400 kbps)")
        self.assertEqual([("10:03:00", "10:03:00")], self.pares(self.PAROU, curta))

    def test_o_sair_que_a_queda_do_enlace_cortou_e_a_imagem_so_voltou_com_o_streaming_e_interrupcao(self):
        # 15:20 of the old log: the rider's exit, the Wi-Fi lost in the middle of it, the dash back only with its new session
        queda = linha("10:03:10.000", "wifi", "W: link lost — reconnecting in 4000ms (after 60 s on 2452 MHz; rssi -45, last dash packet 0.1 s before)")
        streaming = linha("10:03:40.000", "session", "AUTHENTICATING → STREAMING")
        recomecou = linha("10:03:40.100", "stream", "video loop start: 6 fps (ceiling 6, profile A 6 fps / 400 kbps)")
        self.assertEqual([("10:03:00", "10:03:40")], self.pares(self.SAIR, self.PAROU, queda, streaming, recomecou))

    def test_a_folga_de_1_s_entre_o_fim_do_periodo_e_a_volta_do_laco(self):
        solto_e_volta = lambda hora: self.pares(self.SAIR, self.PAROU, self.SOLTO, linha(hora, "stream", "video loop start: 6 fps (ceiling 6, profile A 6 fps / 400 kbps)"))  # noqa: E731
        self.assertEqual([], solto_e_volta("10:03:19.900"))  # 0,9 s depois da soltura: as duas horas
        self.assertEqual([("10:03:00", "10:03:21")], solto_e_volta("10:03:21.000"))  # 2 s depois: o laço só voltou depois de a imagem já ser esperada

    def test_o_periodo_aberto_vai_ate_o_fim_da_projecao(self):
        recomecou = linha("10:08:00.000", "stream", "video loop start: 6 fps (ceiling 6, profile A 6 fps / 400 kbps)")
        self.assertEqual([], self.pares(self.SAIR, self.PAROU, recomecou))

    def test_sem_os_periodos_a_funcao_se_vira_sozinha(self):
        b = bloco(STREAMING, self.SAIR, self.PAROU, self.SOLTO, self.RECOMECOU, self.QUEDA, self.PAROU_2)
        self.assertEqual(ler_registro._interrupcoes_da_imagem(b, ler_registro.proposito.periodos(b)), ler_registro._interrupcoes_da_imagem(b))
        self.assertEqual(1, len(ler_registro._interrupcoes_da_imagem(b)))
        self.assertEqual(2, len(ler_registro._interrupcoes_da_imagem(b, [])))  # told that there are no periods, the rider's stop is one


if __name__ == "__main__":
    unittest.main()
