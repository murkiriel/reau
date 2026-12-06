"""O que o app faz com o painel mudo e o Wi-Fi unido (retenção do vídeo, retomada, rampa dos quadros-chave) lido do registro. Linhas sintéticas, no texto que o app escreve
(`SilenceHold.pausedLine`/`resumedLine`, `VideoLoop`): ainda não há registro real com elas."""
import sys
import unittest
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import ler_registro  # noqa: E402
import painel_mudo  # noqa: E402
from test_ler_registro import linha, projecao  # noqa: E402
from test_ler_registro_17a import lido  # noqa: E402

STREAMING = linha("10:00:00.000", "session", "AUTHENTICATING → STREAMING")


def pausa(hora, s=2, wifi=True):
    return linha(hora, "session", f"dash silent {s} s{' with the Wi-Fi joined' if wifi else ''}: video paused, heartbeat kept")


def retomada(hora, s):
    return linha(hora, "session", f"dash spoke again after the video was held {s} s: video resumes with a small keyframe, no reconnection")


def espera(hora, restam=69):
    return linha(hora, "session", f"dash quiet: staying out of its way 80 s so it can restart itself (no connection and no request of the app for its Wi-Fi until 80 s after its last datagram, {restam} s left)")


def associacoes(hora, n):
    return linha(hora, "projection", f"dash quiet: {n} association{'' if n == 1 else 's'} started while waiting")


def segurada(hora, o_que, restam):
    return linha(hora, "projection", f"dash quiet: {o_que} held back, {restam} s left of the wait for the dash to restart itself")


def fim_da_espera(hora, s=64):
    return linha(hora, "wifi", f"dash quiet: waited {s} s out of its way, the dash is tried again")


def fim_pelo_desligar(hora, s=12):
    return linha(hora, "projection", f"dash quiet: waited {s} s out of its way, ended by the rider's stop")


def ignicao(hora):
    return linha(hora, "session", "dash quiet: the phone's USB power went out around its last datagram (the ignition): no wait, it is off and not hung")


def rampa(hora, pct=40):
    return linha(hora, "stream", f"stream restart: the keyframes start at {pct} % of the bitrate and climb")


def reinicio(hora, motivo="the dash spoke again"):
    return linha(hora, "stream", f"stream restart ({motivo}): keyframe requested, output held until it comes")


def resumo(hora="10:30:00.000", streaming="29m00s"):
    return linha(hora, "projection", f"resumo duration=30m00s streaming={streaming} drops dash=0 aa=0 retries dash=0 watchdogs=0 frames=5000 fps avg=3.5 min=2.8 gap max=0.5s thermal max=none")


def bloco(*meio):
    return ler_registro.projecoes(lido(projecao(STREAMING, *meio)))[0]


