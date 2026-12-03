"""Tests of chaves.py: the runs grouped by the experimental keys that were on, and the comparison with the criteria written in the module (item 15, 11/11/2026).
Synthetic logs only."""
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import chaves  # noqa: E402
import ler_registro  # noqa: E402
from test_ler_registro import escreve, linha  # noqa: E402

TODAS = [c[0] for c in chaves.CHAVES]


def settings(hora, *ligadas, com_campos=True):
    campos = " ".join(f"{c}={'true' if c in ligadas else 'false'}" for c in TODAS) if com_campos else ""
    return linha(hora, "settings", f"settings in use: density=180 fpsCeiling=4 {campos}".rstrip())


def projecao_de(hora_ligar, hora_desligar, *meio):
    return (f"{hora_ligar}  +     0ms  ---- projeção ligada: projection ----\n" + "".join(meio) +
            f"{hora_desligar}  +     0ms  ---- projeção desligada: projection ----\n")


def resumo(hora, streaming="1h00m", dark=None):
    texto = f"resumo duration={streaming} streaming={streaming} drops dash=0 aa=0 watchdogs=0 frames=1000 fps avg=4.0 min=2.0 gap max=0.3s"
    return linha(hora, "projection", texto + (f" dark={dark}" if dark else "") + " thermal max=none battery 80→79% (-1) marks=0")


def janela(hora, kbps=300, late=0, cheia="true"):
    return linha(hora, "stream", f"video fps target=4 sent=2.0 (10frames/5.1s) kbps={kbps} late={late} full={cheia} look=20/3.0/5.0ms")


def queda(hora, atras="0.3"):
    return linha(hora, "wifi", f"W: link lost — reconnecting in 4000ms (after 70 s on 2452 MHz; rssi -83, last dash packet {atras} s before)")


def device(hora, dbm):
    return linha(hora, "device", f"device bike={dbm}dBm/2452MHz/58Mbps data=wifi")


def lido(texto, nome="ride-20261108-100000.log"):
    d = tempfile.mkdtemp()
    escreve(d, nome, texto)
    return ler_registro.ler([d])


