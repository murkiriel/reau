package com.reau.app.dash

import com.reau.app.dash.SuggestionMove.ADD
import com.reau.app.dash.SuggestionMove.CLEAR_ALL
import com.reau.app.dash.SuggestionMove.KEEP
import com.reau.app.dash.SuggestionMove.RESET
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A decisao de mexer ou nao nas sugestoes de Wi-Fi do app. O que importa: com o celular ja associado ao painel por essa sugestao,
 * tirar e recolocar a mesma derruba a associacao (no corrida de 22/11 custou uns 5 s ate a imagem), entao a igual fica quieta.
 */
class DashWifiSuggestionPlanTest {
    private val a = SuggestionKey.of("RE_AAAA_1111", "12345678")
    private val b = SuggestionKey.of("RE_BBBB_2222", "87654321")
    private val c = SuggestionKey.of("RE_CCCC_3333", "")

    private fun plan(desired: SuggestionKey?, current: List<SuggestionKey>?, sdk: Int = 34) = SuggestionPlan.of(desired, current, sdk)

    @Test
    fun `a sugestao igual ja registrada fica como esta, sem adicionar nem remover`() {
        assertEquals(SuggestionPlan(KEEP), plan(a, listOf(a)))
    }

    @Test
    fun `igual, mas sobrando outra - mantem a igual e remove so a outra`() {
        assertEquals(SuggestionPlan(KEEP, listOf(b)), plan(a, listOf(b, a)))
    }

    @Test
    fun `um painel diferente - adiciona o novo e remove o antigo`() {
        assertEquals(SuggestionPlan(ADD, listOf(b)), plan(a, listOf(b)))
    }

    @Test
    fun `lista vazia - so adiciona`() {
        assertEquals(SuggestionPlan(ADD), plan(a, emptyList()))
    }

    @Test
    fun `com a chave desligada ou sem sugestao valida remove tudo, mesmo sem poder ler a lista`() {
        assertEquals(SuggestionPlan(CLEAR_ALL), plan(null, listOf(a, b)))
        assertEquals(SuggestionPlan(CLEAR_ALL), plan(null, emptyList()))
        assertEquals(SuggestionPlan(CLEAR_ALL), plan(null, null, sdk = 29))
    }

    @Test
    fun `varias sobrando - remove todas menos a desejada`() {
        assertEquals(SuggestionPlan(KEEP, listOf(b, c)), plan(a, listOf(b, a, c)))
        assertEquals(SuggestionPlan(ADD, listOf(b, c)), plan(a, listOf(b, c)))
    }

    @Test
    fun `duplicadas da desejada contam como ja registrada e nenhuma e removida`() {
        assertEquals(SuggestionPlan(KEEP), plan(a, listOf(a, a)))
        assertEquals(SuggestionPlan(KEEP, listOf(b, b)), plan(a, listOf(b, a, b, a)))
    }

    @Test
    fun `senha nova no mesmo painel - adiciona (o Android atualiza no lugar) e NAO remove a antiga, que tem a mesma identidade`() {
        val newPassword = SuggestionKey.of(a.ssid, "newpass99")
        assertEquals(SuggestionPlan(ADD), plan(newPassword, listOf(a)))
        assertEquals(SuggestionPlan(ADD, listOf(b)), plan(newPassword, listOf(a, b)))
    }

    @Test
    fun `de rede aberta para senha no mesmo nome muda a seguranca - outra identidade, a antiga sai`() {
        val open = SuggestionKey.of(a.ssid, "")
        assertEquals(SuggestionPlan(ADD, listOf(open)), plan(a, listOf(open)))
        assertEquals(SuggestionPlan(KEEP), plan(open, listOf(open)))
    }

    @Test
    fun `no API 29 nao da para ler o que esta registrado - limpa tudo e adiciona`() {
        assertEquals(SuggestionPlan(RESET), plan(a, null, sdk = 29))
        // Even if a list were given, API 29 has no reliable read: the old behaviour stays.
        assertEquals(SuggestionPlan(RESET), plan(a, listOf(a), sdk = 29))
    }

