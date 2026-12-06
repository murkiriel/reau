"""Testes do `proposito.py` e do que os leitores fazem com ele (0.4.1, 30/11/2026): o modo analógico do painel e o «Sair da navegação» não são «sem imagem» nem demora. Registros
sintéticos, com números neutros.

    python -B scripts\\registro\\test_proposito.py
"""
import sys
import unittest
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import ler_registro  # noqa: E402
import proposito  # noqa: E402
import quedas  # noqa: E402
from test_ler_registro import linha, projecao  # noqa: E402
from test_ler_registro_17a import arquivo, lido  # noqa: E402

ANALOGICO = lambda hora: linha(hora, "dash", "dash screen: analog (no video)")  # noqa: E731
DIGITAL = lambda hora, depois="": linha(hora, "dash", "dash screen: digital (video)" + depois)  # noqa: E731
SAIR = lambda hora: linha(hora, "dash", "exit navigation: projection stopped: 06 05 AA and 05 56 AA sent, no flag, no card and no video until a new guidance")  # noqa: E731
SOLTO = lambda hora: linha(hora, "dash", "rider's exit released: recovery button (05 56 55, the route card and the video, a keyframe first, go again)")  # noqa: E731
ENLACE_PARADO = lambda hora: linha(hora, "dash", "new link with the projection stopped by the rider's exit: 06 05 AA and 05 56 AA said again, no navigation entry until a new guidance")  # noqa: E731
QUEDA = lambda hora: linha(hora, "wifi", "W: link lost — reconnecting in 4000ms (after 100 s on 2417 MHz; rssi -60, last dash packet 0.0 s before)")  # noqa: E731
QUEDA_ATRAS = lambda hora, atras: linha(hora, "wifi", f"W: link lost — reconnecting in 4000ms (after 100 s on 2417 MHz; rssi -60, last dash packet {atras} s before)")  # noqa: E731
STREAM = lambda hora: linha(hora, "session", "→ STREAMING")  # noqa: E731
UNIDO = lambda hora: linha(hora, "wifi", "connected 'RE_****30' in 900ms")  # noqa: E731
QUADRO = lambda hora, texto: linha(hora, "dash", texto)  # noqa: E731


def bloco(*meio):
    return ler_registro.projecoes(lido(projecao(*meio)))[0]


def periodos(*meio):
    return proposito.periodos(bloco(*meio))


def do_tipo(lista, tipo):
    return [p for p in lista if p["tipo"] == tipo]


