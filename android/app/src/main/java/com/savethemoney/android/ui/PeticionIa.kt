package com.savethemoney.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.savethemoney.android.data.AiAnswer
import com.savethemoney.android.data.AiProposal
import com.savethemoney.android.data.AiResponse
import com.savethemoney.android.data.CsvImportRow
import com.savethemoney.android.data.CsvRowReview
import com.savethemoney.android.data.FalloIa
import com.savethemoney.android.data.ImportMark
import com.savethemoney.android.data.ImportMarks
import com.savethemoney.android.data.ImportPayment
import com.savethemoney.android.data.ImportPaymentKind
import com.savethemoney.android.data.ProposalGroup
import com.savethemoney.android.data.Recurrence
import com.savethemoney.android.data.RecurringSeries
import com.savethemoney.android.data.SeriesPlan
import com.savethemoney.android.data.Via
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    /** La categoría puesta en su hoja y la que tenía cada fila antes, para devolverla al quitarlo o deshacer. */
    val categoria: CategoriaPuesta? = null,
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

    /**
     * Pone la categoría [id] a sus filas en [revision]. Devuelve el pago, que recuerda lo que había antes del primer
     * cambio, y la revisión nueva.
     */
    fun conCategoria(id: String?, revision: CsvRowReview): Pair<PagoPropuesto, CsvRowReview> {
        val antes = categoria?.let { it.antes to it.sinElegir }
            ?: (revision.categories.filterKeys { it in lineas } to lineas.filter { it !in revision.categories }.toSet())
        val pago = copy(categoria = CategoriaPuesta(id, antes.first, antes.second), tuyo = true)
        return pago to revision.copy(categories = revision.categories + lineas.associateWith { id })
    }

    /** Sus filas vuelven a la categoría de antes de su hoja, salvo las que se hayan cambiado después a mano. */
    fun devuelveCategoria(revision: CsvRowReview): CsvRowReview {
        val c = categoria ?: return revision
        var cats = revision.categories
        for (l in lineas) {
            if (l !in cats || cats[l] != c.id) continue
            cats = if (l in c.sinElegir) cats - l else cats + (l to c.antes[l])
        }
        return revision.copy(categories = cats)
    }

    /** Vuelve a poner la categoría de su hoja en las filas que siguen como antes de ella. */
    fun reponeCategoria(revision: CsvRowReview): CsvRowReview {
        val c = categoria ?: return revision
        var cats = revision.categories
        for (l in lineas) {
            val comoAntes = if (l in c.sinElegir) l !in cats else l in cats && cats[l] == c.antes[l]
            if (comoAntes) cats = cats + (l to c.id)
        }
        return revision.copy(categories = cats)
    }

    /**
     * Sin las filas de [fuera] (marcadas o quitadas a mano); nulo si no le queda ninguna. Lo que se ve es lo que se crea:
     * el nombre y el importe pasan a ser los de la última fila que queda, y la frecuencia se vuelve a calcular con sus
     * fechas (si la persona no la ha dicho). Si ya no se sostiene, se pregunta. [filas]: las del archivo, por línea.
     */
    fun sin(fuera: Set<Int>, filas: Map<Int, CsvImportRow>): PagoPropuesto? {
        if (lineas.none { it in fuera }) return this
        val quedan = lineas.filter { it !in fuera }
        val ultima = filas[quedan.lastOrNull() ?: return null]?.draft ?: return null
        val dias = quedan.mapNotNull { filas[it]?.draft?.bookedOn }.distinct()
        val detectada = if (dias.size > 1) AiProposal.recurrence(dias) else null
        val g = grupo.copy(
            lines = quedan,
            name = ImportMarks.seriesName(ultima.description),
            amountMinor = -ultima.amountMinor,
            recurrenceGuessed = detectada == null,
            reason = grupo.reason.copy(dayOfMonth = dias.map { it.dayOfMonth }.distinct().singleOrNull()?.takeIf { dias.size > 1 }),
        )
        val nueva = when {
            tuyo -> frecuencia
            detectada != null -> detectada
            // Un impuesto de una sola fila es de una vez; lo demás sigue como estaba y se pregunta.
            tipo == ImportPaymentKind.Tax && dias.size == 1 -> null
            else -> frecuencia ?: Recurrence.Monthly
        }
        return copy(grupo = g, frecuencia = nueva)
    }
}