    @Test
    fun `no API 30 em diante lista ilegivel (leitura falhou) tambem cai no limpar e adicionar`() {
        assertEquals(SuggestionPlan(RESET), plan(a, null, sdk = 30))
        assertEquals(SuggestionPlan(KEEP), plan(a, listOf(a), sdk = 30))
    }

    @Test
    fun `senha em branco e o mesmo que sem senha, como a sugestao e montada`() {
        assertEquals(SuggestionKey("RE_X", ""), SuggestionKey.of("RE_X", "   "))
        assertEquals(SuggestionKey("RE_X", ""), SuggestionKey.of("RE_X", null))
        assertTrue(SuggestionKey.of("RE_X", "").sameIdentity(SuggestionKey.of("RE_X", "")))
        assertFalse(SuggestionKey.of("RE_X", "").sameIdentity(SuggestionKey.of("RE_X", "12345678")))
        assertTrue(SuggestionKey.of("RE_X", "11111111").sameIdentity(SuggestionKey.of("RE_X", "22222222")))
    }

    @Test
    fun `only another package yields, and only with the published app installed`() {
        assertTrue(SuggestionYield.yields("com.reau.app.dev") { true })
        assertFalse(SuggestionYield.yields("com.reau.app.dev") { false })
        var asked = false
        assertFalse(SuggestionYield.yields("com.reau.app") { asked = true; true })
        assertFalse("the published app never looks for a package", asked)
    }

    @Test
    fun `the yielding app removes its suggestion only when the phone is surely not on the dash`() {
        fun step(registered: Int?, associated: Boolean, joined: String) = SuggestionYield.of(registered, associated, joined, dash = "BIKE_1")
        assertEquals(SuggestionYield.Step.NOTHING, step(0, associated = true, joined = "BIKE_1"))
        assertEquals(SuggestionYield.Step.REMOVE, step(1, associated = false, joined = ""))
        assertEquals("a network left behind is no connection", SuggestionYield.Step.REMOVE, step(1, associated = false, joined = "BIKE_1"))
        assertEquals(SuggestionYield.Step.REMOVE, step(1, associated = true, joined = "home"))
        assertEquals("API 29 cannot say what is registered", SuggestionYield.Step.REMOVE, step(null, associated = true, joined = "home"))
        assertEquals(SuggestionYield.Step.LATER, step(1, associated = true, joined = "BIKE_1"))
        assertEquals("another dash's name", SuggestionYield.Step.LATER, step(1, associated = true, joined = "RE_TEST_000000"))
        assertEquals("the name cannot be read", SuggestionYield.Step.LATER, step(1, associated = true, joined = ""))
        assertEquals(SuggestionYield.Step.LATER, step(null, associated = true, joined = ""))
    }

    @Test
    fun `apply leaves the suggestion to the published app before touching the registered ones, and only the dev build can see it`() {
        val source = File("src/main/java/com/reau/app/dash/DashWifiSuggestions.kt").readText()
        val apply = source.substringAfter("    fun apply(context: Context, enabled: Boolean, ssid: String, password: String) {").substringBefore("\n    }\n")
        val guard = apply.indexOf("if (suggestion != null && SuggestionYield.yields(context.packageName, published)) {")
        assertTrue(apply, guard in 0 until apply.indexOf("SuggestionPlan.of("))
        assertTrue(apply, "            stayOut(wifi, ssid)\n            return\n" in apply)
        val stayOut = source.substringAfter("    private fun stayOut(wifi: WifiManager, ssid: String) {").substringBefore("\n    }\n")
        assertTrue(stayOut, "if (step == SuggestionYield.Step.REMOVE) removeSuggestions(wifi, emptyList())" in stayOut)
        assertEquals("one removal, and only that one", 1, Regex("removeSuggestions").findAll(stayOut).count())
        assertTrue(stayOut, "associated = info == null || info.supplicantState == SupplicantState.COMPLETED," in stayOut)
        val seen = "<package android:name=\"com.reau.app\" />"
        assertTrue(File("src/debug/AndroidManifest.xml").readText().substringAfter("<queries>").substringBefore("</queries>").contains(seen))
        assertFalse("the published app looks for nothing new", seen in File("src/main/AndroidManifest.xml").readText())
    }
}

