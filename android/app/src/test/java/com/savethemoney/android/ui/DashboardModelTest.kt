package com.savethemoney.android.ui

import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.Dashboard
import com.savethemoney.android.data.DashboardWidget
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.WidgetKind
import com.savethemoney.android.data.WidgetSize
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Los paneles: editar, deshacer y guardar, también cuando el guardado falla o el servidor aún no tiene las tablas. */
class DashboardModelTest {
    /** El servidor, con los fallos que se le pidan: antes de guardar, o después (se guarda y se pierde la respuesta). */
    private class Servidor(val real: InMemoryFinance = InMemoryFinance()) : FinanceService by real {
        var falla: AppError? = null
        var pierdeRespuesta = false
        var escrituras = 0

        /** Lo que hace otro dispositivo justo antes de que llegue la siguiente alta. */
        var antesDelAlta: (suspend () -> Unit)? = null

        private suspend fun <T> escribe(block: suspend () -> T): T {
            falla?.let { throw it }
            escrituras++
            val saved = block()
            if (pierdeRespuesta) throw AppError.Network
            return saved
        }

        private suspend fun crea(block: suspend () -> Dashboard): Dashboard {
            antesDelAlta?.also { antesDelAlta = null }?.invoke()
            return escribe(block)
        }

        override suspend fun dashboards(householdId: String): List<Dashboard> = falla?.let { throw it } ?: real.dashboards(householdId)
        override suspend fun createDashboard(dashboard: Dashboard) = crea { real.createDashboard(dashboard) }
        override suspend fun createFirstDashboard(dashboard: Dashboard) = crea { real.createFirstDashboard(dashboard) }

        override suspend fun renameDashboard(dashboard: Dashboard) = escribe { real.renameDashboard(dashboard) }
        override suspend fun saveDashboardWidgets(dashboard: Dashboard) = escribe { real.saveDashboardWidgets(dashboard) }
        override suspend fun deleteDashboard(id: String) = escribe { real.deleteDashboard(id) }
    }

    private val casa = Household("h", "Casa")
    private val servidor = Servidor()
    private fun modelo(abierto: OpenPanel = OpenPanel()) = DashboardModel(casa, servidor, abierto)
    private fun DashboardModel.kinds() = current.widgets.map { it.kind }
    private fun DashboardModel.ids() = current.widgets.map { it.id }
    private suspend fun guardados() = servidor.real.dashboards("h")

    private suspend fun fallo(block: suspend () -> Unit): AppError {
        try {
            block()
        } catch (e: AppError) {
            return e
        }
        fail("tenía que fallar")
        error("")
    }

    @Test
    fun elPanelDePartidaNoSeGuardaHastaQueCambia() = runBlocking {
        val m = modelo()
        m.load()
        assertEquals("Diario", m.current.name)
        assertEquals(listOf("total_balance", "payments", "budget", "cards"), m.kinds())
        m.startEditing()
        m.finishEditing()
        assertEquals("entrar y salir no es cambiarlo", emptyList<Dashboard>(), guardados())

        m.startEditing()
        m.move(m.ids().last(), 0)
        assertEquals("nada se manda hasta «Listo»", 0, servidor.escrituras)
        m.finishEditing()
        assertEquals(listOf("cards", "total_balance", "payments", "budget"), guardados().single().widgets.map { it.kind })
        assertNull(m.unsaved)
        assertEquals(1, servidor.escrituras)
    }

    @Test
    fun deshacerVuelvePasoAPaso() = runBlocking {
        val m = modelo()
        m.load()
        val antes = m.current.widgets
        m.startEditing()
        m.resize(antes[0].id, WidgetSize.Large)
        m.remove(antes[1].id)
        m.add(WidgetKind.Cards, WidgetSize.Small)
        m.move(antes[0].id, 0)
        assertEquals(4, m.current.widgets.size)
        m.undo()
        m.undo()
        assertEquals(antes[1].id, m.ids()[1])
        assertEquals(WidgetSize.Large, m.current.widgets[0].size)
        m.undo()
        assertEquals(antes, m.current.widgets)
        assertFalse(m.canUndo)
        m.undo()
        m.finishEditing()
        assertEquals("deshecho todo, no hay nada que guardar", 0, servidor.escrituras)
    }

