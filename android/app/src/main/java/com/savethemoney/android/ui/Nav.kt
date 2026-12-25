package com.savethemoney.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.movimiento.Guardado
import com.savethemoney.android.ui.movimiento.UltimoVisto

/** Pila de pantallas, cada una con sus argumentos ([Route]). */
class Nav(stack: List<Route>) {
    constructor(start: Route) : this(listOf(start))

    init { require(stack.isNotEmpty()) }

    var stack by mutableStateOf(stack)
        private set

    /** Lo que hay escrito sin guardar: [go], [tab] y [back] preguntan antes de perderlo. */
    val sinGuardar = SinGuardar()

    val current: Route get() = stack.last()

    /** El destino de la barra que hay abierto. */
    val tab: Tab? get() = Tab.entries.firstOrNull { it.route == current }

    /** El que había antes: de ahí sale la pastilla de la barra al llegar al nuevo. */
    var tabAnterior: Tab? = null
        private set

    /** Hacia dónde va la pantalla nueva: 1 al abrir, −1 al volver y 0 si se empieza de cero. */
    var lado by mutableIntStateOf(0)
        private set

    /** Abre una pantalla encima de la actual. */
    fun go(route: Route) = sinGuardar.sal {
        UltimoVisto.volviendo = false
        Guardado.olvida()
        lado = 1
        tabAnterior = tab
        stack = stack + route
    }

    /** Cambia de pestaña: la pila empieza en la raíz de esa pestaña. */
    fun tab(tab: Tab) = sinGuardar.sal { reset(tab.route) }

    /** Vacía la pila (p. ej. tras entrar o borrar datos). No pregunta. */
    fun reset(route: Route) {
        sinGuardar.deja()
        UltimoVisto.volviendo = false
        Guardado.olvida()
        lado = 0
        tabAnterior = tab
        stack = listOf(route)
    }

    fun back() {
        if (stack.size <= 1) return
        sinGuardar.sal {
            UltimoVisto.volviendo = true
            lado = -1
            tabAnterior = tab
            stack = stack.dropLast(1)
        }
    }

    /** Sale de los formularios abiertos y deja lo que había antes, preguntando si se pierde algo. [antes], cuando ya se van. */
    fun cierraFormularios(antes: () -> Unit) = sinGuardar.cierraFormularios({ if (canGoBack) back() else reset(Route.Inicio) }, antes)

    /** Hace [salida] con lo escrito ya guardado, o cuando ya no hace falta: no pregunta. */
    fun sinPreguntar(salida: () -> Unit) {
        sinGuardar.deja()
        salida()
    }

    val canGoBack: Boolean get() = stack.size > 1

    companion object {
        /**
         * Guarda la pila como texto para `rememberSaveable`: vuelve igual tras girar la pantalla o si Android cierra la app.
         * Lo que no se entienda al leerla se salta; si no queda nada, se empieza de cero.
         */
        val Saver: Saver<Nav, ArrayList<String>> = Saver(
            save = { nav -> ArrayList(nav.stack.map(Route::encode)) },
            restore = { saved -> saved.mapNotNull(Route::decode).takeIf { it.isNotEmpty() }?.let(::Nav) },
        )
    }
}
