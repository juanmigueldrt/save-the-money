package com.savethemoney.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType

/** Los botones del rediseño, de 48 dp. [Tarjeta] es el redondo blanco de las cabeceras. */
enum class TipoBoton { Primario, Contraste, Secundario, Tarjeta, Texto, Destructivo }

@Composable
@ReadOnlyComposable
private fun TipoBoton.colores(): Pair<Color, Color> {
    val t = Stm.tokens
    return when (this) {
        TipoBoton.Primario -> t.acento to t.sobreAcento
        TipoBoton.Contraste -> t.contraste to t.sobreContraste
        TipoBoton.Secundario -> t.relleno to t.texto
        TipoBoton.Tarjeta -> t.superficie to t.texto
        TipoBoton.Texto -> Color.Transparent to t.texto
        TipoBoton.Destructivo -> t.errorSuave to t.error
    }
}

/** «Botón»: crece en alto si la letra grande necesita otra línea, así que el texto nunca se corta. */
@Composable
fun Boton(
    texto: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tipo: TipoBoton = TipoBoton.Primario,
    icono: Icono? = null,
    enabled: Boolean = true,
) {
    val (fondo, color) = tipo.colores()
    Row(
        modifier.alpha(if (enabled) 1f else 0.4f).heightIn(min = Dimens.zonaTactil).clip(StmShapes.completo).background(fondo)
            .tap(enabled = enabled, onClick = onClick).padding(start = if (icono != null) 16.dp else 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icono != null) StmIcon(icono, color, size = 20.dp)
        Text(
            texto, style = StmType.cuerpoFuerte, color = color, textAlign = TextAlign.Center,
            textDecoration = if (tipo == TipoBoton.Texto) TextDecoration.Underline else null,
        )
    }
}

/** «Botón de icono»: círculo de 48 dp. [descripcion] es lo que lee TalkBack. */
@Composable
fun BotonIcono(icono: Icono, descripcion: String, onClick: () -> Unit, modifier: Modifier = Modifier, tipo: TipoBoton = TipoBoton.Secundario, enabled: Boolean = true) {
    val (fondo, color) = tipo.colores()
    Box(
        modifier.alpha(if (enabled) 1f else 0.4f).size(Dimens.zonaTactil).clip(StmShapes.completo).background(fondo).tap(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        StmIcon(icono, color, size = 20.dp, contentDescription = descripcion)
    }
}
