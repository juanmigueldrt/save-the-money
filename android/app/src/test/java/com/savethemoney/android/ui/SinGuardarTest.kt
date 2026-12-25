package com.savethemoney.android.ui

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.mutableStateOf
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.InviteCode
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.movimiento.Capa
import com.savethemoney.android.ui.movimiento.Movimiento
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** «¿Salir sin guardar?»: cuándo sale y qué pasa con cada respuesta. */
class SinGuardarTest {
    private val nav = Nav(listOf(Route.Inicio, Route.FormCuenta()))
    private val sinGuardar = nav.sinGuardar

    /** Un formulario abierto con [antes] en su campo y [ahora] escrito. */
    private fun formulario(antes: Any?, ahora: Any?, capa: Any? = null, accion: Action? = null) = Cambios().also {
        it.capa = capa
        it.mira(foto(listOf(antes)), foto(listOf(ahora)), accion)
        sinGuardar.pon(it)
    }

    private val salidas = listOf<Pair<String, () -> Unit>>(
        "Atrás, la X o «Cancelar»" to nav::back,
        "otra pestaña" to { nav.tab(Tab.Pagos) },
        "otra pantalla" to { nav.go(Route.Movimientos) },
    )

    // Qué es un cambio.

    @Test
    fun soloCuentaLoQueQuedaDistinto() {
        assertTrue(formulario("", "Luz").hay)
        assertTrue(formulario("Luz", "").hay)
        assertTrue(formulario(null, "c1").hay)
        assertTrue(formulario(false, true).hay)
        assertFalse("escribir y borrar", formulario("", "").hay)
        assertFalse("solo espacios", formulario("", "   ").hay)
        assertFalse("espacios a los lados", formulario("Luz", " Luz ").hay)
        assertFalse("elegir lo que ya estaba", formulario("c1", "c1").hay)
        assertFalse("vacío y nada son lo mismo", formulario(null, "").hay)
    }

    // Pantallas.

    @Test
    fun sinCambiosSeSaleSinPreguntar() = salidas.forEach { (como, sal) ->
        nav.reset(Route.Inicio)
        nav.go(Route.FormCuenta())
        val antes = nav.stack
        val esta = formulario("Luz", "Luz")
        sal()
        assertFalse(como, sinGuardar.preguntando)
        assertTrue(como, nav.stack != antes)
        sinGuardar.quita(esta)
    }

    @Test
    fun conCambiosSePreguntaAntesDeSalir() = salidas.forEach { (como, sal) ->
        nav.reset(Route.Inicio)
        nav.go(Route.FormCuenta())
        val antes = nav.stack
        val esta = formulario("", "Luz")
        sal()
        assertTrue(como, sinGuardar.preguntando)
        assertEquals(como, antes, nav.stack)
        sinGuardar.sigue()
        assertFalse(como, sinGuardar.preguntando)
        assertEquals("$como: «Seguir aquí»", antes, nav.stack)
        sal()
        assertTrue("$como: vuelve a preguntar", sinGuardar.preguntando)
        sinGuardar.acepta()
        assertFalse(como, sinGuardar.preguntando)
        assertTrue("$como: «Salir»", nav.stack != antes)
        sinGuardar.quita(esta)
    }

    @Test
    fun vaciarLaPilaNoPregunta() {
        formulario("", "Luz")
        nav.reset(Route.IniciarSesion)
        assertFalse(sinGuardar.preguntando)
        assertEquals(Route.IniciarSesion, nav.current)
    }

    /** La pregunta se hace una vez, aunque para salir haya que dar varios pasos. */
    @Test
    fun trasSalirNoVuelveAPreguntar() {
        formulario("", "Luz")
        sinGuardar.sal {
            nav.back()
            nav.go(Route.Movimientos)
        }
        sinGuardar.acepta()
        assertFalse(sinGuardar.preguntando)
        assertEquals(listOf(Route.Inicio, Route.Movimientos), nav.stack)
    }

    // Guardar.

    @Test
    fun guardadoSeSaleSinPreguntar() = runBlocking {
        val action = Action(this)
        formulario("", "Luz", accion = action)
        action.cierra(nav)
        assertFalse(sinGuardar.preguntando)
        assertEquals(Route.Inicio, nav.current)
    }

