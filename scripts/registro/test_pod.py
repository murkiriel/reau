"""Testes do modo Pod no leitor (`pod.py` e o que o `ler_registro.py` faz com ele). Todas as amostras são SINTÉTICAS: linhas no formato do registro, escritas aqui.

    python -B scripts/registro/test_pod.py
"""
import io
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import ab  # noqa: E402
import ler_registro  # noqa: E402
import pod  # noqa: E402

CABECALHO = "10:00:00.000  +     0ms  ==== process start: Celular de teste — app 0.5.0-dev+26.12.11-15.20 (30050099, 068d93bb0b4a) ====\n"
CONFIG_POD = ("settings in use: density=180 fastNavEntry=false quietReaction=false strongerVideo=false containBigFrames=false tripperPod=true "
              "videoEncoder=PHONE")


def linha(hora, etiqueta, texto):
    return f"{hora}  +     0ms  [{etiqueta}] {texto}\n"


def projecao(*meio, config=CONFIG_POD, desligada=True):
    texto = CABECALHO + "10:00:01.000  +  1000ms  ---- projeção ligada: projection ----\n"
    if config:
        texto += linha("10:00:01.100", "settings", config)
    texto += "".join(meio)
    if desligada:
        texto += "10:20:00.000  +  1000ms  ---- projeção desligada: projection ----\n"
    return texto


def estado(hora, a, b):
    return linha(hora, "pod", f"state {a} -> {b}")


def stats(hora, link="READY", quadros=5, recusados=0, descartados=0, falhas=0, manobra="0x14", dist="30m", tocando="no", total=None):
    resto = f" | total frames={total} refused=0 dropped=0 failed=0" if total is not None else ""
    return linha(hora, "pod", f"pod-stats 5.0s: link={link} frames={quadros} refused={recusados} dropped={descartados} failed={falhas} maneuver={manobra} dist={dist} ringing={tocando}{resto}")


def aa_nav(hora, nav):
    return linha(hora, "aa", f"[AA] aa-stats 5.0s: msgs=150 (ch0=1 ch2=149) nav={nav} units=150 bytes=200KB key=0 pieces=0 assembled=0 lost=0 focus=0 sensor=0 decoded=150")


# Uma corrida boa: acha, pede o PIN, pareia, fica pronta, manda quadros e desliga.
BOA = projecao(
    linha("10:00:01.500", "projection", "projection: foreground types accepted: connectedDevice|location (0x18)"),
    estado("10:00:02.000", "IDLE", "SCANNING"),
    linha("10:00:02.500", "pod", "scan: a pod was found"),
    estado("10:00:02.500", "SCANNING", "CONNECTING"),
    estado("10:00:05.000", "CONNECTING", "HANDSHAKE"),
    linha("10:00:05.001", "pod", "connected, handshake new"),
    estado("10:00:05.500", "HANDSHAKE", "PIN_NEEDED"),
    linha("10:00:05.501", "pod", "the pod asks for a PIN (3 tries left)"),
    linha("10:00:07.000", "pod", "the pod's version is 07.05.01"),
    linha("10:00:20.000", "pod", "PIN refused"),
    linha("10:00:20.001", "pod", "the pod asks for a PIN (2 tries left)"),
    linha("10:00:30.000", "pod", "the pod's version is 07.05.01"),
    linha("10:00:40.000", "pod", "paired: the pod took the PIN"),
    estado("10:00:40.001", "PIN_NEEDED", "HANDSHAKE"),
    estado("10:00:41.000", "HANDSHAKE", "READY"),
    aa_nav("10:01:00.000", 3),
    stats("10:01:00.100", quadros=5, total=5),
    stats("10:01:05.100", quadros=5, total=10),
    stats("10:01:10.100", link="READY", quadros=0, total=10, manobra="0x15", dist="2.4km"),
    estado("10:10:00.000", "READY", "IDLE"),
    linha("10:10:00.001", "pod", "summary: ready 1 time(s), lost 0 time(s), gave up none, frames 10, ready for 559 s, last state IDLE"),
)


class Base(unittest.TestCase):
    def linhas(self, texto, nome="ride-20261211-100000.log"):
        d = Path(tempfile.mkdtemp())
        (d / nome).write_text(texto, encoding="utf-8")
        return ler_registro.ler([d / nome])

    def bloco(self, texto):
        return ler_registro.projecoes(self.linhas(texto))[0]

    def saida(self, texto, nome="ride-20261211-100000.log"):
        d = Path(tempfile.mkdtemp())
        (d / nome).write_text(texto, encoding="utf-8")
        buf = io.StringIO()
        with redirect_stdout(buf):
            ler_registro.main(["--tudo", str(d / nome)])
        return buf.getvalue()