    @Test
    fun laPlantillaEntraDeUnaVezYSeDeshaceDeUnaVez() = runBlocking {
        val m = modelo()
        m.load()
        m.create("viaje", "Viaje", emptyList())
        m.startEditing()
        m.fill(DashboardModel.starterWidgets())
        assertEquals(listOf("total_balance", "payments", "budget", "cards"), m.kinds())
        m.undo()
        assertEquals(emptyList<String>(), m.kinds())
        assertFalse(m.canUndo)
    }

    @Test
    fun siElGuardadoFallaSeVeElCambioYDiceQueNoEstaGuardado() = runBlocking {
        val m = modelo()
        m.load()
        m.startEditing()
        m.remove(m.ids()[1])
        servidor.falla = AppError.Network
        m.finishEditing()
        assertFalse(m.isEditing)
        assertEquals(listOf("total_balance", "budget", "cards"), m.kinds())
        assertEquals(AppError.Network, m.unsaved?.reason)
        assertEquals(emptyList<Dashboard>(), guardados())

        // Una recarga no lo da por guardado; «Reintentar» lo guarda.
        servidor.falla = null
        m.load()
        assertNotNull(m.unsaved)
        m.retry()
        assertNull(m.unsaved)
        assertEquals(listOf("total_balance", "budget", "cards"), guardados().single().widgets.map { it.kind })
    }

    @Test
    fun sinTablasSeUsaElDePartidaYAvisaDeQueNoGuarda() = runBlocking {
        servidor.falla = AppError.Unknown("PGRST205")
        val m = modelo()
        m.load()
        assertEquals(DashboardModel.Status.Missing, m.status)
        assertTrue(m.canEdit)
        m.startEditing()
        m.remove(m.ids()[0])
        m.finishEditing()
        assertEquals(DashboardModel.NOT_AVAILABLE, m.unsaved?.reason?.message)
        assertEquals(DashboardModel.NOT_AVAILABLE, fallo { m.create("n", "Viaje", emptyList()) }.message)
        assertEquals(DashboardModel.NOT_AVAILABLE, fallo { m.rename(m.current.id, "Otro") }.message)
        assertEquals("Diario", m.all.single().name)

        // La migración llega: el mismo cambio se guarda.
        servidor.falla = null
        m.retry()
        assertNull(m.unsaved)
        assertEquals(listOf("payments", "budget", "cards"), guardados().single().widgets.map { it.kind })
    }

    @Test
    fun siNoSePuedenLeerNoSeEditaElDePartida() = runBlocking {
        servidor.falla = AppError.Network
        val m = modelo()
        m.load()
        assertEquals(DashboardModel.Status.Failed, m.status)
        m.startEditing()
        assertFalse(m.isEditing)
    }

    @Test
    fun siOtroDispositivoGuardoAntesRecargaYAvisa() = runBlocking {
        servidor.real.createDashboard(Dashboard("d1", "h", "Casa", widgets = DashboardModel.starterWidgets()))
        val m = modelo()
        m.load()
        m.startEditing()
        m.remove(m.ids()[0])
        // El otro cambia el tamaño de la última.
        val otro = guardados().single()
        servidor.real.saveDashboardWidgets(otro.copy(widgets = otro.widgets.map { it.copy(size = WidgetSize.Large) }))
        m.finishEditing()
        assertEquals(AppError.MovementChanged.message, m.notice)
        assertNull(m.unsaved)
        assertEquals("se ve lo del servidor, sin pisarlo", guardados(), m.all)
        assertEquals(4, m.current.widgets.size)
    }

