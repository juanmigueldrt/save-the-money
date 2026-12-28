@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package com.savethemoney.android.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.savethemoney.android.R
import com.savethemoney.android.ui.components.LocalHayCristal
import com.savethemoney.android.ui.components.recuerdaHayCristal
import com.savethemoney.android.ui.movimiento.Oscurece

/** Colores del código QR: iguales en claro y en oscuro, para que cualquier cámara lo lea. */
object Brand {
    val ink = Color(0xFF1E1E1E)
    val paper = Color(0xFFFFFFFF)
}

/**
 * Una letra variable con los pesos que pide el diseño. Cada peso sale del mismo archivo con su `wght`: así funciona desde la API 26,
 * y la app pide la 28.
 */
private fun variable(archivo: Int, pesos: List<Int>) = FontFamily(
    pesos.map { Font(archivo, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) },
)

/** Los textos. */
private val Figtree = variable(R.font.figtree, listOf(400, 500, 600))

/** Las cifras sueltas y los importes ([numeros], [StmImporte]). */
internal val Outfit = variable(R.font.outfit, listOf(400, 500, 600, 700))

/** [spacing] en tanto por ciento del tamaño, como en el diseño. */
private fun style(weight: Int, size: Int, line: Int, spacing: Double = 0.0) = TextStyle(
    fontFamily = Figtree,
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = (spacing / 100).em,
    fontFeatureSettings = "tnum",
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/**
 * Estilos de texto del diseño: Figtree, siempre con cifras tabulares. Cada uno tiene su variante de cifras sueltas ([numeros]) y
 * los importes sueltos van con [StmImporte] (`ui/components/ImporteSuelto.kt`).
 */
object StmType {
    /** Total de una pantalla. */
    val cifraEnorme = style(600, 48, 52, -3.0)

    /** Cifra de un widget 2x1 o 2x2. */
    val cifraGrande = style(600, 36, 40, -2.5)

    /** Cifra de un widget 1x1. */
    val cifra = style(600, 22, 28, -1.5)

    /** Título de pantalla. */
    val titulo = style(600, 28, 34, -2.0)

    /** Sección, hoja y diálogo. */
    val encabezado = style(600, 20, 26, -1.0)

    /** Título de tarjeta. */
    val cabecera = style(500, 17, 22, -0.5)

    /** Título de tarjeta 1x1. */
    val cabeceraCorta = style(500, 15, 20)
    val cuerpo = style(400, 15, 20)

    /** Importe de fila, botón y nombre. */
    val cuerpoFuerte = style(600, 15, 20)

    /** Fecha, ciclo y ayuda. */
    val detalle = style(400, 13, 18)

    /** Estado, chip y pestaña. */
    val detalleFuerte = style(600, 13, 18)

    /** Ejes de gráfico. Es el tamaño mínimo. */
    val micro = style(500, 12, 16)

    // Nombres anteriores (Material), para las pantallas que aún no se han rehecho. Las nuevas usan los de arriba.
    val displayLarge = cifraEnorme
    val displayMedium = cifraEnorme
    val displaySmall = cifraGrande
    val headlineLarge = titulo
    val headlineMedium = titulo
    val headlineMediumWide = titulo
    val headlineSmall = encabezado
    val titleLarge = cifra
    val appBarTitle = encabezado
    val titleMedium = cabecera
    val titleSmall = cabeceraCorta
    val titleSmallTall = cabeceraCorta
    val bodyLarge = cuerpo
    val bodyMedium = detalle
    val bodyMediumTight = detalle
    val bodySmall = detalle
    val labelLarge = cuerpoFuerte
    val labelMedium = micro
    val labelSmall = micro
}

/**
 * Una cifra suelta que no es dinero (porcentaje, día del calendario, contador): Outfit, con el peso del estilo. También lo que se
 * escribe en un campo de importe.
 */
val TextStyle.numeros: TextStyle get() = copy(fontFamily = Outfit)

/** Los dos pesos de un importe suelto, sea cual sea el estilo: el signo y la parte entera, y lo demás. */
object StmImporte {
    val fuerte = FontWeight(700)
    val normal = FontWeight(400)
}

/** Radios del diseño. */
object StmShapes {
    val grafico = RoundedCornerShape(6.dp)
    val interior = RoundedCornerShape(16.dp)
    val tarjeta = RoundedCornerShape(24.dp)
    val hoja = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val completo = CircleShape
}

/** Espacios y medidas del diseño. */
object Dimens {
    val espacio4 = 4.dp
    val espacio8 = 8.dp
    val espacio12 = 12.dp
    val espacio16 = 16.dp
    val espacio20 = 20.dp
    val espacio24 = 24.dp
    val espacio32 = 32.dp
    val margenPantalla = espacio16
    val rellenoTarjeta = espacio16

    /** Entre tarjetas del panel. */
    val separacion = espacio12
    val zonaTactil = 48.dp
    val focoHueco = 2.dp
    val focoAnillo = 3.dp
}

/**
 * Papeles de color de las pantallas que aún no se han rehecho, resueltos con los colores del diseño.
 * El acento solo sale por `primaryContainer`, siempre relleno y con texto blanco: ningún papel de texto lleva el acento.
 * Las pantallas nuevas usan [Stm.tokens].
 */
class StmColors(t: StmTokens) {
    val primary = t.contraste
    val onPrimary = t.sobreContraste
    val primaryContainer = t.acento
    val onPrimaryContainer = t.sobreAcento
    val secondary = t.texto
    val secondaryContainer = t.relleno
    val onSecondaryContainer = t.texto
    val tertiary = t.bordeControl
    val tertiaryContainer = t.relleno
    val onTertiaryContainer = t.texto
    val error = t.error
    val onError = t.superficie
    val errorContainer = t.errorSuave
    val onErrorContainer = t.error
    val success = t.ingreso
    val successContainer = t.relleno
    val onSuccessContainer = t.ingreso
    val surface = t.fondo
    val onSurface = t.texto
    val onSurfaceVariant = t.texto2
    val surfaceContainerLowest = t.superficie
    val surfaceContainerLow = t.superficie
    val surfaceContainer = t.superficie
    val surfaceContainerHigh = t.superficie
    val surfaceContainerHighest = t.relleno
    val outline = t.bordeControl
    val outlineVariant = t.borde
    val inverseSurface = t.contraste
    val inverseOnSurface = t.sobreContraste
    val inversePrimary = t.sobreContraste
}

val LocalStmTokens = staticCompositionLocalOf { Palettes.claro }
private val LocalStmColors = staticCompositionLocalOf { StmColors(Palettes.claro) }

/** Atajos: `Stm.tokens.acento` (diseño) y `Stm.colors.primary` (papeles anteriores). */
object Stm {
    val tokens: StmTokens
        @Composable @ReadOnlyComposable get() = LocalStmTokens.current
    val colors: StmColors
        @Composable @ReadOnlyComposable get() = LocalStmColors.current
}

/** Contraste que pide el sistema (Android 14+): 0 normal, 1 medio, 2 alto. */
private fun systemContrast(context: Context): Int {
    if (Build.VERSION.SDK_INT < 34) return 0
    val c = context.getSystemService(UiModeManager::class.java)?.contrast ?: 0f
    return when {
        c >= 0.5f -> 2
        c >= 0.25f -> 1
        else -> 0
    }
}

/**
 * El diseño solo trae claro y oscuro. Con más contraste se usan sus mismos colores un paso más fuertes:
 * en medio, los divisores pasan a `bordeControl`; en alto, además, texto secundario y bordes pasan a `texto`.
 * [pareja] solo cambia `acento`, `acentoFuerte`, `acentoSuave`, `lima`, `limaFuerte` y `liquidoAcento` (el acento al 94 %); `moneda`
 * y lo demás, nunca.
 */
fun palette(dark: Boolean, contrast: Int, pareja: Pareja = Pareja.Original): StmTokens {
    val p = if (dark) pareja.oscuro else pareja.claro
    val t = (if (dark) Palettes.oscuro else Palettes.claro)
        .copy(
            acento = p.acento, acentoFuerte = p.acentoFuerte, acentoSuave = p.acentoSuave, lima = p.lima, limaFuerte = p.limaFuerte,
            liquidoAcento = p.acento.copy(alpha = LIQUIDO_ACENTO),
        )
    return when (contrast) {
        2 -> t.copy(borde = t.texto, bordeControl = t.texto, texto2 = t.texto, sobreContraste2 = t.sobreContraste)
        1 -> t.copy(borde = t.bordeControl)
        else -> t
    }
}

/** `liquidoAcento` es el acento de la pareja al 94 % (TOKENS.md): `F0`. */
private const val LIQUIDO_ACENTO = 0xF0 / 255f

/** Lo que usan los componentes de Material (menús, diálogos y calendario). */
private fun scheme(dark: Boolean, c: StmColors, t: StmTokens): ColorScheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
    primary = c.primary, onPrimary = c.onPrimary,
    primaryContainer = c.primaryContainer, onPrimaryContainer = c.onPrimaryContainer,
    secondary = c.secondary, onSecondary = t.superficie,
    secondaryContainer = c.secondaryContainer, onSecondaryContainer = c.onSecondaryContainer,
    tertiary = c.tertiary, onTertiary = t.superficie,
    tertiaryContainer = c.tertiaryContainer, onTertiaryContainer = c.onTertiaryContainer,
    error = c.error, onError = c.onError, errorContainer = c.errorContainer, onErrorContainer = c.onErrorContainer,
    background = c.surface, onBackground = c.onSurface,
    surface = c.surface, onSurface = c.onSurface, onSurfaceVariant = c.onSurfaceVariant, surfaceTint = t.superficie,
    surfaceVariant = c.surfaceContainerHighest, surfaceDim = c.surface, surfaceBright = c.surface,
    surfaceContainerLowest = c.surfaceContainerLowest, surfaceContainerLow = c.surfaceContainerLow,
    surfaceContainer = c.surfaceContainer, surfaceContainerHigh = c.surfaceContainerHigh,
    surfaceContainerHighest = c.surfaceContainerHighest,
    outline = c.outline, outlineVariant = c.outlineVariant,
    inverseSurface = c.inverseSurface, inverseOnSurface = c.inverseOnSurface, inversePrimary = c.inversePrimary,
    scrim = Color.Black,
)