class PainelMudo(unittest.TestCase):
    def test_a_espera_de_sair_da_frente_da_tarde_de_04_12(self):
        # 16:22:15 the watchdog ends the session (64 s of the 75 s left), the connection at 16:22:17 and the requests of the lost Wi-Fi are held back, the wait ends at 16:23:19.
        a = painel_mudo.analise(bloco(espera("10:01:00.000"), segurada("10:01:02.200", "the connection", 62), segurada("10:01:15.000", "the request for the dash's network", 49),
                                     fim_da_espera("10:02:09.000", 69), associacoes("10:02:09.001", 0)))
        self.assertEqual((1, [69], 0, {"the connection": 1, "the request for the dash's network": 1}, 0, [0]),
                         (a["esperas"], a["esperados_s"], a["esperas_sem_fim"], a["seguradas"], a["ignicoes"], a["associacoes"]))
        self.assertEqual("painel mudo, espera: 1 espera para o painel reiniciar sozinho (sem conexão nem pedido de Wi-Fi do app); esperou 69 s; 0 associações do Wi-Fi do celular começaram durante a espera; "
                         "tentativas seguradas: the connection ×1, the request for the dash's network ×1", painel_mudo.texto_espera(a))

    def test_as_associacoes_que_comecaram_durante_a_espera_da_manha_sao_somadas(self):
        # The morning: 08:57:41 and 08:57:51, Android's own, while the app asked for nothing.
        a = painel_mudo.analise(bloco(espera("10:01:00.000"), fim_da_espera("10:02:09.000", 69), associacoes("10:02:09.001", 2), associacoes("10:20:00.000", 1)))
        self.assertEqual([2, 1], a["associacoes"])
        self.assertIn("3 associações do Wi-Fi do celular começaram durante a espera", painel_mudo.texto_espera(a))
        self.assertNotIn("associaç", painel_mudo.texto_espera(painel_mudo.analise(bloco(espera("10:01:00.000")))))

    def test_a_espera_cortada_pelo_desligar_tem_fim_e_e_contada_a_parte(self):
        a = painel_mudo.analise(bloco(espera("10:01:00.000"), fim_pelo_desligar("10:01:12.000", 12), associacoes("10:01:12.001", 1),
                                     espera("10:05:00.000"), fim_da_espera("10:06:09.000", 69), associacoes("10:06:09.001", 0)))
        self.assertEqual((2, [12, 69], 1, 0), (a["esperas"], a["esperados_s"], a["esperas_paradas"], a["esperas_sem_fim"]))
        t = painel_mudo.texto_espera(a)
        self.assertIn("esperou 12 s, 69 s (1 encerrada pelo Desligar do piloto, não pelo fim da espera)", t)
        self.assertIn("1 associação do Wi-Fi do celular começaram durante a espera", t)
        self.assertNotIn("sem fim", t)
        self.assertNotIn("Desligar", painel_mudo.texto_espera(painel_mudo.analise(bloco(espera("10:01:00.000"), fim_da_espera("10:02:09.000", 69)))))

    def test_a_espera_que_a_projecao_deixa_sem_fim_e_a_ignicao_que_a_dispensa(self):
        a = painel_mudo.analise(bloco(espera("10:01:00.000", 65), ignicao("10:05:00.000")))
        self.assertEqual((1, [], 1, 1), (a["esperas"], a["esperados_s"], a["esperas_sem_fim"], a["ignicoes"]))
        self.assertIn("1 sem fim (a projeção acabou antes)", painel_mudo.texto_espera(a))
        self.assertIn("1 vez a ignição desligada dispensou a espera", painel_mudo.texto_espera(a))

    def test_a_espera_entra_no_resumo_da_projecao_e_sem_a_linha_nada_muda(self):
        linhas = painel_mudo.texto(bloco(espera("10:01:00.000"), fim_da_espera("10:02:04.000")))
        self.assertTrue(any(l.startswith("painel mudo, espera: 1 espera") for l in linhas), linhas)
        self.assertFalse(any("espera" in l for l in painel_mudo.texto(bloco(pausa("10:01:00.000"), retomada("10:01:03.000", 3)))))

    def test_sem_nenhuma_das_linhas_nao_diz_nada(self):
        self.assertIsNone(painel_mudo.analise(bloco(linha("10:01:00.000", "session", "algo qualquer"))))
        self.assertEqual([], painel_mudo.texto(bloco()))

    def test_conta_retencoes_retomadas_e_o_tempo_segurado_pelas_linhas_de_retomada(self):
        a = painel_mudo.analise(bloco(pausa("10:01:00.000"), retomada("10:01:04.000", 4), pausa("10:05:00.000"), retomada("10:05:03.000", 3), pausa("10:09:00.000", wifi=False), retomada("10:09:08.000", 8)))
        self.assertEqual((3, 2, 3, 15.0, 8.0, 0), (a["pausas"], a["pausas_com_wifi"], a["retomadas"], a["segurado_s"], a["maior_s"], a["sem_retomada"]))

    def test_a_retencao_sem_retomada_vai_ate_a_conexao_refeita_e_conta_a_parte(self):
        a = painel_mudo.analise(bloco(pausa("10:01:00.000"), linha("10:01:09.000", "error", "E: RX watchdog: dash silent 10s → link lost"), pausa("10:05:00.000"), retomada("10:05:02.000", 2)))
        self.assertEqual((2, 1, 11.0, 9.0, 1), (a["pausas"], a["retomadas"], a["segurado_s"], a["maior_s"], a["sem_retomada"]))

    def test_a_retencao_que_a_projecao_deixa_aberta_vai_ate_o_desligar(self):
        # The `projecao` helper closes the projection at 10:09:00: the hold lasted 8 minutes.
        a = painel_mudo.analise(bloco(pausa("10:01:00.000"), linha("10:01:07.000", "aa", "[AA] Nav: state steps=1 maneuver=STRAIGHT")))
        self.assertEqual((1, 0, 480.0, 1), (a["pausas"], a["retomadas"], a["segurado_s"], a["sem_retomada"]))

    def test_a_rampa_e_os_reinicios_por_motivo(self):
        a = painel_mudo.analise(bloco(reinicio("10:01:00.000"), rampa("10:01:00.001"), reinicio("10:02:00.000", "focus back"), rampa("10:02:00.001", 25), reinicio("10:03:00.000")))
        self.assertEqual([40, 25], a["rampas"])
        self.assertEqual({"the dash spoke again": 2, "focus back": 1}, a["reinicios"])

    NOVA = "reaction to a quiet dash: new (video held from 2 s, heartbeat kept, the session redone after 10 s of silence)"
    ANTIGA = "reaction to a quiet dash: old (video not held, the session redone after 4 s of silence)"

    def test_a_reacao_que_vale_e_a_linha_do_app_e_na_falta_dela_a_chave_dos_ajustes(self):
        a = painel_mudo.analise(bloco(linha("10:00:02.000", "session", self.NOVA)))
        self.assertEqual(["nova (video held from 2 s, heartbeat kept, the session redone after 10 s of silence)"], a["reacoes"])
        a = painel_mudo.analise(bloco(linha("10:00:02.000", "session", self.ANTIGA)))
        self.assertEqual(["antiga (video not held, the session redone after 4 s of silence)"], a["reacoes"])
        a = painel_mudo.analise(bloco(linha("10:00:02.000", "settings", "settings in use: density=200 quietReaction=true videoEncoder=SOFTWARE")))
        self.assertEqual(["nova (pela chave quietReaction)"], a["reacoes"])
        a = painel_mudo.analise(bloco(linha("10:00:02.000", "settings", "settings in use: density=200 quietReaction=false")))
        self.assertEqual(["antiga (pela chave quietReaction)"], a["reacoes"])

    def test_a_mesma_reacao_dita_duas_vezes_conta_uma_e_a_que_muda_vem_em_ordem(self):
        a = painel_mudo.analise(bloco(linha("10:00:30.000", "session", self.NOVA), linha("10:01:30.000", "session", self.NOVA), linha("10:02:30.000", "session", self.ANTIGA)))
        self.assertEqual(2, len(a["reacoes"]))
        t = painel_mudo.texto(bloco(linha("10:00:30.000", "session", self.NOVA), linha("10:02:30.000", "session", self.ANTIGA)))[0]
        self.assertTrue(t.startswith("reação ao painel mudo que valia: nova ("), t)
        self.assertTrue(t.endswith("(mudou durante a projeção)"), t)
        self.assertIn(" → antiga (", t)

    def test_a_linha_do_app_e_a_chave_dos_ajustes_da_mesma_reacao_nao_sao_uma_mudanca(self):
        # Registro de 04/12/2026: a `settings in use:` diz quietReaction=true e a linha do app diz `new (...)`: as duas são a reação nova, e o texto não diz "mudou".
        chave = linha("10:00:01.000", "settings", "settings in use: density=200 quietReaction=true videoEncoder=SOFTWARE")
        a = painel_mudo.analise(bloco(chave, linha("10:00:02.000", "session", self.NOVA)))
        texto_do_app = "nova (video held from 2 s, heartbeat kept, the session redone after 10 s of silence)"
        self.assertEqual([texto_do_app], a["reacoes"])  # a linha do app, que diz mais, fica no lugar da chave
        for ordem in ((chave, linha("10:00:02.000", "session", self.NOVA)), (linha("10:00:02.000", "session", self.NOVA), chave)):
            t = painel_mudo.texto(bloco(*ordem))[0]
            self.assertEqual(f"reação ao painel mudo que valia: {texto_do_app}", t)
        self.assertEqual(["nova (pela chave quietReaction)"], painel_mudo.analise(bloco(chave, chave))["reacoes"])  # só a chave, duas vezes: uma só
        outra = "reaction to a quiet dash: new (video held from 3 s, heartbeat kept, the session redone after 12 s of silence)"
        a = painel_mudo.analise(bloco(linha("10:00:02.000", "session", self.NOVA), linha("10:00:03.000", "session", outra)))
        self.assertEqual([texto_do_app], a["reacoes"])  # duas linhas do app da mesma reação: fica a primeira

    def test_a_chave_que_contradiz_a_linha_do_app_e_uma_mudanca(self):
        t = painel_mudo.texto(bloco(linha("10:00:02.000", "session", self.NOVA), linha("10:00:03.000", "settings", "settings in use: density=200 quietReaction=false")))[0]
        self.assertTrue(t.endswith("(mudou durante a projeção)"), t)

    def test_a_linha_de_painel_mudo_nao_e_a_reacao_e_outras_linhas_calados_tambem_nao(self):
        a = painel_mudo.analise(bloco(pausa("10:01:00.000"), retomada("10:01:04.000", 4), linha("10:02:00.000", "session", "W: the dash has been silent 4 s while its Wi-Fi is still joined (session 1 in a row; the rider is told at 3)")))
        self.assertEqual([], a["reacoes"])

    def test_o_texto_diz_a_retencao_o_tempo_o_custo_e_a_reacao(self):
        t = painel_mudo.texto(bloco(linha("10:00:30.000", "session", self.NOVA), pausa("10:01:00.000"), retomada("10:01:04.000", 4), reinicio("10:01:04.001"), rampa("10:01:04.002"),
                                     pausa("10:05:00.000"), retomada("10:05:06.000", 6), reinicio("10:05:06.001"), rampa("10:05:06.002"), resumo(streaming="10m00s")))
        self.assertEqual("reação ao painel mudo que valia: nova (video held from 2 s, heartbeat kept, the session redone after 10 s of silence)", t[0])
        self.assertEqual("painel mudo: 2 retenções do vídeo (2 com o Wi-Fi unido), 2 retomadas sem refazer a conexão; vídeo segurado 10 s no total, o maior 6 s, 1,67 % dos 10 min 00 s transmitindo", t[1])
        self.assertEqual("reinícios do fluxo: 2 (the dash spoke again ×2); 2 rampas de quadros-chave pequenos (partindo de 40 % da taxa)", t[2])

    def test_sem_a_linha_da_chave_o_texto_diz_que_o_registro_nao_traz_a_reacao_e_no_singular(self):
        t = painel_mudo.texto(bloco(pausa("10:01:00.000"), retomada("10:01:03.000", 3)))
        self.assertEqual("reação ao painel mudo: o registro não diz qual valia (linha da chave ausente)", t[0])
        self.assertIn("1 retenção do vídeo (1 com o Wi-Fi unido), 1 retomada sem refazer a conexão; vídeo segurado 3 s no total, o maior 3 s", t[1])
        self.assertNotIn("transmitindo", t[1])

    def test_os_quadros_inteiros_descartados_na_retencao_somam_e_aparecem_no_texto(self):
        descartou = lambda hora, n: linha(hora, "stream", f"video held: {n} frames dropped, whole ones")  # noqa: E731
        meio = (pausa("10:01:00.000"), retomada("10:01:04.000", 4), descartou("10:01:04.010", 7), pausa("10:05:00.000"), retomada("10:05:03.000", 3), descartou("10:05:03.010", 5))
        self.assertEqual(12, painel_mudo.analise(bloco(*meio))["descartados"])
        self.assertIn("; 12 quadros inteiros descartados na retenção", painel_mudo.texto(bloco(*meio))[1])
        self.assertNotIn("descartados", painel_mudo.texto(bloco(pausa("10:01:00.000"), retomada("10:01:04.000", 4)))[1])

    def test_a_retencao_sem_retomada_aparece_no_texto(self):
        t = painel_mudo.texto(bloco(pausa("10:01:00.000"), linha("10:01:05.000", "error", "E: RX watchdog: dash silent 10s → link lost")))
        self.assertIn("1 sem retomada (a conexão refez, o fluxo parou ou a projeção acabou)", t[1])

    def test_a_linha_do_tempo_traz_o_texto_antes_de_projecao_desligada(self):
        d = linha("10:20:00.000", "projection", "---- projeção desligada")
        texto = "\n".join(ler_registro.linha_do_tempo(lido(projecao(STREAMING, pausa("10:01:00.000"), retomada("10:01:04.000", 4), d))))
        self.assertIn("painel mudo: 1 retenção do vídeo", texto)

    def test_registro_sem_as_linhas_nao_muda_a_linha_do_tempo(self):
        texto = "\n".join(ler_registro.linha_do_tempo(lido(projecao(STREAMING))))
        self.assertNotIn("painel mudo", texto)
        self.assertNotIn("reação ao painel mudo", texto)


if __name__ == "__main__":
    unittest.main()