/** [id]: la categoría puesta en la hoja de un pago. [antes]: la elegida a mano antes en cada fila; [sinElegir]: las que no tenían. */
data class CategoriaPuesta(val id: String?, val antes: Map<Int, String?>, val sinElegir: Set<Int>)

/** La propuesta entera: los pagos, por orden de su primera fila. */
data class Propuesta(val pagos: List<PagoPropuesto>) {
    companion object {
        /**
         * Los pagos de la persona ([tuyos]) y los nuevos de la IA, sin ids repetidos: su hoja, «Quitar», «Deshacer» y cada
         * cambio buscan el pago por su id. Un pago nuevo puede traer el id de uno de la persona (el mismo recibo, con otras
         * filas, tras «Pedir otra cosa»); entonces lleva también su primera fila, que no es de ningún otro pago.
         */
        fun con(tuyos: List<PagoPropuesto>, grupos: List<ProposalGroup>): Propuesta {
            val usados = tuyos.mapTo(mutableSetOf()) { it.id }
            return Propuesta(
                tuyos + grupos.map { g ->
                    var id = g.id
                    var n = 1
                    while (id in usados) id = "${g.id} #${g.lines.first()}" + if (n++ > 1) "·$n" else ""
                    usados += id
                    PagoPropuesto(if (id == g.id) g else g.copy(id = id))
                },
            )
        }
    }

    val creados get() = pagos.filter { it.creaPago }
    val filasDePagos get() = creados.sumOf { it.lineas.size }
    val impuestosSueltos get() = pagos.count { it.impuestoSuelto }
    val lineas: Set<Int> get() = pagos.flatMap { it.lineas }.toSet()

    /**
     * Lo que crea cada fila al importar, para [com.savethemoney.android.data.ImportMarks.plan] y `drafts`: el pago va en
     * la última fila de cada uno; las demás filas de un impuesto llevan solo su categoría.
     */
    fun pagosAlImportar(filas: List<CsvImportRow>? = null, marcas: Map<Int, ImportMark> = emptyMap()): Map<Int, ImportPayment> =
        alImportar(filas, marcas).pagos

    /**
     * Lo que crea cada fila al importar [filas] (las que entran, ya revisadas) con [marcas]: el pago va en la última fila
     * del pago que se importa como gasto y no es una compra con tarjeta. [AlImportar.sinFila]: los pagos que crearían uno
     * y no tienen ninguna, para decirlo. Sin [filas], todas valen.
     */
    fun alImportar(filas: List<CsvImportRow>?, marcas: Map<Int, ImportMark>): AlImportar {
        val vale = filas?.filter { (it.draft?.amountMinor ?: 0) < 0 }?.map { it.line }?.toSet()
        val r = mutableMapOf<Int, ImportPayment>()
        val sinFila = mutableListOf<PagoPropuesto>()
        for (p in pagos) {
            if (!p.marcado || p.grupo.existing) continue
            val usables = p.lineas.filter { (vale == null || it in vale) && marcas[it] != ImportMark.Card }
            if (p.tipo == ImportPaymentKind.Tax) usables.forEach { r[it] = ImportPayment(ImportPaymentKind.Tax, null) }
            val ultima = usables.lastOrNull()
            if (ultima == null) {
                if (p.creaPago) sinFila += p
                continue
            }
            r[ultima] = ImportPayment(p.tipo, p.frecuencia)
        }
        return AlImportar(r, sinFila)
    }

    fun cambia(id: String, cambio: (PagoPropuesto) -> PagoPropuesto) = copy(pagos = pagos.map { if (it.id == id) cambio(it) else it })

    /**
     * Red de seguridad al importar: los nombres de los pagos marcados que no se han creado ni salen en [plan] como
     * omitidos (sin ninguna fila que lo lleve, o con un concepto del que no sale nombre). Ninguno se pierde sin decirlo.
     */
    fun sinCrear(al: AlImportar, filas: List<CsvImportRow>, plan: SeriesPlan): List<String> {
        val creados = plan.created.map { ImportMarks.key(it.name) }.toSet()
        val omitidas = plan.skipped.map { it.line }.toSet()
        val porLinea = filas.associateBy { it.line }
        val perdidos = creados(al).mapNotNull { (p, linea) ->
            val k = porLinea[linea]?.draft?.let { ImportMarks.key(it.description) }.orEmpty()
            if (linea in omitidas || (k.isNotEmpty() && k in creados)) null else p.grupo.name
        }
        return al.sinFila.map { it.grupo.name } + perdidos
    }

