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

/**
 * La base todavía no tiene `color_pair`. Al leer, Postgres da `42703`; al escribir, PostgREST no encuentra la columna en su caché
 * y da `PGRST204`.
 */
val COLUMNA_QUE_FALTA = setOf("42703", "PGRST204")

/**
 * El servidor no va a aceptar nunca ese cambio: un valor que no admite, una base sin la columna o sin permiso para cambiarla.
 * Repetirlo no sirve. Lo demás (sin red, un fallo pasajero, la sesión caducada) puede salir bien más tarde.
 */
val AppError.rechazoDefinitivo: Boolean
    get() = this is AppError.InvalidInput || (this is AppError.Unknown && code in COLUMNA_QUE_FALTA + "42501")