class Reconhecer(Base):
    def test_a_projecao_com_linhas_pod_e_do_modo_pod(self):
        self.assertTrue(pod.eh_do_pod(self.bloco(BOA)))

    def test_a_projecao_do_painel_nao_e(self):
        self.assertFalse(pod.eh_do_pod(self.bloco(projecao(linha("10:00:02.000", "wifi", "connected 'RE_****34' in 900ms"), config="settings in use: density=180"))))

    def test_a_chave_desligada_na_linha_settings_nao_e_modo_pod(self):
        self.assertFalse(pod.eh_do_pod(self.bloco(projecao(estado("10:00:02.000", "IDLE", "SCANNING"), config=CONFIG_POD.replace("tripperPod=true", "tripperPod=false")))))

    def test_sem_a_linha_settings_as_linhas_pod_bastam(self):
        self.assertTrue(pod.eh_do_pod(self.bloco(projecao(estado("10:00:02.000", "IDLE", "SCANNING"), config=""))))


class LinhaDoTempo(Base):
    def test_o_que_o_pod_fez_em_ordem_com_a_versao_so_quando_muda(self):
        dito = "\n".join(ler_registro.linha_do_tempo(self.linhas(BOA)))
        esperado = ["Pod: procurando o Pod", "Pod: achado na busca", "Pod: conectou (aperto de mão)", "Pod: aperto de mão novo (vai pedir o PIN)",
                    "Pod: PIN pedido (3 tentativas restantes)", "Pod: versão 07.05.01", "Pod: PIN recusado", "Pod: PIN pedido (2 tentativas restantes)",
                    "Pod: PIN aceito (pareado)", "Pod: pronto"]
        posicoes = [dito.index(t) for t in esperado]
        self.assertEqual(sorted(posicoes), posicoes, dito)
        self.assertEqual(1, dito.count("Pod: versão 07.05.01"), "a mesma versão repetida não vira outra linha")

    def test_uma_versao_que_muda_vira_outra_linha(self):
        dito = "\n".join(ler_registro.linha_do_tempo(self.linhas(projecao(
            estado("10:00:02.000", "IDLE", "SCANNING"),
            linha("10:00:03.000", "pod", "the pod's version is 07.05.01"),
            linha("10:00:05.000", "pod", "the pod's version is 07.05.01"),
            linha("10:00:09.000", "pod", "the pod's version is 07.06.00")))))
        self.assertEqual(1, dito.count("Pod: versão 07.05.01"))
        self.assertEqual(1, dito.count("Pod: versão 07.06.00"))

    def test_queda_retomada_e_desistencia(self):
        dito = "\n".join(ler_registro.linha_do_tempo(self.linhas(projecao(
            estado("10:00:02.000", "IDLE", "SCANNING"),
            estado("10:00:03.000", "SCANNING", "CONNECTING"),
            estado("10:00:04.000", "CONNECTING", "HANDSHAKE"),
            estado("10:00:05.000", "HANDSHAKE", "READY"),
            estado("10:03:00.000", "READY", "RETRY_WAIT"),
            estado("10:03:02.000", "RETRY_WAIT", "SCANNING"),
            linha("10:03:03.000", "pod", "scan: a pod was found"),
            linha("10:03:06.000", "pod", "connected, handshake resume"),
            estado("10:03:07.000", "HANDSHAKE", "READY"),
            estado("10:04:00.000", "PIN_NEEDED", "GAVE_UP"),
            linha("10:04:00.001", "pod", "gave up (PIN_TIMEOUT)")))))
        for t in ("Pod: perdido", "Pod: procurando o Pod de novo (depois da queda)", "Pod: retomou o pareamento (sem PIN)"):
            self.assertIn(t, dito)
        self.assertEqual(2, dito.count("Pod: pronto"))
        # A linha do tempo diz o motivo por si (o resumo do fim também o diz, mas não é ela).
        noturno = pod.eventos(self.bloco(projecao(estado("10:00:02.000", "IDLE", "SCANNING"), linha("10:04:00.001", "pod", "gave up (PIN_TIMEOUT)"))))
        self.assertEqual(["Pod: procurando o Pod"], [t for v in list(noturno.values())[:1] for t in v])
        self.assertIn("Pod: desistiu (PIN_TIMEOUT)", [t for v in noturno.values() for t in v])

    def test_conectar_direto_ao_pod_que_ja_conhece(self):
        dito = "\n".join(ler_registro.linha_do_tempo(self.linhas(projecao(estado("10:00:02.000", "RETRY_WAIT", "CONNECTING")))))
        self.assertIn("Pod: conectando ao Pod que já conhece", dito)

    def test_uma_ligacao_que_cai_antes_de_ficar_pronta_nao_e_perda(self):
        dito = "\n".join(ler_registro.linha_do_tempo(self.linhas(projecao(
            estado("10:00:02.000", "IDLE", "SCANNING"),
            estado("10:00:03.000", "HANDSHAKE", "RETRY_WAIT")))))
        self.assertIn("Pod: a ligação caiu antes de ficar pronto", dito)
        self.assertNotIn("Pod: perdido", dito)

    def test_nada_do_painel_na_linha_do_tempo_do_pod(self):
        dito = "\n".join(ler_registro.linha_do_tempo(self.linhas(BOA)))
        self.assertNotIn("entrada no modo mapa", dito)
        self.assertNotIn("reação ao painel mudo", dito)

    def test_o_painel_continua_com_as_suas_linhas(self):
        painel = projecao(linha("10:00:02.000", "wifi", "connected 'RE_****34' in 900ms"), config="settings in use: density=180 fastNavEntry=false quietReaction=false")
        dito = "\n".join(ler_registro.linha_do_tempo(self.linhas(painel)))
        self.assertIn("entrada no modo mapa", dito)
        self.assertIn("reação ao painel mudo", dito)
        self.assertNotIn("Pod:", dito)


