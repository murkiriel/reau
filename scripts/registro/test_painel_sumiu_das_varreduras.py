"""O painel que SUMIU DAS VARREDURAS depois de o Wi-Fi do celular cair é a moto desligada (03/12/2026, o caso das 08:07 do upload das 09:05): a perda do Wi-Fi com o painel falando
logo antes, as varreduras seguintes com `the dash not among them` e, na volta, o painel recém-ligado. Não é queda, não entra nos PROBLEMAS e vira "painel desligou e religou" (voltou) ou
fim de viagem (não voltou). O que não pode mudar: o painel que aparece nas varreduras depois da perda, o de uma varredura só e a idade sozinha continuam queda. Registros sintéticos
(sem nome de rede, endereço, coordenada ou nome de pessoa).

    python3 -B -m unittest test_painel_sumiu_das_varreduras     (a partir de scripts/registro)
"""
import contextlib
import io
import sys
import unittest
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import ler_registro  # noqa: E402
from test_a8_leitor import classe, lido, pasta_de, religou, volta  # noqa: E402
from test_fim_de_viagem import FIRME, OSCILANDO, linha, perda_do_wifi, projecao, vigia  # noqa: E402

PEDIDO = ("requestNetwork 'RE_****34' everConnected=true timeout=10000ms; request #{n} (101s since the first, first), screen interactive=true locked=false, "
          "scan of 43 networks, {painel} (newest result {velho} s old), approvedBefore=true")
SEM_PAINEL = "the dash not among them"


def sem_o_painel(hora, n=2, velho=0):
    """Uma varredura que não trouxe o painel, como o app a escreve no pedido de rede."""
    return linha(hora, "wifi", PEDIDO.format(n=n, painel=SEM_PAINEL, velho=velho))


def indisponivel(hora, velho):
    """A linha `unavailable` que o app escreve ao fim do pedido: a varredura que ela cita pode ser a mesma do pedido."""
    return linha(hora, "wifi", f"W: unavailable after 10013ms (mid-session, #1 of this absence) — retrying in 4000ms; scan of 44 networks, {SEM_PAINEL} (newest result {velho} s old), approvedBefore=true")


def com_o_painel(hora, visto, n=3):
    """Uma varredura com o painel, visto `visto` s antes (o `seen N s ago` do Android)."""
    return linha(hora, "wifi", PEDIDO.format(n=n, painel=f"the dash: 'RE_****34' -50 dBm 2412 MHz seen {visto} s ago", velho=0))


def varreduras_sem_painel():
    return sem_o_painel("10:01:04.000") + sem_o_painel("10:01:19.000", n=3) + sem_o_painel("10:01:34.000", n=4)


def registro(*meio, fim="10:09:00.000"):
    """A queda das 10:01:00 com o histórico oscilando (que NÃO é a assinatura de «sumiu de uma vez»: só as varreduras dizem que o painel desligou)."""
    return projecao(linha("10:00:30.000", "link", OSCILANDO), perda_do_wifi("10:01:00.000"), vigia("10:01:04.200"), *meio, fim=fim)


def tempo_de(linhas):
    return "\n".join(ler_registro.linha_do_tempo(linhas))