class LinhasDeChavesTest(unittest.TestCase):
    def test_the_settings_line_gives_the_keys_that_are_true(self):
        ligadas, conhecido = chaves.chaves_da_linha(settings("10:00:00.000", "experimentRtpPacing", "experimentFocusGap").split("] ", 1)[1].strip())
        self.assertEqual({"experimentRtpPacing", "experimentFocusGap"}, ligadas)
        self.assertTrue(conhecido)

    def test_a_settings_line_without_the_fields_is_a_build_that_did_not_say(self):
        ligadas, conhecido = chaves.chaves_da_linha("settings in use: density=180 fpsCeiling=4")
        self.assertEqual((set(), False), (ligadas, conhecido))

    def test_the_on_line_names_the_keys_by_their_words(self):
        t = ("connection experiments ON: video pacing (RTP packets spaced out); lower adaptive bitrate (200 kbps target); "
             "day and night remembered between looks (dawn at sunrise, not before it)")
        self.assertEqual(({"experimentRtpPacing", "experimentAdaptiveBitrate", "experimentNightMemory"}, True), chaves.chaves_da_linha(t))

    def test_every_key_has_a_phrase_that_is_found_and_other_lines_are_none(self):
        for campo, _, trecho in chaves.CHAVES:
            self.assertEqual(({campo}, True), chaves.chaves_da_linha(f"connection experiments ON: {trecho}"))
        self.assertIsNone(chaves.chaves_da_linha("setting experimentRtpPacing: false -> true"))

    def test_the_seven_keys_of_the_fifth_round_are_found_by_the_lines_the_app_writes_and_only_by_them(self):
        # the phrases as SettingsInUse.experimentsLine writes them (app/src/main/java/com/reau/app/settings/SettingsInUse.kt)
        escritas = {
            "experimentWeatherAge": "weather hidden from the dash after 30 min without a fetch (not 3 h)",
            "experimentHeatCeiling": "frame ceiling lowered by the battery temperature (from 44 C)",
            "experimentGpsSpeed": "GPS speed for the speed profile when the GPS is already listened to",
            "experimentRecalcInactive": "a short inactive of the route shown as a recalculation (8 s)",
            "experimentColorMatrix": "encoder asked for BT.601 limited-range colours",
            "experimentProtocolSix": "protocol 6.0 asked of Android Auto first (1.7 if it does not take it)",
            "experimentTolerantRx": "tolerant dash silence watch (12 s noted, 60 s ends the session) and control packets 12 ms apart",
        }
        for campo, frase in escritas.items():
            self.assertEqual(({campo}, True), chaves.chaves_da_linha(f"connection experiments ON: {frase}"), campo)
        todas = "connection experiments ON: " + "; ".join(escritas.values())
        self.assertEqual((set(escritas), True), chaves.chaves_da_linha(todas))
        self.assertEqual("clima velho some + teto pelo calor da bateria + velocidade do GPS", chaves.rotulo(frozenset(list(escritas)[:3]), True))

    def test_the_wake_key_of_15_11_is_found_by_the_line_the_app_writes_and_only_by_it(self):
        # the phrase as SettingsInUse.experimentsLine writes it (app/src/main/java/com/reau/app/settings/SettingsInUse.kt)
        escrita = "Android Auto woken (its settings opened) before a dial that may find it frozen by Android"
        self.assertEqual(({"experimentWakeAa"}, True), chaves.chaves_da_linha(f"connection experiments ON: {escrita}"))
        self.assertEqual(({"experimentWakeAa", "experimentFocusGap"}, True),
                         chaves.chaves_da_linha(f"connection experiments ON: 400 ms focus gap when a keyframe is asked of Android Auto; {escrita}"))
        self.assertEqual(({"experimentWakeAa"}, True), chaves.chaves_da_linha("settings in use: density=180 experimentWakeAa=true experimentStartGuard=true"))
        self.assertEqual("acordar o Android Auto", chaves.rotulo(frozenset({"experimentWakeAa"}), True))
        self.assertEqual("bitrate menor + acordar o Android Auto", chaves.rotulo(frozenset({"experimentWakeAa", "experimentAdaptiveBitrate"}), True))

    def test_the_encoder_low_latency_key_is_found_by_the_line_the_app_writes_and_only_by_it(self):
        # the phrase as SettingsInUse.experimentsLine writes it (app/src/main/java/com/reau/app/settings/SettingsInUse.kt)
        escrita = "Qualcomm encoder asked not to hold frames (the maker's low-latency key)"
        self.assertEqual(({"experimentEncoderLowLatency"}, True), chaves.chaves_da_linha(f"connection experiments ON: {escrita}"))
        self.assertEqual(({"experimentEncoderLowLatency"}, True), chaves.chaves_da_linha("settings in use: density=180 experimentEncoderLowLatency=true experimentStartGuard=true"))
        self.assertEqual("baixa latência do codificador", chaves.rotulo(frozenset({"experimentEncoderLowLatency"}), True))

    def test_the_six_three_fps_key_is_found_by_the_line_the_app_writes_and_only_by_it(self):
        # the phrase as SettingsInUse.experimentsLine writes it (app/src/main/java/com/reau/app/settings/SettingsInUse.kt)
        escrita = "video at 6 fps (3 fps in the reduced profile)"
        self.assertEqual(({"experimentFpsSixThree"}, True), chaves.chaves_da_linha(f"connection experiments ON: {escrita}"))
        self.assertEqual(({"experimentFpsSixThree", "experimentFocusGap"}, True),
                         chaves.chaves_da_linha(f"connection experiments ON: 400 ms focus gap when a keyframe is asked of Android Auto; {escrita}"))
        self.assertEqual(({"experimentFpsSixThree"}, True), chaves.chaves_da_linha("settings in use: density=180 experimentFpsSixThree=true experimentStartGuard=true"))
        self.assertEqual((set(), True), chaves.chaves_da_linha("settings in use: density=180 experimentFpsSixThree=false experimentStartGuard=true"))
        self.assertEqual("vídeo a 6/3 fps", chaves.rotulo(frozenset({"experimentFpsSixThree"}), True))
    def test_the_motorcycle_key_is_found_by_the_line_the_app_writes_and_only_by_it(self):
        # the phrase as SettingsInUse.experimentsLine writes it (app/src/main/java/com/reau/app/settings/SettingsInUse.kt)
        escrita = "head unit announced to Android Auto as a motorcycle (vehicle id reau-moto-1)"
        self.assertEqual(({"experimentMotorcycle"}, True), chaves.chaves_da_linha(f"connection experiments ON: {escrita}"))
        self.assertEqual(({"experimentMotorcycle", "experimentFocusGap"}, True),
                         chaves.chaves_da_linha(f"connection experiments ON: 400 ms focus gap when a keyframe is asked of Android Auto; {escrita}"))
        self.assertEqual(({"experimentMotorcycle"}, True), chaves.chaves_da_linha("settings in use: density=180 experimentMotorcycle=true experimentStartGuard=true"))
        self.assertEqual((set(), True), chaves.chaves_da_linha("settings in use: density=180 experimentMotorcycle=false experimentStartGuard=true"))
        self.assertEqual("central anunciada como moto", chaves.rotulo(frozenset({"experimentMotorcycle"}), True))

    def test_the_bind_retries_key_is_found_in_the_old_line_with_the_lock_and_in_the_new_one_without_it(self):
        antes = "connection experiments ON: Wi-Fi low-latency lock and bind retries on the same network"
        agora = "connection experiments ON: bind retries on the same network"
        self.assertEqual(({"experimentWifiBind"}, True), chaves.chaves_da_linha(antes))
        self.assertEqual(({"experimentWifiBind"}, True), chaves.chaves_da_linha(agora))

    def test_the_labels(self):
        self.assertEqual("sem registro das chaves", chaves.rotulo(frozenset(), False))
        self.assertEqual("nenhuma", chaves.rotulo(frozenset(), True))
        self.assertEqual("bitrate menor + pausa do foco", chaves.rotulo(frozenset({"experimentFocusGap", "experimentAdaptiveBitrate"}), True))


