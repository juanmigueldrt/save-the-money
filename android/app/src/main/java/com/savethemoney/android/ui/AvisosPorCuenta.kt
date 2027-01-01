package com.savethemoney.android.ui

/**
 * Lo que el móvil guarda y hace con los avisos: [LocalNotifier] en la app. Las tres marcas ([dueno], [dormidos] y
 * [borrando]) se escriben en disco antes de volver: si la app muere justo después, siguen ahí al abrirla.
 */
interface AvisosDelMovil {
    /** La cuenta de la que son las preferencias y los avisos guardados. Nula: de ninguna (o de antes de ORC-555). */
    var dueno: String?

    /** El servidor rechazó la sesión: lo guardado sigue, pero no se programa ni se muestra nada hasta que vuelva su cuenta. */
    var dormidos: Boolean

    /** Se está borrando todo; si la app muere a mitad, se termina al volver a abrirla. */
    var borrando: Boolean

    /** Hay preferencias o avisos guardados, aparte de las tres marcas. */
    val hayDatos: Boolean

    /** Programa lo pendiente (y muestra lo de hoy cuya hora ya pasó). */
    fun programa()

    /** Cancela lo programado y quita de la bandeja lo ya mostrado. Lo guardado no se toca. */
    fun apaga()

    /** Borra todo lo guardado: preferencias, pendientes y las tres marcas. */
    fun olvida()

    /** Enseña un aviso programado que acaba de sonar. */
    fun muestra(id: String, titulo: String, texto: String)
}

/**
 * Los avisos, sus preferencias, el recordatorio y el resumen semanal son de una cuenta (ORC-555). Si el servidor rechaza
 * la sesión se apagan y no vuelven a salir, ni al reiniciar el móvil, hasta que entre alguien: si es la misma cuenta, se
 * encienden como estaban; si es otra, se borran antes de que cargue nada suyo.
 */
class AvisosPorCuenta(private val movil: AvisosDelMovil) {
    /** Lo que quedó a medias si la app murió mientras se apagaba o se borraba. Al abrirla y al reiniciar el móvil. */
    fun terminaLoPendiente() {
        if (movil.borrando) return borra()
        if (movil.dormidos) movil.apaga()
    }

    /**
     * Ha entrado [cuenta] y aún no se ha cargado nada suyo. [alArrancar]: es la sesión que ya estaba abierta al abrir la app
     * (no se acaba de entrar con usuario y contraseña). Lo guardado sin dueño (de antes de ORC-555) solo es de esa.
     */
    fun entra(cuenta: String, alArrancar: Boolean) {
        terminaLoPendiente()
        val dueno = movil.dueno
        when {
            dueno == cuenta -> despierta()
            dueno == null && movil.hayDatos && alArrancar -> {
                movil.dueno = cuenta
                despierta()
            }
            dueno == null && !movil.hayDatos -> movil.dueno = cuenta
            else -> {
                borra()
                movil.dueno = cuenta
            }
        }
    }

    /** Ha entrado [cuenta] con su contraseña. Si es la dueña, sus avisos se encienden ya, sin esperar a cargar nada suyo. */
    fun vuelve(cuenta: String) {
        terminaLoPendiente()
        if (movil.dueno == cuenta) despierta()
    }

    /** El servidor ha rechazado la sesión. Lo sin dueño (de antes de ORC-555) no es de nadie con sesión: se borra. */
    fun rechazada() {
        terminaLoPendiente()
        if (movil.dueno == null) {
            if (movil.hayDatos) borra()
            return
        }
        // Primero la marca: si la app muere antes de apagarlos, al reiniciar no se vuelven a programar.
        movil.dormidos = true
        movil.apaga()
    }

    /**
     * Había una cuenta con sesión que no ha salido: si ahora no hay sesión, es que el servidor la rechazó (Supabase la borra
     * al rechazar el refresco). Sin dueño (nadie, o de antes de ORC-555) o a mitad de salir, no.
     */
    val teniaSesion: Boolean get() = movil.dueno != null && !movil.borrando

    /** Se va a cerrar la sesión o a olvidar la cuenta: desde aquí, si la app muere, lo de esa cuenta se borra al volver. */
    fun vaASalir() {
        movil.borrando = true
    }

    /** Al final no se sale (no se pudo borrar la cuenta): la sesión sigue y lo suyo se queda. Deshace [vaASalir]. */
    fun sigue() {
        movil.borrando = false
    }

    /** Al cerrar sesión o borrar la cuenta: no queda nada. */
    fun borra() {
        movil.borrando = true
        movil.apaga()
        movil.olvida()
    }

    /** Al reiniciar el móvil, al actualizar la app o al cambiar la hora: se programa lo de la cuenta que tiene la sesión. */
    fun alReiniciar() {
        terminaLoPendiente()
        if (!movil.dormidos) movil.programa()
    }

    /** Ha sonado un aviso programado. Si la app murió antes de cancelarlo, no se enseña. */
    fun suena(id: String, titulo: String, texto: String) {
        if (movil.borrando || movil.dormidos) return terminaLoPendiente()
        movil.muestra(id, titulo, texto)
    }

    private fun despierta() {
        if (!movil.dormidos) return
        movil.dormidos = false
        movil.programa()
    }
}

/** Para las pruebas y el modo sin servidor: nada sale del proceso. */
class AvisosDelMovilEnMemoria : AvisosDelMovil {
    override var dueno: String? = null
    override var dormidos = false
    override var borrando = false
    override var hayDatos = false
    override fun programa() = Unit
    override fun apaga() = Unit
    override fun olvida() {
        dueno = null
        dormidos = false
        borrando = false
        hayDatos = false
    }
    override fun muestra(id: String, titulo: String, texto: String) = Unit
}
