// Generado por android/tools/build_tokens.py desde el diseño. No editar a mano.
package com.savethemoney.android.ui.theme

import androidx.compose.ui.graphics.Color

/** Los cinco colores que cambian con la pareja. */
data class ParejaColores(val acento: Color, val acentoFuerte: Color, val acentoSuave: Color, val lima: Color, val limaFuerte: Color)

/** Parejas de colores que elige cada persona (TOKENS.md). La primera es la de serie; [clave] es lo que se guarda en la cuenta. */
enum class Pareja(val clave: String, val claro: ParejaColores, val oscuro: ParejaColores) {
    /** Azul y lima. */
    Original(
        "original",
        claro = ParejaColores(Color(0xFF0B60FE), Color(0xFF004FDF), Color(0xFFE1ECFF), Color(0xFFB4F03C), Color(0xFF9FDB24)),
        oscuro = ParejaColores(Color(0xFF0B60FE), Color(0xFF004FDF), Color(0xFF132B5A), Color(0xFFB4F03C), Color(0xFFC9F76C)),
    ),
    /** Rosa y amarillo. */
    Chicle(
        "chicle",
        claro = ParejaColores(Color(0xFFD30186), Color(0xFFB50071), Color(0xFFFFE2ED), Color(0xFFF9E50C), Color(0xFFE0CE05)),
        oscuro = ParejaColores(Color(0xFFD30186), Color(0xFFB50071), Color(0xFF4D1632), Color(0xFFF9E50C), Color(0xFFFFF69D)),
    ),
}