class Resumo(Base):
    def test_tempo_ate_pronto_quedas_quadros_e_por_minuto(self):
        dito = "\n".join(pod.texto(self.bloco(BOA)))
        self.assertIn("Pod: ficou pronto em 39,0 s desde a busca (com o PIN)", dito)
        self.assertIn("0 quedas depois de pronto", dito)
        self.assertIn("pronto por 9 min 19 s", dito)
        self.assertIn("10 quadros de tela, 40,0 por minuto pronto", dito)  # 10 quadros em 3 janelas de 5 s: 10 / 15 s
        self.assertEqual(15.0, sum(j["s"] for j in pod.estatisticas(self.bloco(BOA))))

    def test_quedas_contadas_e_o_resumo_do_app_vale_para_o_tempo_pronto(self):
        b = self.bloco(projecao(
            estado("10:00:02.000", "IDLE", "SCANNING"), estado("10:00:03.000", "HANDSHAKE", "READY"),
            estado("10:05:00.000", "READY", "RETRY_WAIT"), estado("10:05:20.000", "HANDSHAKE", "READY"),
            estado("10:06:00.000", "READY", "STANDBY"),
            linha("10:19:00.000", "pod", "summary: ready 2 time(s), lost 1 time(s), gave up none, frames 99, ready for 700 s, last state READY")))
        dito = "\n".join(pod.texto(b))
        self.assertIn("1 queda depois de pronto", dito)
        self.assertIn("pronto por 11 min 40 s", dito)
        self.assertIn("99 quadros de tela", dito)

    def test_as_ligacoes_que_cairam_antes_de_ficar_prontas_nao_sao_quedas(self):
        b = self.bloco(projecao(
            estado("10:00:02.000", "IDLE", "SCANNING"), estado("10:00:03.000", "HANDSHAKE", "RETRY_WAIT"), estado("10:00:20.000", "PIN_NEEDED", "RETRY_WAIT"),
            estado("10:01:00.000", "HANDSHAKE", "READY")))
        self.assertIn("0 quedas depois de pronto", "\n".join(pod.texto(b)))

    def test_os_quadros_por_minuto_contam_so_as_janelas_com_o_elo_pronto(self):
        b = self.bloco(projecao(
            estado("10:00:02.000", "IDLE", "SCANNING"), estado("10:00:03.000", "HANDSHAKE", "READY"),
            stats("10:00:10.000", link="READY", quadros=6, total=6), stats("10:00:15.000", link="RETRY_WAIT", quadros=0, total=6)))
        self.assertIn("6 quadros de tela, 72,0 por minuto pronto", "\n".join(pod.texto(b)))

    def test_o_total_do_app_vale_mais_que_a_soma_das_janelas(self):
        b = self.bloco(projecao(
            estado("10:00:02.000", "IDLE", "SCANNING"), estado("10:00:03.000", "HANDSHAKE", "READY"),
            stats("10:00:10.000", quadros=5, total=40), stats("10:00:15.000", quadros=5, total=45)))
        self.assertIn("45 quadros de tela", "\n".join(pod.texto(b)))
        sem_total = self.bloco(projecao(
            estado("10:00:02.000", "IDLE", "SCANNING"), estado("10:00:03.000", "HANDSHAKE", "READY"), stats("10:00:10.000", quadros=5), stats("10:00:15.000", quadros=4)))
        self.assertIn("9 quadros de tela", "\n".join(pod.texto(sem_total)))

    def test_sem_pod_stats_e_sem_resumo_novo_o_texto_diz_que_a_build_e_anterior(self):
        b = self.bloco(projecao(estado("10:00:02.000", "IDLE", "SCANNING"), estado("10:00:03.000", "HANDSHAKE", "READY"),
                                linha("10:10:00.000", "pod", "summary: ready 1 time(s), lost 0 time(s), last state IDLE")))
        self.assertIn("sem a linha pod-stats nem o resumo com os quadros (build anterior)", "\n".join(pod.texto(b)))

    def test_recusados_descartados_e_falhas_aparecem_so_quando_ha(self):
        b = self.bloco(projecao(estado("10:00:02.000", "IDLE", "SCANNING"), estado("10:00:03.000", "HANDSHAKE", "READY"),
                                stats("10:00:10.000", quadros=4, recusados=1, descartados=2, falhas=3, total=4)))
        self.assertIn("1 recusados, 2 descartados, 3 escritas que falharam", "\n".join(pod.texto(b)))
        limpo = "\n".join(pod.texto(self.bloco(BOA)))
        self.assertNotIn("recusados", limpo)

    def test_nunca_ficou_pronto_diz_por_que(self):
        b = self.bloco(projecao(estado("10:00:02.000", "IDLE", "SCANNING"), linha("10:00:09.000", "pod", "gave up (NOT_FOUND)")))
        self.assertIn("Pod: nunca ficou pronto (desistiu: NOT_FOUND)", "\n".join(pod.texto(b)))

    def test_o_resumo_sai_na_linha_do_tempo_ao_desligar(self):
        dito = "\n".join(ler_registro.linha_do_tempo(self.linhas(BOA)))
        self.assertLess(dito.index("Pod: ficou pronto em"), dito.index("projeção desligada"))