private val tipografia = Typography(
    StmType.displayLarge, StmType.displayMedium, StmType.displaySmall,
    StmType.headlineLarge, StmType.headlineMedium, StmType.headlineSmall,
    StmType.titleLarge, StmType.titleMedium, StmType.titleSmall,
    StmType.bodyLarge, StmType.bodyMedium, StmType.bodySmall,
    StmType.labelLarge, StmType.labelMedium, StmType.labelSmall,
)

private val formas = Shapes(StmShapes.interior, StmShapes.interior, StmShapes.interior, StmShapes.tarjeta, StmShapes.tarjeta)

@Composable
fun StmTheme(dark: Boolean = isSystemInDarkTheme(), pareja: Pareja = Pareja.Original, content: @Composable () -> Unit) {
    val t = palette(dark, systemContrast(LocalContext.current), pareja)
    val c = remember(t) { StmColors(t) }
    CompositionLocalProvider(LocalStmTokens provides t, LocalStmColors provides c, LocalHayCristal provides recuerdaHayCristal()) {
        MaterialTheme(colorScheme = remember(dark, t) { scheme(dark, c, t) }, shapes = formas, typography = tipografia) {
            CompositionLocalProvider(LocalIndication provides Oscurece(), content = content)
        }
    }
}

/** Dentro de menús, hojas y diálogos (ORC-532): los grises de `relleno` pasan a `rellenoFuerte`, para no confundirse con el cristal. */
fun StmTokens.dentroDeCristal(): StmTokens = copy(relleno = rellenoFuerte)

/** [content] con los colores de dentro de un cristal ([dentroDeCristal]), también en los papeles de Material que salen de `relleno`. */
@Composable
fun ConRellenoFuerte(content: @Composable () -> Unit) {
    val t = Stm.tokens.dentroDeCristal()
    val c = remember(t) { StmColors(t) }
    val base = MaterialTheme.colorScheme
    val colores = remember(base, c) {
        base.copy(
            secondaryContainer = c.secondaryContainer, tertiaryContainer = c.tertiaryContainer,
            surfaceVariant = c.surfaceContainerHighest, surfaceContainerHighest = c.surfaceContainerHighest,
        )
    }
    CompositionLocalProvider(LocalStmTokens provides t, LocalStmColors provides c) {
        MaterialTheme(colorScheme = colores, content = content)
    }
}