class PorProjecaoTest(unittest.TestCase):
    def estados(self, texto):
        linhas = lido(texto)
        return chaves.por_projecao(linhas, ler_registro.projecoes(linhas))

    def test_a_run_with_one_of_the_keys_of_the_fifth_round_is_a_group_of_its_own(self):
        t = (projecao_de("10:00:00.000", "10:10:00.000", settings("10:00:00.004", "experimentGpsSpeed", "experimentTolerantRx")) +
             projecao_de("11:00:00.000", "11:10:00.000", settings("11:00:00.004")))
        self.assertEqual([(frozenset({"experimentGpsSpeed", "experimentTolerantRx"}), True), (frozenset(), True)], self.estados(t))

    def test_the_settings_line_after_the_marker_is_the_projections(self):
        t = (projecao_de("10:00:00.000", "10:10:00.000", settings("10:00:00.004", "experimentRtpPacing")) +
             projecao_de("11:00:00.000", "11:10:00.000", settings("11:00:00.004")))
        self.assertEqual([(frozenset({"experimentRtpPacing"}), True), (frozenset(), True)], self.estados(t))

    def test_the_line_of_the_process_start_before_the_marker_is_used_when_none_comes_after(self):
        t = settings("09:59:50.000", "experimentFocusGap") + projecao_de("10:00:00.000", "10:10:00.000", linha("10:00:01.000", "wifi", "x"))
        self.assertEqual([(frozenset({"experimentFocusGap"}), True)], self.estados(t))

    def test_a_line_that_comes_late_in_the_projection_does_not_change_its_state(self):
        t = (settings("09:59:50.000") + projecao_de("10:00:00.000", "10:10:00.000", settings("10:05:00.000", "experimentRtpPacing")))
        self.assertEqual([(frozenset(), True)], self.estados(t))

    def test_the_on_line_adds_to_the_settings_line_and_marks_the_state_as_known(self):
        t = projecao_de("10:00:00.000", "10:10:00.000", settings("10:00:00.004", com_campos=False),
                        linha("10:00:00.005", "settings", "connection experiments ON: 400 ms focus gap when a keyframe is asked of Android Auto"))
        self.assertEqual([(frozenset({"experimentFocusGap"}), True)], self.estados(t))

    def test_the_start_guard_that_comes_on_by_default_is_no_experiment_and_groups_nothing(self):
        # since 11/11/2026 `settings in use:` says experimentStartGuard=true in every ride, with no experiment on
        sozinha = "settings in use: density=180 experimentRtpPacing=false experimentStartGuard=true experimentFocusGap=false"
        self.assertEqual((set(), True), chaves.chaves_da_linha(sozinha))
        com_outra = "settings in use: density=180 experimentRtpPacing=false experimentStartGuard=true experimentFocusGap=true"
        self.assertEqual(({"experimentFocusGap"}, True), chaves.chaves_da_linha(com_outra))
        self.assertNotIn("experimentStartGuard", [c[0] for c in chaves.CHAVES])
        t = projecao_de("10:00:00.000", "10:10:00.000", linha("10:00:00.004", "settings", sozinha))
        self.assertEqual([(frozenset(), True)], self.estados(t))
        self.assertEqual("nenhuma", chaves.rotulo(frozenset(), True))

    def test_a_log_with_no_key_line_at_all_is_unknown(self):
        t = projecao_de("10:00:00.000", "10:10:00.000", linha("10:00:01.000", "wifi", "x"))
        self.assertEqual([(frozenset(), False)], self.estados(t))

    def test_a_new_settings_line_forgets_the_on_line_before_it(self):
        t = (projecao_de("10:00:00.000", "10:10:00.000", settings("10:00:00.004", "experimentRtpPacing"),
                         linha("10:00:00.005", "settings", "connection experiments ON: video pacing (RTP packets spaced out)")) +
             projecao_de("11:00:00.000", "11:10:00.000", settings("11:00:00.004")))
        self.assertEqual([(frozenset({"experimentRtpPacing"}), True), (frozenset(), True)], self.estados(t))


