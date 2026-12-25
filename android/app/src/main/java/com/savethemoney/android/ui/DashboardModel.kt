package com.savethemoney.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.Dashboard
import com.savethemoney.android.data.DashboardGrid
import com.savethemoney.android.data.DashboardWidget
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.TransferDraft
import com.savethemoney.android.data.WidgetKind
import com.savethemoney.android.data.WidgetSize
import com.savethemoney.android.data.isMissingDashboards
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** Qué panel quedó abierto: es de cada dispositivo y no se guarda en el servidor. */
class OpenPanel(val read: () -> String? = { null }, val write: (String) -> Unit = {})

/**
 * Los paneles de quien ha entrado (docs/decisiones/paneles.md): cuál se ve, la edición con su «Deshacer» y el guardado.
 *
 * Mientras se edita, los cambios son de este dispositivo; [finishEditing] los guarda de una vez. Si no se pueden guardar se
 * siguen viendo, pero [unsaved] lo dice: nunca se dan por guardados.
 */
class DashboardModel(private val household: Household, private val service: FinanceService, private val openPanel: OpenPanel = OpenPanel()) {
    enum class Status {
        Loading,
        Ready,

        /** No se han podido leer: se ve el de partida, pero sin editar, porque puede haber otros guardados. */
        Failed,

        /** El servidor aún no tiene las tablas: se ve y se edita el de partida, sin poder guardarlo. */
        Missing,
    }

    /** Un cambio que no ha llegado al servidor, con la versión sobre la que se hizo y por qué no se guardó. */
    data class Unsaved(val dashboard: Dashboard, val reason: AppError?)

    /**
     * La última tarjeta pasada a otro panel, para decirlo y poder devolverla. [index] es su puesto en el de antes. [seen], las
     * tarjetas de los dos paneles tal como las dejó este dispositivo: si el servidor tiene otras, las cambió otro.
     */
    data class Moved(val widget: DashboardWidget, val index: Int, val originId: String, val targetId: String, val seen: Map<String, List<DashboardWidget>>) {
        /** Con la tarjeta en su sitio. Si ya está, no cambia nada. */
        fun putBack(widgets: List<DashboardWidget>): List<DashboardWidget> =
            if (widgets.any { it.id == widget.id }) widgets else widgets.toMutableList().apply { add(minOf(index, size), widget) }

        fun takeOut(widgets: List<DashboardWidget>): List<DashboardWidget> = DashboardGrid.remove(widgets, widget.id)
    }

    var status by mutableStateOf(Status.Loading)
        private set
    private var saved by mutableStateOf(emptyList<Dashboard>())

    /** El panel de partida: se enseña sin guardarlo hasta que la persona lo cambia. Su id no cambia, para poder reintentar. */
    private val starter = Dashboard(UUID.randomUUID().toString(), household.id, STARTER_NAME, widgets = starterWidgets())
    private var openId by mutableStateOf(openPanel.read())
    private var unsavedById by mutableStateOf(emptyMap<String, Unsaved>())

    /** El panel que se edita, con sus cambios; nulo en modo ver. */
    private var draft by mutableStateOf<Dashboard?>(null)
    private var history by mutableStateOf(emptyList<List<DashboardWidget>>())

    /** Algo que decir una vez: el panel cambió en otro dispositivo y se ha vuelto a cargar. */
    var notice by mutableStateOf<String?>(null)

    /** Lo que se puede devolver con [undoMove]; nulo si no hay nada, o si ya no se ofrece. */
    var moved by mutableStateOf<Moved?>(null)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    private val turns = ReadTurns()

    /** Una escritura detrás de otra: cada una necesita la versión que deja la anterior. */
    private val writing = Mutex()

    /** Altas que se han mandado y puede que llegaran aunque no llegara su respuesta. */
    private val attempted = mutableSetOf<String>()

