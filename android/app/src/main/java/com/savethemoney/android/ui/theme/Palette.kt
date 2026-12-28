// Generado por android/tools/build_tokens.py desde el diseño. No editar a mano.
package com.savethemoney.android.ui.theme

import androidx.compose.ui.graphics.Color

/** Colores del diseño (TOKENS.md), con sus nombres. */
data class StmTokens(
    /** Fondo de la app. */
    val fondo: Color,
    /** Tarjetas, hojas y campos. */
    val superficie: Color,
    /** Botón secundario, pistas y filas marcadas. */
    val relleno: Color,
    /** Relleno al pasar el cursor o al pulsar; esqueletos. */
    val rellenoFuerte: Color,
    /** Tarjeta de contraste y botón oscuro; una o dos por panel. */
    val contraste: Color,
    /** Pistas y botones sobre la tarjeta de contraste. */
    val contrasteRelleno: Color,
    /** Texto e iconos sobre contraste. */
    val sobreContraste: Color,
    /** Texto secundario sobre contraste. */
    val sobreContraste2: Color,
    /** Texto e iconos. */
    val texto: Color,
    /** Texto secundario. */
    val texto2: Color,
    /** Divisores; no delimita controles. */
    val borde: Color,
    /** Borde de campos y controles, 3:1 o más. */
    val bordeControl: Color,
    /** Se puede tocar o vence. Siempre relleno, nunca texto. */
    val acento: Color,
    /** Acento al pasar el cursor o al pulsar. */
    val acentoFuerte: Color,
    /** Fondo de avisos de vencimiento y de destino al arrastrar. */
    val acentoSuave: Color,
    /** Texto e iconos sobre acento. */
    val sobreAcento: Color,
    /** Cifras de gasto, siempre con ▼ y −. */
    val gasto: Color,
    /** Cifras de gasto sobre la tarjeta de contraste. */
    val gastoContraste: Color,
    /** Cifras de ingreso, siempre con ▲ y +. */
    val ingreso: Color,
    /** Cifras de ingreso sobre la tarjeta de contraste. */
    val ingresoContraste: Color,
    /** Color de apoyo: pagado, metas, juntas, asistente y mancha de los iconos. */
    val lima: Color,
    /** Apoyo al pasar el cursor o al pulsar. */
    val limaFuerte: Color,
    /** Borde entre el trazo blanco y la mancha; solo se ve en oscuro. */
    val iconoReserva: Color,
    /** Lo mismo sobre la tarjeta de contraste; solo se ve en claro. */
    val iconoReservaContraste: Color,
    /** Texto e iconos sobre el color de apoyo. */
    val sobreLima: Color,
    /** Moneda del logotipo; no cambia con la pareja de colores. */
    val moneda: Color,
    /** Error y vencido, siempre con icono y palabra. */
    val error: Color,
    /** Fondo de error y vencido. */
    val errorSuave: Color,
    /** Anillo de foco de teclado. */
    val foco: Color,
    /** Detrás de hojas y diálogos. */
    val velo: Color,
    /** Android: barra y cabecera esmeriladas, sobre desenfoque de 24. */
    val cristal: Color,
    /** Android: menús, hojas y diálogos esmerilados. */
    val cristalFuerte: Color,
    /** Zona del botón fijo de abajo; hojas de Mac con tarjetas dentro. */
    val cristalFondo: Color,
    /** Filo del cristal esmerilado. */
    val cristalBorde: Color,
    /** iPhone y Mac: tinte del Liquid Glass en barras y botones. */
    val liquido: Color,
    /** iPhone y Mac: menús, hojas y diálogos. */
    val liquidoFuerte: Color,
    /** iPhone y Mac: botón principal de cristal. */
    val liquidoAcento: Color,
    /** Tarjeta que se arrastra y capas flotantes. */
    val sombraFuerte: Color,
)

