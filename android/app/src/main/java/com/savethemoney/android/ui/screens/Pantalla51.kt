package com.savethemoney.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Loan
import com.savethemoney.android.data.LoanDirection
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.cierraConDinero
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.Calculadora
import com.savethemoney.android.ui.components.LoQueFalta
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.StmSwitch
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.campoMal
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.components.traeSiFalta
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.guarda
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.LO_ESCRITO
import com.savethemoney.android.ui.movimiento.LocalDinero
import com.savethemoney.android.ui.movimiento.SeAbreSi
import com.savethemoney.android.ui.movimiento.recuerdaColor
import com.savethemoney.android.ui.movimiento.sitioDelDinero
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.trasladoDePrestamo
import java.time.LocalDate
import java.util.UUID

private enum class CampoFecha { Prestado, Acordada }

/** 51 Apuntar un préstamo o editar [loanId]: de quién es, cuánto, a quién, cuándo y si avisar. */
@Composable
fun Pantalla51(nav: Nav, loanId: String?, direction: LoanDirection?) {
    val finance = LocalSession.current.finance ?: return
    val modelo = finance.loans
    val hoy = finance.today()
    val base = rememberRow(loanId, modelo::loan)
    if (loanId != null && base == null) return NoEncontrado(nav)
    // Uno por formulario: repetir el alta con el mismo no crea otro préstamo.
    val id = rememberSaveable { UUID.randomUUID().toString() }
    var lado by rememberSaveable(base) { mutableStateOf(base?.direction ?: direction ?: LoanDirection.OwedToMe) }
    var importe by rememberSaveable(base) { mutableStateOf(base?.let { Money.input(it.amountMinor) }.orEmpty()) }
    var persona by rememberSaveable(base) { mutableStateOf(base?.person.orEmpty()) }
    var prestado by rememberSaveable(base) { mutableStateOf(base?.lentDay ?: hoy) }
    var acordada by rememberSaveable(base) { mutableStateOf(base?.dueDay) }
    var recordar by rememberSaveable(base) { mutableStateOf(base == null || base.remind) }
    var eligeFecha by remember { mutableStateOf<CampoFecha?>(null) }
    val action = rememberAction()
    recuerdaCambios(lado, importe, persona, prestado, acordada, recordar, accion = action, clave = base)
    val viaje = LocalDinero.current
    val resources = LocalResources.current

    val guardar: () -> Unit = {
        action.run {
            val dinero = Money.entered(importe)?.takeIf { it > 0 } ?: noVale(resources.getString(R.string.comun_el_importe_no_es_valido), "importe")
            val nuevo = base ?: Loan(id, finance.household.id, lado, persona, dinero, prestado.toString())
            val listo = nuevo.copy(
                direction = lado, person = persona, amountMinor = dinero, lentOn = prestado.toString(), dueOn = acordada?.toString(),
                remind = recordar && acordada != null,
            )
            if (listo.trimmedPerson.isEmpty()) noVale(listo.issue.orEmpty(), "persona")
            finance.guarda(listo)
            if (base == null) action.cierraConDinero(nav, finance, viaje, trasladoDePrestamo(listo)) else action.cierra(nav)
        }
    }

    StmScreen(
        topBar = { CabeceraInterna(stringResource(if (base == null) R.string.prestado_apuntar else R.string.prestado_editar), nav::back) },
        bottomBar = { PieAccion(stringResource(R.string.comun_guardar), accion = action, onClick = guardar) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Segmented(
                listOf(stringResource(R.string.prestado_me_deben), stringResource(R.string.prestado_debo)), if (lado == LoanDirection.OwedToMe) 0 else 1,
                { lado = if (it == 0) LoanDirection.OwedToMe else LoanDirection.IOwe },
            )
            CampoImporte(importe, { importe = it }, foco = base == null, error = action.falta("importe", importe))
            CampoNombre(
                stringResource(R.string.prestado_persona), persona, { persona = it }, stringResource(R.string.prestado_solo_la_ves_tu), action.falta("persona", persona), icono = Iconos.user,
            )
            CampoDia(stringResource(R.string.prestado_fecha_del_prestamo), Fechas.largo(prestado, hoy)) { eligeFecha = CampoFecha.Prestado }
            Column {
                CampoDia(stringResource(R.string.prestado_fecha_acordada), acordada?.let { Fechas.largo(it, hoy) } ?: stringResource(R.string.prestado_sin_fecha)) { eligeFecha = CampoFecha.Acordada }
                if (acordada != null) Boton(stringResource(R.string.prestado_quitar_la_fecha), { acordada = null }, tipo = TipoBoton.Texto)
                // Sin fecha acordada no hay día del que avisar, y de lo devuelto no se avisa.
                SeAbreSi(acordada != null && base?.isSettled != true) {
                    Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(16.dp)) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            val titulo = stringResource(R.string.prestado_recordarmelo)
                            val cuando = stringResource(R.string.prestado_el_dia_antes)
                            Column(Modifier.weight(1f).clearAndSetSemantics {}) {
                                Text(titulo, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
                                Text(cuando, style = StmType.detalle, color = Stm.tokens.texto2)
                            }
                            Box(Modifier.semantics(mergeDescendants = true) { contentDescription = "$titulo. $cuando" }) { StmSwitch(recordar) { recordar = it } }
                        }
                        // Todos los avisos con fecha dependen del mismo ajuste: sin decirlo, este no llegaría y no se sabría por qué.
                        if (recordar && !finance.planning.alertsEnabled) {
                            Text(stringResource(R.string.prestado_avisos_apagados), style = StmType.detalle, color = Stm.tokens.texto2)
                        }
                    }
                }
            }
        }
    }
    eligeFecha?.let { campo ->
        val inicial = if (campo == CampoFecha.Prestado) prestado else acordada ?: maxOf(prestado, hoy)
        SelectorFecha(inicial, { dia: LocalDate -> if (campo == CampoFecha.Prestado) prestado = dia else acordada = dia }) { eligeFecha = null }
    }
}