    /** «Mis paneles», con los cambios sin guardar puestos. */
    val all: List<Dashboard> get() = saved.ifEmpty { listOf(starter) }.map { unsavedById[it.id]?.dashboard ?: it }
    val current: Dashboard get() = draft ?: all.let { list -> list.firstOrNull { it.id == openId } ?: list.first() }
    val isEditing: Boolean get() = draft != null
    val canEdit: Boolean get() = status == Status.Ready || status == Status.Missing
    val canUndo: Boolean get() = history.isNotEmpty()
    val unsaved: Unsaved? get() = unsavedById[current.id]

    /** Nunca lanza: si falla se quedan los paneles que había y [status] dice qué pasa. */
    suspend fun load() {
        val turn = turns.next()
        try {
            val rows = service.dashboards(household.id)
            if (turns.mayStore(::saved, turn)) {
                saved = rows
                dropLost()
                status = Status.Ready
            }
            turns.store(::error, null, turn)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!turns.mayStore(::error, turn)) return
            error = (e as? AppError)?.message ?: AppError.Unknown("app").message
            // Leídos una vez, sirven: la versión de cada uno evita pisar lo de otro dispositivo.
            if (status != Status.Ready) status = if ((e as? AppError)?.isMissingDashboards == true) Status.Missing else Status.Failed
        }
    }

    /**
     * Los cambios sin guardar de un panel que ya no está (otro dispositivo lo borró, o creó los suyos y el de partida sobra) no
     * se verían en ningún sitio: se quitan y se dice.
     */
    private fun dropLost() {
        val shown = all.map { it.id }.toSet()
        if (shown.containsAll(unsavedById.keys)) return
        unsavedById = unsavedById.filterKeys { it in shown }
        notice = LOST_CHANGES
    }

    fun open(id: String) {
        if (isEditing || all.none { it.id == id }) return
        openId = id
        openPanel.write(id)
    }

    // Edición: solo cambia el borrador.

    fun startEditing() {
        if (!canEdit || isEditing) return
        draft = current
        history = emptyList()
    }

    private fun edit(change: (List<DashboardWidget>) -> List<DashboardWidget>) {
        val now = draft ?: return
        val widgets = change(now.widgets)
        if (widgets == now.widgets) return
        history = history + listOf(now.widgets)
        draft = now.copy(widgets = widgets)
    }

    fun move(id: String, to: Int) = edit { DashboardGrid.move(it, id, to) }
    fun resize(id: String, size: WidgetSize) = edit { DashboardGrid.resize(it, id, size) }
    fun remove(id: String) = edit { DashboardGrid.remove(it, id) }

    /** Añade una tarjeta al final. Falso si el panel ya está lleno. */
    fun add(kind: WidgetKind, size: WidgetSize = WidgetSize.Wide): Boolean {
        if ((draft ?: return false).widgets.size >= Dashboard.MAX_WIDGETS) return false
        edit { it + DashboardWidget(kind, size) }
        return true
    }

    /** «Usar una plantilla» en un panel vacío: sus tarjetas, de una vez. */
    fun fill(widgets: List<DashboardWidget>) = edit { it + widgets }

    fun undo() {
        val last = history.lastOrNull() ?: return
        history = history.dropLast(1)
        draft = draft?.copy(widgets = last)
    }

    /** «Listo»: sale de la edición y guarda. No lanza: si no se guarda, queda en [unsaved] o, si cambió en otro sitio, en [notice]. */
    suspend fun finishEditing() {
        val done = draft ?: return
        draft = null
        history = emptyList()
        if (unsavedById[done.id] == null && (saved.firstOrNull { it.id == done.id } ?: starter).widgets == done.widgets) return
        unsavedById = unsavedById + (done.id to Unsaved(done, null))
        retry(done.id)
    }

    /**
     * La app pasa a segundo plano, donde el sistema puede cerrarla: guarda como «Listo». Con otra escritura en marcha no hace
     * nada: «Pasar a otro panel» ya guarda lo que se estaba editando.
     */
    suspend fun saveOnLeave() {
        if (!writing.isLocked) finishEditing()
    }

    /** Vuelve a guardar lo que quedó sin guardar. */
    suspend fun retry(id: String = current.id): Unit = escritura { writing.withLock { persistUnsaved(id) } }

    private suspend fun persistUnsaved(id: String) {
        val pending = unsavedById[id] ?: return
        try {
            persist(pending.dashboard)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = e as? AppError ?: AppError.Unknown("app")
            // [persist] ya lo ha quitado si no se puede guardar encima de lo que hay.
            val still = unsavedById[id]
            if (still == null) notice = reason.message else unsavedById = unsavedById + (id to still.copy(reason = reason))
        }
    }

    /** «Pasar a otro panel»: guarda antes lo que se estaba editando, porque el servidor mueve la tarjeta entre los dos paneles. */
    suspend fun moveToPanel(widgetId: String, targetId: String): Unit = escritura {
        writing.withLock {
            val origin = draft ?: current
            val widget = origin.widgets.firstOrNull { it.id == widgetId } ?: return@withLock
            val target = all.firstOrNull { it.id == targetId && it.id != origin.id } ?: return@withLock
            if (target.widgets.size >= Dashboard.MAX_WIDGETS) throw AppError.InvalidInput(Dashboard.TOO_MANY_WIDGETS)
            if (origin.updatedAt == null || origin.id in unsavedById || stored(origin.id)?.widgets != origin.widgets) persist(origin)
            moved = null
            persist(target.copy(widgets = target.widgets + widget))
            // El de origen tiene versión nueva: se lee. Si no se pudiera, se ve ya sin la tarjeta y la versión vieja no pisará nada.
            saved = saved.map { if (it.id == origin.id) it.copy(widgets = DashboardGrid.remove(it.widgets, widgetId)) else it }
            // Antes de leer: lo que otro dispositivo cambiara desde aquí no es lo que se dejó.
            val seen = listOf(origin.id, target.id).associateWith { stored(it)?.widgets.orEmpty() }
            load()
            history = emptyList()
            if (draft?.id == origin.id) draft = stored(origin.id)
            moved = Moved(widget, origin.widgets.indexOf(widget), origin.id, target.id, seen)
        }
    }

    /**
     * «Deshacer» de [moveToPanel]: la tarjeta vuelve a su puesto del panel de antes. Si otro dispositivo ha cambiado las tarjetas
     * de alguno de los dos, no se toca nada y se dice. Si falla la conexión, [moved] sigue para reintentarlo.
     */
    suspend fun undoMove(): Unit = escritura {
        writing.withLock {
            val move = moved ?: return@withLock
            val turn = turns.next()
            val rows = service.dashboards(household.id)
            turns.store(::saved, rows, turn)
            val origin = rows.firstOrNull { it.id == move.originId }
            val target = rows.firstOrNull { it.id == move.targetId }
            val seenOrigin = move.seen.getValue(move.originId)
            val seenTarget = move.seen.getValue(move.targetId)
            // El primer intento llegó y se perdió la respuesta: ya está hecho.
            val done = origin?.widgets == move.putBack(seenOrigin) && target?.widgets == move.takeOut(seenTarget)
            if (!done) {
                if (origin == null || origin.widgets != seenOrigin || target?.widgets != seenTarget) {
                    moved = null
                    throw AppError.InvalidInput(MOVE_NOT_UNDONE)
                }
                if (origin.widgets.size >= Dashboard.MAX_WIDGETS) throw AppError.InvalidInput(Dashboard.TOO_MANY_WIDGETS)
                val back = origin.copy(widgets = move.putBack(origin.widgets))
                store(recovering(back) { service.saveDashboardWidgets(back) })
                saved = saved.map { if (it.id == move.targetId) it.copy(widgets = move.takeOut(it.widgets)) else it }
                load()
            }
            moved = null
            // Lo que se esté editando, o quedara sin guardar, sigue: con la tarjeta en su sitio y sobre la versión nueva.
            rebase(move.originId, move::putBack)
            rebase(move.targetId, move::takeOut)
        }
    }

    /** Ya no se ofrece «Deshacer»: el aviso se ha cerrado. */
    fun forgetMove() {
        moved = null
    }

    private fun rebase(id: String, change: (List<DashboardWidget>) -> List<DashboardWidget>) {
        fun Dashboard.rebased() = copy(widgets = change(widgets), updatedAt = stored(id)?.updatedAt)
        unsavedById[id]?.let { unsavedById = unsavedById + (id to it.copy(dashboard = it.dashboard.rebased())) }
        draft?.takeIf { it.id == id }?.let {
            draft = it.rebased()
            history = history.map(change)
        }
    }

    /** Cambia el nombre; si es el de partida, lo crea ya con el nuevo. */
    suspend fun rename(id: String, name: String): Unit = escritura {
        Dashboard.nameIssue(name)?.let { throw AppError.InvalidInput(it) }
        writing.withLock {
            val panel = all.firstOrNull { it.id == id } ?: throw AppError.MovementChanged
            if (panel.trimmedName == name.trim()) return@withLock
            requireTables()
            if (panel.updatedAt == null) {
                persist(panel.copy(name = name.trim()))
            } else {
                val renamed = (stored(id) ?: panel).copy(name = name.trim())
                store(recovering(renamed) { service.renameDashboard(renamed) })
            }
        }
    }

    /**
     * Crea un panel y lo abre. [id] es del formulario: repetir «Crear panel» no crea dos. Si aún se veía el de partida, se guarda
     * antes; si no, desaparecería al haber ya uno guardado.
     */
    suspend fun create(id: String, name: String, widgets: List<DashboardWidget>): Unit = escritura {
        Dashboard.nameIssue(name)?.let { throw AppError.InvalidInput(it) }
        writing.withLock {
            requireTables()
            if (saved.isEmpty()) saveStarter()
            // Cada tarjeta copiada es otra: con el mismo id, el servidor la quitaría del panel de donde sale.
            val copies = widgets.map { it.copy(id = UUID.randomUUID().toString()) }
            persist(Dashboard(id, household.id, name.trim(), minOf(MAX_POSITION, saved.maxOf { it.position } + 1), copies))
        }
        open(id)
    }

    /** Guarda el de partida, con sus cambios, antes de crear otro. Si otro dispositivo ya creó los suyos, sobra: se sigue con esos. */
    private suspend fun saveStarter() {
        val pending = starter.id in unsavedById
        try {
            persist(all.first())
        } catch (e: AppError.MovementChanged) {
            if (saved.isEmpty()) throw e
            if (pending) notice = LOST_CHANGES
        }
    }

    /**
     * Borra el panel, nunca los datos que enseña. Siempre queda uno. Si era el abierto, se abre el primero de la lista. Si falla
     * no cambia nada, y repetirlo sirve aunque el primer intento llegara.
     */
    suspend fun delete(id: String): Unit = escritura {
        writing.withLock {
            if (all.none { it.id == id }) return@withLock
            if (all.size == 1) throw AppError.InvalidInput(ONLY_ONE)
            requireTables()
            service.deleteDashboard(id)
            val wasOpen = current.id == id
            turns.changed(::saved, saved.filter { it.id != id })
            unsavedById = unsavedById - id
            if (moved?.let { id == it.originId || id == it.targetId } == true) moved = null
            if (wasOpen) open(all.first().id)
        }
    }

    private fun stored(id: String) = saved.firstOrNull { it.id == id }

    /** Las tablas pueden haber llegado desde la última vez: se comprueba antes de decir que no se puede guardar. */
    private suspend fun requireTables() {
        if (status != Status.Ready) load()
        if (status != Status.Ready) throw AppError.InvalidInput(if (status == Status.Missing) NOT_AVAILABLE else error ?: AppError.Network.message)
    }

    /** Guarda [panel] entero: lo crea si no tiene versión; si no, sustituye sus tarjetas sobre la versión que se leyó. */
    private suspend fun persist(panel: Dashboard) {
        requireTables()
        val firstTime = panel.id == starter.id && panel.updatedAt == null
        // Ya se ha leído que otro dispositivo creó los suyos: el de partida ya no pinta nada.
        if (firstTime && saved.isNotEmpty() && stored(panel.id) == null) {
            discard(panel.id)
            throw AppError.MovementChanged
        }
        store(
            recovering(panel) {
                if (panel.updatedAt != null) {
                    service.saveDashboardWidgets(panel)
                } else {
                    val again = !attempted.add(panel.id)
                    // El primero lo decide el servidor: dos dispositivos a la vez no crean dos «Diario» (ORC-447).
                    val created = if (firstTime) service.createFirstDashboard(panel) else service.createDashboard(panel)
                    // Ya había uno: el de otro dispositivo, o este con otro nombre. [recovering] lee lo que hay.
                    if (created.id != panel.id || created.name != panel.trimmedName) throw AppError.MovementChanged
                    // Repetir el alta devuelve lo guardado sin tocar sus tarjetas, y pueden haber cambiado desde el primer intento.
                    if (again) service.saveDashboardWidgets(created.copy(widgets = panel.widgets)) else created
                }
            },
        )
    }

    /**
     * Hace la escritura. Si el servidor dice que el panel ya no es el que se leyó, lo vuelve a cargar: puede que lo que hay sea
     * justo esto (llegó y se perdió la respuesta), y entonces está guardado. Si no, el cambio se descarta y se avisa.
     */
    private suspend fun recovering(panel: Dashboard, write: suspend () -> Dashboard): Dashboard = try {
        write()
    } catch (e: AppError) {
        if (e != AppError.MovementChanged && e.message != TransferDraft.STORED_WITH_OTHER_DATA) throw e
        val turn = turns.next()
        val rows = service.dashboards(household.id)
        turns.store(::saved, rows, turn)
        val now = rows.firstOrNull { it.id == panel.id }
        if (now == null || now.widgets != panel.widgets || now.name != panel.trimmedName) {
            discard(panel.id)
            throw e
        }
        now
    }

    private fun discard(id: String) {
        unsavedById = unsavedById - id
        if (draft?.id == id) {
            draft = null
            history = emptyList()
        }
    }

    /** Lo que acaba de guardar el servidor: se ve ya, y lo que se esté editando encima sigue desde esta versión. */
    private fun store(panel: Dashboard) {
        // Un cambio de este dispositivo sobre lo que él mismo dejó no impide devolver la tarjeta.
        moved?.let { if (it.seen[panel.id] != null && it.seen[panel.id] == stored(panel.id)?.widgets) moved = it.copy(seen = it.seen + (panel.id to panel.widgets)) }
        val list = if (stored(panel.id) == null) saved + panel else saved.map { if (it.id == panel.id) panel else it }
        turns.changed(::saved, list)
        val pending = unsavedById[panel.id]?.dashboard
        unsavedById = when {
            pending == null || pending.widgets == panel.widgets -> unsavedById - panel.id
            else -> unsavedById + (panel.id to Unsaved(pending.copy(name = panel.name, updatedAt = panel.updatedAt), null))
        }
        draft = draft?.let { if (it.id == panel.id) it.copy(name = panel.name, updatedAt = panel.updatedAt) else it }
    }

    companion object {
        const val STARTER_NAME = "Diario"

        /** Las tablas aún no están en el servidor. */
        const val NOT_AVAILABLE = "Todavía no se pueden guardar los cambios de los paneles. Vuelve a probar más adelante."

        const val LOST_CHANGES = "Los paneles han cambiado en otro dispositivo. Lo que no se había guardado en este se ha descartado."

        const val MOVE_NOT_UNDONE = "No se ha deshecho: los paneles han cambiado en otro dispositivo."

        const val ONLY_ONE = "Es el único que tienes."

        /** El tope de `position` en el servidor. */
        private const val MAX_POSITION = 999

        /** «Diario»: también es la plantilla de «Nuevo panel». */
        fun starterWidgets() = listOf(
            DashboardWidget(WidgetKind.TotalBalance, WidgetSize.Wide),
            DashboardWidget(WidgetKind.Payments, WidgetSize.Large),
            DashboardWidget(WidgetKind.Budget, WidgetSize.Wide),
            DashboardWidget(WidgetKind.Cards, WidgetSize.Wide),
        )
    }
}
