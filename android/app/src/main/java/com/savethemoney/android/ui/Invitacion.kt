package com.savethemoney.android.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.savethemoney.android.data.InviteCode

/**
 * La invitación a otro hogar que ha llegado por un enlace. Abrirla es salir del formulario que haya (ORC-466): si se pierde algo se
 * pregunta y, si no, se cierra. Con «Seguir aquí» espera a que se guarde o se cierre. [mira] se llama con cada cambio de lo que lee
 * [paso].
 */
@Stable
class Invitacion {
    enum class Paso { Espera, CierraFormulario, Sale }

    var codigo by mutableStateOf<InviteCode?>(null)
        private set

    /** Ya se ha preguntado por este enlace. */
    var preguntada by mutableStateOf(false)
        private set

    /** Se enseña la hoja de unirse. Otro enlace con ella abierta solo cambia el código. */
    var sale by mutableStateOf(false)
        private set

    /** Un enlace nuevo, o nulo cuando ya no hace falta. Vale el último. */
    fun llega(codigo: InviteCode?, yaPreguntada: Boolean = false) {
        this.codigo = codigo
        preguntada = yaPreguntada
        if (codigo == null) sale = false
    }

    fun paso(sinGuardar: SinGuardar, bloqueada: Boolean): Paso = when {
        codigo == null || sale || bloqueada -> Paso.Espera
        !sinGuardar.hayFormulario -> Paso.Sale
        preguntada || sinGuardar.guardando || sinGuardar.vivos.isEmpty() -> Paso.Espera
        else -> Paso.CierraFormulario
    }

    fun mira(nav: Nav, bloqueada: Boolean) {
        when (paso(nav.sinGuardar, bloqueada)) {
            Paso.Espera -> Unit
            Paso.Sale -> sale = true
            Paso.CierraFormulario -> {
                preguntada = nav.sinGuardar.hayCambios()
                nav.cierraFormularios {
                    // Si debajo hay otro formulario, también se cierra.
                    preguntada = false
                }
            }
        }
    }
}