    /** Se guardó y se perdió la respuesta: al reintentar no es un choque con otro dispositivo ni crea otro panel. */
    @Test
    fun unaRespuestaPerdidaNoDuplicaNiDaFalsoAviso() = runBlocking {
        val m = modelo()
        m.load()
        m.startEditing()
        m.remove(m.ids()[0])
        servidor.pierdeRespuesta = true
        m.finishEditing()
        assertNotNull(m.unsaved)
        // Antes de reintentar cambia otra cosa: el alta repetida no toca las tarjetas, pero tiene que quedar lo último.
        servidor.pierdeRespuesta = false
        m.startEditing()
        m.remove(m.ids()[0])
        m.finishEditing()
        assertEquals(listOf("budget", "cards"), guardados().single().widgets.map { it.kind })
        assertNull(m.unsaved)

        m.startEditing()
        m.add(WidgetKind.Budget)
        servidor.pierdeRespuesta = true
        m.finishEditing()
        servidor.pierdeRespuesta = false
        m.retry()
        assertNull(m.notice)
        assertNull(m.unsaved)
        assertEquals(listOf("budget", "cards", "budget"), guardados().single().widgets.map { it.kind })
    }

    @Test
    fun siYaHayPanelesDeOtroDispositivoElDePartidaNoSeSuma() = runBlocking {
        val m = modelo()
        m.load()
        m.startEditing()
        m.remove(m.ids()[0])
        servidor.real.createDashboard(Dashboard("d1", "h", "Del Mac"))
        m.load()
        m.finishEditing()
        assertEquals(AppError.MovementChanged.message, m.notice)
        assertEquals(listOf("Del Mac"), m.all.map { it.name })
        assertEquals(1, guardados().size)
    }

    /** Los dos se abrieron antes de que hubiera ninguno: el segundo en guardar no crea otro «Diario». */
    @Test
    fun dosDispositivosNoCreanDosDiarios() = runBlocking {
        val (uno, otro) = modelo() to modelo()
        uno.load()
        otro.load()
        listOf(uno, otro).forEach {
            it.startEditing()
            it.remove(it.ids()[0])
            it.finishEditing()
        }
        assertEquals(AppError.MovementChanged.message, otro.notice)
        assertEquals(1, guardados().size)
        assertEquals(guardados(), otro.all)
    }

    /** El otro lo crea cuando este ya ha mirado que no hay ninguno. */
    @Test
    fun siElOtroCreaElPrimeroALaVezSoloQuedaElSuyo() = runBlocking {
        val m = modelo()
        m.load()
        m.startEditing()
        m.remove(m.ids()[0])
        servidor.antesDelAlta = { servidor.real.createFirstDashboard(Dashboard("d1", "h", "Diario", widgets = listOf(DashboardWidget(WidgetKind.Cards, WidgetSize.Small)))) }
        m.finishEditing()
        assertEquals(listOf("d1"), guardados().map { it.id })
        assertEquals("con las tarjetas del otro", guardados(), m.all)
        assertEquals(listOf("cards"), m.kinds())
        assertEquals(AppError.MovementChanged.message, m.notice)
        assertNull(m.unsaved)

        // Lo siguiente se guarda ya en el del otro.
        m.startEditing()
        m.add(WidgetKind.Budget)
        m.finishEditing()
        assertEquals(listOf("cards", "budget"), guardados().single().widgets.map { it.kind })
    }

    /** Al crear otro panel, el de partida sobra si el otro dispositivo se ha adelantado: queda el suyo y el nuevo. */
    @Test
    fun crearCuandoElOtroSeAdelantaNoGuardaElDePartida() = runBlocking {
        val m = modelo()
        m.load()
        servidor.antesDelAlta = { servidor.real.createFirstDashboard(Dashboard("d1", "h", "Diario")) }
        m.create("n1", "Viaje", emptyList())
        assertEquals(listOf("d1", "n1"), guardados().map { it.id })
        assertEquals(listOf(0, 1), guardados().map { it.position })
        assertEquals("n1", m.current.id)
        assertNull("no había nada sin guardar", m.notice)
    }

