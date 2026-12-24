"""Tests of olhadas.py: the readings of the picture classifier with p < 0.98 and the alarm of the rate of "not sure" (item 5, 11/11/2026). Since 15/11/2026 the alarm counts only the
class UNSURE (p < 0.9, what the app does not trust); the band 0.9 to 0.98 is information, and a cut of the app's audit by its line limit is a warning."""
import sys
import unittest
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import olhadas  # noqa: E402
from test_ler_registro import linha, projecao  # noqa: E402
import ler_registro  # noqa: E402
import tempfile  # noqa: E402
from test_ler_registro import escreve  # noqa: E402


def look(hora, classe, p, motivo="p under 0.98"):
    return linha(hora, "compositor", f"picture look: {classe} p={p:.3f} ({motivo})")


def janela(hora, looks):
    return linha(hora, "stream", f"video fps target=4 sent=2.0 (10frames/5.1s) kbps=107 late=0 full=false look={looks}/3.44/7.61ms latch=153/0.31/1.42ms")


STREAMING = linha("10:00:02.000", "session", "AUTHENTICATING → STREAMING")


ANDROID_AUTO = linha("10:00:01.500", "aa", "[AA] Handshake: Status OK sent (8). Handshake successful.")


def bloco_de(*meio, transmitiu=True, android_auto=True):
    """A projeção com as `meio` linhas; com o `→ STREAMING` no começo (o painel recebeu vídeo) a menos que `transmitiu=False` (a projeção sem painel: o alarme não vale) e com o handshake
    do Android Auto a menos que `android_auto=False` (o modo cartão/papel de parede, sem o carro: o alarme também não vale)."""
    d = tempfile.mkdtemp()
    escreve(d, "ride-20261108-100000.log", projecao(*(((ANDROID_AUTO,) if android_auto else ()) + ((STREAMING,) if transmitiu else ()) + meio)))
    return ler_registro.projecoes(ler_registro.ler([d]))[0]


class LeiturasTest(unittest.TestCase):
    def test_the_lines_come_with_class_p_reason_and_skipped_count(self):
        b = bloco_de(look("10:01:00.000", "MAP", 0.942, "p under 0.98; 3 looks not written"))
        r = olhadas.leituras(b)
        self.assertEqual(1, len(r))
        self.assertEqual(("MAP", 0.942, 3), (r[0]["classe"], r[0]["p"], r[0]["puladas"]))

    def test_one_look_not_written_in_the_singular_also_counts(self):
        b = bloco_de(look("10:01:00.000", "MAP", 0.95, "p under 0.98; 1 look not written"))
        self.assertEqual(1, olhadas.leituras(b)[0]["puladas"])

    def test_the_black_picture_p_zero_is_not_a_low_reading(self):
        b = bloco_de(look("10:01:00.000", "UNSURE", 0.0, "was nothing"), look("10:01:01.000", "MAP", 0.999, "was UNSURE"),
                     look("10:01:02.000", "MAP", 0.979), look("10:01:03.000", "MAP", 0.980))
        self.assertEqual([0.979], [r["p"] for r in olhadas.baixas(olhadas.leituras(b))])  # 0.98 is not under 0.98
        t = olhadas.taxa(b)
        self.assertEqual((1, 1, 1), (t["baixas"], t["pretas"], t["incertas"]))

    def test_the_screen_of_aa_screen_before_each_look_and_the_divergence_are_told(self):
        b = bloco_de(linha("10:00:50.000", "aa", "aa-screen: nav (by the picture)"), look("10:01:00.000", "MAP", 0.95),
                     linha("10:01:10.000", "aa", "aa-screen: menu (by the picture)"), look("10:01:20.000", "MAP", 0.90),
                     look("10:01:30.000", "APPS", 0.96))
        t = olhadas.tabela(b)
        self.assertEqual(3, len(t))
        self.assertIn("tela do AA: mapa", t[0])
        self.assertNotIn("DIVERGE", t[0])
        self.assertIn("tela do AA: menu (DIVERGE do aa-screen)", t[1])
        self.assertIn("DIVERGE", t[2])  # APPS against a menu

    def test_a_look_before_any_aa_screen_line_has_no_screen_and_does_not_diverge(self):
        b = bloco_de(look("10:01:00.000", "MAP", 0.95))
        self.assertIn("tela do AA: sem aa-screen", olhadas.tabela(b)[0])
        self.assertNotIn("DIVERGE", olhadas.tabela(b)[0])

    def test_the_table_stops_at_the_limit_and_says_how_many_are_left(self):
        b = bloco_de(*[look(f"10:{m:02d}:{s:02d}.000", "MAP", 0.95) for m in range(1, 4) for s in range(0, 30)])
        t = olhadas.tabela(b)
        self.assertEqual(41, len(t))  # 40 readings listed and one line for the rest: the numbers are written out, not read from the module
        self.assertIn("mais 50 leituras", t[-1])


