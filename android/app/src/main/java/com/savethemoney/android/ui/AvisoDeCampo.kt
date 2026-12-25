package com.savethemoney.android.ui

import androidx.annotation.StringRes
import com.savethemoney.android.R
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.DebtWithoutMinus
import com.savethemoney.android.data.Money
import kotlinx.coroutines.delay

/** Lo que conviene mirar de lo escrito en un campo, sin que sea un error. Su botón, [accion], deja [pone] en el campo. */
data class AvisoDeCampo(val titulo: String, val detalle: String, val accion: String, val pone: String) {
    /** Lo que lee TalkBack. */
    val leido: String get() = "$titulo. $detalle"
}

/** Los dos campos en los que se escribe el saldo de una cuenta. */
internal enum class CampoDeSaldo(@StringRes val titulo: Int, @StringRes val detalle: Int) {
    Inicial(R.string.aviso_deuda_empiezas, R.string.aviso_deuda_debias),
    Real(R.string.aviso_deuda_queda, R.string.aviso_deuda_debes),
}

/**
 * El aviso de una deuda escrita sin el menos, o nulo si no hace falta (ORC-502). Dice el importe aunque estén ocultos: es el que se
 * acaba de escribir justo encima.
 */
internal fun avisoDeDeuda(campo: CampoDeSaldo, tipo: AccountKind, escrito: String, frases: TextosComparar.Frases): AvisoDeCampo? =
    DebtWithoutMinus.inFavor(tipo, escrito)?.let {
        AvisoDeCampo(
            frases.texto(campo.titulo, Money.format(it, options = Money.Display.Standard)), frases.texto(campo.detalle),
            frases.texto(R.string.aviso_deuda_ponerle_el_menos), DebtWithoutMinus.withMinus(it),
        )
    }

/**
 * Lee un aviso una sola vez, cuando se deja de escribir. [leido] es el que ya estaba al abrir: ese no interrumpe, TalkBack llega a él
 * al recorrer la pantalla.
 */
internal class LecturaDelAviso(private var leido: String?) {
    /** Con cada cambio de lo escrito se cancela la llamada anterior y se hace otra. */
    suspend fun mira(aviso: String?, lee: (String) -> Unit) {
        if (aviso == null) leido = null
        if (aviso == leido) return
        delay(DEJA_DE_ESCRIBIR_MS)
        leido = aviso
        aviso?.let(lee)
    }

    companion object {
        const val DEJA_DE_ESCRIBIR_MS = 1_000L
    }
}