    /** Se pierde la respuesta del alta y se repite igual: es el mismo panel. */
    @Test
    fun repetirElPrimerPanelTrasPerderLaRespuestaNoCreaOtro() = runBlocking {
        val m = modelo()
        m.load()
        m.startEditing()
        m.remove(m.ids()[0])
        val editado = m.kinds()
        servidor.pierdeRespuesta = true
        m.finishEditing()
        val id = guardados().single().id
        assertEquals(AppError.Network, m.unsaved?.reason)
        servidor.pierdeRespuesta = false
        m.retry()
        assertEquals(id, guardados().single().id)
        assertEquals(editado, guardados().single().widgets.map { it.kind })
        assertNull(m.unsaved)
        assertNull(m.notice)
        assertEquals("listo para seguir editando", guardados(), m.all)
    }

    @Test
    fun sinConexionElPrimerPanelEsperaYSeGuardaDespues() = runBlocking {
        val m = modelo()
        m.load()
        m.startEditing()
        m.remove(m.ids()[0])
        val editado = m.kinds()
        servidor.falla = AppError.Network
        m.finishEditing()
        m.retry()
        assertEquals(editado, m.kinds())
        assertEquals(AppError.Network, m.unsaved?.reason)
        assertEquals(AppError.Network, fallo { m.create("n1", "Viaje", emptyList()) })
        assertEquals(emptyList<Dashboard>(), guardados())

        servidor.falla = null
        m.retry()
        assertEquals(editado, guardados().single().widgets.map { it.kind })
        assertNull(m.unsaved)
    }

    /** Se ve el de partida, sin guardarlo solo; al cambiarlo se crea, también si este dispositivo ya lo había creado antes. */
    @Test
    fun quienBorroTodosSusPanelesVuelveAlDePartida() = runBlocking {
        val m = modelo()
        m.load()
        m.create("n1", "Viaje", emptyList())
        val (diario, viaje) = guardados()
        // Aquí se borra uno y, en otro dispositivo, el que quedaba.
        m.delete(viaje.id)
        servidor.real.deleteDashboard(diario.id)
        for (abierto in listOf(m, modelo())) {
            abierto.load()
            assertEquals(DashboardModel.STARTER_NAME, abierto.current.name)
            assertEquals("abrir la app no lo vuelve a crear", emptyList<Dashboard>(), guardados())
        }
        m.startEditing()
        m.remove(m.ids()[0])
        m.finishEditing()
        assertEquals(listOf("payments", "budget", "cards"), guardados().single().widgets.map { it.kind })
        assertNull(m.unsaved)
        assertNull(m.notice)
    }

    @Test
    fun siLoSinGuardarYaNoTieneDondeVerseLoDice() = runBlocking {
        val m = modelo()
        m.load()
        m.startEditing()
        m.remove(m.ids()[0])
        servidor.falla = AppError.Network
        m.finishEditing()
        assertNotNull(m.unsaved)
        servidor.falla = null
        servidor.real.createDashboard(Dashboard("d1", "h", "Del Mac"))
        m.load()
        assertEquals("d1", m.current.id)
        assertEquals(DashboardModel.LOST_CHANGES, m.notice)

        // Una vez dicho, no se repite.
        m.notice = null
        m.load()
        assertNull(m.notice)
    }

    @Test
    fun alPasarASegundoPlanoGuardaComoListo() = runBlocking {
        val m = modelo()
        m.load()
        m.saveOnLeave()
        assertEquals("sin editar no guarda nada", emptyList<Dashboard>(), guardados())
        m.startEditing()
        m.remove(m.ids()[1])
        val editado = m.kinds()
        m.saveOnLeave()
        assertFalse(m.isEditing)
        assertEquals(editado, guardados().single().widgets.map { it.kind })
    }