def corrida(rotulo, horas, quedas=0, firmes=0, janelas=0, janelas_late=0, kbps=(), escuro_s=0.0, conhecido=True):
    return {"rotulo": rotulo, "conhecido": conhecido, "arquivo": "ride.log", "hora": "10:00:00.000", "transmitindo_s": horas * 3600.0, "quedas": quedas, "firmes": firmes,
            "janelas": janelas, "janelas_late": janelas_late, "late": janelas_late, "kbps": list(kbps), "escuro_s": escuro_s}


def grupo(rotulo, projecoes, horas, firmes, **mais):
    """[projecoes] runs, [horas] in all and [firmes] firm drops (all on the first run). The extra numbers (windows, late, kbps, dark seconds) are PER RUN."""
    saida = []
    for k in range(projecoes):
        saida.append(corrida(rotulo, horas / projecoes, quedas=firmes if k == 0 else 0, firmes=firmes if k == 0 else 0, **mais))
    return saida


class VereditoTest(unittest.TestCase):
    def veredito(self, base, outro):
        g = chaves.agrupar(base + outro)
        return chaves.veredito(g[outro[0]["rotulo"]], g.get(chaves.NENHUMA))

    def test_worse_needs_one_and_a_half_times_the_rate_and_two_more_drops(self):
        base = grupo("nenhuma", 4, 4.0, 4)  # 1 firm drop per hour
        # in 2 h the reference would have 2: 3 is 1.5 times but only 1 more; 4 is 2 times and 2 more
        self.assertEqual("sem diferença que se veja", self.veredito(base, grupo("bitrate menor", 3, 2.0, 3))[0])
        self.assertEqual("PIOR", self.veredito(base, grupo("bitrate menor", 3, 2.0, 4))[0])

    def test_the_ratio_is_what_decides_when_the_difference_is_big_enough(self):
        base = grupo("nenhuma", 4, 10.0, 10)  # 1 per hour
        # in 10 h: 10 expected; 14 is 1.4 times (+4): not enough; 15 is exactly 1.5 times: worse
        self.assertEqual("sem diferença que se veja", self.veredito(base, grupo("bitrate menor", 4, 10.0, 14))[0])
        self.assertEqual("PIOR", self.veredito(base, grupo("bitrate menor", 4, 10.0, 15))[0])

    def test_exactly_one_and_a_half_times_with_two_more_is_worse(self):
        base = grupo("nenhuma", 4, 4.0, 4)  # 1 per hour: 4 expected in 4 h
        self.assertEqual("PIOR", self.veredito(base, grupo("bitrate menor", 4, 4.0, 6))[0])

    def test_exactly_two_thirds_with_two_fewer_is_better(self):
        base = grupo("nenhuma", 4, 4.0, 12)  # 3 per hour: 6 expected in 2 h
        self.assertEqual("MELHOR", self.veredito(base, grupo("bitrate menor", 3, 2.0, 4))[0])
        self.assertEqual("sem diferença que se veja", self.veredito(base, grupo("bitrate menor", 3, 2.0, 5))[0])

    def test_better_is_the_mirror(self):
        base = grupo("nenhuma", 4, 4.0, 8)  # 2 per hour
        # in 2 h: 4 expected; 3 is not 1/1.5 of 4 (2.67) and 2 is, with 2 fewer
        self.assertEqual("sem diferença que se veja", self.veredito(base, grupo("bitrate menor", 3, 2.0, 3))[0])
        self.assertEqual("MELHOR", self.veredito(base, grupo("bitrate menor", 3, 2.0, 2))[0])

    def test_a_big_ratio_with_a_small_difference_is_chance(self):
        base = grupo("nenhuma", 4, 10.0, 1)  # 0.1 per hour
        # 1 h: 0.1 expected, 1 seen is 10 times but under 2 more
        self.assertEqual("sem diferença que se veja", self.veredito(base, grupo("bitrate menor", 3, 1.0, 1))[0])
        self.assertEqual("PIOR", self.veredito(base, grupo("bitrate menor", 3, 1.0, 3))[0])

    def test_too_little_data_in_the_group_or_in_the_reference_gives_no_verdict(self):
        base = grupo("nenhuma", 4, 4.0, 4)
        palavra, motivo = self.veredito(base, grupo("bitrate menor", 3, 0.5, 5))  # half an hour
        self.assertEqual("dados insuficientes", palavra)
        self.assertIn("0.5 h", motivo)
        self.assertEqual("dados insuficientes", self.veredito(base, grupo("bitrate menor", 2, 3.0, 5))[0])  # two runs
        self.assertEqual("dados insuficientes", self.veredito(grupo("nenhuma", 4, 0.8, 0), grupo("bitrate menor", 3, 3.0, 5))[0])
        palavra, motivo = self.veredito(grupo("nenhuma", 4, 0.8, 0), grupo("bitrate menor", 3, 3.0, 5))
        self.assertIn("a referência", motivo)

    def test_half_an_hour_is_not_enough_even_with_many_runs_and_many_runs_is_not_enough_with_little_time(self):
        base = grupo("nenhuma", 4, 4.0, 4)
        self.assertEqual("dados insuficientes", self.veredito(base, grupo("bitrate menor", 5, 0.5, 5))[0])
        self.assertEqual("dados insuficientes", self.veredito(base, grupo("bitrate menor", 2, 5.0, 5))[0])

    def test_exactly_one_hour_and_three_runs_is_enough(self):
        base = grupo("nenhuma", 3, 1.0, 3)
        self.assertNotEqual("dados insuficientes", self.veredito(base, grupo("bitrate menor", 3, 1.0, 9))[0])

    def test_without_the_reference_group_there_is_no_verdict(self):
        g = chaves.agrupar(grupo("bitrate menor", 3, 3.0, 5))
        self.assertEqual("sem referência", chaves.veredito(g["bitrate menor"], None)[0])


