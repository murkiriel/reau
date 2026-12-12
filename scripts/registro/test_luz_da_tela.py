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

    def test_a_linha_do_tempo_e_os_avisos_da_leitura_mostram(self):
        texto = projecao(STREAMING, chave("true"), acendeu("10:01:00.000", 0), linha("10:02:00.000", "screen-keep", ESPERA), acendeu("10:03:00.000", 100))
        linhas = lido(texto)
        tempo = "\n".join(ler_registro.linha_do_tempo(linhas))
        self.assertIn("luz da tela (modo de bloqueio): 2 reacendimentos", tempo)
        avisos = ler_registro.avisos_da_leitura([], linhas)
        self.assertTrue(any("apagada por 100 s" in a for a in avisos), avisos)


if __name__ == "__main__":
    unittest.main()
