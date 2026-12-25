package com.savethemoney.android.data

/**
 * Lo que se debe en una tarjeta o un préstamo va en negativo. Escrito sin el menos cuenta como dinero a favor: la app lo avisa y deja
 * guardar igual (ORC-502). Los casos están en `testdata/vectors/debt_without_minus.json`.
 */
object DebtWithoutMinus {
    /** Lo que quedaría a favor con [text] escrito en una cuenta de tipo [kind], o nulo si no hay nada que avisar. */
    fun inFavor(kind: AccountKind, text: String): Long? = if (kind.isLiability) Money.entered(text)?.takeIf { it > 0 } else null

    /** [inFavor] con el menos delante, para dejarlo en el campo: «−1.900,00». [Money.entered] lo lee tal cual. */
    fun withMinus(inFavor: Long): String = Money.format(-inFavor, symbol = false, options = Money.Display.Standard)
}