class OsPeriodos(unittest.TestCase):
    def test_o_analogico_vai_da_linha_do_analogico_a_do_digital(self):
        p = periodos(UNIDO("10:00:03.000"), ANALOGICO("10:00:04.000"), DIGITAL("10:02:04.500", ", after 120.5 s of analog"))
        self.assertEqual(1, len(p))
        self.assertEqual(proposito.ANALOGICO_NOME, p[0]["tipo"])
        self.assertAlmostEqual(120.5, p[0]["duracao"], places=1)
        self.assertEqual("o painel voltou ao digital", p[0]["como"])

    def test_o_analogico_acaba_na_queda_do_enlace(self):
        p = periodos(ANALOGICO("10:00:04.000"), QUEDA("10:01:04.000"), DIGITAL("10:01:20.000"))
        self.assertAlmostEqual(60.0, p[0]["duracao"], places=1)
        self.assertEqual("o enlace caiu", p[0]["como"])

    def test_o_analogico_acaba_no_video_de_volta_quando_nada_antes_o_acabou(self):
        p = periodos(ANALOGICO("10:00:04.000"), linha("10:00:50.000", "projection", "video back (the dash's connection began over): Android Auto's video focus given back"))
        self.assertAlmostEqual(46.0, p[0]["duracao"], places=1)
        self.assertEqual("o vídeo voltou", p[0]["como"])

    def test_o_analogico_aberto_vai_ate_o_fim_da_projecao(self):
        p = periodos(ANALOGICO("10:00:04.000"))
        self.assertIsNone(p[0]["fim"])
        self.assertAlmostEqual(536.0, p[0]["duracao"], places=1)  # até as 10:09:00 do registro
        self.assertEqual("a projeção acabou", p[0]["como"])

    def test_a_leitura_repetida_do_digital_sem_analogico_nao_faz_periodo(self):
        self.assertEqual([], periodos(DIGITAL("10:00:04.000"), DIGITAL("10:00:09.000")))

    def test_o_sair_acaba_na_linha_de_soltura(self):
        p = periodos(SAIR("10:01:00.000"), SOLTO("10:01:40.000"))
        self.assertEqual(proposito.SAIR_NOME, p[0]["tipo"])
        self.assertAlmostEqual(40.0, p[0]["duracao"], places=1)
        self.assertEqual("o piloto abriu a navegação de novo", p[0]["como"])

    def test_o_sair_acaba_na_guiagem_nova(self):
        p = periodos(SAIR("10:01:00.000"), linha("10:01:30.000", "dash", "projection reopened by new guidance: 05 56 55, the route card and the video (a keyframe first) go again"))
        self.assertAlmostEqual(30.0, p[0]["duracao"], places=1)

    def test_o_sair_vale_com_a_linha_nova_e_com_a_antiga_que_tinha_um_trecho_entre_parenteses(self):
        # os registros de antes da 0.4.1 traziam um trecho entre parênteses depois de `projection stopped`; os de agora vão direto aos dois-pontos. O leitor casa só o começo.
        antiga = linha("10:01:00.000", "dash", "exit navigation: projection stopped (texto antigo): 06 05 AA and 05 56 AA sent, no flag, no card and no video until a new guidance")
        for sair in (SAIR("10:01:00.000"), antiga):
            p = periodos(sair, SOLTO("10:01:40.000"))
            self.assertEqual([proposito.SAIR_NOME], [x["tipo"] for x in p])
            self.assertAlmostEqual(40.0, p[0]["duracao"], places=1)

    def test_o_sair_da_build_nova_acaba_na_queda_do_enlace(self):
        # 0.4.1 (8da3f45): a parada vale só para o enlace em que foi dita.
        p = periodos(SAIR("10:01:00.000"), QUEDA("10:01:30.000"), STREAM("10:01:40.000"))
        self.assertAlmostEqual(30.0, p[0]["duracao"], places=1)
        self.assertEqual("o enlace caiu", p[0]["como"])

    def test_o_sair_da_build_antiga_e_de_proposito_so_ate_a_primeira_queda_e_depois_e_defeito(self):
        # a build de antes dizia `new link with the projection stopped…`: a parada atravessava os enlaces até o piloto abrir a navegação ou a projeção acabar. Só o trecho dentro do
        # enlace em que o Sair foi dito é escolha do piloto; o resto é o defeito, que não sai da conta do sem imagem.
        b = bloco(SAIR("10:01:00.000"), QUEDA("10:01:30.000"), STREAM("10:01:40.000"), ENLACE_PARADO("10:01:40.100"), QUEDA("10:03:00.000"))
        p = proposito.periodos(b)
        self.assertEqual([proposito.SAIR_NOME], [x["tipo"] for x in p])
        self.assertAlmostEqual(30.0, p[0]["duracao"], places=1)
        self.assertEqual("o enlace caiu", p[0]["como"])
        presos = proposito.presos(b)
        self.assertEqual(1, len(presos))
        self.assertEqual(proposito.SAIR_PRESO_NOME, presos[0]["tipo"])
        self.assertEqual("10:01:30.000", presos[0]["inicio"].hora)
        self.assertIsNone(presos[0]["fim"])
        self.assertAlmostEqual(450.0, presos[0]["duracao"], places=1)  # até as 10:09:00 do registro

    def test_o_sair_preso_da_build_antiga_acaba_na_soltura(self):
        b = bloco(SAIR("10:01:00.000"), QUEDA("10:01:30.000"), STREAM("10:01:40.000"), ENLACE_PARADO("10:01:40.100"), SOLTO("10:05:00.000"))
        self.assertAlmostEqual(30.0, proposito.periodos(b)[0]["duracao"], places=1)
        presos = proposito.presos(b)
        self.assertAlmostEqual(210.0, presos[0]["duracao"], places=1)
        self.assertEqual("o piloto abriu a navegação de novo", presos[0]["como"])

    def test_sem_a_linha_do_enlace_parado_nao_ha_sair_preso(self):
        # a build nova: o enlace seguinte entra na navegação como qualquer outro.
        self.assertEqual([], proposito.presos(bloco(SAIR("10:01:00.000"), QUEDA("10:01:30.000"), STREAM("10:01:40.000"), QUEDA("10:03:00.000"))))

    def test_a_soltura_antes_do_enlace_parado_nao_deixa_o_preso_pendente(self):
        self.assertEqual([], proposito.presos(bloco(SAIR("10:01:00.000"), QUEDA("10:01:30.000"), SOLTO("10:01:35.000"), ENLACE_PARADO("10:01:40.100"))))

    def test_um_sair_novo_fecha_o_preso(self):
        b = bloco(SAIR("10:01:00.000"), QUEDA("10:01:30.000"), ENLACE_PARADO("10:01:40.100"), SAIR("10:04:00.000"))
        presos = proposito.presos(b)
        self.assertAlmostEqual(150.0, presos[0]["duracao"], places=1)
        self.assertEqual("o piloto saiu da navegação de novo", presos[0]["como"])
        self.assertEqual(2, len(proposito.periodos(b)))

    def test_o_analogico_e_o_sair_sao_dois_periodos_que_podem_se_sobrepor(self):
        p = periodos(SAIR("10:01:00.000"), ANALOGICO("10:01:10.000"), DIGITAL("10:01:30.000"), SOLTO("10:02:00.000"))
        self.assertEqual([proposito.SAIR_NOME, proposito.ANALOGICO_NOME], [x["tipo"] for x in p])
        # onde se sobrepõem conta uma vez só
        self.assertAlmostEqual(60.0, proposito.sobreposicao(p, p[0]["inicio"].segundos, p[0]["inicio"].segundos + 60), places=1)
        self.assertAlmostEqual(60.0, proposito.sobreposicao(p, p[0]["inicio"].segundos - 10, p[0]["inicio"].segundos + 70), places=1)

    def test_a_sobreposicao_so_conta_o_que_cai_na_janela(self):
        p = periodos(ANALOGICO("10:01:00.000"), DIGITAL("10:02:00.000"))
        base = p[0]["inicio"].segundos
        self.assertAlmostEqual(0.0, proposito.sobreposicao(p, base - 30, base - 1), places=1)
        self.assertAlmostEqual(20.0, proposito.sobreposicao(p, base - 10, base + 10) * 2, places=1)  # 10 s da janela
        self.assertAlmostEqual(60.0, proposito.sobreposicao(p, base - 100, base + 100), places=1)
        self.assertAlmostEqual(0.0, proposito.sobreposicao(p, base + 61, base + 100), places=1)
        self.assertAlmostEqual(0.0, proposito.sobreposicao(p, base, base + 30, proposito.SAIR_NOME), places=1)

    def test_o_periodo_que_passa_da_meia_noite_conta_inteiro(self):
        class L:
            def __init__(self, hora, texto):
                self.hora, self.texto, self.etiqueta = hora, texto, "dash"
                h, m, s = hora.split(":")
                self.segundos = int(h) * 3600 + int(m) * 60 + float(s)

        linhas = [L("23:59:30.000", "dash screen: analog (no video)"), L("00:00:30.000", "dash screen: digital (video)")]
        p = proposito.periodos(linhas)
        self.assertAlmostEqual(60.0, p[0]["duracao"], places=1)
        self.assertAlmostEqual(50.0, proposito.sobreposicao(p, 23 * 3600 + 59 * 60 + 40.0, 40.0), places=1)  # de 23:59:40 a 00:00:30

    def test_o_que_cobre_menos_de_um_segundo_nao_e_de_proposito(self):
        p = periodos(ANALOGICO("10:01:00.000"), DIGITAL("10:02:00.000"))
        base = p[0]["inicio"].segundos
        self.assertEqual({}, proposito.por_tipo(p, base - 20, base + 0.6))
        self.assertEqual({proposito.ANALOGICO_NOME: 30.0}, proposito.por_tipo(p, base - 20, base + 30))


