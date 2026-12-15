"""A saída do vídeo parada (`saida_video.py`): os campos `send_max=`, `rec_max=` e `out_stall=` das janelas de 5 s, as linhas do vigia do app e o aviso a partir de 2 s.
Caso real de 14/12/2026: o painel ficou ~24 s com a imagem velha e o resumo disse `no image=0s`."""
import sys
import unittest
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import ler_registro  # noqa: E402
import saida_video  # noqa: E402
from test_ler_registro import linha, projecao  # noqa: E402
from test_ler_registro_17a import lido  # noqa: E402

BASE = ("video fps target=6 sent=5.9 (30frames/5.1s) composed=6.0 kbps=300 set=400k frame=6000B source=30 drawn=30 repeated=0 compose=2.0ms encode=9.0ms late=0 tickwait=300/320/320ms full=true "
        "idr=5(max 10000B/9pkt) [ok] idr/s=1.00[encoder:5,asked:0] keygap_max=1000")


def janela(hora, envio="1.2ms", gravacao=None, parada=None):
    campos = f" send_max={envio}" + (f" rec_max={gravacao}" if gravacao else "") + (f" out_stall={parada}" if parada else "")
    return linha(hora, "stream", f"{BASE}{campos} idrcap=0.90")


PARADA = ("W: output stalled 2.5 s: the compositor drew 0.1 s ago, the dash was heard 0.1 s ago; the way out's thread is inside the handling of a buffer for 2.3 s; "
          "the last poll ended 0.2 s ago; DashEncoderOut: DashSocket.sendRtp:396 < RtpOutput.send:200 | video-loop: none | dash-compositor: none | main: none")


def blocos(*meio):
    return ler_registro.projecoes(lido(projecao(*meio)))


class OsCamposDasJanelas(unittest.TestCase):
    def test_o_maior_de_cada_campo_das_janelas_sai_no_resumo(self):
        [b] = blocos(janela("10:00:05.000", envio="1.2ms"), janela("10:00:10.000", envio="40.5ms", gravacao="3.1ms"), janela("10:00:15.000", envio="2.0ms", gravacao="0.4ms", parada="0.5s"))
        a = saida_video.analise(b)
        self.assertEqual(40.5, a["envio_ms"])
        self.assertEqual(3.1, a["gravacao_ms"])
        self.assertEqual(0.5, a["parada_s"])
        [linha_] = saida_video.texto(b)
        self.assertEqual("saída do vídeo ao painel (3 janelas): maior envio ao socket 40,5 ms, maior escrita da gravação 3,1 ms, saída parada no máximo 0,5 s numa janela", linha_)

    def test_sem_gravacao_o_resumo_diz_que_nao_houve(self):
        [b] = blocos(janela("10:00:05.000"))
        self.assertIn("sem gravação", saida_video.texto(b)[0])

    def test_registro_de_antes_dos_campos_nao_diz_nada(self):
        antigo = linha("10:00:05.000", "stream", BASE + " idrcap=0.90")
        [b] = blocos(antigo)
        self.assertIsNone(saida_video.analise(b))
        self.assertEqual([], saida_video.texto(b))
        self.assertEqual([], saida_video.problemas(b, "x"))

    def test_nenhum_aviso_com_tudo_abaixo_de_2_s(self):
        [b] = blocos(janela("10:00:05.000", envio="1999.9ms", gravacao="1999.0ms", parada="1.9s"))
        self.assertEqual([], saida_video.problemas(b, "x"))