    @Test
    fun siGuardarFallaSePregunta() = runBlocking {
        val action = Action(this)
        formulario("", "Luz", accion = action)
        action.run { throw AppError.Network }
        while (action.busy) delay(1)
        nav.back()
        assertTrue(sinGuardar.preguntando)
        assertEquals(Route.FormCuenta(), nav.current)
    }

    /** Se toca Atrás con el guardado en marcha: al acabar bien, la pregunta sobra. */
    @Test
    fun siSeGuardaConLaPreguntaPuestaSeQuita() = runBlocking {
        val action = Action(this)
        formulario("", "Luz", accion = action)
        nav.back()
        assertTrue(sinGuardar.preguntando)
        action.cierra(nav)
        assertFalse(sinGuardar.preguntando)
        assertEquals(Route.Inicio, nav.current)
    }

    /** La misma acción sirve para todas las hojas de una pantalla. */
    @Test
    fun haberGuardadoAntesNoQuitaLaPregunta() = runBlocking {
        val action = Action(this)
        val primera = formulario("", "Luz", accion = action)
        action.yaEsta()
        assertFalse(primera.hay)
        sinGuardar.quita(primera)
        val segunda = formulario("", "Agua", accion = action)
        assertTrue("al abrirla otra vez", segunda.hay)
        action.yaEsta()
        assertFalse(segunda.hay)
        segunda.mira(foto(listOf("")), foto(listOf("Gas")), action)
        assertTrue("al seguir escribiendo", segunda.hay)
    }

    // Hojas y diálogos.