class AsInterrupcoes(unittest.TestCase):
    def interrupcoes(self, b):
        return quedas.interrupcoes(b, ler_registro._grupos_de_queda(b))

    def test_o_pedaco_da_queda_dentro_do_sair_de_proposito_nao_e_sem_imagem(self):
        # o último pacote do painel foi 20 s antes do aviso da queda, ainda dentro do Sair: esses 20 s são do piloto.
        b = bloco(SAIR("10:01:00.000"), QUEDA_ATRAS("10:02:00.000", "20.0"), STREAM("10:02:12.000"))
        i = self.interrupcoes(b)[0]
        self.assertAlmostEqual(32.0, i["bruto"], places=1)
        self.assertAlmostEqual(12.0, i["total"], places=1)
        self.assertEqual([proposito.SAIR_NOME], list(i["proposito"]))
        texto = quedas.texto_da_interrupcao(i)
        self.assertIn("sem imagem 12,0 s desde a queda das 10:02:00", texto)
        self.assertIn("fora da conta, de propósito: fora do mapa pelo piloto 20,0 s, de 32,0 s desde a queda", texto)

    def test_a_queda_com_o_sair_preso_da_build_antiga_continua_sem_imagem_e_diz_o_defeito(self):
        b = bloco(SAIR("10:01:00.000"), QUEDA("10:01:30.000"), STREAM("10:01:42.000"), ENLACE_PARADO("10:01:42.100"), QUEDA("10:02:00.000"), STREAM("10:02:12.000"))
        segunda = self.interrupcoes(b)[1]
        self.assertAlmostEqual(12.0, segunda["total"], places=1)
        self.assertAlmostEqual(segunda["bruto"], segunda["total"], places=1)
        self.assertEqual({}, segunda["proposito"])
        self.assertAlmostEqual(12.0, segunda["preso"], places=1)
        texto = quedas.texto_da_interrupcao(segunda)
        self.assertIn("sem imagem 12,0 s desde a queda das 10:02:00", texto)
        self.assertIn("o Sair ficou preso através das reconexões (defeito da build antiga) 12,0 s, que continuam contando como sem imagem", texto)
        self.assertAlmostEqual(12.0, self.interrupcoes(b)[0]["preso"], places=1)  # a primeira queda já é do enlace que entrou parado

    def test_a_queda_depois_do_sair_da_build_nova_continua_sem_imagem(self):
        # o enlace que caiu ENCERROU a parada: a queda seguinte é uma queda comum.
        b = bloco(SAIR("10:01:00.000"), QUEDA("10:01:30.000"), STREAM("10:01:42.000"), QUEDA("10:03:00.000"), STREAM("10:03:15.000"))
        primeira, segunda = self.interrupcoes(b)
        self.assertAlmostEqual(12.0, primeira["total"], places=1)
        self.assertEqual({}, primeira["proposito"])
        self.assertAlmostEqual(15.0, segunda["total"], places=1)
        self.assertNotIn("de propósito", quedas.texto_da_interrupcao(segunda))

    def test_a_queda_com_o_analogico_so_conta_o_que_sobra(self):
        b = bloco(ANALOGICO("10:01:00.000"), DIGITAL("10:01:20.000"), QUEDA("10:00:50.000"), STREAM("10:01:50.000"))
        i = self.interrupcoes(b)[0]
        self.assertAlmostEqual(60.0, i["bruto"], places=1)
        self.assertAlmostEqual(40.0, i["total"], places=1)
        self.assertIn("analógico 20,0 s", quedas.texto_da_interrupcao(i))

    def test_o_tempo_com_o_painel_ligado_tambem_perde_o_de_proposito(self):
        b = bloco(SAIR("10:01:00.000"), QUEDA_ATRAS("10:02:00.000", "20.0"), linha("10:02:20.000", "auth", "dash heartbeat age 90 s at the first packet"), STREAM("10:02:22.000"))
        i = self.interrupcoes(b)[0]
        self.assertAlmostEqual(42.0, i["bruto"], places=1)
        self.assertAlmostEqual(22.0, i["com_painel"], places=1)

    def test_a_linha_do_app_tambem_perde_o_de_proposito(self):
        b = bloco(SAIR("10:01:00.000"), QUEDA_ATRAS("10:02:00.000", "20.0"), STREAM("10:02:12.000"),
                  linha("10:02:12.001", "session", "image back: 32.0 s without it since the last dash packet before the loss; with the dash on: 32.0 s (it stayed on)"))
        i = self.interrupcoes(b)[0]
        self.assertEqual("app", i["origem"])
        self.assertAlmostEqual(12.0, i["total"], places=1)
        self.assertAlmostEqual(12.0, i["com_painel"], places=1)

    def test_a_ultima_interrupcao_dentro_do_sair_diz_quanto_e_de_proposito(self):
        b = bloco(STREAM("10:00:30.000"), SAIR("10:01:00.000"), QUEDA_ATRAS("10:02:00.000", "20.0"))  # (a projeção que transmitiu: a que nunca transmitiu não diz «sem imagem»)
        i = self.interrupcoes(b)[0]
        self.assertTrue(i["final"])
        texto = quedas.texto_da_interrupcao(i)
        self.assertIn("sem imagem desde a queda das 10:02:00 até o fim da projeção (420,0 s)", texto)
        self.assertIn("fora do mapa pelo piloto 20,0 s, de 440,0 s desde a queda", texto)

    def test_sem_nada_de_proposito_a_interrupcao_e_a_de_sempre(self):
        b = bloco(QUEDA("10:02:00.000"), STREAM("10:02:12.000"))
        i = self.interrupcoes(b)[0]
        self.assertEqual({}, i["proposito"])
        self.assertEqual(i["bruto"], i["total"])
        self.assertNotIn("de propósito", quedas.texto_da_interrupcao(i))


