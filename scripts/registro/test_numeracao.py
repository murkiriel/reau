"""Testes do numeracao.py e do que ele põe no leitor (02/12/2026, a build de teste da 0.4.1, o caso da imagem congelada do piloto MediaTek): a numeração dos quadros (`frame_num`), as chaves do
codificador, o «Recuperar imagem do painel», a chave do vídeo leve 200/100 e a correlação de cada buraco com o que aconteceu em volta; mais as dimensões novas do `--ab`. Registros sintéticos
(sem nome de rede, endereço, coordenada ou nome de pessoa).

    python3 -B -m unittest test_numeracao     (a partir de scripts/registro)
"""
import contextlib
import io
import sys
import tempfile
import unittest
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import ab  # noqa: E402
import codificador  # noqa: E402
import ler_registro  # noqa: E402
import numeracao  # noqa: E402
from test_ab import EM_USO_PHONE, EM_USO_SW, FORMA, VIDEO, configuracao, lido, resumo  # noqa: E402
from test_fim_de_viagem import linha, projecao  # noqa: E402
from test_ler_registro import escreve  # noqa: E402

SPS = "sps: log2_max_frame_num=16 poc_type=2 num_ref_frames=1 gaps_allowed=1"
SPS_SEM_BURACOS = "sps: log2_max_frame_num=16 poc_type=2 num_ref_frames=1 gaps_allowed=0"
BURACO = "frame_num gap: 41 -> 44 (2 missing) in a P frame, 12.3 s into the stream, gaps_allowed=1"
REPETIDO = "frame_num repeated/backwards: 44 -> 44 in a P frame, 20.0 s into the stream, gaps_allowed=0"
CHAVES = "encoder keys: c2.mtk.avc.encoder: vendor parameters: 3 of 41 match [vendor.mtk.ext.venc.i.frame.control.size.min, vendor.mtk.rc.mode, qp.max]; qp-bounds=yes, intra-refresh=no"
USO = ("picture recovery at 10:05:00: video before: profile A, 3.9 fps, 391 kbps over the last 10 s, last keyframes 23000/24000/22000 B; steps: video held, 06 05=AA sent, "
       "05 56=AA sent, wait 2000 ms, 05 56=55 sent, 06 05=55 sent, route card sent, wait 150 ms, video restarted (SPS, PPS and keyframe first, then the frames)")
LEVE = "encoder: c2.android.avc.encoder light video 200/100 kbps (debug switch) 528x304 4 fps"


def com_forma(gaps, repetidos=None, forma=FORMA):
    """A linha `video shape:` como a build nova a escreve."""
    return forma + f" frame_num gaps={gaps}" + (f" repeated/backwards={repetidos}" if repetidos else "")


def parada(gaps, repetidos=None, ate="0 frames held back before a keyframe, 0 keyframes withheld for lack of SPS/PPS"):
    return f"video loop stop ({ate}, frame_num gaps={gaps}" + (f" repeated/backwards={repetidos}" if repetidos else "") + ")"


def bloco_de(*meio):
    d = tempfile.mkdtemp()
    escreve(d, "ride-20261108-100000.log", projecao(*meio))
    return ler_registro.projecoes(ler_registro.ler([d]))[0]


def texto_de(*meio, config=None):
    b = bloco_de(*meio)
    return "\n".join(numeracao.secao([b], [config] if config is not None else None))