class QuaseVenceuTest(unittest.TestCase):
    """04/12/2026: a linha UNSURE do app passou a dizer a classe que quase venceu (`best: MENU 0.897`); o leitor a lê e continua lendo o registro antigo, sem o campo."""

    def test_the_best_class_and_its_p_are_read_from_the_new_line(self):
        b = bloco_de(look("10:01:00.000", "UNSURE", 0.897, "best: MENU 0.897, was APPS, p under 0.98; 9 looks not written"))
        r = olhadas.leituras(b)[0]
        self.assertEqual(("UNSURE", 0.897, "MENU", 0.897, 9), (r["classe"], r["p"], r["melhor"], r["melhor_p"], r["puladas"]))
        self.assertEqual(0, r["puladas_incertas"], "the 9 looks left out are of the class before (APPS), not unsure")

    def test_an_old_line_has_no_best_and_reads_as_before(self):
        b = bloco_de(look("10:01:00.000", "UNSURE", 0.897, "was APPS, p under 0.98; 2 looks not written"))
        r = olhadas.leituras(b)[0]
        self.assertEqual((None, None, 2), (r["melhor"], r["melhor_p"], r["puladas"]))
        t = olhadas.tabela(b)
        self.assertEqual(1, len(t))
        self.assertNotIn("quase", t[0])

    def test_the_looks_left_out_after_a_best_line_are_of_the_class_the_line_says_it_was_not_the_best(self):
        # `was APPS` says the class before; the best is another thing and must not be taken for the class of the skipped looks.
        b = bloco_de(look("10:01:00.000", "UNSURE", 0.88, "best: MENU 0.880, was APPS, p under 0.98; 4 looks not written"),
                     look("10:01:05.000", "UNSURE", 0.87, "best: MENU 0.870, p under 0.98; 6 looks not written"))
        r = olhadas.leituras(b)
        self.assertEqual([0, 6], [x["puladas_incertas"] for x in r])  # the first: the 4 are of APPS (the class before); the second: the same class (UNSURE)

    def test_the_table_names_the_class_that_almost_won_and_flags_the_one_that_disagrees_with_aa_screen(self):
        b = bloco_de(linha("10:00:50.000", "aa", "aa-screen: nav (by the picture)"),
                     look("10:01:00.000", "UNSURE", 0.897, "best: MENU 0.897, p under 0.98"),
                     look("10:01:10.000", "UNSURE", 0.850, "best: MAP 0.850, p under 0.98"))
        t = olhadas.tabela(b)
        self.assertIn("UNSURE p=0,897  quase MENU (0,897) (DIVERGE do aa-screen)  tela do AA: mapa", t[0])
        self.assertIn("quase MAP (0,850)  tela do AA: mapa", t[1])
        self.assertNotIn("DIVERGE", t[1])
        self.assertEqual("sem certeza por classe que quase venceu: MAP 1, MENU 1", t[2])

    def test_the_summary_counts_by_class_and_tells_how_many_lines_have_no_field(self):
        b = bloco_de(look("10:01:00.000", "UNSURE", 0.89, "best: MENU 0.890, p under 0.98"),
                     look("10:01:10.000", "UNSURE", 0.88, "best: MENU 0.880, p under 0.98"),
                     look("10:01:20.000", "UNSURE", 0.87, "best: APPS 0.870, p under 0.98"),
                     look("10:01:30.000", "UNSURE", 0.86, "p under 0.98"),
                     look("10:01:40.000", "MAP", 0.95))
        self.assertEqual("sem certeza por classe que quase venceu: MENU 2, APPS 1 (1 sem o campo: registro de uma build anterior)", olhadas.tabela(b)[-1])

    def test_a_projection_with_only_old_lines_prints_no_summary(self):
        b = bloco_de(look("10:01:00.000", "UNSURE", 0.89, "p under 0.98"), look("10:01:10.000", "MAP", 0.95))
        self.assertNotIn("quase venceu", " ".join(olhadas.tabela(b)))

    def test_the_rate_and_the_alarm_do_not_change_with_the_field(self):
        com = bloco_de(*[look(f"10:01:{s:02d}.000", "UNSURE", 0.85, "best: MENU 0.850, p under 0.98") for s in range(0, 30)])
        sem = bloco_de(*[look(f"10:01:{s:02d}.000", "UNSURE", 0.85, "p under 0.98") for s in range(0, 30)])
        self.assertEqual(olhadas.taxa(sem)["sem_certeza"], olhadas.taxa(com)["sem_certeza"])
        self.assertEqual(olhadas.taxa(sem)["minimo_p"], olhadas.taxa(com)["minimo_p"])


