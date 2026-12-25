package com.savethemoney.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.CircleCadence
import com.savethemoney.android.data.CircleProgress
import com.savethemoney.android.ui.Cifras
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.movimiento.Entrada
import com.savethemoney.android.ui.movimiento.Medida
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.recuerdaMedida
import com.savethemoney.android.ui.movimiento.seVe
import com.savethemoney.android.ui.movimiento.sitioDelDinero
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType

// Piezas de metas y juntas que comparten sus pantallas y las tarjetas del panel.

/**
 * Progreso en bloques; el último lleno puede ir a medias. No se lee: al lado va siempre la cifra. Con [entrada] se llenan de
 * abajo arriba, uno detrás de otro: tiene que ser [recuerdaEntradaDeBloques].
 */
@Composable
fun Bloques(
    fraction: Float,
    modifier: Modifier = Modifier,
    cuantos: Int = 10,
    alto: Dp = 32.dp,
    entrada: Entrada? = null,
    medida: Medida = recuerdaMedida(fraction, spec = Movimiento.normal()),
) {
    val t = Stm.tokens
    Row(modifier.fillMaxWidth().seVe(entrada).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(cuantos) { i ->
            val lleno = remember(medida, entrada, cuantos) { derivedStateOf { (medida.valor * cuantos - i).coerceIn(0f, 1f) * (entrada?.crece(i) ?: 1f) } }
            // Un resto minúsculo no se vería: el bloque queda vacío.
            val hay by remember(lleno) { derivedStateOf { lleno.value > 0.05f } }
            Box(
                Modifier.weight(1f).height(alto).clip(StmShapes.grafico).background(t.relleno).drawBehind {
                    if (!hay) return@drawBehind
                    val tinta = medida.tinta * (entrada?.tinta ?: 1f)
                    val arriba = size.height * (1f - lleno.value)
                    val linea = 1.dp.toPx()
                    drawRect(t.lima, Offset(0f, arriba), Size(size.width, size.height - arriba), tinta)
                    drawRect(t.texto, Offset(linea / 2, arriba + linea / 2), Size(size.width - linea, size.height - arriba - linea), tinta, Stroke(linea))
                }.border(1.dp, if (hay) t.texto else t.bordeControl, StmShapes.grafico),
            )
        }
    }
}

/** La entrada de los bloques de una meta. */
@Composable
fun recuerdaEntradaDeBloques(clave: String, cuantos: Int = 10): Entrada = recuerdaEntrada(clave, cuantos, Movimiento.NORMAL_MS, Movimiento.curvaNormal)

/** Los turnos de una junta que caben, en su orden: el que está en curso siempre entre ellos. */
internal fun turnosQueCaben(total: Int, enCurso: Int, caben: Int): IntRange {
    if (total <= caben) return 1..total
    val primero = (enCurso - caben / 2).coerceIn(1, total - caben + 1)
    return primero until primero + caben
}

/**
 * Los turnos de cobro según el orden que apuntó la persona. Los pasados, en gris: no se dice si cobraron, porque la app no lo
 * sabe. El de ahora, macizo; el propio, con aro grueso y «Tú».
 */
@Composable
fun FilaTurnos(junta: CircleProgress, turnos: IntRange, modifier: Modifier = Modifier, lado: Dp = 36.dp, rotulos: Boolean = true, nombres: Boolean = false) {
    val t = Stm.tokens
    // El círculo crece con la letra, hasta donde deja sitio a los demás.
    val medida = lado * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    Row(modifier.fillMaxWidth()) {
        turnos.forEach { n ->
            val mio = n == junta.myTurn
            val ahora = n == junta.currentTurn && !junta.isFinished
            val quien = if (mio) stringResource(R.string.juntas_tu) else junta.circle.turns.orEmpty()[n - 1].trim()
            val cuando = cuandoToca(junta, n)
            val lee = stringResource(if (ahora) R.string.juntas_turno_leido_ahora else R.string.juntas_turno_leido, n, quien, cuando)
            Column(
                Modifier.weight(1f).clearAndSetSemantics { contentDescription = lee },
                verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val (fondo, color) = when {
                    ahora -> t.contraste to t.sobreContraste
                    n < junta.currentTurn || junta.isFinished -> t.relleno to t.texto2
                    else -> t.superficie to t.texto
                }
                val aro = when {
                    ahora || n < junta.currentTurn || junta.isFinished -> Modifier
                    mio -> Modifier.border(2.5.dp, t.texto, StmShapes.completo)
                    else -> Modifier.border(1.dp, t.bordeControl, StmShapes.completo)
                }
                Box(Modifier.sitioDelDinero(Cifras.turno(junta.circle.id, n)).size(medida).clip(StmShapes.completo).background(fondo).then(aro), contentAlignment = Alignment.Center) {
                    // En los círculos pequeños «Tú» no cabe: es un punto.
                    if (mio && lado < 30.dp) {
                        Box(Modifier.size(8.dp).clip(StmShapes.completo).background(color))
                    } else {
                        Text(if (mio) quien else "$n", style = if (lado < 30.dp) StmType.micro else StmType.detalleFuerte, color = color, maxLines = 1)
                    }
                }
                if (rotulos) {
                    val fuerte = ahora || mio
                    Text(
                        if (nombres) quien else cuando, Modifier.fillMaxWidth(), style = if (fuerte) StmType.detalleFuerte else StmType.detalle,
                        color = if (fuerte) t.texto else t.texto2, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** «Ene» si cambia cada mes; si no, «5 ene». */
private fun cuandoToca(junta: CircleProgress, n: Int): String {
    val dia = junta.turnDay(n)
    return if (junta.circle.cadence == CircleCadence.Month) Fechas.mesTitulo(dia).take(3) else Fechas.corto(dia)
}

/** Todos los turnos, en filas de los que caben. */
@Composable
fun TodosLosTurnos(junta: CircleProgress, porFila: Int) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val total = junta.circle.turns.orEmpty().size
    (1..total).chunked(porFila).forEach { fila ->
        Row(Modifier.fillMaxWidth()) {
            FilaTurnos(junta, fila.first()..fila.last(), Modifier.weight(fila.size.toFloat()), lado = 40.dp, nombres = true)
            // La última fila, alineada con las de arriba.
            if (fila.size < porFila && total > porFila) Spacer(Modifier.weight((porFila - fila.size).toFloat()))
        }
    }
}