class SemTela(Base):
    """Sem tela para mostrar o REau procura o Pod com a busca leve e se liga a ele calado: o que some e volta assim está na linha do tempo, e não é queda nem problema."""

    SUMIDO = (
        estado("10:00:02.000", "IDLE", "SCANNING"), linha("10:00:02.500", "pod", "scan: a pod was found"), estado("10:00:03.000", "HANDSHAKE", "READY"),
        estado("10:02:00.000", "READY", "STANDBY"), linha("10:02:00.001", "pod", "link lost with nothing to show"),
        linha("10:02:02.000", "pod", "nothing to show, looking for it with a light scan"),
        linha("10:02:17.000", "pod", "not found in 15 s, switched off or far; still looked for, with nothing to show"),
    )
    DE_VOLTA = (
        linha("10:12:02.000", "pod", "scan: a pod was found"), estado("10:12:02.001", "STANDBY", "CONNECTING"), estado("10:12:02.300", "CONNECTING", "HANDSHAKE"),
        estado("10:12:03.000", "HANDSHAKE", "READY"), linha("10:12:03.001", "pod", "back after 603 s with nothing to show (light scans: 21)"),
    )

    def test_a_linha_do_tempo_diz_que_sumiu_e_que_voltou(self):
        dito = "\n".join(ler_registro.linha_do_tempo(self.linhas(projecao(*self.SUMIDO, *self.DE_VOLTA))))
        esperado = ["Pod: sem tela para mostrar, procurando com a busca leve", "Pod: sumiu sem tela para mostrar (não apareceu em 15 s: desligado ou longe); a busca leve continua",
                    "Pod: voltou sem tela para mostrar, depois de 10 min 03 s (21 buscas leves)"]
        posicoes = [dito.index(t) for t in esperado]
        self.assertEqual(sorted(posicoes), posicoes, dito)

    def test_o_pod_achado_que_nao_se_deixa_ligar_diz_isso(self):
        dito = "\n".join(ler_registro.linha_do_tempo(self.linhas(projecao(
            *self.SUMIDO[:6], linha("10:02:30.000", "pod", "found and not linked to 3 times in a row; still looked for, with nothing to show")))))
        self.assertIn("Pod: sumiu sem tela para mostrar (achado, e a ligação falhou 3 vezes seguidas); a busca leve continua", dito)

    def test_sumir_sem_tela_nao_e_queda_nem_problema(self):
        texto = projecao(*self.SUMIDO, *self.DE_VOLTA)
        dito = "\n".join(pod.texto(self.bloco(texto)))
        self.assertIn("0 quedas depois de pronto; sumiu 1 vez sem tela para mostrar", dito)
        self.assertEqual([], [a for a in ler_registro.problemas(self.linhas(texto)) if "Pod" in a])
        self.assertNotIn("sumiu", "\n".join(pod.texto(self.bloco(BOA))))

    def test_o_tempo_sumido_nao_e_de_pronto(self):
        # Pronto de 10:00:03 a 10:02:17 e de 10:12:03 ao fim, 10:20:00.
        self.assertEqual(134 + 477, pod.fatos(self.bloco(projecao(*self.SUMIDO, *self.DE_VOLTA)))["pronto_s"])
        # O Bluetooth que desliga e liga no meio não o traz de volta.
        bluetooth = (estado("10:05:00.000", "STANDBY", "BLUETOOTH_OFF"), estado("10:06:00.000", "BLUETOOTH_OFF", "STANDBY"))
        self.assertEqual(134, pod.fatos(self.bloco(projecao(*self.SUMIDO, *bluetooth)))["pronto_s"])
        self.assertEqual(1197, pod.fatos(self.bloco(projecao(*self.SUMIDO[:6])))["pronto_s"], "no relógio, ainda procurado, está pronto")


