package com.savethemoney.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.savethemoney.android.data.AiFailure
import com.savethemoney.android.data.AlmacenEnMemoria
import com.savethemoney.android.data.ClaveIa
import com.savethemoney.android.data.ClienteIa
import com.savethemoney.android.data.Comprobacion
import com.savethemoney.android.data.CsvImportRow
import com.savethemoney.android.data.FalloIa
import com.savethemoney.android.data.Pedido
import com.savethemoney.android.data.TransporteIa
import java.time.LocalDate
import javax.crypto.KeyGenerator

/**
 * La clave de Anthropic de este dispositivo y las llamadas a la IA (docs/decisiones/ia-al-importar.md). Es de la
 * [Session]: no depende del hogar, y [borra] la quita al cerrar sesión o borrar la cuenta.
 */
class IaModel(private val clave: ClaveIa, transporte: TransporteIa, private val hoy: () -> LocalDate = LocalDate::now) {
    private val cliente = ClienteIa(transporte)

    /** Los cuatro últimos caracteres de la clave guardada («Termina en k7Qm»), o nulo si no hay. */
    var final by mutableStateOf(clave.lee()?.takeLast(4))
        private set
    var comprobada by mutableStateOf(clave.comprobada())
        private set

    /** Lo último que se sabe de la cuenta: sin saldo o en su tope. Se limpia en cuanto una llamada va bien. */
    var aviso by mutableStateOf<Comprobacion?>(null)
        private set

    /** Anthropic ha dejado de aceptar la clave guardada (borrada en su consola, por ejemplo). */
    var yaNoVale by mutableStateOf(false)
        private set

    /** Ya ha dicho que sí a enviar las filas. */
    var permiso by mutableStateOf(clave.permiso)
        private set

    val guardada get() = final != null

    /** La pantalla de la clave está abierta: la actividad no deja hacer capturas ni la enseña en recientes. */
    var conClaveEnPantalla by mutableStateOf(false)

    /** Comprueba [texto] con Anthropic y, si la acepta (aunque no haya saldo), la guarda. */
    suspend fun comprueba(texto: String): Pair<Comprobacion?, FalloIa?> {
        val limpia = texto.trim()
        val (resultado, fallo) = cliente.comprueba(limpia)
        if (resultado != null && resultado != Comprobacion.Mala) {
            if (!clave.guarda(limpia, hoy())) return null to FalloIa.DeLaApi(AiFailure.Rejected)
            final = limpia.takeLast(4)
            comprobada = clave.comprobada()
            aviso = resultado.takeIf { it != Comprobacion.Buena }
            yaNoVale = false
        }
        return resultado to fallo
    }

    /** «Volver a comprobar» tras añadir saldo: la clave guardada, otra vez. */
    suspend fun vuelveAComprobar(): Pair<Comprobacion?, FalloIa?> {
        val k = clave.lee() ?: return Comprobacion.Mala to null
        return comprueba(k)
    }

    fun cambiaPermiso(si: Boolean) {
        clave.permiso = si
        permiso = si
    }

    /** Quita la clave, su día, el permiso y los avisos. */
    fun borra() {
        clave.borra()
        final = null
        comprobada = null
        aviso = null
        yaNoVale = false
        permiso = false
    }

    /** Pide [peticion] sobre [filas]. Sin clave, como si no la aceptara. */
    suspend fun pide(peticion: String, filas: List<CsvImportRow>, moneda: String, avance: (Int, Int) -> Unit): Pedido {
        val k = clave.lee() ?: return Pedido(null, FalloIa.DeLaApi(AiFailure.InvalidKey), emptyList())
        val pedido = cliente.pide(k, peticion, filas, moneda, avance = avance)
        when ((pedido.fallo as? FalloIa.DeLaApi)?.fallo) {
            AiFailure.InvalidKey -> yaNoVale = true
            AiFailure.NoCredit -> aviso = Comprobacion.SinSaldo
            AiFailure.SpendCap -> aviso = Comprobacion.Tope
            else -> if (pedido.respuesta != null) {
                aviso = null
                yaNoVale = false
            }
        }
        return pedido
    }

    companion object {
        /** Sin Keystore ni preferencias: modo demo y pruebas. La clave se pierde al cerrar la app. */
        fun enMemoria(transporte: TransporteIa = TransporteIa { _, _ -> error("sin red") }): IaModel {
            val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            return IaModel(ClaveIa(AlmacenEnMemoria()) { aes }, transporte)
        }
    }
}