class OCartaoDeChamada(unittest.TestCase):
    def test_a_chamada_durante_o_painel_fora_de_proposito_continua_com_o_painel_fora(self):
        # o painel está sem imagem de verdade (o piloto o tirou do mapa): a chamada que cai nesse tempo diz «com o painel fora» mesmo com o tempo de propósito fora da conta.
        texto = projecao(SAIR("10:01:00.000"), QUEDA_ATRAS("10:02:00.000", "20.0"),
                         linha("10:02:05.000", "aa", "[AA] AapCards: call card in a call"), linha("10:02:06.000", "aa", "[AA] AapCards: call card in a call"),
                         linha("10:02:08.000", "aa", "[AA] AapCards: call card cleared"), STREAM("10:02:12.000"))
        linhas = ler_registro.ler([arquivo(texto)])
        avisos = [x for x in ler_registro.avisos_da_leitura([], linhas) if "cartão de chamada" in x]
        self.assertEqual(1, len(avisos), avisos)
        self.assertIn("com o painel fora (sem imagem)", avisos[0])


class OContadorQueDaAVolta(unittest.TestCase):
    def interrupcoes(self, *meio):
        b = bloco(*meio)
        return quedas.interrupcoes(b, ler_registro._grupos_de_queda(b))

    def test_a_linha_do_app_que_diz_pelo_menos_vira_pelo_menos(self):
        i = self.interrupcoes(QUEDA("10:00:00.000"), STREAM("10:05:00.000"),
                              linha("10:05:00.001", "session", "image back: 300.0 s without it since the last dash packet before the loss; with the dash on: at least 44.0 s (it came on 256.0 s into the loss)"))[0]
        self.assertTrue(i["minimo"])
        self.assertIn("pelo menos 44,0 s com o painel ligado", quedas.texto_da_interrupcao(i))

    def test_a_linha_do_app_sem_o_pelo_menos_nao_o_ganha(self):
        i = self.interrupcoes(QUEDA("10:00:00.000"), STREAM("10:00:30.000"),
                              linha("10:00:30.001", "session", "image back: 30.0 s without it since the last dash packet before the loss; with the dash on: 30.0 s (it stayed on)"))[0]
        self.assertFalse(i["minimo"])
        self.assertNotIn("pelo menos", quedas.texto_da_interrupcao(i))

    def test_o_painel_que_ficou_ligado_numa_queda_que_deu_a_volta_diz_pelo_menos(self):
        i = self.interrupcoes(QUEDA("10:00:00.000"), STREAM("10:05:00.000"),
                              linha("10:05:00.001", "session", "image back: 300.0 s without it since the last dash packet before the loss; with the dash on: at least 300.0 s (it stayed on)"))[0]
        self.assertIn("pelo menos 300,0 s com o painel ligado: o painel ficou ligado", quedas.texto_da_interrupcao(i))

    def test_a_queda_longa_de_proposito_ainda_e_longa_para_o_contador(self):
        # a conta do contador é do tempo que passou (`bruto`), não do que sobrou depois de tirar o analógico.
        b = bloco(ANALOGICO("10:00:00.500"), DIGITAL("10:04:00.000"), QUEDA("10:00:00.000"), linha("10:06:21.000", "auth", "dash heartbeat age 19 s at the first packet"),
                  STREAM("10:06:23.000"))
        i = quedas.interrupcoes(b, ler_registro._grupos_de_queda(b))[0]
        self.assertIn("pelo menos", quedas.texto_da_interrupcao(i))