class OSpsEOsBuracos(unittest.TestCase):
    def test_o_sps_diz_os_campos_e_se_permite_buracos(self):
        t = texto_de(linha("10:00:04.000", "stream", SPS))
        self.assertIn("SPS (10:00:04): log2_max_frame_num=16, poc_type=2, num_ref_frames=1, permite buracos de frame_num (gaps_allowed): SIM", t)
        t = texto_de(linha("10:00:04.000", "stream", SPS_SEM_BURACOS))
        self.assertIn("permite buracos de frame_num (gaps_allowed): não", t)

    def test_o_sps_repetido_igual_entra_uma_vez_e_o_diferente_entra_de_novo(self):
        a = numeracao.analise(bloco_de(linha("10:00:04.000", "stream", SPS), linha("10:05:04.000", "stream", SPS), linha("10:06:04.000", "stream", SPS_SEM_BURACOS)))
        self.assertEqual([True, False], [s["permite"] for s in a["spss"]])

    def test_a_linha_de_buraco_diz_a_hora_o_numero_o_tipo_e_os_segundos_no_fluxo(self):
        t = texto_de(linha("10:03:12.000", "stream", SPS), linha("10:03:12.500", "stream", BURACO))
        self.assertIn("10:03:12  frame_num 41 -> 44 (2 faltando) em quadro P, 12,3 s no fluxo (o SPS permite buracos)", t)

    def test_o_buraco_com_o_sps_que_nao_permite_diz_que_nao_permite(self):
        t = texto_de(linha("10:03:12.000", "stream", BURACO.replace("gaps_allowed=1", "gaps_allowed=0")))
        self.assertIn("o SPS NÃO permite buracos", t)

    def test_os_mais_n_nao_escritos_aparecem_na_linha_e_no_resumo(self):
        meio = (linha("10:03:12.000", "stream", BURACO), linha("10:03:20.000", "stream", BURACO.replace("41 -> 44", "50 -> 53") + " (+3 more gaps not written)"),
                linha("10:03:30.000", "stream", BURACO.replace("41 -> 44", "60 -> 62").replace("(2 missing)", "(1 missing)") + " (+1 more gaps not written)"))
        a = numeracao.analise(bloco_de(*meio))
        self.assertEqual([0, 3, 1], [b["nao_escritos"] for b in a["buracos"]])
        t = texto_de(*meio, linha("10:05:00.000", "stream", com_forma(9)))
        self.assertIn("mais 3 não escritos desde a linha anterior", t)
        self.assertIn("9 no total (contador do app, `frame_num gaps=`); 3 linhas escritas, 4 buracos não escritos", t)

    def test_o_numero_repetido_ou_para_tras_nao_e_quadro_pulado(self):
        b = numeracao.analise(bloco_de(linha("10:03:12.000", "stream", REPETIDO)))["buracos"][0]
        self.assertTrue(b["repetido"])
        self.assertIsNone(b["faltando"])
        self.assertEqual((44, 44), (b["de"], b["para"]))
        self.assertIn("número repetido ou para trás 44 -> 44 em quadro P, 20,0 s no fluxo", texto_de(linha("10:03:12.000", "stream", REPETIDO)))

    def test_cada_tipo_de_quadro_do_app_e_lido(self):
        for tipo in ("P", "B", "I", "SP", "SI"):
            b = numeracao.analise(bloco_de(linha("10:03:12.000", "stream", BURACO.replace("a P frame", f"a {tipo} frame"))))["buracos"]
            self.assertEqual(tipo, b[0]["tipo"])
        b = numeracao.analise(bloco_de(linha("10:03:12.000", "stream", BURACO.replace("a P frame", "an I frame"))))["buracos"]
        self.assertEqual("I", b[0]["tipo"])

    def test_o_total_vem_do_video_shape_e_do_video_loop_stop_e_diz_nenhum_com_zero(self):
        a = numeracao.analise(bloco_de(linha("10:05:00.000", "stream", com_forma(0))))
        self.assertEqual((0, 0), (a["buracos_total"], a["repetidos_total"]))
        self.assertIn("buracos de frame_num: 0 no total (contador do app, `frame_num gaps=`): nenhum", texto_de(linha("10:05:00.000", "stream", com_forma(0))))
        t = texto_de(linha("10:05:00.000", "stream", com_forma(2, 1)), linha("10:06:00.000", "stream", parada(5, 1)))
        self.assertIn("5 no total", t)
        self.assertIn("mais 1 com o número repetido ou para trás", t)

    def test_o_total_soma_os_fluxos_cada_um_com_o_seu_contador(self):
        a = numeracao.analise(bloco_de(
            linha("10:01:00.000", "stream", "video loop start: 4 fps ..."), linha("10:02:00.000", "stream", com_forma(3)), linha("10:03:00.000", "stream", parada(4)),
            linha("10:04:00.000", "stream", "video loop start: 4 fps ..."), linha("10:06:00.000", "stream", com_forma(2, 2))))
        self.assertEqual((6, 2), (a["buracos_total"], a["repetidos_total"]))  # 4 do primeiro fluxo, 2 do segundo, que não chegou ao stop

    def test_o_video_loop_start_fecha_o_fluxo_que_nao_chegou_ao_stop(self):
        a = numeracao.analise(bloco_de(linha("10:01:00.000", "stream", "video loop start: 4 fps ..."), linha("10:02:00.000", "stream", com_forma(3)),
                                       linha("10:04:00.000", "stream", "video loop start: 4 fps ..."), linha("10:06:00.000", "stream", com_forma(5))))
        self.assertEqual(8, a["buracos_total"])  # o contador do segundo fluxo, que já passa o do primeiro, não o continua

    def test_o_video_loop_stop_fecha_o_fluxo_mesmo_sem_um_start_depois(self):
        a = numeracao.analise(bloco_de(linha("10:02:00.000", "stream", com_forma(3)), linha("10:03:00.000", "stream", parada(4)), linha("10:06:00.000", "stream", com_forma(5))))
        self.assertEqual(9, a["buracos_total"])

    def test_so_o_contador_dos_repetidos_que_diminui_tambem_e_outro_fluxo(self):
        a = numeracao.analise(bloco_de(linha("10:02:00.000", "stream", com_forma(2, 3)), linha("10:07:00.000", "stream", com_forma(2, 1))))
        self.assertEqual((4, 4), (a["buracos_total"], a["repetidos_total"]))

    def test_o_contador_que_diminui_sem_video_loop_start_tambem_e_outro_fluxo(self):
        a = numeracao.analise(bloco_de(linha("10:02:00.000", "stream", com_forma(7)), linha("10:07:00.000", "stream", com_forma(1))))
        self.assertEqual(8, a["buracos_total"])

    def test_sem_o_contador_o_leitor_diz_pelo_menos_as_linhas_escritas(self):
        a = numeracao.analise(bloco_de(linha("10:03:12.000", "stream", BURACO)))
        self.assertIsNone(a["buracos_total"])
        self.assertIn("pelo menos 1 linhas escritas, e o total do app não está no registro", texto_de(linha("10:03:12.000", "stream", BURACO)))

    def test_a_linha_video_shape_com_o_total_ainda_e_lida_pelo_leitor_do_codificador(self):
        self.assertIsNotNone(codificador.FORMA.match(com_forma(3)))
        self.assertIsNotNone(codificador.FORMA.match(com_forma(3, 2)))
        self.assertIsNotNone(codificador.FORMA.match(FORMA))
        self.assertIsNone(codificador.FORMA.match(FORMA + " frame_num gaps=x"))

    def test_a_lista_mostra_so_as_primeiras_e_conta_o_resto(self):
        meio = [linha(f"10:{1 + k // 60:02d}:{k % 60:02d}.000", "stream", BURACO) for k in range(43)]
        t = texto_de(*meio)
        self.assertIn("(mais 3 linhas de buraco não listadas)", t)
        self.assertEqual(40, t.count("frame_num 41 -> 44"))


class OsLimitesDasListas(unittest.TestCase):
    def test_exatamente_o_maximo_de_buracos_nao_diz_que_cortou(self):
        meio = [linha(f"10:{1 + k // 60:02d}:{k % 60:02d}.000", "stream", BURACO) for k in range(40)]
        t = texto_de(*meio)
        self.assertNotIn("não listadas", t)
        self.assertEqual(40, t.count("frame_num 41 -> 44"))

    def test_exatamente_o_maximo_de_eventos_nao_diz_que_cortou(self):
        eventos = [linha(f"10:05:{1 + k:02d}.000", "session", "AUTHENTICATING → STREAMING") for k in range(10)]
        t = texto_de(linha("10:05:00.000", "stream", BURACO), *eventos)
        self.assertNotIn("eventos não listados", t)
        self.assertEqual(10, t.count("reconexão (→ STREAMING)"))


