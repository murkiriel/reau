package com.reau.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// The Aurum palette: REau's brand colours.

// Aurum: the 5 brand colours
val Ouro = Color(0xFFE1AD01)       // main action, active states
val OuroSuave = Color(0xFFC5A059)  // borders, supporting text
val Carvao = Color(0xFF211D16)     // surface (dark) · chrome (light)
val Grafite = Color(0xFF121212)    // background (dark) · text (light)
val Marfim = Color(0xFFECE7DD)     // text (dark) · background (light)
// Aurum: the 4 status colours (the same in both themes)
val StatusErro = Color(0xFFD64A4A)
val StatusSucesso = Color(0xFF3E8C45)
val StatusAtencao = Color(0xFFC26A22)
val StatusInfo = Color(0xFF4A82C3)
// The error colour as TEXT (an experimental row's letters, "Delete", "Forget"): StatusErro reads at 3.9:1 on Carvão and 3.5:1 on Marfim,
// under the 4.5:1 small text needs. A lighter red on the dark theme and a darker one on the light theme; the status icons keep StatusErro.
val ErroTextoNoEscuro = Color(0xFFE86A6A)
val ErroTextoNoClaro = Color(0xFFB3261E)
// The gold as TEXT on Marfim ("Desfazer" on the bar at the foot, which is light in the dark theme): Ouro reads at 1.7:1 there.
val OuroTextoNoClaro = Color(0xFF7A5C00)
// The other states as TEXT in the dark theme (a card's title, "Granted", "Servidor ligado"): the brand's green (4.0:1 on Carvão), orange
// (4.3:1) and blue (4.2:1) are under the 4.5:1 small text needs. Lighter ones for the letters; the icons and borders keep the brand's,
// which read at 3:1 or more on every ground. In the light theme the letters are Grafite (the icon carries the colour).
val SucessoTextoNoEscuro = Color(0xFF52A25A)
val AtencaoTextoNoEscuro = Color(0xFFD2802F)
val InfoTextoNoEscuro = Color(0xFF6296D0)
// The rain pill of the Clima screen: the amount in a deep blue in the light theme (5.2:1 on Marfim; the dark theme writes it in
// InfoTextoNoEscuro), on a pill of its own: the rain blue of the icons (0xFF1E88E5) at 14% over Carvao in the dark theme and at 12% over
// Marfim in the light one (each is the most the text still reads at 4.5:1 on, and the pill still steps 1.1:1 or more from the card).
val ChuvaTextoNoClaro = Color(0xFF1A5FA8)
val ChuvaFundoNoEscuro = Color(0xFF212C33)
val ChuvaFundoNoClaro = Color(0xFFD3DCDE)

// Blends worked out beforehand (Material 3 wants solid colours)
private val OuroSobreGrafite12 = Color(0xFF2B2510)  // Ouro 12% over Grafite
private val OuroSobreMarfim12 = Color(0xFFEBE0C3)   // Ouro 12% over Marfim
private val OuroSuaveSobreGrafite22 = Color(0xFF393122)
private val Grafite62SobreMarfim = Color(0xFF65635F) // supporting text in the light theme

val REauDark = darkColorScheme(
    primary = Ouro, onPrimary = Grafite,
    primaryContainer = OuroSobreGrafite12, onPrimaryContainer = Ouro,
    secondary = OuroSuave, onSecondary = Grafite,
    secondaryContainer = OuroSuaveSobreGrafite22, onSecondaryContainer = Marfim, // the track of a progress bar: Android's own is lilac
    background = Grafite, onBackground = Marfim,
    surface = Grafite, onSurface = Marfim,
    surfaceVariant = Carvao, onSurfaceVariant = OuroSuave,
    surfaceContainerLowest = Grafite, surfaceContainerLow = Carvao,
    surfaceContainer = Carvao, surfaceContainerHigh = Carvao, surfaceContainerHighest = Carvao,
    outline = OuroSuave, outlineVariant = OuroSuaveSobreGrafite22,
    error = ErroTextoNoEscuro, onError = Grafite,
    inverseSurface = Marfim, inverseOnSurface = Grafite, inversePrimary = OuroTextoNoClaro,
)

val REauLight = lightColorScheme(
    primary = Ouro, onPrimary = Grafite,            // in the light theme Ouro is only a fill: never text
    primaryContainer = OuroSobreMarfim12, onPrimaryContainer = Grafite,
    secondary = OuroSuave, onSecondary = Grafite,
    secondaryContainer = OuroSobreMarfim12, onSecondaryContainer = Grafite,
    background = Marfim, onBackground = Grafite,
    surface = Marfim, onSurface = Grafite,
    surfaceVariant = Marfim, onSurfaceVariant = Grafite62SobreMarfim,
    surfaceContainerLowest = Marfim, surfaceContainerLow = Marfim,
    surfaceContainer = Marfim, surfaceContainerHigh = Marfim,
    surfaceContainerHighest = Carvao,               // chrome: the top bar, the tabs' track
    outline = OuroSuave, outlineVariant = OuroSuave,
    error = ErroTextoNoClaro, onError = Marfim,
    inverseSurface = Carvao, inverseOnSurface = Marfim, inversePrimary = Ouro,
)

@Immutable
data class REauStatusColors(
    val success: Color = StatusSucesso,
    val warning: Color = StatusAtencao,
    val info: Color = StatusInfo,
    val error: Color = StatusErro,
    /** The "off" state's colour (icon and border). */
    val idle: Color,
    /** Chrome: the top bar in the light theme, the tabs' track. */
    val chrome: Color = Carvao,
    val onChrome: Color = Marfim,
    /** The states as text (see [com.reau.app.ui.components.textColor]): 4.5:1 on every ground of the theme. */
    val successText: Color = SucessoTextoNoEscuro,
    val warningText: Color = AtencaoTextoNoEscuro,
    val infoText: Color = InfoTextoNoEscuro,
    val errorText: Color = ErroTextoNoEscuro,
    /** The rain pill's amount ("4,2 mm"): blue in both themes, 4.5:1 on the pill and on the card. */
    val rainText: Color = InfoTextoNoEscuro,
    /** The rain pill's fill: a faint blue, a step from the card (the border is the rain blue of the icons), solid. */
    val rainChip: Color = ChuvaFundoNoEscuro,
)

val REauStatusDark = REauStatusColors(idle = OuroSuave)
val REauStatusLight = REauStatusColors(
    idle = Grafite62SobreMarfim, successText = Grafite, warningText = Grafite, infoText = Grafite, errorText = Grafite,
    rainText = ChuvaTextoNoClaro, rainChip = ChuvaFundoNoClaro,
)

val LocalREauStatus = staticCompositionLocalOf { REauStatusDark }