    /** Cada pago que crea uno al importar, con la fila que lo lleva. */
    private fun creados(al: AlImportar) = pagos.filter { it.creaPago }.mapNotNull { p ->
        p.lineas.lastOrNull { al.pagos[it]?.recurrence != null }?.let { p to it }
    }
}

/** Un pago quitado de la propuesta y su [sitio] en ella. */
data class Quitado(val pago: PagoPropuesto, val sitio: Int) {
    val nombre get() = pago.grupo.name
}

/** Ver [Propuesta.alImportar]. */
data class AlImportar(val pagos: Map<Int, ImportPayment>, val sinFila: List<PagoPropuesto>)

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

    /**
     * Las filas de los pagos que la persona ha quitado de la propuesta: «Reintentar» (o parar el reintento) no los vuelve a
     * proponer con lo ya mirado, y sus filas se importan como movimientos normales. «Deshacer» las saca de aquí; «Deshacer
     * todo», otro texto u otras filas empiezan de cero.
     */
    @Volatile
    private var quitadas: Set<Int> = emptySet()

    /** El pago que se acaba de quitar, para «Deshacer». */
    var quitado by mutableStateOf<Quitado?>(null)
        private set

    // Se asigna en un hilo y se lee en otro: «Cancelar» llega desde la pantalla. Tras cortarla se queda aquí hasta que
    // se suelta: la siguiente la espera, para que nunca haya dos en marcha.
    @Volatile
    private var trabajo: Job? = null

    /** Se completa cuando se han soltado todas las peticiones hasta la última: la siguiente lo espera antes de salir. */
    @Volatile
    private var soltadas: Job? = null

    /** La petición en marcha y lo que ya ha mirado, para enseñarlo si se para a mitad. */
    private var enMarcha: EnMarcha? = null

    private class EnMarcha(
        val peticion: String,
        val validas: List<CsvImportRow>,
        val existentes: List<RecurringSeries>,
        val aMano: () -> Set<Int>,
        val previa: AiAnswer?,
        val yaMiradas: Set<Int>,
    ) {
        val respuestas = mutableListOf<AiAnswer>()
        val miradas = mutableSetOf<Int>()
    }

    /** El texto de la última petición: «Reintentar» lo usa, aunque el campo esté vacío o cambiado. */
    var pedida by mutableStateOf<String?>(null)
        private set

    val pensando get() = estado is EstadoIa.Pensando

    /**
     * «Usar mi clave» tras un límite, sin acceso o con la IA apagada: vale solo para esta importación. Para dejarla fija
     * está «Qué clave se usa» en Ajustes › IA.
     */
    var conMiClave by mutableStateOf(false)

    /** Por dónde va lo que se pide en esta importación. */
    fun via(ia: IaModel): Via = if (conMiClave && ia.guardada) Via.Propia else ia.via

    /**
     * Lo ya mirado de la última petición que se quedó a medias: con qué texto, sobre qué filas, la respuesta y las que
     * faltan. «Reintentar» y «Usar mi clave» tras el corte, con el mismo texto y las mismas filas, mandan solo esas y lo
     * juntan; así lo ya mirado no se paga otra vez. «Enviar» y «Pedir otra cosa» lo mandan todo.
     */
    private var mirado: Mirado? = null

    /** [sinPropuesta]: se paró sin ningún pago en lo mirado; «Enviar» con el mismo texto y las mismas filas también lo aprovecha. */
    private class Mirado(val peticion: String, val filas: Set<Int>, val respuesta: AiAnswer, val sinMirar: Set<Int>, val sinPropuesta: Boolean = false)

    /**
     * Pide [texto] sobre las [filas] válidas. Corre fuera de la pantalla, como una escritura: si se gira el móvil, la
     * respuesta llega igual. [cancela] la corta de verdad. Las filas de [aMano] (marcadas antes de pedirlo) y las de los
     * pagos [PagoPropuesto.tuyo] no entran en la propuesta nueva. [aMano] se mira al llegar la respuesta: lo marcado o
     * quitado mientras pensaba tampoco entra.
     *
     * Con [loQueFalta] («Reintentar» o «Usar mi clave» tras una respuesta a medias), con las mismas filas
     * solo salen las que quedaron sin mirar, y su respuesta se junta con la de antes. Sin él («Enviar», «Pedir otra
     * cosa») u otras filas, sale todo, salvo si se paró sin ningún pago en lo mirado: con el mismo texto y las mismas filas
     * también salen solo las que faltaban. Con [loQueFalta] se pide con el texto de [pedida], no con el del campo. Nunca hay
     * dos en marcha: si la de antes, cortada, aún no se ha soltado, esta espera, y espera aunque también la corten.
     */
    suspend fun pide(
        ia: IaModel,
        filas: List<CsvImportRow>,
        moneda: String,
        existentes: List<RecurringSeries>,
        via: Via = this.via(ia),
        loQueFalta: Boolean = false,
        aMano: () -> Set<Int>,
    ) {
        val pantalla = currentCoroutineContext().minusKey(Job)
        // Con el mismo cerrojo que [corta]: un «Parar» desde otro hilo no cae entre «Pensando» y guardar el trabajo.
        val (job, mia) = synchronized(this) {
            if (pensando) return
            val validas = filas.filter { it.draft != null }
            if (validas.isEmpty()) return
            val lineas = validas.map { it.line }.toSet()
            val aMedias = mirado?.takeIf { it.filas == lineas && (loQueFalta || (it.sinPropuesta && it.peticion == texto)) }
            // «Reintentar» repite lo que se pidió, no lo que haya ahora en el campo.
            val peticion = (if (loQueFalta) aMedias?.peticion ?: pedida else null) ?: texto
            if (peticion.isBlank()) return
            val salen = aMedias?.let { m -> validas.filter { it.line in m.sinMirar } }?.takeIf { it.isNotEmpty() } ?: validas
            val previa = aMedias?.respuesta?.takeIf { salen !== validas }
            // Sin nada que continuar, lo quitado antes ya no cuenta: la propuesta se hace de nuevo.
            if (previa == null) quitadas = emptySet()
            val antes = estado
            val mia = ++vuelta
            // Atada a la cuenta de ahora: si mientras espera entra otra o se cierra sesión, no sale con la suya.
            val turno = ia.turno()
            val marcha = EnMarcha(peticion, validas, existentes, aMano, previa, aMedias?.takeIf { previa != null }?.let { lineas - it.sinMirar }.orEmpty())
            val anteriores = soltadas
            // Arranca después de guardarse en [trabajo]: si no, la petición puede salir antes y «Cancelar» no la corta.
            val job = CoroutineScope(pantalla + SupervisorJob()).launch(start = CoroutineStart.LAZY) {
                try {
                    // Espera a que se suelten todas las de antes. Se puede cortar mientras espera: la siguiente no la espera a
                    // ella sola, sino a [soltadas], que no se completa hasta que se suelten esta y todas las anteriores.
                    anteriores?.join()
                    ensureActive()
                    val pedido = ia.pide(
                        peticion, salen, moneda, via, turno,
                        mirada = { respuesta, miradas ->
                            synchronized(marcha) {
                                if (mia == vuelta) {
                                    marcha.respuestas += respuesta
                                    marcha.miradas += miradas
                                }
                            }
                        },
                    ) { tanda, tandas ->
                        if (mia == vuelta) estado = EstadoIa.Pensando(salen.size, tanda, tandas)
                    }
                    // Cancelada, deshecha o ya hay otra más nueva: lo que llega tarde no pisa nada.
                    if (mia != vuelta) return@launch
                    enMarcha = null
                    val respuesta = listOfNotNull(previa, pedido.respuesta).takeIf { it.isNotEmpty() }?.let(AiResponse::merge)
                    mirado = if (respuesta != null && pedido.sinMirar.isNotEmpty()) Mirado(peticion, lineas, respuesta, pedido.sinMirar.toSet()) else null
                    if (respuesta == null) {
                        estado = EstadoIa.Fallo(pedido.fallo ?: FalloIa.SinConexion)
                        return@launch
                    }
                    val tuyos = propuesta?.pagos.orEmpty().filter { it.tuyo }
                    val fuera = aMano() + tuyos.flatMap { it.lineas } + quitadas
                    val grupos = AiProposal.build(validas, respuesta.picks, existentes, fuera)
                    when {
                        // Lo que no se ha podido mirar podría encajar: no se dice que no encaja nada.
                        grupos.isEmpty() && pedido.sinMirar.isNotEmpty() -> estado = EstadoIa.Fallo(pedido.fallo ?: FalloIa.SinConexion)
                        grupos.isEmpty() && !respuesta.understood -> estado = EstadoIa.NoEntendida
                        grupos.isEmpty() -> estado = EstadoIa.NoEncaja
                        else -> {
                            propuesta = Propuesta.con(tuyos, grupos)
                            estado = if (pedido.sinMirar.isEmpty()) EstadoIa.Nada else EstadoIa.Parcial(pedido.sinMirar, pedido.fallo)
                            pidiendoOtra = false
                            deshecha = null
                            quitado = null
                        }
                    }
                } catch (e: CancellationException) {
                    // Cancelada: todo sigue como antes de pedirlo, también lo escrito. Si ya hay otra, no se toca.
                    if (mia == vuelta && pensando) {
                        estado = estadoAntes
                        // Cortada desde [IaModel] (otra cuenta, sin clave): lo mirado no vale para nadie.
                        enMarcha = null
                    }
                    throw e
                }
            }
            // Se completa cuando se han soltado esta y todas las de antes, aunque esta se corte antes de empezar.
            val fin = Job()
            job.invokeOnCompletion { anteriores?.invokeOnCompletion { fin.complete() } ?: fin.complete() }
            soltadas = fin
            trabajo = job
            // Quitar la clave o cambiar de cuenta la corta también mientras espera.
            ia.ata(job, via)
            enMarcha = marcha
            pedida = peticion
            estadoAntes = antes.takeIf { it !is EstadoIa.Pensando } ?: EstadoIa.Nada
            // Lo último: hasta aquí no se ve «Pensando» y [cancela] no la ve.
            estado = EstadoIa.Pensando(salen.size)
            job to mia
        }
        job.start()
        job.join()
        // Cancelada antes de empezar: el bloque no ha corrido y nadie ha devuelto el estado de antes.
        if (job.isCancelled && pensando && mia == vuelta) estado = estadoAntes
    }

    /** Dice por qué no se ha podido pedir, sin llamar a nadie (no se sabe si puede usar la IA, o ya no tiene acceso). */
    fun falla(fallo: FalloIa) {
        if (!pensando) estado = EstadoIa.Fallo(fallo)
    }

    /**
     * Cambia con cada petición y con cada «Cancelar»: lo que llega de una petición vieja (cancelada, o tapada por otra más
     * nueva) no cambia nada.
     */
    @Volatile
    private var vuelta = 0

    /** Lo que había antes de la petición en marcha, para volver a ello al cancelar. */
    private var estadoAntes: EstadoIa = EstadoIa.Nada

    /**
     * «Parar» o «Cancelar»: corta la petición en el acto y no sale ninguna tanda más. Si ya había tandas miradas, se
     * enseñan como propuesta a medias, con lo que falta y «Reintentar» (que manda solo eso); si no, todo sigue como antes
     * de pedirlo, también lo escrito. Lo que traiga la vieja ya no cambia nada, y la siguiente espera a que se suelte.
     */
    fun cancela() {
        if (!corta()) return
        val m = enMarcha.also { enMarcha = null }
        val respuestas = m?.let { synchronized(it) { listOfNotNull(it.previa) + it.respuestas } }.orEmpty()
        if (m == null || respuestas.isEmpty()) {
            estado = estadoAntes
            return
        }
        val miradas = synchronized(m) { m.yaMiradas + m.miradas }
        val sinMirar = m.validas.map { it.line }.filter { it !in miradas }
        val respuesta = AiResponse.merge(respuestas)
        val tuyos = propuesta?.pagos.orEmpty().filter { it.tuyo }
        val grupos = AiProposal.build(m.validas, respuesta.picks, m.existentes, m.aMano() + tuyos.flatMap { it.lineas } + quitadas)
        // Lo mirado no trae ningún pago: no hay propuesta a medias que enseñar y se vuelve a como estaba. Lo mirado se guarda:
        // pedir lo mismo otra vez no lo manda ni lo paga de nuevo.
        if (grupos.isEmpty()) {
            if (sinMirar.isNotEmpty()) mirado = Mirado(m.peticion, m.validas.map { it.line }.toSet(), respuesta, sinMirar.toSet(), sinPropuesta = true)
            estado = estadoAntes
            return
        }
        mirado = Mirado(m.peticion, m.validas.map { it.line }.toSet(), respuesta, sinMirar.toSet()).takeIf { sinMirar.isNotEmpty() }
        propuesta = Propuesta.con(tuyos, grupos)
        // Se paró justo con todo mirado: es la propuesta entera.
        estado = if (sinMirar.isEmpty()) EstadoIa.Nada else EstadoIa.Parcial(sinMirar, null)
        pidiendoOtra = false
        deshecha = null
        quitado = null
    }

    /** Corta la petición en marcha; dice si la había. Lo que llegue de ella ya no cambia nada. */
    private fun corta(): Boolean = synchronized(this) {
        val pensaba = pensando
        // Antes de cancelar: la cortada se suelta en otro hilo y, si aún fuera la vigente, volvería al estado de antes.
        if (pensaba) vuelta++
        trabajo?.cancel()
        pensaba
    }

    /**
     * Las filas vuelven a como estaban antes de pedirlo, también su categoría (la que se haya cambiado después a mano se
     * queda). «Recuperar» la trae otra vez. Devuelve la revisión nueva.
     */
    fun deshazTodo(revision: CsvRowReview): CsvRowReview {
        // Si la IA aún piensa, se corta y lo ya mirado se descarta: nada de lo que llegue después vuelve a ponerlo.
        if (corta()) enMarcha = null
        mirado = null
        quitadas = emptySet()
        val p = propuesta
        deshecha = p
        propuesta = null
        quitado = null
        estado = EstadoIa.Nada
        return p?.pagos.orEmpty().fold(revision) { r, pago -> pago.devuelveCategoria(r) }
    }

    /** Trae la propuesta deshecha sin las filas marcadas o quitadas a mano entre medias ([aMano]). */
    fun recupera(revision: CsvRowReview, aMano: Set<Int>, filas: List<CsvImportRow>): CsvRowReview {
        val p = deshecha ?: return revision
        deshecha = null
        val porLinea = filas.associateBy { it.line }
        val pagos = p.pagos.mapNotNull { it.sin(aMano, porLinea) }
        propuesta = Propuesta(pagos).takeIf { pagos.isNotEmpty() }
        return pagos.fold(revision) { r, pago -> pago.reponeCategoria(r) }
    }

    fun cambia(id: String, cambio: (PagoPropuesto) -> PagoPropuesto) {
        propuesta = propuesta?.cambia(id, cambio)
    }

    /**
     * Quita un pago: sus filas se importan como movimientos normales, con la categoría de antes de su hoja. «Deshacer» lo
     * vuelve a poner. Devuelve la revisión nueva.
     */
    fun quita(id: String, revision: CsvRowReview): CsvRowReview {
        val p = propuesta ?: return revision
        val i = p.pagos.indexOfFirst { it.id == id }
        if (i < 0) return revision
        val pago = p.pagos[i]
        quitado = Quitado(pago, i)
        quitadas = quitadas + pago.lineas
        propuesta = p.copy(pagos = p.pagos.filter { it.id != id }).takeIf { it.pagos.isNotEmpty() }
        return pago.devuelveCategoria(revision)
    }

    /** Vuelve a poner el pago quitado en su sitio, sin tocar lo cambiado en los demás, y sin las filas marcadas a mano. */
    fun deshazQuitar(revision: CsvRowReview, aMano: Set<Int>, filas: List<CsvImportRow>): CsvRowReview {
        val q = quitado ?: return revision
        quitado = null
        quitadas = quitadas - q.pago.lineas.toSet()
        val pago = q.pago.sin(aMano, filas.associateBy { it.line }) ?: return revision
        val pagos = propuesta?.pagos.orEmpty().filter { it.id != pago.id }.toMutableList()
        pagos.add(q.sitio.coerceAtMost(pagos.size), pago)
        propuesta = Propuesta(pagos)
        return pago.reponeCategoria(revision)
    }

    fun olvidaAvisos() {
        deshecha = null
        quitado = null
    }

    /** Con otras filas (otro archivo, separador o cuenta), lo pedido ya no vale. Lo escrito se queda. */
    fun otrasFilas() {
        cancela()
        mirado = null
        quitadas = emptySet()
        conMiClave = false
        estado = EstadoIa.Nada
        propuesta = null
        pidiendoOtra = false
        deshecha = null
        quitado = null
    }
}