class AsChavesDoCodificador(unittest.TestCase):
    def test_o_resumo_das_chaves_diz_o_codec_quantas_batem_quais_e_os_recursos(self):
        t = texto_de(linha("10:00:03.000", "stream", CHAVES))
        self.assertIn("chaves do codificador: c2.mtk.avc.encoder: 3 de 41 parâmetros do fabricante tratam de taxa e qualidade "
                      "[vendor.mtk.ext.venc.i.frame.control.size.min, vendor.mtk.rc.mode, qp.max]; qp-bounds=sim, intra-refresh=não", t)

    def test_zero_que_batem_e_recurso_desconhecido(self):
        t = texto_de(linha("10:00:03.000", "stream", "encoder keys: c2.android.avc.encoder: vendor parameters: 0 of 12 match []; qp-bounds=no, intra-refresh=unknown"))
        self.assertIn("0 de 12 parâmetros do fabricante tratam de taxa e qualidade [nenhum]; qp-bounds=não, intra-refresh=não se sabe", t)

    def test_abaixo_do_api_31_e_sem_leitura(self):
        a = numeracao.analise(bloco_de(
            linha("10:00:03.000", "stream", "encoder keys: c2.x: vendor parameters: not available below API 31; qp-bounds=no, intra-refresh=no"),
            linha("10:00:04.000", "stream", "encoder keys: c2.y: vendor parameters: could not be read; qp-bounds=unknown, intra-refresh=unknown")))
        self.assertEqual([None, None], [c["batem"] for c in a["chaves"]])
        t = texto_de(linha("10:00:03.000", "stream", "encoder keys: c2.x: vendor parameters: not available below API 31; qp-bounds=no, intra-refresh=no"))
        self.assertIn("c2.x: parâmetros do fabricante: not available below API 31 (o app não leu); qp-bounds=no, intra-refresh=no", t)

    def test_o_codificador_em_uso_aparece(self):
        t = texto_de(linha("10:00:03.000", "stream", EM_USO_SW), linha("10:00:04.000", "stream", SPS))
        self.assertIn("codificador em uso: codificador do vídeo: pediu o de software do Android, abriu c2.android.avc.encoder (software)", t)


class OsUsosDoRecuperar(unittest.TestCase):
    def resposta(self, texto, hora="10:05:00"):
        return linha("10:05:30.000", "recover", f"picture recovery of {hora}: result={texto}")

    def test_o_uso_diz_os_passos_em_portugues_e_o_que_o_piloto_respondeu(self):
        t = texto_de(linha("10:05:02.000", "recover", USO), self.resposta("returned (answered)"))
        self.assertIn("Recuperar imagem do painel: 1 uso", t)
        self.assertIn("10:05:00  vídeo antes: profile A, 3.9 fps, 391 kbps over the last 10 s, last keyframes 23000/24000/22000 B; passos: vídeo parado, 06 05=AA enviado, "
                      "05 56=AA enviado, espera 2000 ms, 05 56=55 enviado, 06 05=55 enviado, cartão de rota enviado, espera 150 ms, "
                      "vídeo recomeçado (SPS, PPS e quadro-chave primeiro); resposta do piloto: a imagem VOLTOU (o piloto respondeu)", t)

    def test_a_imagem_que_nao_voltou_e_o_aperto_de_novo(self):
        t = texto_de(linha("10:05:02.000", "recover", USO), self.resposta("not returned (pressed again within 60 s)"))
        self.assertIn("a imagem NÃO voltou (apertou de novo em até 60 s)", t)

    def test_sem_resposta_e_a_resposta_que_nao_chegou_ao_registro(self):
        t = texto_de(linha("10:05:02.000", "recover", USO), self.resposta("no answer (the projection ended)"))
        self.assertIn("sem resposta do piloto (a projeção acabou antes da resposta)", t)
        t = texto_de(linha("10:05:02.000", "recover", USO))
        self.assertIn("resposta do piloto: nenhuma no registro", t)

    def test_cada_resposta_vai_para_o_uso_do_mesmo_relogio(self):
        outro = USO.replace("10:05:00", "10:07:00")
        usos = numeracao.analise(bloco_de(linha("10:05:02.000", "recover", USO), linha("10:07:02.000", "recover", outro), self.resposta("not returned (answered)", "10:07:00"),
                                          self.resposta("returned (answered)", "10:05:00")))["recuperar"]
        self.assertEqual(["returned", "not returned"], [u["resultado"] for u in usos])

    def test_duas_respostas_do_mesmo_relogio_vao_uma_para_cada_uso(self):
        usos = numeracao.analise(bloco_de(linha("10:05:02.000", "recover", USO), linha("10:05:12.000", "recover", USO), self.resposta("returned (answered)"),
                                          self.resposta("not returned (answered)")))["recuperar"]
        self.assertEqual(["returned", "not returned"], [u["resultado"] for u in usos])

    def test_o_passo_que_nao_foi_enviado_e_o_sair_que_segurou_aparecem(self):
        uso = ("picture recovery at 10:05:00: video before: profile A, 3.9 fps, 100 kbps over the last 5 s, last keyframes none yet; "
               "steps: video held, 06 05=AA NOT SENT, exit held: dash left alone, video resumed as the exit allows")
        t = texto_de(linha("10:05:02.000", "recover", uso))
        self.assertIn("06 05=AA NÃO ENVIADO, o Sair do piloto segurava a projeção: painel deixado em paz, vídeo retomado como o Sair permitir", t)

    def test_a_sequencia_interrompida_e_dita(self):
        t = texto_de(linha("10:05:02.000", "recover", USO.replace("then the frames)", "then the frames)") + "; INTERRUPTED, video restarted"))
        self.assertIn("INTERROMPIDO; vídeo antes:", t)
        self.assertNotIn("INTERRUPTED", t)
        self.assertTrue(t.split("passos: ")[1].splitlines()[0].endswith("(SPS, PPS e quadro-chave primeiro); resposta do piloto: nenhuma no registro (o registro acabou antes, ou a build não perguntou)"))

    def test_sem_navegacao_os_passos_do_cartao_saem_certos(self):
        uso = USO.replace("06 05=55 sent, route card sent", "no navigation: no 06 05=55, no route card")
        t = texto_de(linha("10:05:02.000", "recover", uso))
        self.assertIn("sem navegação: sem 06 05=55, sem cartão de rota", t)

    def test_o_nao_rodou_e_o_sair_liberado(self):
        t = texto_de(linha("10:05:02.000", "recover", "picture recovery at 10:05:00: not run, the dash is not receiving"))
        self.assertIn("10:05:00  não rodou: o painel não estava recebendo", t)
        liberado = "picture recovery at 10:06:00: the rider's exit held the projection; released, the projection opens again (no off and on sequence)"
        t = texto_de(linha("10:06:02.000", "recover", liberado), linha("10:06:30.000", "recover", "picture recovery of 10:06:00: result=returned (answered)"))
        self.assertIn("o Sair do piloto segurava a projeção: o botão a soltou", t)
        self.assertIn("a imagem VOLTOU", t)

    def test_sem_uso_diz_que_nao_usou(self):
        self.assertIn("Recuperar imagem do painel: não usado nesta projeção", texto_de(linha("10:00:04.000", "stream", SPS)))

    def test_so_a_etiqueta_recover_conta(self):
        self.assertEqual([], numeracao.analise(bloco_de(linha("10:05:02.000", "dash", USO)))["recuperar"])


