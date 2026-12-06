"""04/12/2026: 47 `[FORCE STOP] stop <pacote> due to finished inst` (e um `start instr`) de uma tarde de testes de aparelho apareciam como PROBLEMAS «o sistema fechou o REau», uma por
arquivo, e escondiam o que importava. O `am instrument` para o app ao terminar e ao começar uma rodada: é ferramenta de desenvolvimento, não defeito. O leitor as reconhece
(seção «PARADAS DE TESTE», uma linha só) e continua dizendo a parada à força de quem opera (`from pid N`), que corta uma rodada no meio."""
import io
import sys
import unittest
from contextlib import redirect_stdout
from pathlib import Path

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import ler_registro  # noqa: E402
from test_a35_leitor import MORREU, saida  # noqa: E402
from test_a8_leitor import cabecalho, lido, pasta_de  # noqa: E402

FORCAR = "[FORCE STOP] stop com.reau.app.dev due to {}"


def achados(*saidas, quando="11:00:00.000"):
    voltou = cabecalho(quando) + "".join(saidas)
    return ler_registro.problemas(lido(pasta_de(MORREU, voltou)))


def parada(razao, hora="2026-10-04 10:04:01.000"):
    return saida("user requested", 10, "foreground service (125)", quando=hora, descricao=FORCAR.format(razao))


class ParadaDeTeste(unittest.TestCase):
    def test_a_parada_do_fim_da_instrumentacao_nao_e_problema_do_sistema(self):
        p = achados(parada("finished inst"))
        self.assertEqual([], [x for x in p if "o sistema fechou o REau" in x])
        [teste] = [x for x in p if ler_registro.PARADA_DE_TESTE in x]
        self.assertTrue(teste.startswith("10:04:01: (parada de teste) o `am instrument` parou o app"), teste)
        self.assertIn("finished inst", teste)

    def test_a_do_comeco_da_instrumentacao_tambem(self):
        p = achados(parada("start instr"))
        self.assertEqual([], [x for x in p if "o sistema fechou o REau" in x])
        self.assertEqual(1, len([x for x in p if ler_registro.PARADA_DE_TESTE in x]))

    def test_a_parada_de_quem_opera_com_from_pid_continua_sendo_problema(self):
        p = achados(parada("from pid 19802"))
        self.assertEqual(1, len([x for x in p if "o sistema fechou o REau" in x]))
        self.assertEqual([], [x for x in p if ler_registro.PARADA_DE_TESTE in x])

    def test_uma_parada_do_gerenciador_do_fabricante_continua_sendo_problema(self):
        p = achados(saida("user requested", 10, "foreground service (125)", descricao="[FORCE STOP] stop com.reau.app due to UserDefined:battery"))
        self.assertEqual(1, len([x for x in p if "o sistema fechou o REau" in x]))

    def test_a_falta_de_memoria_com_a_palavra_inst_na_descricao_nao_vira_teste(self):
        # Só as duas frases do `am instrument`: «inst» solto não basta.
        p = achados(saida("low memory", 3, descricao="inst something"))
        self.assertEqual(1, len([x for x in p if "o sistema fechou o REau" in x]))

    def test_uma_saida_contada_em_dois_arquivos_vale_uma_vez(self):
        dois = ler_registro.problemas(lido(pasta_de(MORREU, cabecalho("11:00:00.000") + parada("finished inst"),
                                                    cabecalho("11:00:05.000") + parada("finished inst"))))
        self.assertEqual(1, len([x for x in dois if ler_registro.PARADA_DE_TESTE in x]))


class SecaoNoPrincipal(unittest.TestCase):
    def rodar(self, *arquivos):
        pasta = pasta_de(*arquivos)
        saida_ = io.StringIO()
        with redirect_stdout(saida_):
            codigo = ler_registro.main([str(pasta)])
        return codigo, saida_.getvalue()

    def test_as_paradas_de_teste_ficam_fora_dos_problemas_e_do_codigo_de_saida_e_vem_numa_linha_so(self):
        arquivos = [MORREU]
        for k, razao in enumerate(["finished inst", "finished inst", "start instr"]):
            arquivos.append(cabecalho(f"11:0{k}:00.000") + parada(razao, f"2026-10-04 11:0{k}:00.000"))
        codigo, texto = self.rodar(*arquivos)
        self.assertNotIn("o sistema fechou o REau", texto)
        self.assertIn("PARADAS DE TESTE", texto)
        self.assertIn("3 paradas de teste, de ", texto)
        self.assertIn("(finished inst ×2, start instr ×1)", texto)
        self.assertEqual(texto.count("parada de teste, de ") + texto.count("paradas de teste, de "), 1)
        self.assertNotIn("PROBLEMAS:\n  - 1", texto)

    def test_com_uma_so_parada_o_texto_esta_no_singular(self):
        _, texto = self.rodar(MORREU, cabecalho("11:00:00.000") + parada("finished inst"))
        self.assertIn("1 parada de teste, de ", texto)

    def test_a_parada_de_quem_opera_continua_nos_problemas_ao_lado_das_de_teste(self):
        codigo, texto = self.rodar(MORREU, cabecalho("11:00:00.000") + parada("finished inst"), cabecalho("11:05:00.000") + parada("from pid 20168", "2026-10-04 11:04:00.000"))
        self.assertIn("PROBLEMAS:", texto)
        self.assertIn("o sistema fechou o REau", texto)
        self.assertIn("1 parada de teste, de ", texto)
        self.assertEqual(1, codigo)


if __name__ == "__main__":
    unittest.main()