/** Los dos modos del diseño. */
object Palettes {
    val claro = StmTokens(
        fondo = Color(0xFFEAEAEA),
        superficie = Color(0xFFFFFFFF),
        relleno = Color(0xFFF2F2F2),
        rellenoFuerte = Color(0xFFE0E0E0),
        contraste = Color(0xFF1E1E1E),
        contrasteRelleno = Color(0xFF333333),
        sobreContraste = Color(0xFFFFFFFF),
        sobreContraste2 = Color(0xFFBDBDBD),
        texto = Color(0xFF1E1E1E),
        texto2 = Color(0xFF5F5F5F),
        borde = Color(0xFFE0E0E0),
        bordeControl = Color(0xFF767676),
        acento = Color(0xFF0B60FE),
        acentoFuerte = Color(0xFF004FDF),
        acentoSuave = Color(0xFFE1ECFF),
        sobreAcento = Color(0xFFFFFFFF),
        gasto = Color(0xFFC50263),
        gastoContraste = Color(0xFFFE82A8),
        ingreso = Color(0xFF0B7A34),
        ingresoContraste = Color(0xFF34D64C),
        lima = Color(0xFFB4F03C),
        limaFuerte = Color(0xFF9FDB24),
        iconoReserva = Color(0x001E1E1E),
        iconoReservaContraste = Color(0xFF1E1E1E),
        sobreLima = Color(0xFF000000),
        moneda = Color(0xFF0B60FE),
        error = Color(0xFFB3151B),
        errorSuave = Color(0xFFFBE3E4),
        foco = Color(0xFF1A5FD0),
        velo = Color(0x80000000),
        cristal = Color(0xA8FFFFFF),
        cristalFuerte = Color(0xEBFFFFFF),
        cristalFondo = Color(0xF0EAEAEA),
        cristalBorde = Color(0x12000000),
        liquido = Color(0x80FFFFFF),
        liquidoFuerte = Color(0xEBFFFFFF),
        liquidoAcento = Color(0xF00B60FE),
        sombraFuerte = Color(0x2E000000),
    )

    val oscuro = StmTokens(
        fondo = Color(0xFF000000),
        superficie = Color(0xFF1E1E1E),
        relleno = Color(0xFF2D2D2D),
        rellenoFuerte = Color(0xFF3A3A3A),
        contraste = Color(0xFFFFFFFF),
        contrasteRelleno = Color(0xFFEDEDED),
        sobreContraste = Color(0xFF1E1E1E),
        sobreContraste2 = Color(0xFF5F5F5F),
        texto = Color(0xFFFFFFFF),
        texto2 = Color(0xFFAAAAAA),
        borde = Color(0xFF383838),
        bordeControl = Color(0xFF8C8C8C),
        acento = Color(0xFF0B60FE),
        acentoFuerte = Color(0xFF004FDF),
        acentoSuave = Color(0xFF132B5A),
        sobreAcento = Color(0xFFFFFFFF),
        gasto = Color(0xFFFE82A8),
        gastoContraste = Color(0xFFC50263),
        ingreso = Color(0xFF34D64C),
        ingresoContraste = Color(0xFF0B7A34),
        lima = Color(0xFFB4F03C),
        limaFuerte = Color(0xFFC9F76C),
        iconoReserva = Color(0xFF1E1E1E),
        iconoReservaContraste = Color(0x00FFFFFF),
        sobreLima = Color(0xFF000000),
        moneda = Color(0xFFB4F03C),
        error = Color(0xFFFF8A8A),
        errorSuave = Color(0xFF432022),
        foco = Color(0xFF7FB0FF),
        velo = Color(0xA6000000),
        cristal = Color(0xA81E1E1E),
        cristalFuerte = Color(0xDB1E1E1E),
        cristalFondo = Color(0xD6000000),
        cristalBorde = Color(0x14FFFFFF),
        liquido = Color(0x9C1E1E1E),
        liquidoFuerte = Color(0xDB1E1E1E),
        liquidoAcento = Color(0xF00B60FE),
        sombraFuerte = Color(0x99000000),
    )
}