class AChaveDoVideoLeve(unittest.TestCase):
    def estado(self, *meio, config=None):
        return numeracao.analise(bloco_de(*meio), config)["leve"]

    def test_a_linha_encoder_com_light_video_liga(self):
        self.assertEqual({"estado": "ligada", "kbps": (200, 100)}, self.estado(linha("10:00:03.000", "stream", LEVE)))
        t = texto_de(linha("10:00:03.000", "stream", LEVE))
        self.assertIn("chave do vídeo leve 200/100 kbps: LIGADA (200/100 kbps)", t)

    def test_a_linha_video_loop_start_tambem(self):
        e = self.estado(linha("10:00:03.000", "stream", "video loop start: 4 fps (ceiling 4), light video 200/100 kbps (debug switch), keyframe 1s fixed"))
        self.assertEqual("ligada", e["estado"])

    def test_pequenas_variacoes_do_texto_sao_aceitas(self):
        for texto in ("encoder: c2.x Light Video 200/100 kbps", "encoder: c2.x light-video: 200 / 100 kbps (debug switch)", "encoder: c2.x lightvideo 200/100",
                      "video loop start: light_video 200/100kbps"):
            self.assertEqual((200, 100), self.estado(linha("10:00:03.000", "stream", texto))["kbps"], texto)

    def test_os_numeros_diferentes_sao_lidos_como_estao(self):
        self.assertEqual((250, 120), self.estado(linha("10:00:03.000", "stream", "encoder: c2.x light video 250/120 kbps (debug switch)"))["kbps"])

    def test_o_texto_light_video_em_outra_linha_nao_conta(self):
        self.assertIsNone(self.estado(linha("10:00:03.000", "stream", "something light video 200/100 kbps"))["estado"])

    def test_a_settings_in_use_com_a_chave_liga_ou_desliga(self):
        for valor, esperado in (("true", "ligada"), ("on", "ligada"), ("false", "desligada"), ("off", "desligada")):
            self.assertEqual(esperado, numeracao.leve_da_configuracao(f"settings in use: density=180 lightVideoMode={valor} bitrateMode=CBR"), valor)
        self.assertEqual("desligada", numeracao.leve_da_configuracao("settings in use: debugLightVideo=false"))
        self.assertEqual("ligada", numeracao.leve_da_configuracao("settings in use: videoLight200100=true"))

    def test_a_settings_sem_a_chave_ou_com_valor_estranho_nao_diz_nada(self):
        self.assertIsNone(numeracao.leve_da_configuracao("settings in use: density=180 videoPace=ORIGINAL bitrateMode=CBR"))
        self.assertIsNone(numeracao.leve_da_configuracao("settings in use: lightVideo=maybe"))
        self.assertIsNone(numeracao.leve_da_configuracao(None))

    def test_a_linha_do_encoder_vale_mais_que_a_configuracao(self):
        self.assertEqual("ligada", self.estado(linha("10:00:03.000", "stream", LEVE), config="desligada")["estado"])
        self.assertEqual("desligada", self.estado(linha("10:00:03.000", "stream", SPS), config="desligada")["estado"])

    def test_sem_nada_diz_sem_dados(self):
        # O vídeo leve saiu do app (03/12/2026): sem a chave no registro a linha não existe mais, nem como «sem dados (build anterior)».
        self.assertNotIn("chave do vídeo leve", texto_de(linha("10:00:04.000", "stream", SPS)))
        self.assertIsNone(numeracao._chave_leve({"estado": None, "kbps": None}))
        self.assertIn("chave do vídeo leve 200/100 kbps: desligada", texto_de(linha("10:00:04.000", "stream", SPS), config={"leve": "desligada"}))