class TaxaTest(unittest.TestCase):
    def dezenas(self, n, p=0.85, extra="", classe="UNSURE"):
        """`n` readings the app is not sure of (the class UNSURE, p < 0.9: what alarms since 15/11/2026; before, a MAP at 0.95 was counted too)."""
        return [look(f"10:01:{k % 60:02d}.{k:03d}", classe, p, "p under 0.98" + extra) for k in range(n)]

    def test_the_rate_counts_the_written_and_the_skipped_over_the_looks_made(self):
        b = bloco_de(*self.dezenas(10, extra="; 5 looks not written"), janela("10:02:00.000", 400), janela("10:02:05.000", 600))
        t = olhadas.taxa(b)
        self.assertEqual((10, 50, 60, 1000), (t["escritas"], t["puladas"], t["baixas"], t["feitas"]))
        self.assertAlmostEqual(6.0, t["pct"])
        self.assertTrue(t["alarme"])

    def test_at_exactly_the_limit_there_is_no_alarm_and_above_it_there_is(self):
        # 30 not sure of 1000 looks = 3.0 %: not above; 31 of 1000 = 3.1 %: above
        b = bloco_de(*self.dezenas(10, extra="; 2 looks not written"), janela("10:02:00.000", 1000))
        t = olhadas.taxa(b)
        self.assertEqual(30, t["baixas"])
        self.assertAlmostEqual(3.0, t["pct"])
        self.assertFalse(t["alarme"])
        b = bloco_de(*self.dezenas(11, extra=""), janela("10:02:00.000", 1000), *self.dezenas(0))
        b2 = bloco_de(*self.dezenas(10, extra="; 2 looks not written"), look("10:03:00.000", "UNSURE", 0.85), janela("10:02:00.000", 1000))
        self.assertEqual(31, olhadas.taxa(b2)["baixas"])
        self.assertTrue(olhadas.taxa(b2)["alarme"])
        self.assertFalse(olhadas.taxa(b)["alarme"])  # 11 of 1000 = 1.1 %

    def test_the_good_run_of_08_11_is_not_an_alarm(self):
        # 156 not sure of 11239 looks (1.4 %): the J4 on a map with a call card over it
        b = bloco_de(*self.dezenas(55, extra="; 2 looks not written")[:55], janela("10:02:00.000", 11239))
        t = olhadas.taxa(b)
        self.assertLess(t["pct"], olhadas.LIMITE_PCT)
        self.assertFalse(t["alarme"])

    def test_fewer_than_ten_not_sure_never_alarm_even_in_a_short_run(self):
        b = bloco_de(*self.dezenas(9), janela("10:02:00.000", 100))  # 9 of 100 = 9 %
        self.assertFalse(olhadas.taxa(b)["alarme"])
        b = bloco_de(*self.dezenas(10), janela("10:02:00.000", 100))
        self.assertTrue(olhadas.taxa(b)["alarme"])

    def test_without_video_windows_the_rate_is_per_minute_of_projection(self):
        # the projection helper runs 10:00:01 to 10:09:00 = ~9 min: 63 not sure is 7.0 per minute, 70 is above
        b = bloco_de(*self.dezenas(30, extra="; 1 look not written"))  # 60 -> 6.7 per minute
        t = olhadas.taxa(b)
        self.assertIsNone(t["pct"])
        self.assertAlmostEqual(60 / ((8 * 60 + 59) / 60), t["por_minuto"], places=3)
        self.assertFalse(t["alarme"])
        b = bloco_de(*self.dezenas(35, extra="; 1 look not written"))  # 70 -> 7.8 per minute
        self.assertTrue(olhadas.taxa(b)["alarme"])

    def test_the_text_names_the_unit_of_the_rate(self):
        b = bloco_de(*self.dezenas(10, extra="; 5 looks not written"), janela("10:02:00.000", 1000))
        self.assertIn("60 leituras sem certeza (p < 0,90; 10 escritas e 50 que o app disse não ter escrito) em 1000 leituras: 6,0 % (limite 3 %), a pior p=0,850; mais 0 na faixa de 0,90 a 0,98 (só informação, não alarma)",
                      olhadas.texto_da_taxa(olhadas.taxa(b)))
        b = bloco_de(*self.dezenas(35, extra="; 1 look not written"))
        self.assertIn("por minuto (limite 7)", olhadas.texto_da_taxa(olhadas.taxa(b)))