class TextoTest(unittest.TestCase):
    def test_the_reference_comes_first_and_each_group_gets_its_numbers_and_verdict(self):
        cs = (grupo("bitrate menor", 3, 2.0, 4, janelas=10, janelas_late=1, kbps=[200, 220], escuro_s=60.0) +
              grupo("nenhuma", 4, 4.0, 4, janelas=10, janelas_late=1, kbps=[300], escuro_s=120.0) +
              grupo("sem registro das chaves", 3, 5.0, 9, conhecido=False))
        t = chaves.texto(cs)
        self.assertTrue(t[0].startswith("nenhuma: 4 projeções, 4,0 h transmitindo, 4 quedas (1,00/h), 4 com Wi-Fi firme (1,00/h)"), t[0])
        self.assertTrue(t[0].endswith("— referência"))
        self.assertIn("bitrate menor: 3 projeções, 2,0 h transmitindo", t[1])
        self.assertIn("— PIOR: 4 quedas com Wi-Fi firme onde a referência faria ~2.0", t[1])
        self.assertIn("sem veredito (a build não escrevia as chaves)", t[-1])

    def test_late_seconds_without_image_and_kbps_come_as_notes_only_with_enough_data(self):
        cs = (grupo("bitrate menor", 3, 3.0, 0, janelas=300, janelas_late=60, kbps=[200], escuro_s=900.0) +
              grupo("nenhuma", 3, 3.0, 0, janelas=300, janelas_late=10, kbps=[300], escuro_s=60.0))
        notas = [l for l in chaves.texto(cs) if l.startswith("    nota:")]
        self.assertEqual(3, len(notas), notas)
        self.assertIn("`late` em 20.0 % das janelas contra 3.3 % da referência", notas[0])
        self.assertIn("sem imagem 900 s por hora contra 60 s da referência", notas[1])
        self.assertIn("kbps médio em movimento 200 contra 300", notas[2])
        self.assertIn("legibilidade", notas[2])

    def test_a_late_rate_under_twice_the_reference_or_with_few_windows_is_not_noted(self):
        cs = (grupo("bitrate menor", 3, 3.0, 0, janelas=300, janelas_late=50) + grupo("nenhuma", 3, 3.0, 0, janelas=300, janelas_late=30))
        self.assertEqual([], [l for l in chaves.texto(cs) if "late" in l and l.startswith("    nota")])
        cs = (grupo("bitrate menor", 3, 3.0, 0, janelas=30, janelas_late=20) + grupo("nenhuma", 3, 3.0, 0, janelas=300, janelas_late=3))  # 90 windows < 100
        self.assertEqual([], [l for l in chaves.texto(cs) if "late" in l and l.startswith("    nota")])

    def test_no_runs_no_text(self):
        self.assertEqual([], chaves.texto([]))


