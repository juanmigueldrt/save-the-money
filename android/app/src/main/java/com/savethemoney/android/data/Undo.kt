package com.savethemoney.android.data

/** Las tablas con versión de las que «Deshacer» borra lo que acaba de crear. */
enum class UndoTable(val table: String) {
    Movements("transactions"),
    Series("recurring_series"),
    Loans("loans"),
    Trades("investment_trades"),
    Plans("investment_plans"),
}

/** Qué hacer con una fila al deshacer: quitarla o devolverla a como estaba, nada porque ya está, o parar porque ha cambiado. */
enum class UndoStep {
    Undo,
    Done,
    Changed,
    ;

    companion object {
        /** Una fila que creó el guardado con la versión [saved]. [exists] y [now] son lo que hay en el servidor. */
        fun created(saved: String?, exists: Boolean, now: String?): UndoStep = when {
            !exists -> Done
            now == saved -> Undo
            else -> Changed
        }

        /** Una fila que ya estaba y a la que el guardado cambió el estado. [asBefore]: ya vuelve a estar como antes. */
        fun changed(saved: String?, exists: Boolean, now: String?, asBefore: Boolean): UndoStep = when {
            !exists -> Changed
            asBefore -> Done
            now == saved -> Undo
            else -> Changed
        }
    }
}