class SecaoEProblemasTest(unittest.TestCase):
    def test_a_run_without_low_readings_is_silent(self):
        b = bloco_de(look("10:01:00.000", "UNSURE", 0.0, "was nothing"), look("10:01:01.000", "MAP", 0.999, "was UNSURE"))
        self.assertEqual([], olhadas.secao([b]))
        self.assertEqual([], olhadas.problemas([b]))

    def test_the_alarm_goes_to_the_problems_with_the_run_named_and_the_section_lists_the_table(self):
        b = bloco_de(*[look(f"10:01:{k:02d}.000", "UNSURE", 0.85) for k in range(12)], janela("10:02:00.000", 100))
        p = olhadas.problemas([b])
        self.assertEqual(1, len(p))
        self.assertIn("ficou sem certeza demais", p[0])
        self.assertIn("ride-20261108-100000.log", p[0])
        s = olhadas.secao([b])
        self.assertEqual(1 + 12, len(s))

    def test_the_reader_puts_the_alarm_in_the_problems_and_the_table_in_its_own_section(self):
        d = tempfile.mkdtemp()
        escreve(d, "ride-20261108-100000.log", projecao(ANDROID_AUTO, STREAMING, *[look(f"10:01:{k:02d}.000", "UNSURE", 0.85) for k in range(12)], janela("10:02:00.000", 100)))
        achados = ler_registro.problemas(ler_registro.ler([d]))
        self.assertTrue([a for a in achados if "sem certeza demais" in a], achados)
        import subprocess
        feito = subprocess.run([sys.executable, "-I", str(AQUI / "ler_registro.py"), d, "--tudo"], capture_output=True, text=True, encoding="utf-8")
        self.assertIn("LEITURAS DO CLASSIFICADOR DE IMAGEM", feito.stdout)
        self.assertEqual(1, feito.returncode)