class ACorrelacao(unittest.TestCase):
    def buraco_com(self, *eventos, buraco_em="10:05:00.000"):
        b = bloco_de(linha(buraco_em, "stream", BURACO), *eventos)
        return numeracao.vizinhanca(b, numeracao.analise(b)["buracos"][0])

    def test_os_cinco_tipos_de_evento_entram_com_o_instante_relativo(self):
        v = self.buraco_com(
            linha("10:04:50.000", "aa-screen", "aa-screen: menu (by the picture: the app menu, from nav)"),
            linha("10:04:55.500", "stream", "nav profile: none -> FULL (data), pace 4 fps, encoder 4 fps"),
            linha("10:05:02.000", "session", "AUTHENTICATING → STREAMING"),
            linha("10:05:10.000", "error", "E: RX watchdog: dash silent 4s → link lost"),
            linha("10:05:20.000", "recover", USO))
        self.assertEqual([-10.0, -4.5, 2.0, 10.0, 20.0], [d for d, _ in v])
        textos = [e for _, e in v]
        self.assertTrue(textos[0].startswith("tela do AA muda: menu"))
        self.assertTrue(textos[1].startswith("nav profile: none -> FULL"))
        self.assertEqual("reconexão (→ STREAMING)", textos[2])
        self.assertTrue(textos[3].startswith("queda: "))
        self.assertEqual("Recuperar imagem do painel usado", textos[4])

    def test_a_janela_e_de_30_s_para_os_dois_lados(self):
        v = self.buraco_com(linha("10:04:29.000", "session", "AUTHENTICATING → STREAMING"), linha("10:04:30.000", "session", "AUTHENTICATING → STREAMING"),
                            linha("10:05:30.000", "session", "AUTHENTICATING → STREAMING"), linha("10:05:31.000", "session", "AUTHENTICATING → STREAMING"))
        self.assertEqual([-30.0, 30.0], [d for d, _ in v])

    def test_a_confirmacao_pela_imagem_nao_e_mudanca_de_tela(self):
        v = self.buraco_com(linha("10:05:01.000", "aa-screen", "aa-screen: nav confirmed by the picture (a map)"),
                            linha("10:05:02.000", "aa-screen", "aa-screen: app spotify (the picture, from none)"),
                            linha("10:05:03.000", "aa-screen", "aa-screen: apps (a select in the menu)"))
        self.assertEqual(["tela do AA muda: apps (apps (a select in the menu))"], [e for _, e in v])

    def test_a_hora_do_dia_que_da_a_volta_a_meia_noite(self):
        b = bloco_de(linha("23:59:50.000", "stream", BURACO), linha("00:00:05.000", "session", "AUTHENTICATING → STREAMING"), linha("23:59:30.000", "session", "AUTHENTICATING → STREAMING"))
        self.assertEqual([-20.0, 15.0], [d for d, _ in numeracao.vizinhanca(b, numeracao.analise(b)["buracos"][0])])

    def test_o_proprio_buraco_e_outro_buraco_nao_sao_eventos(self):
        v = self.buraco_com(linha("10:05:01.000", "stream", BURACO))
        self.assertEqual([], v)

    def test_a_secao_mostra_a_vizinhanca_ou_diz_que_nao_ha_nada(self):
        t = texto_de(linha("10:05:00.000", "stream", BURACO), linha("10:04:56.000", "stream", "nav profile: none -> FULL (data), pace 4 fps, encoder 4 fps"))
        self.assertIn("    -4,0 s  nav profile: none -> FULL (data), pace 4 fps, encoder 4 fps", t)
        t = texto_de(linha("10:05:00.000", "stream", BURACO))
        self.assertIn("nada em volta (±30 s): sem mudança de tela, nav profile, reconexão, queda nem Recuperar", t)

    def test_mais_de_dez_eventos_sao_cortados_e_contados(self):
        eventos = [linha(f"10:05:{1 + k:02d}.000", "session", "AUTHENTICATING → STREAMING") for k in range(12)]
        t = texto_de(linha("10:05:00.000", "stream", BURACO), *eventos)
        self.assertIn("(mais 2 eventos não listados)", t)

    def test_cada_buraco_tem_a_sua_vizinhanca(self):
        t = texto_de(linha("10:05:00.000", "stream", BURACO), linha("10:05:10.000", "stream", BURACO.replace("41 -> 44", "50 -> 52")),
                     linha("10:06:30.000", "stream", BURACO.replace("41 -> 44", "70 -> 72")), linha("10:05:04.000", "session", "AUTHENTICATING → STREAMING"))
        antes, depois = t.split("50 -> 52")
        self.assertIn("+4,0 s  reconexão", antes)
        self.assertIn("-6,0 s  reconexão", depois.split("70 -> 72")[0])
        self.assertIn("nada em volta", depois.split("70 -> 72")[1])


class OsRegistrosAntigos(unittest.TestCase):
    ANTIGO = (linha("10:00:03.000", "stream", EM_USO_PHONE), linha("10:00:04.000", "session", "AUTHENTICATING → STREAMING"), linha("10:05:00.000", "stream", FORMA))

    def test_a_projecao_sem_nenhuma_linha_nova_diz_sem_dados_e_nao_da_erro(self):
        t = numeracao.secao([bloco_de(*self.ANTIGO)])
        self.assertEqual(["sem dados (build anterior): a projeção não traz as linhas de frame_num, chaves do codificador nem Recuperar"], t)

    def test_varias_projecoes_antigas_dizem_uma_so_linha(self):
        b = bloco_de(*self.ANTIGO)
        self.assertEqual(["sem dados (build anterior): nenhuma das 2 projeções traz as linhas de frame_num, chaves do codificador nem Recuperar"], numeracao.secao([b, b]))

    def test_a_antiga_ao_lado_da_nova_leva_a_sua_linha_de_sem_dados_e_o_codificador(self):
        d = tempfile.mkdtemp()
        escreve(d, "ride-20261108-100000.log", projecao(*self.ANTIGO))
        escreve(d, "ride-20261108-110000.log", projecao(linha("11:00:04.000", "stream", SPS)))
        t = numeracao.secao(ler_registro.projecoes(ler_registro.ler([d])))
        self.assertIn("projeção de 10:00:01.000 (ride-20261108-100000.log): sem dados (build anterior); codificador do vídeo: pediu o do celular", t[0])
        self.assertEqual("projeção de 10:00:01.000 (ride-20261108-110000.log):", t[1])
        self.assertTrue(any("SPS (11:00:04)" in x for x in t))

    def test_a_projecao_nova_sem_buracos_diz_os_itens_sem_dados_que_faltam(self):
        t = texto_de(linha("10:00:04.000", "stream", SPS), linha("10:05:00.000", "stream", com_forma(0)))
        self.assertIn("chaves do codificador: sem dados (build anterior)", t)
        self.assertIn("nenhum", t)

    def test_sem_projecao_nada_e_dito(self):
        self.assertEqual([], numeracao.secao([]))


