package com.savethemoney.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.CsvImportRow
import com.savethemoney.android.data.CsvMapping
import com.savethemoney.android.data.CsvRowReview
import com.savethemoney.android.data.CsvTable
import com.savethemoney.android.data.ImportMark
import com.savethemoney.android.data.ImportMarks
import com.savethemoney.android.data.ImportResult
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.RecurringSeries
import com.savethemoney.android.data.SkippedSeries
import com.savethemoney.android.data.registrarError
import kotlinx.coroutines.CancellationException

/** Lo que hay a medias al importar un archivo del banco. Lo guarda [FinanceModel.importacion]: girar el móvil no lo borra. */
class ImportacionCsv(cuenta: String?, tarjeta: String?) {
    var nombre by mutableStateOf<String?>(null)
    var tabla by mutableStateOf<CsvTable?>(null)

    /** Texto del archivo, para volver a leerlo si se cambia el separador. */
    var textoCsv by mutableStateOf<String?>(null)
    var mapeo by mutableStateOf<CsvMapping?>(null)

    /** Las columnas salen de un formato de banco ya usado. */
    var formatoGuardado by mutableStateOf(false)
    var aviso by mutableStateOf<String?>(null)

    /** Revisión fila a fila (por número de línea): no importar, categoría elegida a mano, excluir. */
    var revision by mutableStateOf(CsvRowReview())

    /** Marcas por número de línea del CSV: siguen valiendo si cambia la cuenta de destino. */
    var marcas by mutableStateOf(emptyMap<Int, ImportMark>())
        private set
    var revisando by mutableStateOf(false)

    /** Lo pedido a la IA y su propuesta. Nada se guarda hasta [importar]. */
    val ia = PeticionIa()

    /** La cuenta a la que van las filas y la tarjeta a la que van las compras marcadas. */
    var cuenta by mutableStateOf(cuenta)
        private set
    var tarjeta by mutableStateOf(tarjeta)
        private set

    /**
     * Ya se ha mandado alguna fila de este archivo, aunque no haya llegado la respuesta. Desde entonces cada fila se queda en
     * su cuenta: los repetidos se buscan por cuenta, así que en otra se apuntarían por segunda vez.
     */
    var empezada by mutableStateOf(false)
        private set
    var enCurso by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var hecho by mutableStateOf<Importado?>(null)
        private set

    /** Lo ya guardado de este archivo. Si falla un pago fijo después, el reintento lo suma en vez de decir que no entró nada. */
    private var guardado: ImportResult? = null

    /** Id de cada pago fijo que crea la importación, por su nombre: el mismo en cada reintento ([ImportMarks.pinned]). */
    private val idsSeries = mutableMapOf<String, String>()

    fun eligeCuenta(id: String) {
        if (!empezada) cuenta = id
    }

    fun eligeTarjeta(id: String) {
        if (!empezada) tarjeta = id
    }

    /** Las filas que salen hacia Anthropic: las que no se han quitado. */
    fun salen(filas: List<CsvImportRow>) = filas.filter { it.line !in revision.skipped }

    /** Las filas marcadas o quitadas a mano: la IA no las mete en ningún pago. */
    val aMano: Set<Int> get() = marcas.filterValues { it != ImportMark.None }.keys + revision.skipped

    /** «Deshacer todo», «Recuperar», quitar un pago y «Deshacer»: también la categoría de sus filas ([PeticionIa]). */
    fun deshazTodo() {
        revision = ia.deshazTodo(revision)
    }

    fun recupera(filas: List<CsvImportRow>) {
        revision = ia.recupera(revision, aMano, filas)
    }

    fun quitaPago(id: String) {
        revision = ia.quita(id, revision)
    }

    fun deshazQuitar(filas: List<CsvImportRow>) {
        revision = ia.deshazQuitar(revision, aMano, filas)
    }

    /** «Compra con tarjeta» cambia la fila de cuenta: con la importación empezada ya no se pone ni se quita. */
    fun marca(linea: Int, marca: ImportMark) {
        if (empezada && (marca == ImportMark.Card) != (marcas[linea] == ImportMark.Card)) return
        marcas = marcas + (linea to marca)
    }

    /** Con otro separador las filas son otras: lo decidido para las de antes no vale. */
    fun otrasFilas() {
        ia.otrasFilas()
        revision = CsvRowReview()
        marcas = emptyMap()
        guardado = null
        hecho = null
        revisando = false
        aviso = null
        error = null
    }