class AlarmeSoComUnsureTest(unittest.TestCase):
    """The alarm counts the class UNSURE (p < 0.9, what the app keeps the last screen for), not the audit line (p < 0.98); the band in between is information.
    The three projections are the ones of the study of 15/11/2026, from the collection of 14/11: the picture lines are copied, the numbers of `look=` are the sums of its `video fps` lines."""

    # 12/11 19:56, a map at night just after it appears: real lines (class, p, reason), 157 looks made
    NOITE_RURAL = [
        ("19:56:23.900", "UNSURE", 0.000, "was nothing"), ("19:56:26.301", "UNSURE", 0.890, "p under 0.98"), ("19:56:27.310", "UNSURE", 0.883, "p under 0.98; 3 looks not written"),
        ("19:56:27.824", "MAP", 0.981, "was UNSURE; 1 looks not written"), ("19:56:28.880", "MAP", 0.930, "p under 0.98"), ("19:56:30.404", "MAP", 0.905, "p under 0.98; 1 looks not written"),
        ("19:56:31.426", "UNSURE", 0.897, "was MAP, p under 0.98; 3 looks not written"), ("19:56:32.452", "MAP", 0.909, "was UNSURE, p under 0.98; 3 looks not written"),
        ("19:56:33.472", "MAP", 0.902, "p under 0.98; 3 looks not written"), ("19:56:33.982", "UNSURE", 0.891, "was MAP, p under 0.98; 1 looks not written"),
        ("19:56:35.017", "MAP", 1.000, "was UNSURE; 3 looks not written"), ("19:56:37.053", "MAP", 0.971, "p under 0.98"), ("19:56:37.331", "UNSURE", 0.000, "was MAP"),
        ("19:56:38.094", "MENU", 1.000, "was UNSURE"),
    ]

    def bloco(self, linhas, feitas):
        return bloco_de(*[linha(h, "compositor", f"picture look: {c} p={p:.3f} ({m})") for h, c, p, m in linhas], janela("20:00:00.000", feitas))

    def test_the_map_read_at_0_979_is_not_a_not_sure_reading_13_11_08_31(self):
        # Waze with the dark map, stopped: MAP p 0.963 to 0.980 for 43 s, 29 written lines with 3 left out each (116 under 0.98) of 159 looks: 73 % by the old count
        linhas = [("08:31:21.854", "UNSURE", 0.0, "was nothing"), ("08:31:26.014", "MAP", 0.998, "was UNSURE")]
        linhas += [(f"08:31:{31 + k // 20:02d}.{(k % 20) * 40:03d}", "MAP", 0.963 + (k % 17) * 0.001, "p under 0.98; 3 looks not written") for k in range(29)]
        t = olhadas.taxa(self.bloco(linhas, 159))
        self.assertEqual(116, t["baixas"])
        self.assertAlmostEqual(73.0, 100.0 * t["baixas"] / t["feitas"], places=0)  # what the alarm said
        self.assertEqual((0, 116), (t["sem_certeza"], t["faixa"]))
        self.assertAlmostEqual(0.0, t["pct"])
        self.assertFalse(t["alarme"])
        self.assertEqual([], olhadas.problemas([self.bloco(linhas, 159)]))
        self.assertEqual(29, len(olhadas.tabela(self.bloco(linhas, 159))))  # the band still shows, as information
        self.assertIn("mais 116 na faixa de 0,90 a 0,98", olhadas.texto_da_taxa(t))

    def test_the_dark_rural_map_of_12_11_19_56_is_still_an_alarm_with_the_exact_count(self):
        b = self.bloco(self.NOITE_RURAL, 157)
        t = olhadas.taxa(b)
        self.assertEqual(27, t["baixas"])  # the old count: 17.2 % of 157
        # 4 UNSURE lines (p 0.890 0.883 0.897 0.891) and the 10 looks left out of their class: the 3 declared by 27.310, the 1 by 27.824, the 3 by 32.452 and the 3 by 35.017 were UNSURE
        # (`was UNSURE` or no change); the ones declared by 31.426 and 33.982 (`was MAP`) were of the band. The old rule (the class of the declaring line) gave 11 and 7.0 %.
        self.assertEqual((4, 10, 14, 13), (t["sem_certeza_escritas"], t["sem_certeza_puladas"], t["sem_certeza"], t["faixa"]))
        self.assertAlmostEqual(100.0 * 14 / 157, t["pct"])
        self.assertTrue(t["alarme"])
        self.assertEqual(1, len(olhadas.problemas([b])))

    def test_the_spotify_night_of_14_11_20_49_is_still_an_alarm_and_says_its_audit_was_cut(self):
        # an UNSURE song for minutes (a line a second with 3 left out), a lighter one in the band, 12 069 looks, and the app's 300-line limit at 21:03:06
        linhas = [(f"20:58:{k // 1:02d}.000", "UNSURE", 0.69, "p under 0.98; 3 looks not written") for k in range(60)]
        linhas += [(f"20:59:{k:02d}.000", "UNSURE", 0.7, "p under 0.98; 3 looks not written") for k in range(60)]
        linhas += [(f"21:00:{k:02d}.000", "APPS", 0.95, "p under 0.98; 1 looks not written") for k in range(30)]
        corte = linha("21:03:06.222", "compositor", "picture look: 300 lines written, no more in this session")
        b = bloco_de(*[linha(h, "compositor", f"picture look: {c} p={p:.3f} ({m})") for h, c, p, m in linhas], corte, janela("21:40:00.000", 12069))
        t = olhadas.taxa(b)
        self.assertEqual((480, 60), (t["sem_certeza"], t["faixa"]))
        self.assertAlmostEqual(100.0 * 480 / 12069, t["pct"])
        self.assertTrue(t["alarme"])
        self.assertIn("a auditoria do app parou às 21:03:06 (300 linhas escritas", olhadas.problemas([b])[0])
        self.assertEqual(1, len(olhadas.avisos([b])))
        self.assertIn("a conta dali em diante está incompleta", olhadas.avisos([b])[0])

    def test_the_band_alone_never_alarms_however_big_it_is(self):
        b = bloco_de(*[look(f"10:{m:02d}:{s:02d}.000", "MAP", 0.95, "p under 0.98; 3 looks not written") for m in range(1, 4) for s in range(0, 60)], janela("10:05:00.000", 1000))
        t = olhadas.taxa(b)
        self.assertEqual((0, 720), (t["sem_certeza"], t["faixa"]))  # 180 written and 540 left out: 72 % of the looks by the old count
        self.assertFalse(t["alarme"])
        self.assertEqual([], olhadas.problemas([b]))
        self.assertTrue(olhadas.secao([b]))  # still listed, as information
        self.assertIn("(faixa 0,90 a 0,98)", olhadas.tabela(b)[0])

    def test_the_line_between_unsure_and_the_band_is_the_class_not_the_printed_p(self):
        # the app is UNSURE under 0.9 and the log prints p with 3 decimals: a MAP p=0.900 is a sure class, an UNSURE p=0.899 is not
        b = bloco_de(look("10:01:00.000", "MAP", 0.900), look("10:01:01.000", "UNSURE", 0.899), janela("10:02:00.000", 100))
        t = olhadas.taxa(b)
        self.assertEqual((1, 1), (t["sem_certeza"], t["faixa"]))

    def test_looks_left_out_are_of_the_class_the_line_says_it_was(self):
        # the line that changes the class carries the ones left out before it, of the old class
        b = bloco_de(look("10:01:00.000", "UNSURE", 0.8, "was nothing, p under 0.98"), look("10:01:09.000", "MAP", 0.95, "was UNSURE, p under 0.98; 7 looks not written"),
                     look("10:01:19.000", "UNSURE", 0.8, "was MAP, p under 0.98; 5 looks not written"), look("10:01:29.000", "UNSURE", 0.8, "p under 0.98; 2 looks not written"))
        r = olhadas.leituras(b)
        self.assertEqual([0, 7, 0, 2], [x["puladas_incertas"] for x in r])
        self.assertEqual([0, 7, 5, 2], [x["puladas"] for x in r])
        t = olhadas.taxa(b)
        self.assertEqual(3 + 9, t["sem_certeza"])  # 3 UNSURE lines and 7 + 2 left out; the 5 after the MAP were MAP
        self.assertEqual(1 + 5, t["faixa"])

    def test_a_projection_without_the_cut_has_no_warning_and_with_it_the_hour_and_the_limit_are_told(self):
        limpo = bloco_de(look("10:01:00.000", "MAP", 0.95))
        self.assertIsNone(olhadas.taxa(limpo)["cortada"])
        self.assertEqual([], olhadas.avisos([limpo]))
        cortado = bloco_de(look("10:01:00.000", "MAP", 0.95), linha("10:07:30.500", "compositor", "picture look: 3000 lines written, no more in this session"))
        self.assertEqual(["projeção de 10:00:01.000 (ride-20261108-100000.log): leituras do classificador — a auditoria do app parou às 10:07:30 (3000 linhas escritas, o limite dela): "
                          "a conta dali em diante está incompleta"], olhadas.avisos([cortado]))
        self.assertIn("a auditoria do app parou às 10:07:30", olhadas.texto_da_taxa(olhadas.taxa(cortado)))

    def test_the_reader_puts_the_cut_in_its_warnings_and_not_in_the_problems(self):
        d = tempfile.mkdtemp()
        escreve(d, "ride-20261108-100000.log", projecao(look("10:01:00.000", "MAP", 0.95), linha("10:07:30.500", "compositor", "picture look: 300 lines written, no more in this session")))
        import subprocess
        feito = subprocess.run([sys.executable, "-I", str(AQUI / "ler_registro.py"), d, "--tudo"], capture_output=True, text=True, encoding="utf-8")
        self.assertIn("AVISOS DA LEITURA", feito.stdout)
        avisos = feito.stdout.split("AVISOS DA LEITURA")[-1]
        self.assertIn("a auditoria do app parou às 10:07:30", avisos)
        self.assertNotIn("sem certeza demais", feito.stdout)



