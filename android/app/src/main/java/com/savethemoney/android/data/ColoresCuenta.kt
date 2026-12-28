package com.savethemoney.android.data

/** Lo que dice la cuenta de su pareja de colores (ORC-529). */
sealed interface ParejaGuardada {
    /** `profiles.color_pair` tal cual. La app trata uno que no conoce como «original». */
    data class Valor(val clave: String) : ParejaGuardada

    /** La base aún no tiene la columna: la app sigue con «original» y no falla. */
    data object SinColumna : ParejaGuardada
}

/**
 * La pareja de colores de la cuenta, en `profiles.color_pair` (`original` o `chicle`). Va aparte del perfil: pedir una columna
 * que no existe hace fallar la lectura entera, y el perfil tiene que cargarse aunque la base aún no la tenga.
 */
interface ColoresCuenta {
    /** Lanza [AppError.Network] sin red y otro [AppError] si falla otra cosa. */
    suspend fun leerPareja(): ParejaGuardada

    /** Cambia solo esa columna de la fila propia. Lanza [AppError.Network] sin red y otro [AppError] si el servidor no lo acepta. */
    suspend fun guardarPareja(clave: String)
}

/** El error de Postgres de una columna que no existe: la base todavía no tiene `color_pair`. */
const val COLUMNA_QUE_FALTA = "42703"