class ALeituraCompleta(unittest.TestCase):
    def roda(self, registro):
        d = Path(tempfile.mkdtemp())
        escreve(d, "ride-20261108-100000.log", registro)
        saida = io.StringIO()
        with contextlib.redirect_stdout(saida):
            ler_registro.main([str(d), "--tudo"])
        return saida.getvalue()

    def test_a_leitura_normal_imprime_a_secao_com_o_buraco_e_a_vizinhanca(self):
        saida = self.roda(projecao(linha("10:00:04.000", "stream", SPS), linha("10:04:56.000", "stream", "nav profile: none -> FULL (data), pace 4 fps, encoder 4 fps"),
                                   linha("10:05:00.000", "stream", BURACO), linha("10:06:00.000", "stream", com_forma(1)), linha("10:07:00.000", "recover", USO),
                                   linha("10:07:30.000", "recover", "picture recovery of 10:05:00: result=returned (answered)"), linha("10:08:00.000", "stream", CHAVES)))
        self.assertIn("VÍDEO DO PAINEL: NUMERAÇÃO E RECUPERAÇÃO", saida)
        corpo = saida.split("VÍDEO DO PAINEL: NUMERAÇÃO E RECUPERAÇÃO")[1]
        for esperado in ("frame_num 41 -> 44 (2 faltando) em quadro P, 12,3 s no fluxo", "nav profile: none -> FULL", "1 no total", "a imagem VOLTOU", "3 de 41 parâmetros"):
            self.assertIn(esperado, corpo)

    def test_a_chave_do_video_leve_da_settings_in_use_chega_a_leitura_normal(self):
        for valor, esperado in (("true", "LIGADA"), ("false", "desligada")):
            cfg = linha("10:00:02.000", "settings", f"settings in use: density=180 lightVideoMode={valor}")
            saida = self.roda(projecao(cfg, linha("10:00:04.000", "stream", SPS)))
            self.assertIn(f"chave do vídeo leve 200/100 kbps: {esperado}", saida)

    def test_o_registro_de_build_anterior_diz_sem_dados_e_sai_sem_erro(self):
        saida = self.roda(projecao(linha("10:00:03.000", "stream", EM_USO_PHONE), linha("10:05:00.000", "stream", FORMA)))
        self.assertIn("VÍDEO DO PAINEL: NUMERAÇÃO E RECUPERAÇÃO", saida)
        self.assertIn("sem dados (build anterior): a projeção não traz as linhas de frame_num", saida)
        self.assertNotIn("Traceback", saida)

    def test_a_ajuda_fala_da_secao_nova(self):
        self.assertIn("VÍDEO DO PAINEL: NUMERAÇÃO E RECUPERAÇÃO", ler_registro.__doc__)
        self.assertIn("POR CODIFICADOR E CHAVE 200/100", ler_registro.__doc__)


def sessao_da_build_nova(enc="PHONE", uso=EM_USO_PHONE, leve=None, gaps=None, kbps=(300, 500), streaming="60m00s", com_resumo=True):
    """Uma projeção com o que a build nova escreve: a chave do vídeo leve na `settings in use` (leve: true/false/None), o contador de buracos e o `kbps=` das janelas."""
    cfg = (f"settings in use: density=180 pacePackets=true videoEncoder={enc}" + (f" lightVideoMode={leve}" if leve is not None else ""))
    meio = [linha("10:00:02.000", "settings", cfg), linha("10:00:03.000", "stream", uso), linha("10:00:04.000", "session", "AUTHENTICATING → STREAMING")]
    meio += [linha(f"10:01:{k:02d}.000", "stream", VIDEO.format(t="100/200/250ms").replace("kbps=240", f"kbps={v}")) for k, v in enumerate(kbps)]
    if gaps is not None:
        meio.append(linha("10:08:58.000", "stream", com_forma(gaps)))
    if com_resumo:
        meio.append(resumo(streaming))
    return projecao(*meio)


class OKbpsMedio(unittest.TestCase):
    def test_so_as_janelas_video_fps_contam(self):
        janelas = [linha(f"10:01:0{k}.000", "stream", VIDEO.replace("kbps=240", f"kbps={v}")) for k, v in enumerate((100, 300))]
        intruso = linha("10:01:09.000", "stream", "video loop start: 4 fps ..., kbps=9999")
        self.assertEqual(200.0, numeracao.kbps_medio(bloco_de(*janelas, intruso)))
        self.assertIsNone(numeracao.kbps_medio(bloco_de(intruso)))