class ProjecaoSemPainelTest(unittest.TestCase):
    """03/12/2026: o alarme do classificador disparou em 3 projeções sem painel (59, 309 e 115 por minuto); lá a tela é o menu e os apps, a leitura não vai a lugar nenhum e as
    «sem certeza» são o material de treino do dono."""

    def incertas(self, n=100):
        return [look(f"10:01:{k % 60:02d}.{k:03d}", "UNSURE", 0.85, "p under 0.98") for k in range(n)]

    def test_a_projecao_que_nao_transmitiu_nao_alarma_e_a_que_transmitiu_com_as_mesmas_leituras_alarma(self):
        sem = olhadas.taxa(bloco_de(*self.incertas(), transmitiu=False))
        com = olhadas.taxa(bloco_de(*self.incertas()))
        self.assertTrue(com["alarme"])
        self.assertFalse(sem["alarme"])
        self.assertTrue(sem["alarme_pela_taxa"])  # pela taxa alarmaria: o texto diz
        self.assertEqual((False, True), (sem["transmitiu"], com["transmitiu"]))

    def test_o_resumo_do_app_com_nenhum_quadro_vale_como_nao_transmitiu(self):
        resumo = linha("10:08:00.000", "session", "resumo duration=16m39s streaming=0s drops dash=0 aa=1 retries dash=15 watchdogs=0 frames=0 fps avg=- min=- gap max=- thermal max=none")
        b = bloco_de(STREAMING, *self.incertas(), resumo)  # (o `→ STREAMING` sozinho não basta contra o resumo que diz 0 s e 0 quadros)
        self.assertFalse(olhadas.taxa(b)["transmitiu"])
        self.assertEqual([], olhadas.problemas([b]))

    def test_os_problemas_so_trazem_a_projecao_que_transmitiu(self):
        sem = bloco_de(*self.incertas(), transmitiu=False)
        com = bloco_de(*self.incertas())
        self.assertEqual([], olhadas.problemas([sem]))
        self.assertEqual(1, len(olhadas.problemas([com])))
        self.assertEqual(1, len(olhadas.problemas([sem, com])))

    def test_o_texto_da_taxa_diz_que_nao_transmitiu_e_que_pela_taxa_alarmaria_so_na_que_alarmaria(self):
        texto = olhadas.texto_da_taxa(olhadas.taxa(bloco_de(*self.incertas(), transmitiu=False)))
        self.assertIn("a projeção não transmitiu ao painel", texto)
        self.assertIn("material para treinar o classificador, não alarma (pela taxa alarmaria)", texto)
        poucas = olhadas.texto_da_taxa(olhadas.taxa(bloco_de(*self.incertas(3), transmitiu=False)))
        self.assertIn("a projeção não transmitiu ao painel", poucas)
        self.assertNotIn("pela taxa alarmaria", poucas)
        self.assertNotIn("não transmitiu", olhadas.texto_da_taxa(olhadas.taxa(bloco_de(*self.incertas()))))

    def test_sem_nenhuma_leitura_sem_certeza_o_texto_nao_fala_de_treino(self):
        # só leituras da faixa de 0,90 a 0,98 (a classe vale no app): não há «sem certeza» para o material de treino
        faixa = [look(f"10:01:{k:02d}.000", "MAP", 0.95) for k in range(5)]
        texto = olhadas.texto_da_taxa(olhadas.taxa(bloco_de(*faixa, transmitiu=False)))
        self.assertIn("0 leituras sem certeza", texto)
        self.assertNotIn("não transmitiu", texto)
        self.assertNotIn("material para treinar", texto)

    def test_o_resumo_junta_quantas_projecoes_sem_painel_passariam_do_limite(self):
        sem = bloco_de(*self.incertas(), transmitiu=False)
        sem_poucas = bloco_de(*self.incertas(3), transmitiu=False)
        com = bloco_de(*self.incertas())
        self.assertIsNone(olhadas.contagem_sem_painel([com]))  # com painel alarma em PROBLEMAS: não entra na conta dos sem painel
        self.assertIsNone(olhadas.contagem_sem_painel([sem_poucas]))
        self.assertIsNone(olhadas.contagem_sem_painel([]))
        um = olhadas.contagem_sem_painel([sem, sem_poucas, com])
        self.assertTrue(um.startswith("1 projeção sem painel passaria do limite do classificador de imagem pela taxa"), um)
        self.assertIn("(de 2 sem painel;", um)
        dois = olhadas.contagem_sem_painel([sem, sem, com])
        self.assertTrue(dois.startswith("2 projeções sem painel passariam do limite"), dois)

    def test_a_projecao_de_outra_densidade_nao_entra_na_conta(self):
        outra = bloco_de(linha("10:00:03.000", "settings", "settings in use: density=170 marginW=0"), *self.incertas(), transmitiu=False)
        self.assertIsNone(olhadas.contagem_sem_painel([outra]))

    def test_o_resumo_da_coleta_traz_a_contagem_nos_avisos_da_leitura(self):
        d = tempfile.mkdtemp()
        escreve(d, "ride-20261108-100000.log", projecao(*self.incertas()))
        linhas = ler_registro.ler([d])
        avisos = ler_registro.avisos_da_leitura([d], linhas)
        self.assertEqual(1, len([a for a in avisos if "projeção sem painel passaria do limite do classificador" in a]), avisos)
        self.assertEqual([], [p for p in ler_registro.problemas(linhas) if "sem certeza demais" in p])

    def test_a_secao_continua_listando_as_leituras_da_projecao_sem_painel(self):
        s = olhadas.secao([bloco_de(*self.incertas(12), transmitiu=False)])
        self.assertTrue(s and "12 leituras sem certeza" in s[0] and "a projeção não transmitiu ao painel" in s[0], s)
        self.assertEqual(13, len(s))