class SumiuDasVarredurasTest(unittest.TestCase):
    def test_o_caso_real_painel_fora_das_varreduras_e_volta_recem_ligado_e_a_moto_desligada(self):
        # Voltou 330 s depois (mais que `VOLTA_S`), com a idade de 12 s no primeiro pacote.
        linhas = lido(pasta_de(registro(varreduras_sem_painel(), com_o_painel("10:06:25.000", 2, n=9), volta("10:06:30.000", 12))))
        self.assertEqual([("10:01:00", True)], classe(linhas))
        self.assertEqual([True], religou(linhas))
        t = tempo_de(linhas)
        self.assertIn("painel desligou e religou (moto desligada e ligada de novo?)", t)
        self.assertIn("o painel sumiu das varreduras (3 sem ele, `the dash not among them`) e voltou recém-ligado", t)
        self.assertIn("voltou em 330 s", t)
        self.assertNotIn("\n10:01:00.000  queda (", t)

    def test_nao_conta_como_queda_na_linha_do_dia_e_vai_a_secao_da_moto(self):
        pasta = pasta_de(registro(varreduras_sem_painel(), volta("10:06:30.000", 12), linha("10:06:40.000", "dash", "dash DECODED first IDR (09 06 55) — video accepted")))
        [dia] = ler_registro._por_data_e_build(lido(pasta))
        self.assertTrue(dia.endswith("0 quedas, 1 moto desligada e religada"), dia)
        saida = io.StringIO()
        with contextlib.redirect_stdout(saida):
            codigo = ler_registro.main([str(pasta), "--tudo"])
        texto = saida.getvalue()
        self.assertEqual(0, codigo, texto)
        self.assertIn("nenhum problema conhecido", texto)
        self.assertIn("0 quedas, 1 moto desligada e religada", texto)
        # As linhas da queda levam a marca da moto desligada (`_da_moto`), que tira o achado dos PROBLEMAS e o põe na seção própria.
        linhas = lido(pasta)
        do_grupo = {id(x) for b in ler_registro.projecoes(linhas) for g in ler_registro._grupos_de_queda(b) for x in g}
        self.assertEqual(do_grupo, ler_registro._da_moto(linhas))

    def test_o_painel_que_nao_voltou_e_fim_de_viagem_e_nao_queda(self):
        linhas = lido(pasta_de(registro(varreduras_sem_painel(), fim="10:09:00.000")))
        self.assertEqual([("10:01:00", True)], classe(linhas))
        self.assertEqual([False], religou(linhas))
        t = tempo_de(linhas)
        self.assertIn("painel desligou (moto desligada?): fim de viagem, não queda", t)
        self.assertIn("o painel sumiu das varreduras depois da perda do Wi-Fi (3 varreduras sem ele, `the dash not among them`) e não voltou", t)
        [dia] = ler_registro._por_data_e_build(linhas)
        self.assertTrue(dia.endswith("0 quedas, 1 fim de viagem"), dia)

    def test_uma_varredura_so_sem_o_painel_continua_queda(self):
        linhas = lido(pasta_de(registro(sem_o_painel("10:01:04.000"), fim="10:09:00.000")))
        self.assertEqual([("10:01:00", False)], classe(linhas))
        self.assertIn("\n10:01:00.000  queda (", "\n" + tempo_de(linhas))

    def test_duas_linhas_da_mesma_varredura_contam_uma_so(self):
        # O pedido das 10:01:04 (resultado de 0 s) e o `unavailable` das 10:01:14 que cita o mesmo resultado (10 s velho) são uma varredura.
        linhas = lido(pasta_de(registro(sem_o_painel("10:01:04.000"), indisponivel("10:01:14.000", 10), fim="10:09:00.000")))
        self.assertEqual([("10:01:00", False)], classe(linhas))
        # Com um resultado mais novo no `unavailable` são duas.
        linhas = lido(pasta_de(registro(sem_o_painel("10:01:04.000"), indisponivel("10:01:14.000", 4), fim="10:09:00.000")))
        self.assertEqual([("10:01:00", True)], classe(linhas))

    def test_o_painel_que_aparece_na_varredura_logo_depois_da_perda_continua_queda(self):
        # Visto 2 s antes da varredura das 10:01:08: ele estava no ar DEPOIS da perda das 10:01:00.
        linhas = lido(pasta_de(registro(com_o_painel("10:01:08.000", 2), sem_o_painel("10:01:19.000", n=3), sem_o_painel("10:01:34.000", n=4), volta("10:06:30.000", 12))))
        self.assertEqual([("10:01:00", False)], classe(linhas))
        self.assertNotIn("painel desligou", tempo_de(linhas))

    def test_o_painel_visto_o_tempo_todo_e_que_volta_muito_depois_continua_queda(self):
        meio = "".join(com_o_painel(f"10:0{m}:00.000", 2, n=m) for m in (2, 3, 4, 5))
        linhas = lido(pasta_de(registro(meio, volta("10:06:30.000", 12))))
        self.assertEqual([("10:01:00", False)], classe(linhas))
        self.assertEqual([False], religou(linhas))

    def test_o_painel_visto_e_depois_ausente_de_novo_nao_se_decide_por_aqui(self):
        linhas = lido(pasta_de(registro(sem_o_painel("10:01:04.000"), com_o_painel("10:01:19.000", 2, n=3), sem_o_painel("10:01:34.000", n=4), sem_o_painel("10:01:49.000", n=5),
                                        volta("10:06:30.000", 12))))
        self.assertEqual([("10:01:00", False)], classe(linhas))

    def test_a_lembranca_do_android_de_antes_da_perda_nao_e_o_painel_no_ar(self):
        # `seen 30 s ago` às 10:01:10: o Android o viu às 10:00:40, antes da perda das 10:01:00. É a memória da varredura, não o painel ligado.
        linhas = lido(pasta_de(registro(com_o_painel("10:01:10.000", 30), sem_o_painel("10:01:19.000", n=3), sem_o_painel("10:01:34.000", n=4), volta("10:06:30.000", 12))))
        self.assertEqual([("10:01:00", True)], classe(linhas))

    def test_o_painel_visto_so_na_volta_dele_nao_desmente(self):
        linhas = lido(pasta_de(registro(varreduras_sem_painel(), com_o_painel("10:06:27.000", 1, n=9), volta("10:06:30.000", 12))))
        self.assertEqual([("10:01:00", True)], classe(linhas))

    def test_volta_curta_com_a_idade_dizendo_que_ligou_depois_da_perda(self):
        # Voltou 90 s depois com a idade de 20 s: o painel ligou 70 s depois da perda. As varreduras (duas, até as 10:01:19) dizem que estava fora.
        linhas = lido(pasta_de(registro(sem_o_painel("10:01:04.000"), sem_o_painel("10:01:19.000", n=3), volta("10:02:30.000", 20))))
        self.assertEqual([("10:01:00", True)], classe(linhas))
        self.assertEqual([True], religou(linhas))
        self.assertIn("ligou de novo 70 s depois da queda", tempo_de(linhas))

    def test_volta_curta_com_a_idade_dizendo_que_o_painel_ficou_ligado_continua_queda(self):
        # Idade de 120 s aos 91 s da perda: estava ligado antes dela. As varreduras sem ele são as do Android, não o painel desligado.
        linhas = lido(pasta_de(registro(sem_o_painel("10:01:04.000"), sem_o_painel("10:01:19.000", n=3), volta("10:02:30.000", 120))))
        self.assertEqual([("10:01:00", False)], classe(linhas))
        self.assertEqual([False], religou(linhas))
        self.assertNotIn("painel desligou e religou", tempo_de(linhas))

    def test_volta_curta_sem_a_idade_no_registro_continua_queda(self):
        linhas = lido(pasta_de(registro(sem_o_painel("10:01:04.000"), sem_o_painel("10:01:19.000", n=3), linha("10:02:30.000", "wifi", "connected 'RE_****34' in 900ms"),
                                        linha("10:02:31.000", "session", "AUTHENTICATING → STREAMING"))))
        self.assertEqual([("10:01:00", False)], classe(linhas))

    def test_a_idade_sozinha_sem_as_varreduras_continua_o_criterio_de_antes(self):
        # Voltou 90 s depois com a idade de 20 s, mas sem varreduras e com o histórico oscilando: não é a assinatura de «sumiu de uma vez» (test_a8_leitor).
        linhas = lido(pasta_de(registro(volta("10:02:30.000", 20))))
        self.assertEqual([("10:01:00", False)], classe(linhas))

    def test_volta_longa_sem_a_idade_no_registro_vale_pelas_varreduras(self):
        # Mais de 256 s: a idade não decidiria mesmo se houvesse; as varreduras decidem.
        linhas = lido(pasta_de(registro(varreduras_sem_painel(), linha("10:06:30.000", "wifi", "connected 'RE_****34' in 900ms"), linha("10:06:31.000", "session", "AUTHENTICATING → STREAMING"))))
        self.assertEqual([("10:01:00", True)], classe(linhas))

    def test_volta_curta_com_uma_varredura_que_viu_o_painel_antes_de_a_idade_dizer_que_ele_ligou_continua_queda(self):
        # A idade (20 s às 10:02:30) diz que o painel ligou às 10:02:10, 70 s depois da perda; uma varredura o viu 30 s depois da perda (10:01:30): ele estava no ar.
        linhas = lido(pasta_de(registro(sem_o_painel("10:01:04.000"), sem_o_painel("10:01:19.000", n=3), com_o_painel("10:01:32.000", 2, n=4), volta("10:02:30.000", 20))))
        self.assertEqual([("10:01:00", False)], classe(linhas))
        # E vista só depois de ligar (10:02:20, 10 s depois do que a idade diz): vale, é a volta dele.
        linhas = lido(pasta_de(registro(sem_o_painel("10:01:04.000"), sem_o_painel("10:01:19.000", n=3), com_o_painel("10:02:22.000", 2, n=4), volta("10:02:30.000", 20))))
        self.assertEqual([("10:01:00", True)], classe(linhas))

    def test_o_painel_visto_pela_linha_de_recusa_logo_depois_da_perda_continua_queda(self):
        recusa = linha("10:01:08.000", "wifi", "W: dash visible and refusing for 5 s since first seen (8 s since the Wi-Fi was lost; 2 tries)")
        linhas = lido(pasta_de(registro(recusa, sem_o_painel("10:01:19.000", n=3), sem_o_painel("10:01:34.000", n=4), volta("10:06:30.000", 12))))
        self.assertEqual([("10:01:00", False)], classe(linhas))

    def test_o_painel_calado_sem_a_perda_do_wifi_nao_entra_nesta_regra(self):
        # Só o vigia do painel (o Wi-Fi do celular ficou de pé): as varreduras que vierem não o transformam em moto desligada.
        r = projecao(linha("10:00:30.000", "link", OSCILANDO), vigia("10:01:04.200"), varreduras_sem_painel(), fim="10:09:00.000")
        linhas = lido(pasta_de(r))
        self.assertEqual([("10:01:04", False)], classe(linhas))
        [(grupo, bloco)] = [(g, b) for b in ler_registro.projecoes(linhas) for g in ler_registro._grupos_de_queda(b)]
        self.assertIsNone(ler_registro._sumiu_das_varreduras(grupo, bloco))

    def test_o_vigia_e_o_wifi_3_s_depois_continuam_uma_queda_so(self):
        # A regra do painel calado com o Wi-Fi caindo 3 s depois (um grupo só) não mudou: o grupo tem o vigia e a perda, e a leitura é uma linha.
        r = projecao(linha("10:00:30.000", "link", OSCILANDO), vigia("10:01:00.000"), perda_do_wifi("10:01:03.000"), varreduras_sem_painel(), fim="10:09:00.000")
        linhas = lido(pasta_de(r))
        grupos = [g for b in ler_registro.projecoes(linhas) for g in ler_registro._grupos_de_queda(b)]
        self.assertEqual(1, len(grupos))
        self.assertEqual([("10:01:00", True)], classe(linhas))

    def test_a_queda_com_o_wifi_firme_e_o_painel_na_varredura_nao_muda(self):
        # O histórico firme que sumiu de uma vez e voltou em 90 s com a idade nova: o critério de antes (a assinatura), sem varreduras, dá o mesmo.
        r = projecao(linha("10:00:40.000", "link", FIRME), perda_do_wifi("10:01:00.000"), vigia("10:01:04.200"), volta("10:02:30.000", 20))
        self.assertEqual([("10:01:00", True)], classe(lido(pasta_de(r))))