/** El importe en grande, con su moneda detrás y la línea de debajo. También hace cuentas («12,50+3»). El [error], debajo. */
@Composable
internal fun CampoImporte(valor: String, onValueChange: (String) -> Unit, foco: Boolean, error: String? = null) {
    val t = Stm.tokens
    val etiqueta = stringResource(R.string.comun_importe)
    var enfocado by remember { mutableStateOf(false) }
    // El cursor empieza detrás de lo que ya hay escrito.
    var campo by remember { mutableStateOf(TextFieldValue(valor, TextRange(valor.length))) }
    if (campo.text != valor) campo = TextFieldValue(valor, TextRange(valor.length))
    val pide = remember { FocusRequester() }
    if (foco) LaunchedEffect(Unit) { pide.requestFocus() }
    val linea by recuerdaColor(if (error != null) t.error else if (enfocado) t.foco else t.bordeControl)
    Column(Modifier.traeSiFalta(error != null, pide), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(etiqueta, Modifier.clearAndSetSemantics {}, style = StmType.detalleFuerte, color = t.texto)
        Box(Modifier.fillMaxWidth()) {
            if (valor.isEmpty()) Text(Money.format(0, options = Money.Display.Standard), Modifier.clearAndSetSemantics {}, style = StmType.cifraEnorme, color = t.texto2, maxLines = 1)
            BasicTextField(
                campo,
                {
                    campo = it
                    if (it.text != valor) onValueChange(it.text)
                },
                Modifier.fillMaxWidth().sitioDelDinero(LO_ESCRITO).focusRequester(pide).onFocusChanged { enfocado = it.isFocused }.semantics {
                    contentDescription = etiqueta
                    campoMal(error)
                },
                singleLine = true, textStyle = StmType.cifraEnorme.copy(color = t.texto), cursorBrush = SolidColor(t.texto),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next), visualTransformation = ConEuro,
            )
        }
        Box(Modifier.fillMaxWidth().height(if (enfocado || error != null) 2.dp else 1.dp).background(linea))
        LoQueFalta(error)
        Calculadora(valor, onValueChange, enfocado)
    }
}

/** Añaden « €» o « %» detrás de lo escrito, sin dejar poner ahí el cursor. */
internal val ConEuro = conSufijo(" €")
internal val ConPorCiento = conSufijo("\u00A0%")

private fun conSufijo(sufijo: String) = VisualTransformation { texto ->
    if (texto.isEmpty()) {
        TransformedText(texto, OffsetMapping.Identity)
    } else {
        TransformedText(
            AnnotatedString(texto.text + sufijo),
            object : OffsetMapping {
                override fun originalToTransformed(offset: Int) = offset
                override fun transformedToOriginal(offset: Int) = offset.coerceAtMost(texto.length)
            },
        )
    }
}

/** Una fecha con su etiqueta encima; al tocarla se abre el calendario. */
@Composable
internal fun CampoDia(etiqueta: String, valor: String, onClick: () -> Unit) {
    val t = Stm.tokens
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(etiqueta, Modifier.clearAndSetSemantics {}, style = StmType.detalleFuerte, color = t.texto)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(StmShapes.interior).background(t.superficie).border(1.dp, t.bordeControl, StmShapes.interior)
                .tap(onClick = onClick).semantics(mergeDescendants = true) { contentDescription = "$etiqueta, $valor" }.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            StmIcon(Iconos.calendarDays, t.texto, size = 20.dp)
            Text(valor, Modifier.weight(1f).clearAndSetSemantics {}, style = StmType.cuerpo, color = t.texto)
        }
    }
}