class ProjecaoSemAndroidAutoTest(unittest.TestCase):
    """09/12/2026: uma projeção em modo cartão/papel de parede, sem o Android Auto, deu 63,5 % de «sem certeza» (a rede duvida do papel de parede inteiro) e o alarme disparou em falso; sem
    nenhuma linha da etiqueta `aa` o alarme não vale. O `aa-screen:` não conta: o app o escreve também pela imagem, sem o Android Auto."""

    def incertas(self, n=100):
        return [look(f"10:01:{k % 60:02d}.{k:03d}", "UNSURE", 0.61, "best: MAP 0.610, p under 0.98") for k in range(n)]

    TELA_PELA_IMAGEM = linha("10:01:03.000", "aa-screen", "aa-screen: nav (by the picture: a map, from unknown)")

    def test_a_projecao_so_de_papel_de_parede_nao_alarma(self):
        b = bloco_de(self.TELA_PELA_IMAGEM, *self.incertas(), android_auto=False)
        t = olhadas.taxa(b)
        self.assertTrue(olhadas.sem_android_auto(b))
        self.assertEqual((True, False, True), (t["sem_android_auto"], t["alarme"], t["alarme_pela_taxa"]))
        self.assertTrue(t["transmitiu"])  # transmitiu ao painel: só a falta do Android Auto cala o alarme
        self.assertEqual([], olhadas.problemas([b]))

    def test_a_projecao_com_android_auto_e_as_mesmas_leituras_continua_alarmando(self):
        b = bloco_de(self.TELA_PELA_IMAGEM, *self.incertas())
        t = olhadas.taxa(b)
        self.assertFalse(olhadas.sem_android_auto(b))
        self.assertEqual((False, True), (t["sem_android_auto"], t["alarme"]))
        self.assertEqual(1, len(olhadas.problemas([b])))
        self.assertIn("sem certeza demais", olhadas.problemas([b])[0])

    def test_so_as_aa_stats_ja_contam_como_android_auto(self):
        stats = linha("10:00:30.000", "aa", "[AA] aa-stats 5.0s: msgs=80 (ch2=75) nav=0 units=75 bytes=50KB key=1 pieces=0")
        b = bloco_de(stats, *self.incertas(), android_auto=False)
        self.assertFalse(olhadas.sem_android_auto(b))
        self.assertTrue(olhadas.taxa(b)["alarme"])

    def test_o_texto_diz_por_que_nao_alarma_e_que_pela_taxa_alarmaria(self):
        sem = olhadas.texto_da_taxa(olhadas.taxa(bloco_de(*self.incertas(), android_auto=False)))
        self.assertIn("a projeção não teve o Android Auto", sem)
        self.assertIn("(pela taxa alarmaria)", sem)
        self.assertNotIn("não transmitiu", sem)
        self.assertNotIn("Android Auto", olhadas.texto_da_taxa(olhadas.taxa(bloco_de(*self.incertas()))))

    def test_sem_nenhuma_leitura_sem_certeza_o_texto_nao_fala_do_android_auto(self):
        b = bloco_de(look("10:01:00.000", "MAP", 0.95), android_auto=False)
        self.assertNotIn("Android Auto", olhadas.texto_da_taxa(olhadas.taxa(b)))

    def test_sem_painel_e_sem_android_auto_o_texto_nao_repete_o_pela_taxa(self):
        texto = olhadas.texto_da_taxa(olhadas.taxa(bloco_de(*self.incertas(), transmitiu=False, android_auto=False)))
        self.assertIn("não transmitiu ao painel", texto)
        self.assertIn("não teve o Android Auto", texto)
        self.assertEqual(1, texto.count("(pela taxa alarmaria)"))

    def test_a_secao_continua_listando_as_leituras_sem_android_auto(self):
        s = olhadas.secao([bloco_de(*self.incertas(12), android_auto=False)])
        self.assertTrue(s and "12 leituras sem certeza" in s[0] and "a projeção não teve o Android Auto" in s[0], s)

    def test_o_leitor_inteiro_nao_poe_o_alarme_nos_problemas_sem_android_auto(self):
        import subprocess
        for android_auto, alarma in ((False, False), (True, True)):
            d = tempfile.mkdtemp()
            escreve(d, "ride-20261108-100000.log", projecao(*(((ANDROID_AUTO,) if android_auto else ()) + (STREAMING,) + tuple(self.incertas()))))
            feito = subprocess.run([sys.executable, "-I", str(AQUI / "ler_registro.py"), d, "--tudo"], capture_output=True, text=True, encoding="utf-8")
            self.assertEqual(alarma, "sem certeza demais" in feito.stdout, (android_auto, feito.stdout[-1500:]))


if __name__ == "__main__":
    unittest.main()