class FatosEFirmezaTest(unittest.TestCase):
    """The reader builds each run's facts: firm drops (good signal), not the bike switched off, hours from the resumo, late and kbps from the windows."""

    def corridas(self, texto):
        return ler_registro.corridas(lido(texto))

    def test_a_drop_with_a_good_signal_before_it_is_firm_and_one_with_a_bad_signal_is_not(self):
        t = projecao_de("10:00:00.000", "10:10:00.000", settings("10:00:00.004", "experimentRtpPacing"),
                        device("10:02:30.000", -60), queda("10:03:00.000"),
                        linha("10:03:20.000", "wifi", "bike network available"),
                        device("10:05:30.000", -82), queda("10:06:00.000"),
                        linha("10:06:20.000", "wifi", "bike network available"),
                        queda("10:08:00.000"), linha("10:08:20.000", "wifi", "bike network available"),
                        resumo("10:09:59.000", streaming="9m00s"), janela("10:05:00.000", kbps=300, late=2), janela("10:05:05.000", kbps=100, late=0, cheia="false"))
        [c] = self.corridas(t)
        self.assertEqual("espaçar o RTP", c["rotulo"])
        self.assertEqual((3, 1), (c["quedas"], c["firmes"]))  # the third has no signal in the log: not firm
        self.assertEqual(540.0, c["transmitindo_s"])
        self.assertEqual((2, 1, 2), (c["janelas"], c["janelas_late"], c["late"]))
        self.assertEqual([300], c["kbps"])  # only the full windows (in movement)

    def test_the_signal_exactly_at_the_limit_is_firm_and_one_below_is_not(self):
        for dbm, esperado in ((-75, 1), (-76, 0)):
            t = projecao_de("10:00:00.000", "10:10:00.000", settings("10:00:00.004"), device("10:02:30.000", dbm), queda("10:03:00.000"),
                            linha("10:03:20.000", "wifi", "bike network available"))
            self.assertEqual(esperado, self.corridas(t)[0]["firmes"], dbm)

    def test_the_bike_switched_off_is_not_a_drop(self):
        hist = linha("10:02:50.000", "link", "rssi=-60 dBm tx=58 rx=58 Mbps 2.4 GHz | last 60 s, every 5 s: rssi -60 -60 -61 -60 -60 -60")
        t = projecao_de("10:00:00.000", "10:10:00.000", settings("10:00:00.004"), hist, queda("10:03:00.000"))
        [c] = self.corridas(t)
        self.assertEqual((0, 0), (c["quedas"], c["firmes"]))

    def test_the_link_history_is_used_when_there_is_no_look_of_the_dash(self):
        hist = linha("10:02:50.000", "link", "rssi=-60 dBm tx=58 rx=58 Mbps 2.4 GHz | last 60 s, every 5 s: rssi -60 -60 -61 -60 -60 -60")
        t = projecao_de("10:00:00.000", "10:10:00.000", settings("10:00:00.004"), hist, queda("10:03:00.000"),
                        linha("10:03:20.000", "wifi", "bike network available"))
        [c] = self.corridas(t)
        self.assertEqual((1, 1), (c["quedas"], c["firmes"]))

    def test_a_run_without_a_resumo_has_no_hours(self):
        t = projecao_de("10:00:00.000", "10:10:00.000", settings("10:00:00.004"))
        self.assertIsNone(self.corridas(t)[0]["transmitindo_s"])

    def test_the_dark_seconds_come_from_the_resumo(self):
        t = projecao_de("10:00:00.000", "10:10:00.000", settings("10:00:00.004"), resumo("10:09:59.000", dark="2/3m02s (max 1m08s)"))
        self.assertEqual(182.0, self.corridas(t)[0]["escuro_s"])


class LinhaDeComandoTest(unittest.TestCase):
    def rodar(self, texto, *args):
        d = tempfile.mkdtemp()
        escreve(d, "ride-20261108-100000.log", texto)
        return subprocess.run([sys.executable, "-I", str(AQUI / "ler_registro.py"), d, "--tudo", *args], capture_output=True, text=True, encoding="utf-8")

    def test_the_section_appears_with_the_groups_and_the_help_carries_the_criteria(self):
        t = (projecao_de("10:00:00.000", "10:30:00.000", settings("10:00:00.004"), resumo("10:29:59.000", streaming="30m00s")) +
             projecao_de("11:00:00.000", "11:30:00.000", settings("11:00:00.004", "experimentFocusGap"), resumo("11:29:59.000", streaming="30m00s")))
        saida = self.rodar(t).stdout
        self.assertIn("CORRIDAS POR CHAVES EXPERIMENTAIS", saida)
        self.assertIn("nenhuma: 1 projeção, 0,5 h transmitindo", saida)
        self.assertIn("pausa do foco: 1 projeção", saida)
        ajuda = subprocess.run([sys.executable, "-I", str(AQUI / "ler_registro.py"), "--help"], capture_output=True, text=True, encoding="utf-8").stdout
        for pedaco in ("CRITÉRIOS", "queda com Wi-Fi firme", "-75 dBm", "1 h e 3 projeções", "1,5 vez"):
            self.assertIn(pedaco, ajuda)

    def test_logs_from_a_build_before_the_keys_say_there_is_nothing_to_compare(self):
        t = projecao_de("10:00:00.000", "10:30:00.000", settings("10:00:00.004", com_campos=False))
        self.assertIn("nenhuma das 1 projeções traz o estado das chaves", self.rodar(t).stdout)