class OAB(unittest.TestCase):
    def test_a_sessao_nova_traz_a_chave_os_buracos_e_o_kbps_medio(self):
        _, [s] = lido(sessao_da_build_nova("SOFTWARE", EM_USO_SW, leve="true", gaps=6, kbps=(300, 500)))
        self.assertEqual(("ligada", 6, 400.0), (s["leve"], s["buracos"], s["kbps_medio"]))
        self.assertEqual(ab.SOFTWARE, s["codificador"])
        linha_da_sessao = ab._por_sessao(s)
        self.assertIn("chave 200/100 ligada; buracos de frame_num 6 (6,0/h)", linha_da_sessao)  # 60m00s de STREAMING
        self.assertIn("kbps médio 400", linha_da_sessao)

    def test_o_valor_desligado_e_o_ausente_se_separam(self):
        _, sessoes = lido(sessao_da_build_nova(leve="false", gaps=0), sessao_da_build_nova(leve=None))
        self.assertEqual(["desligada", ab.LEVE_SEM], [s["leve"] for s in sessoes])

    def test_a_sessao_de_build_anterior_diz_sem_dados_e_fica_fora_da_taxa(self):
        _, [s] = lido(sessao_da_build_nova(leve=None, gaps=None, kbps=()))
        self.assertIsNone(s["buracos"])
        self.assertIsNone(s["kbps_medio"])
        self.assertIn("buracos de frame_num sem dados (build anterior); kbps médio -", ab._por_sessao(s))

    def test_o_bloco_cruza_o_codificador_com_a_chave_e_da_os_buracos_por_hora(self):
        # PHONE sem a chave: 2 sessões de 1 h, 3 e 5 buracos → 4/h. SOFTWARE com a chave ligada: 1 sessão de 30 min, 1 buraco → 2/h.
        _, sessoes = lido(sessao_da_build_nova("PHONE", EM_USO_PHONE, "false", 3), sessao_da_build_nova("PHONE", EM_USO_PHONE, "false", 5),
                          sessao_da_build_nova("SOFTWARE", EM_USO_SW, "true", 1, streaming="30m00s"))
        t = "\n".join(ab.texto(sessoes))
        bloco = t.split("POR CODIFICADOR E CHAVE 200/100")[1]
        self.assertIn("codificador do celular + chave 200/100 desligada: 2 sessões; buracos de frame_num 8 buracos em 120,0 min = 4,00/h", bloco)
        self.assertIn("codificador de software + chave 200/100 ligada: 1 sessão; buracos de frame_num 1 buracos em 30,0 min = 2,00/h", bloco)
        self.assertLess(bloco.index("codificador do celular"), bloco.index("codificador de software"))
        self.assertIn("quadro-chave médio 31200 B (mediana das sessões); kbps médio 400", bloco)
        self.assertIn("AVISO: amostra pequena (2 sessões", bloco)

    def test_a_sessao_com_o_contador_mas_sem_resumo_fica_fora_da_taxa(self):
        _, sessoes = lido(sessao_da_build_nova("PHONE", EM_USO_PHONE, "true", 4), sessao_da_build_nova("PHONE", EM_USO_PHONE, "true", 9, com_resumo=False))
        bloco = "\n".join(ab.texto(sessoes)).split("POR CODIFICADOR E CHAVE 200/100")[1]
        self.assertIn("4 buracos em 60,0 min = 4,00/h (1 sem o contador ou o resumo, fora da conta)", bloco)

    def test_nove_sessoes_no_grupo_ainda_levam_o_aviso_de_amostra_pequena(self):
        _, sessoes = lido(*[sessao_da_build_nova("PHONE", EM_USO_PHONE, "true", 1) for _ in range(ab.AMOSTRA_MINIMA - 1)])
        bloco = "\n".join(ab.texto(sessoes)).split("POR CODIFICADOR E CHAVE 200/100")[1]
        self.assertIn("AVISO: amostra pequena (9 sessões", bloco)

    def test_dez_sessoes_no_grupo_tiram_o_aviso_de_amostra_pequena(self):
        _, sessoes = lido(*[sessao_da_build_nova("PHONE", EM_USO_PHONE, "true", 1) for _ in range(ab.AMOSTRA_MINIMA)])
        bloco = "\n".join(ab.texto(sessoes)).split("POR CODIFICADOR E CHAVE 200/100")[1]
        self.assertIn(f"{ab.AMOSTRA_MINIMA} sessões", bloco)
        self.assertNotIn("AVISO", bloco)

    def test_a_sessao_sem_o_contador_ou_sem_resumo_fica_fora_da_taxa_e_e_dita(self):
        _, sessoes = lido(sessao_da_build_nova("PHONE", EM_USO_PHONE, "true", 4), sessao_da_build_nova("PHONE", EM_USO_PHONE, "true", None))
        bloco = "\n".join(ab.texto(sessoes)).split("POR CODIFICADOR E CHAVE 200/100")[1]
        self.assertIn("4 buracos em 60,0 min = 4,00/h (1 sem o contador ou o resumo, fora da conta)", bloco)

    def test_o_grupo_sem_nenhum_contador_diz_sem_dados(self):
        _, sessoes = lido(sessao_da_build_nova("PHONE", EM_USO_PHONE, "true", None))
        bloco = "\n".join(ab.texto(sessoes)).split("POR CODIFICADOR E CHAVE 200/100")[1]
        self.assertIn("buracos de frame_num sem dados (build anterior)", bloco)

    def test_so_registro_antigo_diz_sem_dados_no_bloco_inteiro(self):
        antigo = projecao(linha("10:00:03.000", "stream", EM_USO_PHONE), linha("10:08:58.000", "stream", FORMA), resumo())
        _, sessoes = lido(antigo)
        t = ab.texto(sessoes)
        self.assertTrue(any(x.startswith("POR CODIFICADOR E CHAVE 200/100: sem dados (build anterior)") for x in t))

    def test_a_sessao_que_trocou_de_codificador_fica_no_grupo_a_parte_do_bloco(self):
        troca = "W: software encoder failed: the phone's own from now on"
        _, sessoes = lido(projecao(configuracao(True, "SOFTWARE"), linha("10:00:03.000", "stream", EM_USO_SW), linha("10:04:21.500", "stream", troca),
                                   linha("10:08:58.000", "stream", com_forma(2)), resumo()))
        bloco = "\n".join(ab.texto(sessoes)).split("POR CODIFICADOR E CHAVE 200/100")[1]
        self.assertIn(f"{ab.TROCOU} + chave 200/100 sem registro", bloco)

    def test_o_ab_pela_linha_de_comando_traz_o_bloco_novo(self):
        d = Path(tempfile.mkdtemp())
        escreve(d, "ride-20261126-100000.log", sessao_da_build_nova("SOFTWARE", EM_USO_SW, "true", 2))
        saida = io.StringIO()
        with contextlib.redirect_stdout(saida):
            codigo = ler_registro.main(["--ab", str(d)])
        self.assertEqual(0, codigo)
        self.assertIn("POR CODIFICADOR E CHAVE 200/100", saida.getvalue())
        self.assertIn("codificador de software + chave 200/100 ligada", saida.getvalue())

    def test_o_codificador_continua_o_braco_e_a_chave_nao_muda_os_bracos(self):
        _, sessoes = lido(sessao_da_build_nova("PHONE", EM_USO_PHONE, "true", 1), sessao_da_build_nova("PHONE", EM_USO_PHONE, "false", 1))
        self.assertEqual({(ab.PACE_LIGADO, ab.CELULAR)}, {ab.braco(s) for s in sessoes})


RESUMO_SEM_VIDEO = "resumo duration=37s streaming=0s drops dash=0 aa=0 retries dash=5 watchdogs=0 frames=0 fps avg=- min=- gap max=- thermal max=none battery 51→50% (-1) marks=0"
RESUMO_COM_VIDEO = "resumo duration=9m00s streaming=8m56s drops dash=0 aa=0 watchdogs=0 frames=8500 fps avg=5.9 min=5.0 gap max=0.3s thermal max=none battery 80→76% (-4) marks=1"