    fun quitar() {
        nombre = null
        textoCsv = null
        tabla = null
        mapeo = null
        formatoGuardado = false
        idsSeries.clear()
        empezada = false
        otrasFilas()
    }

    /**
     * Guarda las [filas] ya revisadas y los pagos fijos marcados. Termina aunque se gire el móvil o se salga de la pantalla;
     * [entran] se llama cuando los movimientos están guardados.
     */
    suspend fun importar(finance: FinanceModel, filas: List<CsvImportRow>, entran: () -> Unit = {}) {
        if (enCurso) return
        // Lo que estuviera pidiendo a la IA ya no llegaría a tiempo: se importa lo que se ve.
        ia.cancela()
        enCurso = true
        error = null
        escritura {
            try {
                apunta(finance, filas, entran)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e !is AppError) registrarError("ImportacionCsv.importar", e)
                error = (e as? AppError ?: AppError.Unknown("app")).message
                // Se ha salido de la pantalla: ya no hay dónde verlo.
                if (finance.importacion !== this@ImportacionCsv) finance.sinPantalla(e)
            } finally {
                enCurso = false
            }
        }
    }

    private suspend fun apunta(finance: FinanceModel, filas: List<CsvImportRow>, entran: () -> Unit) {
        val propuesta = ia.propuesta
        val al = propuesta?.alImportar(filas, marcas)
        val pagos = al?.pagos.orEmpty()
        val impuestos = categoriaImpuestos(finance)
        val borradores = ImportMarks.drafts(filas, marcas, tarjeta, pagos, impuestos)
        empezada = true
        val r = finance.importMovements(borradores)
        val antes = guardado?.inserted ?: 0
        val total = ImportResult(antes + r.inserted, (r.duplicates - antes).coerceAtLeast(0))
        guardado = total
        entran()
        val plan = ImportMarks.plan(filas, marcas, finance.planning.series, finance.planning.household.id, pagos, impuestos)
        if (plan.created.isNotEmpty()) finance.planning.save(ImportMarks.pinned(plan.created, idsSeries))
        val sinCrear = if (propuesta != null && al != null) propuesta.sinCrear(al, filas, plan) else emptyList()
        hecho = Importado(total, plan.created, plan.skipped, impuestos, conIa = propuesta != null, sinCrear = sinCrear)
    }

    /** La categoría de gasto «Impuestos» del hogar, si la tiene: la llevan las filas que son un impuesto. */
    private fun categoriaImpuestos(finance: FinanceModel): String? =
        finance.categories(CategoryKind.Expense).firstOrNull { CsvMapping.normalize(it.name) == "impuestos" }?.id
}

/**
 * Lo que ha entrado de un archivo, los pagos fijos creados con él y los que no se han creado porque su nombre ya estaba
 * cogido ([omitidos]): nunca se pierde uno sin decirlo.
 */
class Importado(
    val filas: ImportResult,
    val creados: List<RecurringSeries> = emptyList(),
    val omitidos: List<SkippedSeries> = emptyList(),
    private val impuestos: String? = null,
    /** Se ha importado con una propuesta de la IA: el resultado dice de qué tipo es cada pago. Sin ella, como siempre. */
    val conIa: Boolean = false,
    /** Pagos marcados de la propuesta que no se han podido crear por otra razón ([Propuesta.sinCrear]). */
    val sinCrear: List<String> = emptyList(),
) {
    /** Cuántos pagos no se han creado: el número del título del aviso. */
    val cuantosSinCrear get() = omitidos.size + sinCrear.size

    /**
     * Las líneas del aviso de pagos sin crear, una por nombre: tres «Seguro del hogar» en el archivo dan una sola. Con
     * [SkippedSeries.Reason.AlreadyExists], el nombre es el del pago que ya existe; sin razón, uno de [sinCrear].
     */
    val lineasSinCrear: List<Pair<SkippedSeries.Reason?, String>>
        get() = (omitidos.map { it.reason to if (it.reason == SkippedSeries.Reason.AlreadyExists) it.takenBy else it.name } + sinCrear.map { null to it }).distinct()

    val fijos get() = creados.size
    val suscripciones get() = creados.count { it.kind == RecurringKind.Subscription }
    val deImpuestos get() = creados.count { it.kind != RecurringKind.Subscription && impuestos != null && it.categoryId == impuestos }
    val recurrentes get() = fijos - suscripciones - deImpuestos
}