class TelaQueAcabou(Base):
    """O Pod cai com uma rota ligada, e a rota acaba antes de ele voltar: a busca leve toma o lugar da outra, e ele segue sumido até voltar."""

    CAIDO = (
        estado("10:00:02.000", "IDLE", "SCANNING"), linha("10:00:02.500", "pod", "scan: a pod was found"), estado("10:00:03.000", "HANDSHAKE", "READY"),
        estado("10:02:00.000", "READY", "RETRY_WAIT"), estado("10:02:02.000", "RETRY_WAIT", "SCANNING"),
    )
    ACABOU = (
        linha("10:05:17.000", "pod", "lost, and no screen waits for it; still looked for, with nothing to show"), estado("10:05:17.001", "SCANNING", "STANDBY"),
        linha("10:05:32.000", "pod", "nothing to show, looking for it with a light scan"),
    )
    DE_VOLTA = (
        estado("10:15:00.000", "STANDBY", "CONNECTING"), estado("10:15:00.300", "CONNECTING", "HANDSHAKE"), estado("10:15:01.000", "HANDSHAKE", "READY"),
        linha("10:15:01.001", "pod", "back after 583 s with nothing to show (light scans: 20)"), estado("10:15:06.000", "READY", "STANDBY"),
    )

    def test_a_linha_do_tempo_diz_que_a_tela_acabou_e_nao_que_esta_no_relogio(self):
        dito = "\n".join(ler_registro.linha_do_tempo(self.linhas(projecao(*self.CAIDO, *self.ACABOU, *self.DE_VOLTA))))
        esperado = ["Pod: perdido", "Pod: segue perdido, e nenhuma tela espera mais por ele; a busca leve continua", "Pod: sem tela para mostrar, procurando com a busca leve",
                    "Pod: voltou sem tela para mostrar, depois de 9 min 43 s (20 buscas leves)", "Pod: no relógio dele (sem tela para mostrar)"]
        posicoes = [dito.index(t) for t in esperado]
        self.assertEqual(sorted(posicoes), posicoes, dito)
        self.assertEqual(1, dito.count("no relógio dele"), "só depois de voltar")

    def test_a_queda_ja_contada_nao_conta_outra_vez_e_a_busca_largada_nao_e_problema(self):
        texto = projecao(*self.CAIDO, *self.ACABOU, *self.DE_VOLTA)
        dito = "\n".join(pod.texto(self.bloco(texto)))
        self.assertIn("1 queda depois de pronto; pronto por", dito)
        self.assertNotIn("sumiu", dito)
        self.assertNotIn("a projeção acabou com o Pod ainda sem ser achado", dito)
        self.assertEqual([], [a for a in ler_registro.problemas(self.linhas(texto)) if "Pod" in a])
        self.assertEqual(["achou", "largada"], [como for _, _, como in pod._buscas(self.bloco(texto))])

    def test_sumido_nao_e_pronto_ate_voltar(self):
        # Pronto de 10:00:03 a 10:02:00 e, de volta, de 10:15:01 ao fim, 10:20:00.
        self.assertEqual(117 + 299, pod.fatos(self.bloco(projecao(*self.CAIDO, *self.ACABOU, *self.DE_VOLTA)))["pronto_s"])
        self.assertEqual(117, pod.fatos(self.bloco(projecao(*self.CAIDO, *self.ACABOU)))["pronto_s"])

    def test_o_bluetooth_que_desliga_sem_tela_nao_e_queda_e_o_pod_so_volta_a_estar_pronto_quando_se_liga(self):
        texto = projecao(
            *self.CAIDO[:3], linha("10:02:00.000", "pod", "lost, and no screen waits for it; still looked for, with nothing to show"), estado("10:02:00.001", "READY", "BLUETOOTH_OFF"),
            estado("10:05:00.000", "BLUETOOTH_OFF", "STANDBY"), linha("10:05:00.001", "pod", "nothing to show, looking for it with a light scan"), *self.DE_VOLTA[:4])
        dito = "\n".join(ler_registro.linha_do_tempo(self.linhas(texto)))
        self.assertIn("Pod: perdido, sem tela que espere por ele; a busca leve continua", dito)
        self.assertNotIn("segue perdido", dito)
        self.assertNotIn("no relógio dele", dito)
        self.assertIn("0 quedas depois de pronto", "\n".join(pod.texto(self.bloco(texto))))
        self.assertEqual(117 + 299, pod.fatos(self.bloco(texto))["pronto_s"])

    def test_a_busca_que_nao_tinha_como_achar_diz_isso_e_o_pod_segue_como_estava(self):
        texto = projecao(
            *self.CAIDO[:3], estado("10:02:00.000", "READY", "STANDBY"), linha("10:02:02.000", "pod", "nothing to show, looking for it with a light scan"),
            linha("10:02:17.000", "pod", "the light scan could not look for it (refused, or the phone's Location is off)"))
        dito = "\n".join(ler_registro.linha_do_tempo(self.linhas(texto)))
        self.assertIn("Pod: a busca leve não tinha como achá-lo (recusada, ou com a Localização do celular desligada); segue contado como estava", dito)
        self.assertEqual((0, 1197), (pod.fatos(self.bloco(texto))["sumiu"], pod.fatos(self.bloco(texto))["pronto_s"]))