NOVA = "settings in use: density=180 fpsCeiling=6 videoPace=REAU videoEncoder=PHONE lightVideo=true answerCalls=true announceMotorcycle=true"
FIXAS = "as chaves 'Só o que mudou' e 'Espaçar os pacotes' são fixas nesta build (sempre ligadas): nada a comparar"
ANTERIOR = "traz o estado das chaves (build anterior às chaves experimentais): nada a comparar"


def stats(hora, pace="on"):
    return linha(hora, "dash", f"dash-stats 5.0s: tx=14 (0501=4) rx=28 (0101=5) acks=0 buttons=0 telemetry=23 heartbeats=7 tx-fail=0 pace={pace} waited=53.5ms max=1.8ms last-rx=81ms ago")


class ChavesFixasDaBuildNovaTest(unittest.TestCase):
    """03/12/2026: desde a 0.4.1 «Só o que mudou» e «Espaçar os pacotes» são sempre ligadas e a `settings in use:` não as traz; a seção dizia «build anterior às chaves experimentais»."""

    def rodar(self, texto):
        d = tempfile.mkdtemp()
        escreve(d, "ride-20261108-100000.log", texto)
        return subprocess.run([sys.executable, "-I", str(AQUI / "ler_registro.py"), d, "--tudo"], capture_output=True, text=True, encoding="utf-8").stdout

    def projecao(self, *meio, hora="10:00:00.000", fim="10:10:00.000"):
        return projecao_de(hora, fim, *meio)

    def corridas(self, texto):
        return ler_registro.corridas(lido(texto))

    def test_a_linha_da_build_nova_com_a_chave_do_video_leve_diz_que_as_chaves_sao_fixas(self):
        saida = self.rodar(self.projecao(linha("10:00:00.004", "settings", NOVA)))
        self.assertIn("CORRIDAS POR CHAVES EXPERIMENTAIS: " + FIXAS, saida)
        self.assertNotIn("build anterior às chaves experimentais", saida)

    def test_a_linha_so_com_a_chave_do_video_leve_tambem_e_da_build_nova(self):
        saida = self.rodar(self.projecao(linha("10:00:00.004", "settings", "settings in use: density=180 fpsCeiling=6 lightVideo=false answerCalls=true")))
        self.assertIn("CORRIDAS POR CHAVES EXPERIMENTAIS: " + FIXAS, saida)

    def test_a_linha_so_com_o_codificador_e_da_build_nova_so_com_as_duas_marcas_do_envio_fixo(self):
        # Sem a chave do vídeo leve a build nova não traz `pacePackets=` nem `sendOnChange=`; o que a reconhece são o `dash-stats` com `pace=on` e a linha `send-on-change on`.
        sem_leve = "settings in use: density=180 fpsCeiling=6 videoPace=REAU videoEncoder=SOFTWARE answerCalls=true"
        saida = self.rodar(self.projecao(linha("10:00:00.004", "settings", sem_leve), linha("10:00:05.000", "dash", "send-on-change on"), stats("10:00:10.000")))
        self.assertIn("CORRIDAS POR CHAVES EXPERIMENTAIS: " + FIXAS, saida)
        saida = self.rodar(self.projecao(linha("10:00:00.004", "settings", sem_leve + " pacePackets=true"), linha("10:00:05.000", "dash", "send-on-change on"), stats("10:00:10.000")))
        self.assertNotIn("fixas nesta build", saida)

    def test_a_linha_de_26_11_com_o_codificador_e_sem_as_chaves_nao_e_fixa(self):
        # Entre 2638d58f e 555ac139 (26/11) a `settings in use:` já trazia `videoEncoder=` e ainda não trazia as chaves de envio; o envio por mudança nem existia.
        de_26_11 = "settings in use: density=180 fpsCeiling=4 videoPace=REAU videoEncoder=PHONE answerCalls=true"
        for meio in ((linha("10:00:00.004", "settings", de_26_11),),
                     (linha("10:00:00.004", "settings", de_26_11), stats("10:00:10.000", "off")),
                     (linha("10:00:00.004", "settings", de_26_11), stats("10:00:10.000"))):  # pace=on (o espaçamento de 26/11), mas sem a linha send-on-change
            saida = self.rodar(self.projecao(*meio))
            self.assertNotIn("fixas nesta build", saida)
            self.assertIn(ANTERIOR, saida)

    def test_o_dash_stats_com_pace_on_e_a_linha_send_on_change_on_tambem_reconhecem_a_build_nova(self):
        antiga_sem_nada = linha("10:00:00.004", "settings", "settings in use: density=180 fpsCeiling=4")
        saida = self.rodar(self.projecao(antiga_sem_nada, linha("10:00:05.000", "dash", "send-on-change on"), stats("10:00:10.000"), stats("10:00:15.000")))
        self.assertIn("CORRIDAS POR CHAVES EXPERIMENTAIS: " + FIXAS, saida)

    def test_sem_a_linha_settings_in_use_mas_com_as_duas_marcas_da_build_nova(self):
        saida = self.rodar(self.projecao(linha("10:00:05.000", "dash", "send-on-change on"), stats("10:00:10.000")))
        self.assertIn("CORRIDAS POR CHAVES EXPERIMENTAIS: " + FIXAS, saida)

    def test_a_flag_vai_nas_corridas(self):
        [c] = self.corridas(self.projecao(linha("10:00:00.004", "settings", NOVA)))
        self.assertTrue(c["envio_fixo"])
        self.assertFalse(c["conhecido"])  # nenhuma chave experimental no registro: a comparação continua sem o que comparar

    def test_o_registro_de_build_anterior_continua_dizendo_build_anterior(self):
        for meio in ((settings("10:00:00.004", com_campos=False),),  # a linha das chaves de 11/11 sem os campos e sem nada novo
                     (linha("10:00:00.004", "settings", "settings in use: density=180 fpsCeiling=4"), stats("10:00:10.000")),  # pace=on mas sem a linha send-on-change
                     (linha("10:00:00.004", "settings", "settings in use: density=180 fpsCeiling=4"), linha("10:00:05.000", "dash", "send-on-change on")),  # a linha, mas sem pace=on
                     (linha("10:00:00.004", "settings", "settings in use: density=180 fpsCeiling=4"), linha("10:00:05.000", "dash", "send-on-change on"), stats("10:00:10.000", "off")),
                     (linha("10:00:00.004", "settings", "settings in use: density=180 fpsCeiling=4"), linha("10:00:05.000", "dash", "send-on-change on"), stats("10:00:10.000"), stats("10:00:15.000", "off"))):
            saida = self.rodar(self.projecao(*meio))
            self.assertIn(ANTERIOR, saida)
            self.assertNotIn("fixas nesta build", saida)

    def test_a_build_em_que_as_duas_ainda_eram_chaves_nao_e_fixa(self):
        # A de testes do A/B (02/12, antes das chaves virarem fixas): `pacePackets=` na linha, mesmo com `lightVideo=` e `send-on-change on`.
        com_chave = "settings in use: density=180 pacePackets=false videoEncoder=PHONE lightVideo=true"
        saida = self.rodar(self.projecao(linha("10:00:00.004", "settings", com_chave), linha("10:00:05.000", "dash", "send-on-change on"), stats("10:00:10.000")))
        self.assertNotIn("fixas nesta build", saida)
        saida = self.rodar(self.projecao(linha("10:00:00.004", "settings", NOVA + " sendOnChange=true")))
        self.assertNotIn("fixas nesta build", saida)

    def test_com_chaves_experimentais_no_registro_a_tabela_continua_a_mesma(self):
        t = (self.projecao(settings("10:00:00.004"), resumo("10:09:59.000", streaming="9m00s")) +
             self.projecao(settings("11:00:00.004", "experimentFocusGap"), resumo("11:09:59.000", streaming="9m00s"), hora="11:00:00.000", fim="11:10:00.000"))
        saida = self.rodar(t)
        self.assertIn("nenhuma: 1 projeção", saida)
        self.assertNotIn("fixas nesta build", saida)

    def test_uma_projecao_nova_e_uma_antiga_dizem_as_duas_coisas(self):
        t = (self.projecao(settings("10:00:00.004", com_campos=False)) +
             self.projecao(linha("11:00:00.004", "settings", NOVA), hora="11:00:00.000", fim="11:10:00.000"))
        saida = self.rodar(t)
        self.assertIn("em 1 das 2 projeções as chaves 'Só o que mudou' e 'Espaçar os pacotes' são fixas (build nova, sempre ligadas); "
                      "as outras 1 não trazem o estado das chaves (build anterior às chaves experimentais): nada a comparar", saida)


if __name__ == "__main__":
    unittest.main()