class OsAvisos(unittest.TestCase):
    def test_um_envio_de_2_s_ou_mais_avisa(self):
        [b] = blocos(janela("10:00:05.000", envio="2000.0ms"), janela("10:00:10.000", envio="12500.0ms"))
        avisos = saida_video.problemas(b, "projeção de x")
        self.assertEqual(2, len(avisos))
        self.assertIn("um envio ao socket do vídeo levou 2,0 s numa janela de 5 s", avisos[0])
        self.assertIn("levou 12,5 s", avisos[1])

    def test_uma_escrita_da_gravacao_de_2_s_ou_mais_avisa(self):
        [b] = blocos(janela("10:00:05.000", gravacao="3000.0ms"))
        [aviso] = saida_video.problemas(b, "x")
        self.assertIn("uma escrita da gravação do vídeo levou 3,0 s", aviso)

    def test_o_episodio_do_app_avisa_uma_vez_com_o_tempo_total_que_a_volta_traz(self):
        [b] = blocos(janela("10:00:05.000"), linha("10:00:20.000", "stream", PARADA), linha("10:00:32.000", "stream", "output resumed after 14.1 s"), janela("10:00:35.000", parada="13.3s"))
        [aviso] = [p for p in saida_video.problemas(b, "x") if "parou" in p]
        self.assertIn("10:00:20.000", aviso)
        self.assertIn("a saída do vídeo ao painel parou com o compositor desenhando e o painel vivo (2,5 s quando o app avisou; ficou parada 14,1 s no total)", aviso)
        [_, resumo] = saida_video.texto(b)
        self.assertEqual("saída do vídeo parada com o compositor desenhando e o painel vivo: 1 episódio, o maior 14,1 s", resumo)
        self.assertEqual(1, len(saida_video.problemas(b, "x")), "the window that says out_stall= adds nothing when the episode was told")

    def test_a_janela_com_saida_parada_avisa_quando_o_app_nao_escreveu_o_episodio(self):
        [b] = blocos(janela("10:00:05.000", parada="13.3s"), janela("10:00:10.000", parada="1.9s"))
        [aviso] = saida_video.problemas(b, "x")
        self.assertIn("10:00:05.000", aviso)
        self.assertIn("a saída do vídeo ao painel ficou parada 13,3 s numa janela de 5 s", aviso)

    def test_o_episodio_que_o_fim_do_fluxo_encontrou_parado_conta(self):
        [b] = blocos(linha("10:00:20.000", "stream", PARADA), linha("10:00:25.000", "stream", "output still stalled when the stream ended, after 5.0 s"))
        [aviso] = saida_video.problemas(b, "x")
        self.assertIn("ficou parada 5,0 s no total", aviso)
        self.assertIn("1 ainda parado quando o fluxo acabou", saida_video.texto(b)[-1])
        self.assertIn("o maior 5,0 s", saida_video.texto(b)[-1])

    def test_o_episodio_fechado_pela_perda_do_painel_fecha_o_seu_par_e_nao_o_seguinte(self):
        [b] = blocos(linha("10:00:20.000", "stream", PARADA),
                     linha("10:00:24.000", "stream", "output stall ended by the loss of the dash, after 3.4 s (up to the last time it was heard)"),
                     linha("10:00:40.000", "stream", PARADA), linha("10:00:46.000", "stream", "output resumed after 6.0 s"))
        avisos = [p for p in saida_video.problemas(b, "x") if "parou" in p]
        self.assertEqual(2, len(avisos))
        self.assertIn("ficou parada 3,4 s no total", avisos[0])
        self.assertIn("ficou parada 6,0 s no total", avisos[1])
        resumo = saida_video.texto(b)[-1]
        self.assertIn("2 episódios, o maior 6,0 s; 1 fechado pela perda do painel", resumo)

    def test_o_episodio_sem_linha_de_volta_diz_que_a_projecao_acabou(self):
        [b] = blocos(linha("10:00:20.000", "stream", PARADA))
        [aviso] = saida_video.problemas(b, "x")
        self.assertIn("a projeção acabou sem a linha de volta", aviso)


class NoLeitor(unittest.TestCase):
    def test_o_aviso_entra_nos_problemas_e_o_resumo_no_fim_da_projecao(self):
        texto = projecao(janela("10:00:05.000", envio="13000.0ms"), linha("10:00:20.000", "stream", PARADA), linha("10:00:32.000", "stream", "output resumed after 14.1 s"))
        achados = ler_registro.problemas(lido(texto), ())
        self.assertTrue(any("um envio ao socket do vídeo levou 13,0 s" in p for p in achados), achados)
        self.assertTrue(any("a saída do vídeo ao painel parou" in p for p in achados), achados)

    def test_um_registro_normal_nao_ganha_aviso(self):
        achados = ler_registro.problemas(lido(projecao(janela("10:00:05.000"), janela("10:00:10.000"))), ())
        self.assertFalse(any("saída do vídeo" in p or "envio ao socket" in p for p in achados), achados)

    def test_o_resumo_do_app_traz_o_tempo_parado(self):
        resumo = ("resumo duration=9m00s streaming=8m00s drops dash=0 aa=0 retries dash=0 watchdogs=0 frames=1700 fps avg=3.5 min=2.8 gap max=1.7s thermal max=none battery 80→80% (0) "
                  "marks=0 buttons unknown=0 maneuvers unknown=0 no image=24s output stalled=24s")
        [b] = blocos(linha("10:09:00.000", "projection", resumo))
        self.assertEqual(24, saida_video.analise(b)["resumo_s"])


if __name__ == "__main__":
    unittest.main()