class Problemas(Base):
    def achados(self, texto):
        return ler_registro.problemas(self.linhas(texto))

    def test_a_corrida_boa_nao_tem_problema_do_pod(self):
        self.assertEqual([], [a for a in self.achados(BOA) if "Pod" in a])

    def test_desistiu(self):
        achados = self.achados(projecao(estado("10:00:02.000", "IDLE", "SCANNING"), linha("10:00:03.000", "pod", "scan: a pod was found"),
                                        estado("10:03:00.000", "PIN_NEEDED", "GAVE_UP"), linha("10:03:00.001", "pod", "gave up (PIN_REFUSED)")))
        self.assertTrue(any("o Pod desistiu (PIN_REFUSED)" in a for a in achados), achados)

    def quedas(self, *horas):
        meio = [estado("10:00:02.000", "IDLE", "SCANNING"), linha("10:00:02.500", "pod", "scan: a pod was found"), estado("10:00:03.000", "HANDSHAKE", "READY")]
        for h in horas:
            meio += [estado(h, "READY", "RETRY_WAIT"), estado(h, "RETRY_WAIT", "READY")]
        return self.achados(projecao(*meio))

    def test_mais_de_2_quedas_em_10_minutos(self):
        achados = self.quedas("10:01:00.000", "10:04:00.000", "10:09:00.000")
        self.assertTrue(any("o Pod caiu 3 vezes em 10 min" in a for a in achados), achados)

    def test_duas_quedas_ou_quedas_espacadas_nao_contam(self):
        self.assertFalse(any("o Pod caiu" in a for a in self.quedas("10:01:00.000", "10:04:00.000")))
        self.assertFalse(any("o Pod caiu" in a for a in self.quedas("10:01:00.000", "10:12:00.000", "10:24:00.000")))

    def test_a_janela_de_10_minutos_e_de_600_s_cravados(self):
        self.assertTrue(any("o Pod caiu 3" in a for a in self.quedas("10:01:00.000", "10:05:00.000", "10:11:00.000")))
        self.assertFalse(any("o Pod caiu" in a for a in self.quedas("10:01:00.000", "10:05:00.000", "10:11:00.001")))

    PRONTO = (estado("10:00:02.000", "IDLE", "SCANNING"), linha("10:00:02.500", "pod", "scan: a pod was found"), estado("10:00:03.000", "HANDSHAKE", "READY"))

    def test_pronto_com_manobra_pedida_e_nenhum_quadro(self):
        achados = self.achados(projecao(*self.PRONTO, stats("10:01:00.100", quadros=0, total=0, manobra="0x14")))
        self.assertTrue(any("nenhum quadro de tela foi escrito no Pod" in a for a in achados), achados)

    def test_pronto_com_manobra_e_quadros_nao_e_problema(self):
        achados = self.achados(projecao(*self.PRONTO, stats("10:01:00.100", quadros=3, total=3)))
        self.assertFalse(any("nenhum quadro" in a for a in achados), achados)

    def test_o_nav_do_aa_stats_nao_e_rota_ativa_falso_alarme(self):
        # `nav=` conta qualquer mensagem do canal, até o status «inativo» (que chega quando o Android Auto nem tem rota): sem manobra pedida não há o que acusar.
        achados = self.achados(projecao(*self.PRONTO, aa_nav("10:01:00.000", 3), stats("10:01:00.100", quadros=0, total=0, manobra="none")))
        self.assertFalse(any("nenhum quadro" in a for a in achados), achados)

    def test_sem_manobra_pedida_nenhum_quadro_nao_e_problema(self):
        achados = self.achados(projecao(*self.PRONTO, stats("10:01:00.100", quadros=0, total=0, manobra="none")))
        self.assertFalse(any("nenhum quadro" in a for a in achados), achados)

    def test_sem_pod_stats_o_leitor_nao_sabe_e_nao_acusa(self):
        achados = self.achados(projecao(*self.PRONTO, aa_nav("10:01:00.000", 4)))
        self.assertFalse(any("nenhum quadro" in a for a in achados), achados)

    def test_a_sessao_que_desistiu_sem_achar_o_pod_em_mais_de_60_s_e_problema(self):
        achados = self.achados(projecao(estado("10:00:02.000", "IDLE", "SCANNING"), linha("10:01:30.000", "pod", "scan: started"),
                                        estado("10:01:40.000", "SCANNING", "GAVE_UP"), linha("10:01:40.001", "pod", "gave up (NOT_FOUND)")))
        self.assertTrue(any("nenhum Pod achado em 1 min 38 s de busca (a sessão desistiu)" in a for a in achados), achados)

    def test_a_busca_aberta_quando_a_projecao_acaba_nao_e_defeito_e_vai_ao_resumo(self):
        texto = projecao(estado("10:00:02.000", "IDLE", "SCANNING"), linha("10:01:30.000", "pod", "scan: started"))
        achados = self.achados(texto)
        self.assertFalse(any("nenhum Pod achado" in a or "Pod só foi achado" in a for a in achados), achados)
        resumo = "\n".join(pod.texto(self.bloco(texto)))
        self.assertIn("a projeção acabou com o Pod ainda sem ser achado", resumo)
        self.assertIn("sem defeito: o Pod pode estar desligado", resumo)

    def test_a_busca_parada_pelo_desligar_tambem_nao_e_defeito(self):
        texto = projecao(estado("10:00:02.000", "IDLE", "SCANNING"), estado("10:05:00.000", "SCANNING", "IDLE"))
        self.assertFalse(any("nenhum Pod achado" in a for a in self.achados(texto)))

    def test_a_busca_curta_aberta_no_fim_nao_diz_nada(self):
        texto = projecao(estado("10:19:50.000", "IDLE", "SCANNING"))
        self.assertNotIn("sem ser achado", "\n".join(pod.texto(self.bloco(texto))))

    def test_achado_depois_de_60_s_e_problema_e_antes_nao(self):
        tarde = self.achados(projecao(estado("10:00:02.000", "IDLE", "SCANNING"), linha("10:01:12.000", "pod", "scan: a pod was found"), estado("10:01:13.000", "HANDSHAKE", "READY")))
        self.assertTrue(any("o Pod só foi achado" in a for a in tarde), tarde)
        cedo = self.achados(projecao(estado("10:00:02.000", "IDLE", "SCANNING"), linha("10:01:02.000", "pod", "scan: a pod was found"), estado("10:01:03.000", "HANDSHAKE", "READY")))
        self.assertFalse(any("Pod só foi achado" in a or "nenhum Pod achado" in a for a in cedo), cedo)

    def test_a_projecao_do_painel_nao_recebe_os_problemas_do_pod(self):
        achados = self.achados(projecao(linha("10:00:02.000", "wifi", "connected 'RE_****34' in 900ms"), config="settings in use: density=180"))
        self.assertFalse(any("Pod" in a for a in achados))


