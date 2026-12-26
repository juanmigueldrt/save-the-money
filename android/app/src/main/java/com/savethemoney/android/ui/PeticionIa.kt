package com.savethemoney.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.savethemoney.android.data.AiProposal
import com.savethemoney.android.data.CsvImportRow
import com.savethemoney.android.data.FalloIa
import com.savethemoney.android.data.ImportPayment
import com.savethemoney.android.data.ImportPaymentKind
import com.savethemoney.android.data.ProposalGroup
import com.savethemoney.android.data.Recurrence
import com.savethemoney.android.data.RecurringSeries
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch

/** Cómo va lo último que se ha pedido. Ninguno bloquea: la lista y «Importar» siguen ahí. */
sealed interface EstadoIa {
    data object Nada : EstadoIa

    /** Esperando la respuesta: [tanda] de [tandas] (más de una si el archivo es largo). */
    data class Pensando(val filas: Int, val tanda: Int = 0, val tandas: Int = 1) : EstadoIa

    data class Fallo(val fallo: FalloIa) : EstadoIa

    /** Ha entendido la petición, pero ninguna fila encaja. */
    data object NoEncaja : EstadoIa

    /** No ha entendido qué filas se buscan. */
    data object NoEntendida : EstadoIa

    /** Hay propuesta, pero algunas filas no se han podido mirar: [sinMirar], por [fallo]. */
    data class Parcial(val sinMirar: List<Int>, val fallo: FalloIa?) : EstadoIa
}

/**
 * Un pago de la propuesta con lo que ha decidido la persona. [tuyo]: lo ha cambiado o marcado ella, y una petición nueva
 * no lo toca. [dudoso]: va en «No lo tengo claro» hasta que la persona dice qué es.
 */
data class PagoPropuesto(
    val grupo: ProposalGroup,
    val tipo: ImportPaymentKind = grupo.kind,
    val frecuencia: Recurrence? = grupo.recurrence,
    val marcado: Boolean = grupo.doubt == null && !grupo.existing,
    val tuyo: Boolean = false,
    val dudoso: Boolean = grupo.doubt != null,
) {
    val id get() = grupo.id
    val lineas get() = grupo.lines

    /** Crea un pago al importar (si no, solo pone la categoría de impuestos o nada). */
    val creaPago get() = marcado && !grupo.existing && frecuencia != null

    /** Un impuesto de una vez: solo lleva la categoría. */
    val impuestoSuelto get() = marcado && !grupo.existing && tipo == ImportPaymentKind.Tax && frecuencia == null

    /** La frecuencia es una suposición de la app con una sola fila y la persona aún no la ha dicho. */
    val preguntaFrecuencia get() = grupo.recurrenceGuessed && !tuyo

    fun conTipo(nuevo: ImportPaymentKind) = copy(
        tipo = nuevo,
        // Solo un impuesto puede ser de una vez.
        frecuencia = frecuencia ?: if (nuevo == ImportPaymentKind.Tax) null else Recurrence.Monthly,
        tuyo = true,
    )

    fun conFrecuencia(nueva: Recurrence?) = copy(frecuencia = if (nueva == null && tipo != ImportPaymentKind.Tax) Recurrence.Monthly else nueva, tuyo = true)
}

/** La propuesta entera: los pagos, por orden de su primera fila. */
data class Propuesta(val pagos: List<PagoPropuesto>) {
    val creados get() = pagos.filter { it.creaPago }
    val filasDePagos get() = creados.sumOf { it.lineas.size }
    val impuestosSueltos get() = pagos.count { it.impuestoSuelto }
    val lineas: Set<Int> get() = pagos.flatMap { it.lineas }.toSet()

    /**
     * Lo que crea cada fila al importar, para [com.savethemoney.android.data.ImportMarks.plan] y `drafts`: el pago va en
     * la última fila de cada uno; las demás filas de un impuesto llevan solo su categoría.
     */
    fun pagosAlImportar(): Map<Int, ImportPayment> {
        val r = mutableMapOf<Int, ImportPayment>()
        for (p in pagos) {
            if (!p.marcado || p.grupo.existing) continue
            if (p.tipo == ImportPaymentKind.Tax) p.lineas.forEach { r[it] = ImportPayment(ImportPaymentKind.Tax, null) }
            r[p.lineas.last()] = ImportPayment(p.tipo, p.frecuencia)
        }
        return r
    }

    fun cambia(id: String, cambio: (PagoPropuesto) -> PagoPropuesto) = copy(pagos = pagos.map { if (it.id == id) cambio(it) else it })
}

/**
 * Lo que se ha pedido a la IA en esta importación y lo que ha propuesto, con los cambios de la persona. Vive en
 * [ImportacionCsv]: girar el móvil no borra lo escrito, la propuesta ni la petición en marcha. Nada se guarda hasta
 * «Importar».
 */