    @Test
    fun crearGuardaAntesElDePartidaYCopiaConIdsNuevos() = runBlocking {
        var abierto: String? = null
        val m = modelo(OpenPanel({ abierto }) { abierto = it })
        m.load()
        m.create("n1", " Viaje ", m.current.widgets)
        assertEquals(listOf("Diario", "Viaje"), m.all.map { it.name })
        assertEquals("n1", m.current.id)
        assertEquals("n1", abierto)
        val (diario, viaje) = guardados()
        assertEquals("copiar no le quita las tarjetas al otro", 4, diario.widgets.size)
        assertEquals(diario.widgets.map { it.kind }, viaje.widgets.map { it.kind })
        assertTrue(diario.widgets.map { it.id }.intersect(viaje.widgets.map { it.id }.toSet()).isEmpty())
        assertEquals(listOf(0, 1), guardados().map { it.position })
        // Otro arranque abre el mismo.
        val otra = modelo(OpenPanel({ abierto }))
        otra.load()
        assertEquals("Viaje", otra.current.name)
    }

    @Test
    fun repetirCrearNoHaceDos() = runBlocking {
        val m = modelo()
        m.load()
        servidor.pierdeRespuesta = true
        assertEquals(AppError.Network, fallo { m.create("n1", "Viaje", emptyList()) })
        servidor.pierdeRespuesta = false
        m.create("n1", "Viaje", listOf(DashboardWidget(WidgetKind.Cards, WidgetSize.Small)))
        assertEquals(listOf("Diario", "Viaje"), guardados().map { it.name })
        assertEquals(listOf("cards"), m.kinds())
    }

    @Test
    fun pasarAOtroPanelLaMueveYGuardaLoEditado() = runBlocking {
        val m = modelo()
        m.load()
        m.create("n1", "Casa", emptyList())
        val diario = m.all.first()
        m.open(diario.id)
        m.startEditing()
        m.resize(diario.widgets[0].id, WidgetSize.Large)
        m.moveToPanel(diario.widgets[1].id, "n1")
        assertTrue("sigue editando", m.isEditing)
        assertFalse("lo pasado no se deshace a medias", m.canUndo)
        assertEquals(listOf("total_balance", "budget", "cards"), m.kinds())
        val (uno, dos) = guardados()
        assertEquals(WidgetSize.Large, uno.widgets[0].size)
        assertEquals(listOf(diario.widgets[1].id), dos.widgets.map { it.id })
        // La versión del de origen cambió en el servidor: el siguiente guardado entra igual.
        m.remove(m.ids()[0])
        m.finishEditing()
        assertNull(m.notice)
        assertNull(m.unsaved)
        assertEquals(2, guardados().first().widgets.size)
    }

    /** «Diario» con tres tarjetas, editándose, y la segunda recién pasada a «Casa». */
    private suspend fun pasada(): Pair<DashboardModel, DashboardWidget> {
        val m = modelo()
        m.load()
        m.create("n1", "Casa", listOf(DashboardWidget(WidgetKind.Cards, WidgetSize.Small)))
        m.open(m.all.first().id)
        m.startEditing()
        val tarjeta = m.current.widgets[1]
        m.moveToPanel(tarjeta.id, "n1")
        assertEquals("n1", m.moved?.targetId)
        return m to tarjeta
    }

    @Test
    fun deshacerElPasoLaDevuelveASuSitio() = runBlocking {
        val (m, tarjeta) = pasada()
        m.undoMove()
        assertNull(m.moved)
        assertTrue("sigue editando", m.isEditing)
        assertEquals(tarjeta, m.current.widgets[1])
        val (diario, casa) = guardados()
        assertEquals(m.current.widgets, diario.widgets)
        assertEquals(listOf("cards"), casa.widgets.map { it.kind })
        // Las versiones son las nuevas: lo siguiente se guarda.
        m.remove(m.ids()[0])
        m.finishEditing()
        assertNull(m.notice)
        assertNull(m.unsaved)
        assertEquals(tarjeta, guardados().first().widgets[0])
    }