class SistemaEProjecaoCortadaTest(unittest.TestCase):
    """04/12/2026 (revisão): o que o sistema viu vale antes das varreduras, e o painel que «não voltou» precisa do fim da projeção no registro."""

    def com_outra_causa(self, texto):
        linhas = lido(pasta_de(texto))
        for b in ler_registro.projecoes(linhas):
            for g in ler_registro._grupos_de_queda(b):
                g[0].sistema_viu_outra_causa = True  # o logcat/dumpsys do sistema viu a desconexão, por outro motivo (o Wi-Fi desligado no celular)
        return linhas

    def test_o_sistema_vendo_outra_causa_a_queda_sem_volta_nao_e_fim_de_viagem(self):
        linhas = self.com_outra_causa(registro(varreduras_sem_painel(), fim="10:09:00.000"))
        self.assertEqual([("10:01:00", False)], classe(linhas))
        t = tempo_de(linhas)
        self.assertNotIn("fim de viagem", t)
        self.assertIn("queda (", t)

    def test_o_sistema_vendo_outra_causa_o_painel_que_voltou_recem_ligado_nao_e_a_moto_religada(self):
        linhas = self.com_outra_causa(registro(varreduras_sem_painel(), com_o_painel("10:06:25.000", 2, n=9), volta("10:06:30.000", 12)))
        self.assertEqual([False], religou(linhas))
        self.assertEqual([("10:01:00", False)], classe(linhas))
        self.assertNotIn("painel desligou e religou", tempo_de(linhas))

    def test_o_registro_cortado_com_a_projecao_ainda_ligada_nao_diz_fim_de_viagem(self):
        linhas = lido(pasta_de(registro(varreduras_sem_painel(), fim=None)))
        self.assertEqual([("10:01:00", False)], classe(linhas))
        t = tempo_de(linhas)
        self.assertNotIn("fim de viagem", t)
        self.assertIn("queda (", t)

    def test_o_desligar_do_piloto_depois_das_varreduras_continua_fim_de_viagem_e_a_volta_longa_diz_que_a_idade_e_um_minimo(self):
        linhas = lido(pasta_de(registro(varreduras_sem_painel(), fim="10:20:00.000")))
        self.assertEqual([("10:01:00", True)], classe(linhas))
        self.assertIn("fim de viagem", tempo_de(linhas))
        # Voltou em 330 s (mais de 256 s): o contador de idade deu a volta, e a leitura pelas varreduras ainda diz que a idade é um mínimo.
        linhas = lido(pasta_de(registro(varreduras_sem_painel(), com_o_painel("10:06:25.000", 2, n=9), volta("10:06:30.000", 12))))
        t = tempo_de(linhas)
        self.assertIn("o painel sumiu das varreduras (3 sem ele, `the dash not among them`) e voltou recém-ligado", t)
        self.assertIn("a queda passou de 256 s, o contador de idade do painel dá a volta e a idade é um mínimo", t)


if __name__ == "__main__":
    unittest.main()
