package com.savethemoney.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.IconBtn
import com.savethemoney.android.ui.components.ListItem
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.icons.StmIcons
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType

@Composable internal fun tituloImportar(validas: Int) = pluralStringResource(R.plurals.mas_importar_movimientos, validas, validas)

// ───────────────────────── Piezas de estas pantallas ─────────────────────────

/** Cabecera de una sección interior del rediseño: atrás (sin [onBack] no sale) y título. */
@Composable
internal fun CabeceraInterna(titulo: String, onBack: (() -> Unit)?, accion: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = Dimens.margenPantalla),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    if (onBack != null) BotonIcono(Iconos.arrowLeft, stringResource(R.string.comun_atras), onBack, tipo = TipoBoton.Tarjeta)
    BoxWithConstraints(Modifier.weight(1f)) {
        // Con la letra grande y dos botones, «Movimientos» no cabe: se encoge lo justo para no partir la palabra más larga.
        // En píxeles: Android no agranda igual todos los tamaños, así que encoger los sp un 10 % no encoge el texto un 10 %.
        val medidor = rememberTextMeasurer()
        val estilo = StmType.encabezado
        val palabra = titulo.split(' ').maxOf { medidor.measure(it, estilo).size.width }
        val cabe = (constraints.maxWidth.toFloat() / palabra.coerceAtLeast(1)).coerceAtMost(1f)
        Text(
            titulo, Modifier.semantics { heading() }, color = Stm.tokens.texto,
            style = if (cabe < 1f) with(LocalDensity.current) { estilo.copy(fontSize = (estilo.fontSize.toPx() * cabe * 0.98f).toSp(), lineHeight = (estilo.lineHeight.toPx() * cabe).toSp()) } else estilo,
        )
    }
    accion()
}

/** Barra superior mediana (112 dp): fila de 60 con atrás y acciones, y título de 28 debajo. */
@Composable
internal fun MediumTopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(StmIcons.arrowBack, onBack, contentDescription = stringResource(R.string.comun_atras))
        Spacer(Modifier.weight(1f))
        actions()
    }
    Text(title, Modifier.padding(start = 16.dp, bottom = 16.dp), style = StmType.headlineMedium, color = Stm.colors.onSurface)
}

/** Elemento de leyenda: punto de 8 y texto. */
@Composable
internal fun Legend(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color).border(1.dp, Stm.tokens.texto, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(text, style = StmType.bodySmall, color = Stm.colors.onSurfaceVariant)
    }
}

/** Dato de la posición: etiqueta a la izquierda y valor a la derecha. */
@Composable
internal fun DataRow(label: String, value: String, valueColor: Color = Stm.colors.onSurface) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), style = StmType.bodyMedium, color = Stm.colors.onSurfaceVariant)
        Text(value, style = StmType.labelLarge, color = valueColor)
    }
}

/** Campo con borde y sufijo de unidad (€, %); etiqueta sobre el borde en el color de la tarjeta. */
@Composable
internal fun SuffixField(label: String, value: String, onValueChange: (String) -> Unit, suffix: String, modifier: Modifier) {
    val c = Stm.colors
    var focused by remember { mutableStateOf(false) }
    val shape = StmShapes.interior
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).border(if (focused) 2.dp else 1.dp, if (focused) Stm.tokens.foco else c.outline, shape)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value, onValueChange, Modifier.weight(1f).onFocusChanged { focused = it.isFocused }, singleLine = true,
                textStyle = StmType.bodyLarge.copy(color = c.onSurface), cursorBrush = SolidColor(c.primary),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            Spacer(Modifier.width(12.dp))
            Text(suffix, style = StmType.bodyLarge, color = c.onSurfaceVariant)
        }
        Text(
            label, style = StmType.bodySmall, color = c.onSurfaceVariant,
            modifier = Modifier.offset(14.dp, (-9).dp).background(c.surfaceContainerLowest).padding(horizontal = 4.dp),
        )
    }
}

/** Fila del menú de Más: icono de 24, texto, contador opcional y chevron. */
@Composable
internal fun MenuRow(icon: Icono, label: String, count: String? = null, chevron: Boolean = true, onClick: (() -> Unit)?) {
    val c = Stm.colors
    ListItem(
        label,
        leading = { StmIcon(icon, c.onSurfaceVariant) },
        trailing = if (!chevron) null else {
            {
                Row {
                    if (count != null) {
                        Text(count, style = StmType.bodyMedium, color = c.onSurfaceVariant)
                        Spacer(Modifier.width(8.dp))
                    }
                    StmIcon(StmIcons.chevronRight, c.onSurfaceVariant)
                }
            }
        },
        onClick = onClick,
    )
}