    @Test
    fun deshacerElPasoConservaLoEditadoDespues() = runBlocking {
        val (m, tarjeta) = pasada()
        val ultima = m.ids()[1]
        m.resize(ultima, WidgetSize.Large)
        m.undoMove()
        assertEquals(tarjeta.id, m.ids()[1])
        assertEquals(WidgetSize.Large, m.current.widgets[2].size)
        assertEquals("lo editado aún no se ha guardado", WidgetSize.Wide, guardados().first().widgets[2].size)
        m.undo()
        assertEquals("«Deshacer» de la edición no se lleva la tarjeta", tarjeta.id, m.ids()[1])
        assertEquals(WidgetSize.Wide, m.current.widgets[2].size)
    }

    @Test
    fun loQueGuardaEsteDispositivoNoImpideDeshacerElPaso() = runBlocking {
        val (m, tarjeta) = pasada()
        m.resize(m.ids()[0], WidgetSize.Large)
        m.finishEditing()
        m.undoMove()
        val diario = guardados().first()
        assertEquals(WidgetSize.Large, diario.widgets[0].size)
        assertEquals(tarjeta, diario.widgets[1])
    }

    @Test
    fun siOtroDispositivoCambiaElDeAntesNoSeDeshace() = noSeDeshaceSiCambia(0)

    @Test
    fun siOtroDispositivoCambiaElDeDestinoNoSeDeshace() = noSeDeshaceSiCambia(1)

    private fun noSeDeshaceSiCambia(cual: Int) = runBlocking {
        val (m, _) = pasada()
        val otro = guardados()[cual]
        servidor.real.saveDashboardWidgets(otro.copy(widgets = otro.widgets + DashboardWidget(WidgetKind.Budget, WidgetSize.Small)))
        val antes = guardados()
        assertEquals(DashboardModel.MOVE_NOT_UNDONE, fallo { m.undoMove() }.message)
        assertNull("ya no se ofrece", m.moved)
        assertEquals("no se toca nada", antes, guardados())
    }

    @Test
    fun deshacerElPasoSinConexionSePuedeRepetir() = runBlocking {
        val (m, tarjeta) = pasada()
        servidor.falla = AppError.Network
        assertEquals(AppError.Network, fallo { m.undoMove() })
        assertNotNull(m.moved)
        servidor.falla = null
        servidor.pierdeRespuesta = true
        assertEquals("llega, pero se pierde la respuesta", AppError.Network, fallo { m.undoMove() })
        servidor.pierdeRespuesta = false
        val escritas = servidor.escrituras
        m.undoMove()
        assertEquals("ya estaba hecho", escritas, servidor.escrituras)
        assertNull(m.moved)
        assertEquals(tarjeta, m.current.widgets[1])
        assertEquals(1, guardados()[1].widgets.size)
    }

    @Test
    fun siPasarDePanelFallaLaTarjetaSigueDondeEstaba() = runBlocking {
        val m = modelo()
        m.load()
        m.create("n1", "Casa", emptyList())
        m.open(m.all.first().id)
        m.startEditing()
        servidor.falla = AppError.Network
        assertEquals(AppError.Network, fallo { m.moveToPanel(m.ids()[0], "n1") })
        assertEquals(4, m.current.widgets.size)
        assertTrue(m.isEditing)
    }

    @Test
    fun cambiarElNombre() = runBlocking {
        val m = modelo()
        m.load()
        m.rename(m.current.id, "Día a día")
        assertEquals("Día a día", guardados().single().name)
        m.rename(m.current.id, "Casa")
        assertEquals("Casa", m.current.name)
        assertNotNull(fallo { m.rename(m.current.id, " ") }.message)
        servidor.falla = AppError.Network
        fallo { m.rename(m.current.id, "Otro") }
        assertEquals("sin guardar no se enseña", "Casa", m.current.name)
    }