class Secoes(Base):
    PAINEL = projecao(linha("10:00:01.500", "projection", "projection: foreground types accepted: connectedDevice|location (0x18)"),
                      linha("10:00:02.000", "wifi", "connected 'RE_****34' in 900ms"),
                      linha("10:00:20.000", "stream", "video fps target=16 sent=15.9 (80frames/5.0s) composed=16.0 dash=15.0 kbps=900"),
                      config="settings in use: density=180 fastNavEntry=false quietReaction=false videoEncoder=PHONE")

    def test_a_projecao_do_pod_nao_mostra_as_secoes_do_painel(self):
        saida = self.saida(BOA)
        for secao in ("TESTE DO ITEM 1a", "VÍDEO DO PAINEL", "CORRIDAS POR CHAVES EXPERIMENTAIS", "PACOTES DO PAINEL", "entrada no modo mapa", "reação ao painel mudo"):
            self.assertNotIn(secao, saida)
        self.assertIn("Pod: pronto", saida)

    def test_a_linha_do_servico_antes_da_projecao_do_pod_nao_faz_o_teste_do_item_1a(self):
        # No registro de verdade a linha do serviço em primeiro plano vem logo ANTES de `projeção ligada`, fora do bloco.
        antes = CABECALHO + linha("10:00:00.900", "projection", "projection: foreground types accepted: connectedDevice|location (0x18)")
        saida = self.saida(BOA.replace(CABECALHO, antes, 1))
        self.assertNotIn("TESTE DO ITEM 1a", saida)
        self.assertIn("Pod: pronto", saida)

    def test_a_projecao_do_painel_mostra_as_secoes_de_sempre(self):
        saida = self.saida(self.PAINEL)
        self.assertIn("TESTE DO ITEM 1a", saida)
        self.assertIn("entrada no modo mapa", saida)
        self.assertNotIn("Pod:", saida)

    def test_com_as_duas_a_do_painel_ainda_tem_as_secoes_dela_sem_a_do_pod(self):
        saida = self.saida(BOA + self.PAINEL)
        self.assertIn("TESTE DO ITEM 1a", saida)
        self.assertIn("Pod: pronto", saida)
        self.assertIn("entrada no modo mapa", saida)