    /** Un reloj de fotogramas, que en las pruebas no hay pantalla. */
    private object Reloj : MonotonicFrameClock {
        private var ahora = 0L

        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            delay(1)
            ahora += 16_000_000
            return onFrame(ahora)
        }
    }

    private fun conHoja(prueba: suspend (Capa, () -> Int) -> Unit) = runBlocking {
        val hojas = Job()
        var cerrada = 0
        val capa = Capa(CoroutineScope(coroutineContext + Reloj + hojas), mutableStateOf<() -> Unit>({ cerrada++ }), Movimiento.normal(), sinGuardar)
        capa.entra(Reloj)
        prueba(capa) { cerrada }
        hojas.cancel()
    }

    private suspend fun Capa.entra(reloj: MonotonicFrameClock) = withContext(reloj) { entra() }

    private suspend fun espera(que: () -> Boolean) = withTimeout(5_000) { while (!que()) delay(1) }

    @Test
    fun laHojaSinCambiosSeCierra() = conHoja { capa, cerrada ->
        formulario("", " ", capa)
        capa.cierra()
        assertFalse(sinGuardar.preguntando)
        espera { cerrada() == 1 }
    }

    /** Mientras se pregunta, la hoja no ha empezado a irse. */
    @Test
    fun laHojaConCambiosPreguntaAntesDeEmpezarACerrarse() = conHoja { capa, cerrada ->
        formulario("", "12", capa)
        capa.cierra()
        assertTrue(sinGuardar.preguntando)
        delay(50)
        assertEquals(1f, capa.velo, 0f)
        sinGuardar.sigue()
        delay(50)
        assertEquals(1f, capa.velo, 0f)
        assertEquals(0, cerrada())
        capa.cierra()
        sinGuardar.acepta()
        espera { cerrada() == 1 }
    }

    /** Si quien la abrió la deja puesta, lo escrito sigue ahí: «Salir» no vale para la próxima vez. */
    @Test
    fun siLaHojaSigueAbiertaTrasSalirVuelveAPreguntar() = conHoja { capa, cerrada ->
        val esta = formulario("", "12", capa)
        capa.cierra()
        sinGuardar.acepta()
        espera { cerrada() == 1 && esta.hay }
        capa.cierra()
        assertTrue(sinGuardar.preguntando)
        assertEquals(1, cerrada())
    }

    /** Con algo escrito o sin nada. */
    @Test
    fun unFormularioCuentaMientrasEsteALaVista() {
        assertFalse(sinGuardar.hayFormulario)
        val vacio = formulario("", "")
        assertFalse(sinGuardar.hayCambios())
        assertTrue(sinGuardar.hayFormulario)
        sinGuardar.quita(vacio)
        val escrito = formulario("", "Luz")
        sinGuardar.sal {}
        sinGuardar.sigue()
        assertTrue("tras «Seguir aquí»", sinGuardar.hayFormulario)
        sinGuardar.quita(escrito)
        assertFalse(sinGuardar.hayFormulario)
    }

    /** Elegir una categoría desde un formulario a medias no es salir de él. */
    @Test
    fun cerrarUnaHojaDeEleccionNoPregunta() = conHoja { capa, cerrada ->
        formulario("", "Luz")
        capa.cierra()
        assertFalse(sinGuardar.preguntando)
        espera { cerrada() == 1 }
    }

    // Un enlace de invitación: se comporta como salir (ORC-466).

    private val invitacion = Invitacion()
    private val casa = InviteCode.parse("4K9Q2X")!!
    private val otra = InviteCode.parse("7HJ3MN")!!

    private fun mira(bloqueada: Boolean = false) = invitacion.mira(nav, bloqueada)

    private fun llega(codigo: InviteCode = casa) {
        invitacion.llega(codigo)
        mira()
    }

    @Test
    fun laInvitacionSinFormularioSale() {
        llega()
        assertTrue(invitacion.sale)
        invitacion.llega(null)
        assertFalse("«Ahora no»", invitacion.sale)
        assertEquals(Route.FormCuenta(), nav.current)
    }

    @Test
    fun conAlgoEscritoPreguntaYAlSalirVaALaPantallaDeAntes() {
        val esta = formulario("", "Luz")
        llega()
        assertTrue(sinGuardar.preguntando)
        assertFalse(invitacion.sale)
        assertEquals(Route.FormCuenta(), nav.current)
        sinGuardar.acepta()
        assertEquals(Route.Inicio, nav.current)
        repeat(3) { mira() }
        assertFalse("el formulario aún se está yendo", invitacion.sale)
        sinGuardar.quita(esta)
        mira()
        assertTrue(invitacion.sale)
        invitacion.llega(null)
        assertEquals("«Ahora no» no vuelve al formulario", Route.Inicio, nav.current)
    }

    @Test
    fun siguiendoAquiEsperaAQueSeCierreAunqueSeBorreLoEscrito() {
        val esta = formulario("", "Luz")
        llega()
        sinGuardar.sigue()
        mira()
        esta.mira(foto(listOf("")), foto(listOf("")), null)
        mira()
        assertFalse(invitacion.sale)
        assertFalse(sinGuardar.preguntando)
        assertEquals("no lo cierra", Route.FormCuenta(), nav.current)
        esta.mira(foto(listOf("")), foto(listOf("Gas")), null)
        nav.back()
        assertTrue("Atrás sigue preguntando", sinGuardar.preguntando)
        sinGuardar.acepta()
        sinGuardar.quita(esta)
        mira()
        assertTrue(invitacion.sale)
    }

    @Test
    fun siguiendoAquiSaleAlGuardar() = runBlocking {
        val action = Action(this)
        val esta = formulario("", "Luz", accion = action)
        llega()
        sinGuardar.sigue()
        action.cierra(nav)
        assertEquals(Route.Inicio, nav.current)
        sinGuardar.quita(esta)
        mira()
        assertTrue(invitacion.sale)
    }

    @Test
    fun sinNadaEscritoSeCierraSinPreguntar() {
        val esta = formulario("", "")
        llega()
        assertFalse(sinGuardar.preguntando)
        assertEquals(Route.Inicio, nav.current)
        mira()
        assertEquals("una sola vez atrás", Route.Inicio, nav.current)
        sinGuardar.quita(esta)
        mira()
        assertTrue(invitacion.sale)
    }

    /** Si justo se había tocado Atrás, el enlace no vuelve otra vez. */
    @Test
    fun siYaSeEstabaSaliendoNoSaleDosVeces() {
        nav.go(Route.FormMovimiento())
        formulario("", "")
        nav.back()
        llega()
        assertEquals(Route.FormCuenta(), nav.current)
    }

    /** Debajo del formulario hay otro: se cierran los dos. */
    @Test
    fun tambienSeCierraElFormularioDeDebajo() {
        nav.go(Route.FormMovimiento())
        val encima = formulario("", "12")
        llega()
        sinGuardar.acepta()
        sinGuardar.quita(encima)
        val debajo = formulario("", "Luz")
        mira()
        assertTrue("pregunta por lo suyo", sinGuardar.preguntando)
        sinGuardar.acepta()
        sinGuardar.quita(debajo)
        mira()
        assertEquals(Route.Inicio, nav.current)
        assertTrue(invitacion.sale)
    }

    @Test
    fun otroEnlaceVuelveAPreguntarYValeElUltimo() {
        val esta = formulario("", "Luz")
        llega()
        sinGuardar.sigue()
        mira()
        assertFalse(sinGuardar.preguntando)
        llega(otra)
        assertTrue(sinGuardar.preguntando)
        sinGuardar.acepta()
        sinGuardar.quita(esta)
        mira()
        assertTrue(invitacion.sale)
        assertEquals(otra, invitacion.codigo)
    }

    @Test
    fun mientrasSeGuardaNiPreguntaNiCierra() = runBlocking {
        val sigue = CompletableDeferred<Unit>()
        val action = Action(this)
        listOf("", "Luz").forEach { escrito ->
            val esta = formulario("", escrito, accion = action)
            action.run {
                sigue.await()
                throw AppError.Network
            }
            llega()
            assertFalse(sinGuardar.preguntando)
            assertFalse(invitacion.sale)
            assertEquals(Route.FormCuenta(), nav.current)
            if (escrito.isEmpty()) sinGuardar.quita(esta)
        }
        // Al fallar, el formulario sigue abierto: ahora sí pregunta.
        sigue.complete(Unit)
        while (action.busy) delay(1)
        mira()
        assertTrue(sinGuardar.preguntando)
    }

    @Test
    fun mientrasSeGuardaSinAccionTambienEspera() {
        val esta = formulario("", "").also { it.ocupado = true }
        llega()
        assertEquals(Route.FormCuenta(), nav.current)
        esta.ocupado = false
        mira()
        assertEquals(Route.Inicio, nav.current)
    }

    @Test
    fun conLaAppBloqueadaNoPasaNadaHastaDesbloquear() {
        val bloqueo = Bloqueo().apply { arranca(activo = true, seguro = true) }
        formulario("", "Luz")
        bloqueo.cuandoAbierta(0, seguro = true) { invitacion.llega(casa) }
        mira(bloqueo.bloqueada)
        assertEquals(null, invitacion.codigo)
        // También si se bloquea con la invitación ya en espera.
        invitacion.llega(casa)
        mira(bloqueo.bloqueada)
        assertFalse(sinGuardar.preguntando)
        bloqueo.empiezaAutenticar(seguro = true)
        bloqueo.terminaAutenticar(true)
        mira(bloqueo.bloqueada)
        assertTrue(sinGuardar.preguntando)
    }

    @Test
    fun elFormularioDeUnaHojaSeCierraConEllaYLaPantallaSeQueda() = listOf("", "12").forEach { escrito ->
        conHoja { capa, cerrada ->
            invitacion.llega(null)
            val esta = formulario("", escrito, capa).also { it.cierra = { throw AssertionError("la cierra su capa") } }
            llega()
            assertEquals(escrito.isNotEmpty(), sinGuardar.preguntando)
            sinGuardar.acepta()
            espera { cerrada() == 1 }
            assertEquals(Route.FormCuenta(), nav.current)
            sinGuardar.quita(esta)
            mira()
            assertTrue(invitacion.sale)
        }
    }

    /** Mientras se elige la cuenta, la hoja del formulario no está puesta. */
    @Test
    fun sinSuHojaALaVistaLoQuitaElFormulario() {
        var quitado = 0
        formulario("", "12").cierra = { quitado++ }
        llega()
        sinGuardar.acepta()
        assertEquals(1, quitado)
        assertEquals(Route.FormCuenta(), nav.current)
    }

    /** Con una hoja abierta, lo que se abre desde fuera también pregunta. */
    @Test
    fun loEscritoEnUnaHojaCuentaAlSalirDeLaPantalla() {
        formulario("", "12", capa = Any())
        nav.go(Route.Movimientos)
        assertTrue(sinGuardar.preguntando)
    }
}