    @Test
    fun borrarElPanelAbiertoAbreElPrimero() = runBlocking {
        var abierto: String? = null
        val m = modelo(OpenPanel({ abierto }) { abierto = it })
        m.load()
        m.create("n1", "Casa", emptyList())
        m.create("n2", "Viaje", emptyList())
        m.delete("n2")
        assertEquals("Diario", m.current.name)
        assertEquals(m.current.id, abierto)
        m.open("n1")
        m.delete(m.all.first().id)
        assertEquals("borrar otro no cambia el abierto", "Casa", m.current.name)
        assertEquals(listOf("Casa"), guardados().map { it.name })
    }

    @Test
    fun elUltimoPanelNoSeBorra() = runBlocking {
        val m = modelo()
        m.load()
        assertEquals(DashboardModel.ONLY_ONE, fallo { m.delete(m.current.id) }.message)
        m.rename(m.current.id, "Casa")
        assertEquals(DashboardModel.ONLY_ONE, fallo { m.delete(m.current.id) }.message)
        assertEquals(listOf("Casa"), guardados().map { it.name })
    }

    @Test
    fun siBorrarFallaSigueAhiYSePuedeRepetir() = runBlocking {
        val m = modelo()
        m.load()
        m.create("n1", "Casa", emptyList())
        servidor.falla = AppError.Network
        assertEquals(AppError.Network, fallo { m.delete("n1") })
        assertEquals("Casa", m.current.name)
        assertEquals(2, m.all.size)
        // Llegó y se perdió la respuesta: repetirlo lo da por borrado.
        servidor.falla = null
        servidor.pierdeRespuesta = true
        assertEquals(AppError.Network, fallo { m.delete("n1") })
        servidor.pierdeRespuesta = false
        m.delete("n1")
        assertEquals(listOf("Diario"), m.all.map { it.name })
        assertEquals(1, guardados().size)
    }

    /** Un cambio sin guardar sigue ahí tras cambiar el nombre, y se guarda sobre la versión nueva. */
    @Test
    fun elNombreNoSeLlevaPorDelanteLoSinGuardar() = runBlocking {
        val m = modelo()
        m.load()
        m.rename(m.current.id, "Casa")
        m.startEditing()
        m.remove(m.ids()[0])
        servidor.falla = AppError.Network
        m.finishEditing()
        servidor.falla = null
        m.rename(m.current.id, "Hogar")
        assertNotNull(m.unsaved)
        m.retry()
        assertNull(m.unsaved)
        assertNull(m.notice)
        assertEquals("Hogar" to 3, guardados().single().let { it.name to it.widgets.size })
    }

    @Test
    fun loQueNoConoceSeConservaAlGuardar() = runBlocking {
        val rara = DashboardWidget("w0", "de_otra_version", WidgetSize.Large)
        servidor.real.createDashboard(Dashboard("d1", "h", "Casa", widgets = listOf(rara) + DashboardModel.starterWidgets()))
        val m = modelo()
        m.load()
        m.startEditing()
        assertEquals(4, m.current.visible.size)
        m.move(m.current.visible.last().id, 0)
        m.finishEditing()
        assertEquals(listOf("de_otra_version", "cards", "total_balance", "payments", "budget"), guardados().single().widgets.map { it.kind })
    }

    @Test
    fun unPanelLlenoNoAdmiteMas() = runBlocking {
        val m = modelo()
        m.load()
        m.startEditing()
        repeat(46) { assertTrue(m.add(WidgetKind.Cards)) }
        assertFalse(m.add(WidgetKind.Cards))
        assertEquals(50, m.current.widgets.size)
    }
}
