"""A luz da tela do modo de bloqueio (`wake`, `light wait not-front 60s`, `light summary`) e o aviso de tela apagada por mais de 90 s. Linhas sintéticas, no texto que o app escreve (`ScreenKeeper`)."""
import sys
import unittest
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import ler_registro  # noqa: E402
import luz_da_tela  # noqa: E402
from test_ler_registro import linha, projecao  # noqa: E402
from test_ler_registro_17a import lido  # noqa: E402

STREAMING = linha("10:00:00.000", "session", "AUTHENTICATING → STREAMING")
ESPERA = "light wait not-front 60s"


def chave(valor):
    return linha("10:00:00.500", "settings", f"settings in use: density=200 lockMode={valor} videoEncoder=SOFTWARE")


def acendeu(hora, apagada_s, motivo="screenoff"):
    return linha(hora, "screen-keep", f"wake reason={motivo} after={apagada_s}s")


def display(hora, estado):
    return linha(hora, "screen-watch", f"display state={estado} interactive={'true' if estado == 'ON' else 'false'}")


def bloco(*meio):
    return ler_registro.projecoes(lido(projecao(STREAMING, *meio)))[0]


class LuzDaTela(unittest.TestCase):
    def test_sem_nenhuma_linha_nada_sai(self):
        b = bloco(chave("true"))
        self.assertIsNone(luz_da_tela.analise(b))
        self.assertEqual([], luz_da_tela.texto(b))
        self.assertEqual([], luz_da_tela.avisos(b))

    def test_o_reacender_na_hora_e_o_adiado_com_o_tempo_real_apagado(self):
        b = bloco(
            chave("true"),
            acendeu("10:01:00.000", 0),
            linha("10:02:00.000", "screen-keep", ESPERA),
            acendeu("10:03:00.000", 60),
            linha("10:03:10.000", "screen-keep", ESPERA),
            acendeu("10:04:10.000", 60),
        )
        a = luz_da_tela.analise(b)
        self.assertEqual(3, a["reacendeu"])
        self.assertEqual(2, a["espera"])
        self.assertEqual(60, a["maior_s"])
        self.assertTrue(a["ligado"])
        self.assertEqual(["luz da tela (modo de bloqueio): 3 reacendimentos; 2 apagares com o reacender adiado (o REau não estava na frente); maior tempo apagado 60 s"], luz_da_tela.texto(b))
        self.assertEqual([], luz_da_tela.avisos(b))

    def test_o_resumo_ao_desligar_traz_os_dois_tipos_e_o_maior_tempo(self):
        b = bloco(chave("true"), acendeu("10:01:00.000", 0), linha("10:08:00.000", "screen-keep", "light summary now=4 waited=5 longest=62s"))
        a = luz_da_tela.analise(b)
        self.assertEqual((4, 5, 62), (a["na_hora"], a["depois"], a["maior_s"]))
        self.assertEqual(["luz da tela (modo de bloqueio): 1 reacendimentos; 4 na hora, 5 depois da espera de 60 s; maior tempo apagado 62 s"], luz_da_tela.texto(b))

    def test_registro_de_antes_da_espera_diz_que_tudo_foi_na_hora(self):
        b = bloco(chave("true"), acendeu("10:01:00.000", 0), acendeu("10:01:11.000", 0))
        self.assertEqual(["luz da tela (modo de bloqueio): 2 reacendimentos; maior tempo apagado 0 s; registro sem a espera de 60 s: tudo reacendeu na hora"], luz_da_tela.texto(b))

    def test_o_tempo_apagado_do_display_conta_mesmo_sem_reacender(self):
        b = bloco(chave("true"), acendeu("10:01:00.000", 0), display("10:02:00.000", "OFF"), display("10:04:30.000", "ON"))
        self.assertEqual(150, round(luz_da_tela.analise(b)["maior_s"]))

    def test_mais_de_90_s_apagada_com_o_modo_ligado_avisa_e_ate_90_s_nao(self):
        ate = bloco(chave("true"), acendeu("10:01:00.000", 90))
        self.assertEqual([], luz_da_tela.avisos(ate))
        passou = bloco(chave("true"), acendeu("10:01:00.000", 91))
        av = luz_da_tela.avisos(passou)
        self.assertEqual(1, len(av))
        self.assertIn("apagada por 91 s com o modo de bloqueio ligado", av[0])
        self.assertIn("o reacender (`wake after=`)", av[0])
        self.assertNotIn("nothing trigger", av[0])

    def test_o_aviso_pelo_display_e_pelo_resumo(self):
        b = bloco(chave("true"), display("10:02:00.000", "OFF"), display("10:04:00.000", "ON"), acendeu("10:04:00.100", 1))
        self.assertIn("o display", luz_da_tela.avisos(b)[0])
        b = bloco(chave("true"), linha("10:08:00.000", "screen-keep", "light summary now=0 waited=1 longest=120s"))
        self.assertIn("o resumo ao desligar", luz_da_tela.avisos(b)[0])

    def test_com_o_modo_desligado_ou_sem_dizer_nao_avisa(self):
        self.assertEqual([], luz_da_tela.avisos(bloco(chave("false"), display("10:02:00.000", "OFF"), display("10:09:00.000", "ON"), acendeu("10:09:00.100", 1))))
        sem_chave = bloco(display("10:02:00.000", "OFF"), display("10:09:00.000", "ON"), acendeu("10:09:00.100", 1))
        self.assertEqual([], luz_da_tela.avisos(sem_chave))

    def test_a_linha_on_do_app_vale_como_modo_ligado_sem_a_chave(self):
        b = bloco(linha("10:00:01.000", "screen-keep", "on mode=off lockui=on"), display("10:02:00.000", "OFF"), display("10:09:00.000", "ON"), acendeu("10:09:00.100", 1))
        self.assertTrue(luz_da_tela.analise(b)["ligado"])
        self.assertEqual(1, len(luz_da_tela.avisos(b)))

    def test_a_proximidade_ou_a_pausa_entram_no_aviso_como_possivel_causa(self):
        b = bloco(chave("true"), linha("10:01:00.000", "screen-keep", "nothing trigger=screenoff reason=proximity"), acendeu("10:05:00.000", 200))
        self.assertIn("reason=proximity", luz_da_tela.avisos(b)[0])


    # --- B: the projection that ends with the screen off, and the process that died
    def test_o_apagar_sem_acender_ate_o_fim_conta_ate_a_ultima_linha_e_avisa(self):
        # projecao() ends with the "projeção desligada" line at 10:09:00: off at 10:05:00 is 240 s.
        b = bloco(chave("true"), display("10:05:00.000", "OFF"))
        a = luz_da_tela.analise(b)
        self.assertEqual(240, round(a["aberto_s"]))
        self.assertFalse(a["visto"])
        self.assertEqual([], luz_da_tela.texto(b))
        av = luz_da_tela.avisos(b)
        self.assertEqual(1, len(av))
        self.assertIn("a projeção terminou com a tela apagada há 240 s", av[0])
        self.assertIn("o app pode ter morrido", av[0])

    def test_o_apagar_aberto_ate_90_s_nao_avisa_e_o_doze_conta_como_apagada(self):
        self.assertEqual([], luz_da_tela.avisos(bloco(chave("true"), display("10:07:40.000", "OFF"))))
        b = bloco(chave("true"), linha("10:05:00.000", "screen-watch", "display state=DOZE interactive=false"), linha("10:05:30.000", "screen-watch", "display state=DOZE_SUSPEND interactive=false"))
        self.assertEqual(240, round(luz_da_tela.analise(b)["aberto_s"]))
        self.assertIn("terminou com a tela apagada há 240 s", luz_da_tela.avisos(b)[0])
        fechado = bloco(chave("true"), linha("10:01:00.000", "screen-watch", "display state=DOZE interactive=false"), display("10:04:00.000", "ON"))
        self.assertEqual(180, round(luz_da_tela.analise(fechado)["maior_s"]))

    def test_duas_projecoes_com_o_apagar_aberto_cada_uma_conta_o_seu(self):
        um = projecao(STREAMING, chave("true"), display("10:05:00.000", "OFF"))
        dois = projecao(STREAMING, chave("true"), display("10:07:00.000", "OFF")).replace("10:00:", "11:00:").replace("10:09:", "11:09:").replace("10:05:", "11:05:").replace("10:07:", "11:07:")
        blocos = ler_registro.projecoes(lido(um + dois))
        self.assertEqual(2, len(blocos))
        self.assertEqual([240, 120], [round(luz_da_tela.analise(b)["aberto_s"]) for b in blocos])
        self.assertEqual([1, 1], [len(luz_da_tela.avisos(b)) for b in blocos])

    def test_um_acender_depois_do_apagar_fecha_o_aberto(self):
        b = bloco(chave("true"), display("10:01:00.000", "OFF"), display("10:01:20.000", "ON"), display("10:08:50.000", "OFF"))
        a = luz_da_tela.analise(b)
        self.assertEqual(10, round(a["aberto_s"]))
        self.assertEqual(20, round(a["maior_s"]))
        self.assertEqual([], luz_da_tela.avisos(b))

    # --- C: the mode follows its changes in the middle of the projection
    def test_o_modo_desligado_no_meio_da_projecao_nao_da_aviso_de_tela_apagada(self):
        b = bloco(chave("true"), display("10:01:00.000", "OFF"), linha("10:02:00.000", "ui", "setting lockMode: true -> false"), display("10:06:00.000", "ON"))
        self.assertFalse(luz_da_tela.analise(b)["ligado"])
        self.assertEqual([], luz_da_tela.avisos(b))
        # Off before the dark and on again before it ends: nor is it the mode's.
        c = bloco(chave("false"), display("10:01:00.000", "OFF"), linha("10:02:00.000", "ui", "setting lockMode: false -> true"), display("10:06:00.000", "ON"))
        self.assertEqual([], luz_da_tela.avisos(c))

    def test_o_modo_ligado_antes_e_depois_do_apagar_avisa_e_a_mudanca_para_ligado_vale_para_o_que_vem(self):
        b = bloco(chave("false"), linha("10:00:30.000", "ui", "setting lockMode: false -> true"), display("10:01:00.000", "OFF"), display("10:05:00.000", "ON"))
        self.assertTrue(luz_da_tela.analise(b)["ligado"])
        self.assertEqual(1, len(luz_da_tela.avisos(b)))
        # The next change to the switch's value in a `settings in use:` line follows too.
        d = bloco(chave("true"), linha("10:00:30.000", "settings", "settings in use: density=200 lockMode=false"), display("10:01:00.000", "OFF"), display("10:05:00.000", "ON"))
        self.assertEqual([], luz_da_tela.avisos(d))

    def test_o_modo_desligado_no_meio_mas_o_apagar_aberto_no_fim_com_ele_desligado_nao_avisa(self):
        b = bloco(chave("true"), linha("10:00:30.000", "ui", "setting lockMode: true -> false"), display("10:01:00.000", "OFF"))
        self.assertEqual([], luz_da_tela.avisos(b))

    # --- D: the late lights
    def test_os_reacenderes_atrasados_aparecem_pelas_linhas_e_pelo_resumo(self):
        linhas = bloco(chave("true"), linha("10:03:00.000", "screen-keep", "light late after=75s"), linha("10:04:00.000", "screen-keep", "light late after=80s"))
        self.assertEqual(2, luz_da_tela.analise(linhas)["atrasos"])
        resumo = bloco(chave("true"), linha("10:03:00.000", "screen-keep", "light late after=75s"), linha("10:08:00.000", "screen-keep", "light summary now=1 waited=3 late=1 longest=75s"))
        a = luz_da_tela.analise(resumo)
        self.assertEqual((1, 3, 1, 75), (a["na_hora"], a["depois"], a["atrasos"], a["maior_s"]))
        self.assertIn("1 reacendimentos depois da espera vieram com mais de 66 s apagada", luz_da_tela.texto(resumo)[0])

    def test_sem_atraso_o_texto_nao_fala_dele_e_o_resumo_antigo_sem_late_ainda_le(self):
        b = bloco(chave("true"), linha("10:08:00.000", "screen-keep", "light summary now=4 waited=5 longest=62s"))
        self.assertEqual(0, luz_da_tela.analise(b)["atrasos"])
        self.assertNotIn("66 s", luz_da_tela.texto(b)[0])
        b = bloco(chave("true"), linha("10:08:00.000", "screen-keep", "light summary now=4 waited=5 late=0 longest=62s"))
        self.assertEqual(0, luz_da_tela.analise(b)["atrasos"])
        self.assertNotIn("66 s", luz_da_tela.texto(b)[0])

    def test_a_linha_do_tempo_e_os_avisos_da_leitura_mostram(self):
        texto = projecao(STREAMING, chave("true"), acendeu("10:01:00.000", 0), linha("10:02:00.000", "screen-keep", ESPERA), acendeu("10:03:00.000", 100))
        linhas = lido(texto)
        tempo = "\n".join(ler_registro.linha_do_tempo(linhas))
        self.assertIn("luz da tela (modo de bloqueio): 2 reacendimentos", tempo)
        avisos = ler_registro.avisos_da_leitura([], linhas)
        self.assertTrue(any("apagada por 100 s" in a for a in avisos), avisos)


if __name__ == "__main__":
    unittest.main()