class ATempoAteAImagem(unittest.TestCase):
    TEMPO_VELHO = "time to picture: 186.0 s (request→network 5.0 s, network→auth 0.5 s, auth→first keyframe 180.5 s)"
    TEMPO_NOVO = "time to picture: 6.0 s (request→network 5.0 s, network→auth 0.5 s, auth→first keyframe 0.5 s; analog screen 180.0 s not counted)"

    def linha_do_tempo(self, *meio):
        return "\n".join(ler_registro.linha_do_tempo(lido(projecao(*meio))))

    def test_o_time_to_picture_antigo_sai_sem_o_analogico(self):
        t = self.linha_do_tempo(UNIDO("10:00:03.000"), ANALOGICO("10:00:03.000"), STREAM("10:00:04.000"), DIGITAL("10:03:03.000", ", after 180.0 s of analog"),
                                QUADRO("10:03:03.500", self.TEMPO_VELHO))
        self.assertIn("10:03:03.500  tempo até a imagem 6,0 s sem o analógico (a linha do app diz 186,0 s: 180,0 s são do painel analógico, que não mostra vídeo)", t)

    def test_o_time_to_picture_novo_nao_e_descontado_de_novo(self):
        t = self.linha_do_tempo(UNIDO("10:00:03.000"), ANALOGICO("10:00:03.000"), STREAM("10:00:04.000"), DIGITAL("10:03:03.000", ", after 180.0 s of analog"),
                                QUADRO("10:03:03.500", self.TEMPO_NOVO))
        self.assertIn("10:03:03.500  tempo até a imagem 6,0 s, sem os 180,0 s do painel analógico (o app já os tirou)", t)
        self.assertNotIn("a linha do app diz", t)

    def test_o_time_to_picture_sem_analogico_nao_ganha_linha(self):
        t = self.linha_do_tempo(UNIDO("10:00:03.000"), STREAM("10:00:04.000"), QUADRO("10:00:06.000", "time to picture: 3.0 s (request→network 1.0 s, network→auth 0.5 s, auth→first keyframe 1.5 s)"))
        self.assertNotIn("tempo até a imagem", t)

    def test_o_sair_dentro_da_conexao_nao_sai_do_tempo_ate_a_imagem(self):
        # só o analógico segurado é espera que não é do app; o «Sair» é do que vem depois da imagem e o `time to picture` não o conta.
        t = self.linha_do_tempo(SAIR("10:00:00.500"), UNIDO("10:00:03.000"), STREAM("10:00:04.000"),
                                QUADRO("10:00:06.000", "time to picture: 3.0 s (request→network 1.0 s, network→auth 0.5 s, auth→first keyframe 1.5 s)"))
        self.assertNotIn("tempo até a imagem", t)

    def test_o_analogico_depois_da_imagem_nao_entra_no_tempo_ate_ela(self):
        t = self.linha_do_tempo(UNIDO("10:00:03.000"), STREAM("10:00:04.000"), QUADRO("10:00:06.000", "time to picture: 3.0 s (request→network 1.0 s, network→auth 0.5 s, auth→first keyframe 1.5 s)"),
                                ANALOGICO("10:00:30.000"), DIGITAL("10:02:00.000"))
        self.assertNotIn("tempo até a imagem", t)
        self.assertIn("painel analógico 90,0 s (até 10:02:00: o painel voltou ao digital)", t)

    def test_o_periodo_aparece_na_linha_do_tempo_na_hora_em_que_comeca(self):
        t = self.linha_do_tempo(UNIDO("10:00:03.000"), ANALOGICO("10:00:04.000"), DIGITAL("10:02:04.500", ", after 120.5 s of analog"), SAIR("10:04:00.000"), SOLTO("10:04:40.000"))
        self.assertIn("10:00:04.000  painel analógico 120,5 s (até 10:02:04: o painel voltou ao digital): sem imagem de propósito", t)
        self.assertIn("10:04:00.000  fora do mapa pelo piloto 40,0 s (até 10:04:40: o piloto abriu a navegação de novo)", t)