class PeticionIa {
    var texto by mutableStateOf("")
    var estado by mutableStateOf<EstadoIa>(EstadoIa.Nada)
        private set
    var propuesta by mutableStateOf<Propuesta?>(null)
        private set

    /** «Pedir otra cosa»: vuelve la caja para escribir encima de la propuesta. */
    var pidiendoOtra by mutableStateOf(false)

    /** La propuesta que se acaba de deshacer, para «Recuperar». */
    var deshecha by mutableStateOf<Propuesta?>(null)
        private set

    /** El pago que se acaba de quitar y la propuesta de antes, para «Deshacer». */
    var quitado by mutableStateOf<Pair<String, Propuesta>?>(null)
        private set

    private var trabajo: Job? = null

    val pensando get() = estado is EstadoIa.Pensando

    /**
     * Pide [texto] sobre las [filas] válidas. Corre fuera de la pantalla, como una escritura: si se gira el móvil, la
     * respuesta llega igual. [cancela] la corta de verdad. Las filas de [aMano] (marcadas antes de pedirlo) y las de los
     * pagos [PagoPropuesto.tuyo] no entran en la propuesta nueva.
     */
    suspend fun pide(ia: IaModel, filas: List<CsvImportRow>, moneda: String, existentes: List<RecurringSeries>, aMano: Set<Int>) {
        if (pensando || texto.isBlank()) return
        val peticion = texto
        val validas = filas.filter { it.draft != null }
        if (validas.isEmpty()) return
        val antes = estado
        estado = EstadoIa.Pensando(validas.size)
        val pantalla = currentCoroutineContext().minusKey(Job)
        val job = CoroutineScope(pantalla + SupervisorJob()).launch {
            try {
                val pedido = ia.pide(peticion, validas, moneda) { tanda, tandas ->
                    estado = EstadoIa.Pensando(validas.size, tanda, tandas)
                }
                val respuesta = pedido.respuesta
                if (respuesta == null) {
                    estado = EstadoIa.Fallo(pedido.fallo ?: FalloIa.SinConexion)
                    return@launch
                }
                val tuyos = propuesta?.pagos.orEmpty().filter { it.tuyo }
                val fuera = aMano + tuyos.flatMap { it.lineas }
                val grupos = AiProposal.build(validas, respuesta.picks, existentes, fuera)
                when {
                    // Lo que no se ha podido mirar podría encajar: no se dice que no encaja nada.
                    grupos.isEmpty() && pedido.sinMirar.isNotEmpty() -> estado = EstadoIa.Fallo(pedido.fallo ?: FalloIa.SinConexion)
                    grupos.isEmpty() && !respuesta.understood -> estado = EstadoIa.NoEntendida
                    grupos.isEmpty() -> estado = EstadoIa.NoEncaja
                    else -> {
                        propuesta = Propuesta(tuyos + grupos.map { PagoPropuesto(it) })
                        estado = if (pedido.sinMirar.isEmpty()) EstadoIa.Nada else EstadoIa.Parcial(pedido.sinMirar, pedido.fallo)
                        pidiendoOtra = false
                        deshecha = null
                        quitado = null
                    }
                }
            } catch (e: CancellationException) {
                // Cancelada: todo sigue como antes de pedirlo, también lo escrito.
                estado = antes.takeIf { it !is EstadoIa.Pensando } ?: EstadoIa.Nada
                throw e
            }
        }
        trabajo = job
        job.join()
    }

    /** Corta la petición en marcha. Lo escrito y la propuesta de antes se quedan. */
    fun cancela() {
        trabajo?.cancel()
        trabajo = null
    }

    /** Las filas vuelven a como estaban antes de pedirlo; «Recuperar» la trae otra vez. */
    fun deshazTodo() {
        deshecha = propuesta
        propuesta = null
        quitado = null
        estado = EstadoIa.Nada
    }

    fun recupera() {
        propuesta = deshecha ?: return
        deshecha = null
    }

    fun cambia(id: String, cambio: (PagoPropuesto) -> PagoPropuesto) {
        propuesta = propuesta?.cambia(id, cambio)
    }

    /** Quita un pago: sus filas se importan como movimientos normales. «Deshacer» lo vuelve a poner. */
    fun quita(id: String) {
        val p = propuesta ?: return
        val nombre = p.pagos.firstOrNull { it.id == id }?.grupo?.name ?: return
        quitado = nombre to p
        propuesta = p.copy(pagos = p.pagos.filter { it.id != id }).takeIf { it.pagos.isNotEmpty() }
    }

    fun deshazQuitar() {
        propuesta = quitado?.second ?: return
        quitado = null
    }

    fun olvidaAvisos() {
        deshecha = null
        quitado = null
    }

    /** Con otras filas (otro archivo, separador o cuenta), lo pedido ya no vale. Lo escrito se queda. */
    fun otrasFilas() {
        cancela()
        estado = EstadoIa.Nada
        propuesta = null
        pidiendoOtra = false
        deshecha = null
        quitado = null
    }
}