class ChavesDaBuildNova(Base):
    """O envio fixo (a build sem as duas chaves de envio) só é reconhecido pela projeção do modo Pod; o painel segue lido como sempre."""

    def painel(self, config="settings in use: density=180 fastNavEntry=false quietReaction=false videoEncoder=PHONE"):
        return projecao(linha("10:00:02.000", "wifi", "connected 'RE_****34' in 900ms"), config=config)

    def fixo(self, texto):
        linhas = self.linhas(texto)
        return ab.configuracao_por_projecao(linhas, ler_registro.projecoes(linhas))[0]["envio_fixo"]

    def test_a_projecao_do_modo_pod_tem_o_envio_fixo(self):
        self.assertTrue(self.fixo(BOA))
        self.assertTrue(ab.envio_fixo("settings in use: density=180 tripperPod=true", []))

    def test_a_chave_do_pod_desligada_nao_basta(self):
        self.assertFalse(ab.envio_fixo("settings in use: density=180 tripperPod=false", []))

    def test_o_painel_com_as_chaves_da_build_nova_segue_como_antes(self):
        for chave in ("fastNavEntry", "quietReaction", "strongerVideo", "containBigFrames"):
            self.assertFalse(ab.envio_fixo(f"settings in use: density=180 {chave}=false", []), chave)
        self.assertFalse(self.fixo(self.painel()))
        saida = self.saida(self.painel())
        self.assertIn("build anterior às chaves experimentais", saida)

    def test_a_build_das_chaves_de_envio_ainda_como_chaves_nao_e_fixa(self):
        self.assertFalse(self.fixo(self.painel("settings in use: density=180 pacePackets=true sendOnChange=true tripperPod=true")))

    def test_a_linha_sem_nenhuma_chave_nova_segue_como_build_anterior(self):
        self.assertFalse(self.fixo(self.painel("settings in use: density=180 videoEncoder=PHONE")))
        self.assertIn("build anterior às chaves experimentais", self.saida(self.painel("settings in use: density=180 videoEncoder=PHONE")))

    def test_o_registro_do_pod_nao_traz_o_aviso_de_build_anterior(self):
        self.assertNotIn("build anterior às chaves experimentais", self.saida(BOA))


if __name__ == "__main__":
    unittest.main()
