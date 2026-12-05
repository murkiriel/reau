package com.reau.app.dash

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A sugestao de Wi-Fi do painel so existe com a chave ligada e o nome inteiro conhecido. Aqui so os casos sem sugestao: montar uma
 * (WifiNetworkSuggestion.Builder) e coisa do Android, que a JVM dos testes nao tem.
 */
class DashWifiSuggestionsTest {
    @Test
    fun `com a chave desligada nao ha sugestao, mesmo com o nome inteiro e a senha`() {
        assertNull(DashWifiSuggestions.suggestionFor(enabled = false, ssid = "RE_AB12_345678", password = "12345678"))
    }

    @Test
    fun `sem o nome inteiro do painel nao ha sugestao, so o prefixo de fabrica nao basta`() {
        assertNull(DashWifiSuggestions.suggestionFor(enabled = true, ssid = "", password = "12345678"))
        assertNull(DashWifiSuggestions.suggestionFor(enabled = true, ssid = DashPairing.DEFAULT_PREFIX, password = "12345678"))
        assertNull(DashWifiSuggestions.suggestionFor(enabled = true, ssid = "R", password = ""))
    }

    @Test
    fun `o mesmo estado do hold nao faz nada, sem sugestao so guarda o estado e com sugestao age`() {
        val nothing = SuggestionHold.Step.NOTHING
        assertEquals(nothing, SuggestionHold.of(held = false, on = false, suggested = true))
        assertEquals(nothing, SuggestionHold.of(held = true, on = true, suggested = true))
        assertEquals("nem o estado muda quando nao ha o que mudar", nothing, SuggestionHold.of(held = true, on = true, suggested = false))
        assertEquals(SuggestionHold.Step.ACT, SuggestionHold.of(held = false, on = true, suggested = true))
        assertEquals(SuggestionHold.Step.ACT, SuggestionHold.of(held = true, on = false, suggested = true))
        // Chave desligada ou nome do painel desconhecido: nada a tirar nem a devolver, e nenhuma linha "taken away / put back" no registro.
        assertEquals(SuggestionHold.Step.STATE_ONLY, SuggestionHold.of(held = false, on = true, suggested = false))
        assertEquals(SuggestionHold.Step.STATE_ONLY, SuggestionHold.of(held = true, on = false, suggested = false))
    }

    @Test
    fun `o hold tem a fiacao do texto, sob o mesmo trinco do sync, so age com sugestao e le a chave e o nome`() {
        val source = File("src/main/java/com/reau/app/dash/DashWifiSuggestions.kt").readText()
        val hold = source.substringAfter("    @Synchronized\n    fun hold(context: Context, on: Boolean) {").substringBefore("\n    }\n")
        assertTrue("the state test and its change under one lock", "    @Synchronized\n    fun hold(context: Context, on: Boolean) {" in source)
        assertTrue(hold, "val step = SuggestionHold.of(held, on, suggested)" in hold)
        assertTrue(hold, hold.indexOf("if (step == SuggestionHold.Step.NOTHING) return") in 0 until hold.indexOf("held = on"))
        assertTrue("no suggestion: the state is kept and nothing is said or applied", hold.indexOf("held = on") in 0 until hold.indexOf("if (step == SuggestionHold.Step.STATE_ONLY) return") &&
            hold.indexOf("if (step == SuggestionHold.Step.STATE_ONLY) return") in 0 until hold.indexOf("RideDiagnostics.log"))
        assertTrue("the switch and the whole name, as sync reads them", "SettingsStore.open(context).load().autoJoinWifi && DashName.isDashName(DashPairing.open(context).ssid)" in hold)
    }
}