class OsProblemas(unittest.TestCase):
    def problemas(self, *meio):
        return [p for p in ler_registro.problemas(lido(projecao(*meio))) if "sem imagem" in p]

    def test_o_analogico_longo_entre_o_video_parar_e_voltar_nao_e_problema(self):
        # registro sem o `dark=` do resumo: o vídeo parou no analógico e só voltou com o STREAMING seguinte, 100 s depois.
        meio = (linha("10:01:00.000", "stream", "video loop stop (0 frames held back before a keyframe)"), ANALOGICO("10:01:00.100"), DIGITAL("10:02:40.000"), STREAM("10:02:40.500"))
        self.assertEqual([], self.problemas(*meio))

    def test_o_video_parado_sem_nada_de_proposito_continua_problema(self):
        meio = (linha("10:01:00.000", "stream", "video loop stop (0 frames held back before a keyframe)"), STREAM("10:02:40.500"))
        achados = self.problemas(*meio)
        self.assertEqual(1, len(achados))
        self.assertIn("100 s entre o vídeo parar (10:01:00.000) e voltar", achados[0])

    def test_o_que_sobra_depois_do_analogico_continua_problema_e_o_texto_diz_o_que_saiu(self):
        meio = (linha("10:01:00.000", "stream", "video loop stop (0 frames held back before a keyframe)"), ANALOGICO("10:01:00.000"), DIGITAL("10:01:40.000"), STREAM("10:02:40.000"))
        achados = self.problemas(*meio)
        self.assertEqual(1, len(achados))
        self.assertIn("— 60 s entre o vídeo parar (10:01:00.000) e voltar, sem contar analógico 40,0 s de propósito", achados[0])

    def resumo(self, escuro):
        return linha("10:08:00.000", "projection", f"resumo duration=7m00s streaming=6m00s drops dash=3 aa=0 retries dash=1 watchdogs=0 frames=100 fps avg=5.0 min=2.8 gap max=0.5s dark={escuro} thermal max=none")

    def test_o_dark_do_resumo_que_e_so_o_sair_de_proposito_nao_e_problema(self):
        meio = (linha("10:01:00.000", "stream", "video loop stop (0 frames held back)"), STREAM("10:01:05.000"), SAIR("10:02:00.000"),
                self.resumo("2/6m05s (max 6m00s)"))
        self.assertEqual([], self.problemas(*meio))

    def test_o_dark_do_resumo_com_uma_parte_real_diz_o_que_nao_contou(self):
        meio = (linha("10:00:10.000", "stream", "video loop stop (0 frames held back)"), STREAM("10:00:40.000"), SAIR("10:02:00.000"),
                self.resumo("2/6m30s (max 6m00s)"))
        achados = self.problemas(*meio)
        self.assertEqual(1, len(achados))
        self.assertIn("1 interrupção, 30s no total, a maior de 30s (resumo; sem contar fora do mapa pelo piloto 6 min 00 s, que o piloto quis", achados[0])

    def test_o_dark_do_resumo_com_o_sair_preso_da_build_antiga_continua_problema_e_diz_o_defeito(self):
        # o Sair preso através das reconexões não foi escolha do piloto: o `dark=` fica inteiro, com a causa dita.
        meio = (linha("10:01:00.000", "stream", "video loop stop (0 frames held back)"), SAIR("10:01:00.100"), QUEDA("10:01:30.000"), STREAM("10:01:40.000"),
                ENLACE_PARADO("10:01:40.100"), self.resumo("2/6m59s (max 6m58s)"))
        achados = [a for a in self.problemas(*meio) if "painel sem imagem —" in a]
        self.assertEqual(1, len(achados), achados)
        self.assertIn("2 interrupções, 6m59s no total, a maior de 6m58s (resumo; o Sair ficou preso através das reconexões (defeito da build antiga) 6 min 30 s (conta))", achados[0])

    def test_o_sair_preso_da_build_antiga_e_um_problema_da_leitura(self):
        meio = (SAIR("10:01:00.000"), QUEDA("10:01:30.000"), STREAM("10:01:40.000"), ENLACE_PARADO("10:01:40.100"), SOLTO("10:05:00.000"))
        achados = [p for p in ler_registro.problemas(lido(projecao(*meio))) if "Sair ficou preso" in p]
        self.assertEqual(1, len(achados))
        self.assertIn("10:01:30.000: o Sair ficou preso através das reconexões (defeito da build antiga) — 3 min 30 s sem o piloto poder voltar ao mapa", achados[0])

    def test_o_dark_do_resumo_que_nao_e_o_periodo_de_proposito_continua_problema(self):
        # o Sair de 2 min não é o maior do `dark=` (6 min): o que o resumo diz de maior não é dele e fica como está.
        meio = (linha("10:00:10.000", "stream", "video loop stop (0 frames held back)"), STREAM("10:06:10.000"), SAIR("10:06:00.000"), SOLTO("10:08:00.000"),
                self.resumo("1/6m00s (max 6m00s)"))
        achados = self.problemas(*meio)
        self.assertEqual(1, len(achados))
        self.assertIn("1 interrupção, 6m00s no total, a maior de 6m00s (resumo)", achados[0])

    def test_o_dark_do_resumo_sem_nada_de_proposito_e_o_de_sempre(self):
        meio = (linha("10:01:00.000", "stream", "video loop stop (0 frames held back)"), STREAM("10:07:00.000"), self.resumo("1/6m00s (max 6m00s)"))
        achados = self.problemas(*meio)
        self.assertEqual(1, len(achados))
        self.assertIn("1 interrupção, 6m00s no total, a maior de 6m00s (resumo)", achados[0])


if __name__ == "__main__":
    unittest.main()