class AProjecaoQueNuncaTransmitiu(unittest.TestCase):
    """03/12/2026: a projeção da build nova sem painel (`streaming=0s frames=0`) saía «build anterior» em cada linha; não há vídeo, e a build não é anterior a nada."""
    SEM_VIDEO = (linha("10:00:05.000", "projection", RESUMO_SEM_VIDEO),)
    ANTIGA = (linha("10:00:03.000", "stream", EM_USO_PHONE), linha("10:00:04.000", "session", "AUTHENTICATING → STREAMING"), linha("10:00:50.000", "projection", RESUMO_COM_VIDEO))

    def test_transmitiu_pelo_resumo_e_sem_resumo_pelas_linhas_do_fluxo(self):
        self.assertFalse(numeracao.transmitiu(bloco_de(*self.SEM_VIDEO)))
        self.assertTrue(numeracao.transmitiu(bloco_de(*self.ANTIGA)))
        # sem resumo (registro cortado): o `→ STREAMING` ou uma linha do próprio vídeo
        self.assertTrue(numeracao.transmitiu(bloco_de(linha("10:00:04.000", "session", "AUTHENTICATING → STREAMING"))))
        self.assertTrue(numeracao.transmitiu(bloco_de(linha("10:00:04.000", "stream", SPS))))
        self.assertFalse(numeracao.transmitiu(bloco_de(linha("10:00:04.000", "wifi", "painel visto"))))
        # o resumo manda: `streaming=0s` e nenhum quadro é sem vídeo, mesmo com um `→ STREAMING` perdido no meio
        self.assertFalse(numeracao.transmitiu(bloco_de(linha("10:00:04.000", "session", "AUTHENTICATING → STREAMING"), *self.SEM_VIDEO)))
        # só os quadros ou só o tempo bastam
        self.assertTrue(numeracao.transmitiu(bloco_de(linha("10:00:05.000", "projection", RESUMO_SEM_VIDEO.replace("streaming=0s", "streaming=3s")))))
        self.assertTrue(numeracao.transmitiu(bloco_de(linha("10:00:05.000", "projection", RESUMO_SEM_VIDEO.replace("frames=0", "frames=12")))))

    def test_sem_nenhuma_linha_nova_diz_que_nao_transmitiu_e_nao_build_anterior(self):
        t = numeracao.secao([bloco_de(*self.SEM_VIDEO)])
        self.assertEqual(["sem vídeo nesta projeção (não transmitiu): a projeção não transmitiu vídeo"], t)
        self.assertNotIn("build anterior", "\n".join(t))

    def test_varias_projecoes_sem_video_dizem_uma_linha_so(self):
        b = bloco_de(*self.SEM_VIDEO)
        self.assertEqual(["sem vídeo nesta projeção (não transmitiu): nenhuma das 2 projeções transmitiu vídeo"], numeracao.secao([b, b]))

    def test_com_a_chave_do_video_leve_na_configuracao_cada_item_diz_sem_video_e_nenhum_diz_build_anterior(self):
        t = texto_de(*self.SEM_VIDEO, config={"leve": "ligada"})
        for esperado in ("codificador em uso: sem vídeo nesta projeção (não transmitiu)", "SPS do fluxo: sem vídeo nesta projeção (não transmitiu)",
                         "buracos de frame_num: sem vídeo nesta projeção (não transmitiu)", "chaves do codificador: sem vídeo nesta projeção (não transmitiu)",
                         "chave do vídeo leve 200/100 kbps: LIGADA"):
            self.assertIn(esperado, t)
        self.assertNotIn("build anterior", t)

    def test_a_chave_do_video_leve_sem_dado_e_sem_video_nao_tem_linha(self):
        a = numeracao.analise(bloco_de(*self.SEM_VIDEO, linha("10:00:06.000", "recover", USO)))
        self.assertTrue(a["tem_dados"])
        t = texto_de(*self.SEM_VIDEO, linha("10:00:06.000", "recover", USO))
        self.assertNotIn("chave do vídeo leve", t)
        self.assertNotIn("build anterior", t)

    def test_a_projeção_que_transmitiu_sem_as_linhas_continua_build_anterior(self):
        t = numeracao.secao([bloco_de(*self.ANTIGA)])
        self.assertEqual(["sem dados (build anterior): a projeção não traz as linhas de frame_num, chaves do codificador nem Recuperar"], t)
        # a projeção que transmitiu com a chave leve da configuração e sem as outras linhas: cada item continua «build anterior»
        t = texto_de(*self.ANTIGA, config={"leve": "desligada"})
        for esperado in ("SPS do fluxo: sem dados (build anterior)", "buracos de frame_num: sem dados (build anterior)", "chaves do codificador: sem dados (build anterior)"):
            self.assertIn(esperado, t)
        self.assertNotIn("não transmitiu", t)

    def test_uma_sem_video_e_uma_antiga_que_transmitiu_a_linha_unica_diz_quantas_nem_transmitiram(self):
        d = tempfile.mkdtemp()
        escreve(d, "ride-20261108-100000.log", projecao(*self.SEM_VIDEO))
        escreve(d, "ride-20261108-110000.log", projecao(linha("11:00:03.000", "stream", EM_USO_PHONE), linha("11:00:04.000", "session", "AUTHENTICATING → STREAMING")))
        t = numeracao.secao(ler_registro.projecoes(ler_registro.ler([d])))
        self.assertEqual(["sem dados (build anterior): nenhuma das 2 projeções traz as linhas de frame_num, chaves do codificador nem Recuperar "
                          "(1 delas nem transmitiu vídeo: sem vídeo, não é build anterior)"], t)

    def test_uma_sem_video_ao_lado_de_uma_nova_leva_a_sua_linha_de_sem_video(self):
        d = tempfile.mkdtemp()
        escreve(d, "ride-20261108-100000.log", projecao(*self.SEM_VIDEO))
        escreve(d, "ride-20261108-110000.log", projecao(linha("11:00:04.000", "stream", SPS)))
        t = numeracao.secao(ler_registro.projecoes(ler_registro.ler([d])))
        self.assertEqual("projeção de 10:00:01.000 (ride-20261108-100000.log): sem vídeo nesta projeção (não transmitiu)", t[0])
        self.assertEqual("projeção de 10:00:01.000 (ride-20261108-110000.log):", t[1])

    def test_a_leitura_completa_diz_sem_video_e_nao_build_anterior(self):
        d = Path(tempfile.mkdtemp())
        escreve(d, "ride-20261108-100000.log", projecao(linha("10:00:02.000", "settings", "settings in use: density=180 lightVideo=true"), *self.SEM_VIDEO))
        saida = io.StringIO()
        with contextlib.redirect_stdout(saida):
            ler_registro.main([str(d), "--tudo"])
        corpo = saida.getvalue().split("VÍDEO DO PAINEL: NUMERAÇÃO E RECUPERAÇÃO")[1]
        self.assertIn("sem vídeo nesta projeção (não transmitiu)", corpo)
        self.assertNotIn("build anterior", corpo)


if __name__ == "__main__":
    unittest.main()
