package com.savethemoney.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.savethemoney.android.data.AppTheme
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.ChangePasswordForm
import com.savethemoney.android.data.Backend
import com.savethemoney.android.data.BudgetAlert
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InviteCode
import com.savethemoney.android.data.NoNotifier
import com.savethemoney.android.data.Notifier
import com.savethemoney.android.data.PlannedReminder
import com.savethemoney.android.data.Profile
import com.savethemoney.android.data.RemovedHousehold
import com.savethemoney.android.data.SignUpForm
import com.savethemoney.android.data.Username
import com.savethemoney.android.ui.movimiento.UltimoVisto
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Estado de la sesión: quién ha entrado y en qué hogar está (SessionModel de iOS). */
class Session(
    val backend: Backend,
    val financeService: FinanceService,
    val isDemo: Boolean,
    private val today: () -> LocalDate = LocalDate::now,
    private val notifier: Notifier = NoNotifier,
    /** Borra lo que queda en el dispositivo de la cuenta al salir de ella: exportados, lo último visto y paneles. */
    private val borrarLocal: () -> Unit = {},
    /** Los avisos y sus preferencias son de una cuenta: se apagan si el servidor rechaza la sesión (ORC-555). */
    private val avisosDeCuenta: AvisosPorCuenta = AvisosPorCuenta(AvisosDelMovilEnMemoria()),
    /** Borra lo exportado. Al rechazarse la sesión, que no lo encuentre quien entre después. */
    private val borrarExportados: () -> Unit = {},
    /** El hogar que eligió cada persona en este dispositivo (id de usuario a id de hogar), en las preferencias. */
    private val hogarElegido: (String) -> String? = { null },
    private val eligeHogar: (String, String) -> Unit = { _, _ -> },
    /** Olvida el hogar que eligió esa persona: su cuenta ya no existe. */
    private val olvidaHogar: (String) -> Unit = {},
    /** El panel que dejó abierto cada persona en cada hogar (id de usuario e id de hogar), en este dispositivo. */
    private val panelAbierto: (String, String) -> OpenPanel = { _, _ -> OpenPanel() },
    /** La IA: la clave de Anthropic de este dispositivo y la compartida del servidor. Se borra al salir de la cuenta en él. */
    val ia: IaModel = IaModel.enMemoria(),
    /** Lo que el móvil recuerda de la pareja de colores de cada cuenta. */
    almacenColores: AlmacenColores = AlmacenColoresEnMemoria(),
    /** Donde leen y guardan los colores, sin hacer esperar a nadie: en la app, el hilo principal; en las pruebas, el que llama. */
    coloresScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
) {
    /** La pareja de colores de quien tiene la sesión (ORC-529). */
    val colores = ColoresModel(backend, almacenColores, coloresScope)

    sealed interface State {
        data object Loading : State
        data object SignedOut : State

        /** Hay sesión guardada pero no se ha podido cargar (sin red o fallo del servidor); el texto es el aviso. */
        data class Offline(val message: String) : State
        data class NeedsHousehold(val profile: Profile) : State
        data class Ready(val profile: Profile, val household: Household) : State
    }

    var state by mutableStateOf<State>(State.Loading)
        private set

    /** Finanzas del hogar abierto; nulo si no hay ninguno. */
    var finance by mutableStateOf<FinanceModel?>(null)
        private set

    /** Al abrir la app: hay sesión guardada y sus datos están en camino. Solo cuenta con [state] en [State.Loading]. */
    var isOpening by mutableStateOf(false)
        private set

    /** Las finanzas que se cargan al abrir la app, para enseñar ya la forma del panel. Pasan a [finance] cuando están enteras. */
    var opening by mutableStateOf<FinanceModel?>(null)
        private set

    val invitacion = Invitacion()

    /** Código recibido por enlace o QR, pendiente de usar. */
    var pendingInvite: InviteCode?
        get() = invitacion.codigo
        set(codigo) = invitacion.llega(codigo)

    /** Los hogares de quien ha entrado, para elegir cuál abrir cuando hay más de uno. */
    var households by mutableStateOf<List<Household>>(emptyList())
        private set

    /** Hogares de los que le han quitado y de los que aún puede exportar sus datos (ORC-56). */
    var removedHouseholds by mutableStateOf<List<RemovedHousehold>>(emptyList())
        private set

    val profile: Profile? get() = when (val s = state) {
        is State.Ready -> s.profile
        is State.NeedsHousehold -> s.profile
        else -> null
    }
    val household: Household? get() = (state as? State.Ready)?.household

    /** Entrar, registrarse, salir, cambiar la contraseña y borrar la cuenta van de una en una (ORC-450). */
    private val turno = Mutex()

    /** Cambia cada vez que se entra o se sale: lo pedido con un número no se aplica con otro. */
    private var cuenta = 0

    /**
     * Aún no se sabe si vale la sesión con la que se abrió la app. Lo guardado sin dueño, de antes de ORC-555, solo pasa a
     * esa cuenta; si se entra con usuario y contraseña, o la sesión no vale, se borra.
     */
    private var alArrancar = true

    /** Al abrir la app y en «Reintentar»: el fallo ya queda en el estado. */
    suspend fun start() {
        try {
            refresh()
        } catch (_: AppError) {
            // Ya se ve en el estado: login o «sin conexión».
        }
    }

    /** Cuándo recargó por última vez [resume] (reloj monótono, en ms); nulo si aún no. */
    private var lastResumeLoad: Long? = null

    /**
     * Al volver a primer plano: si se quedó «sin conexión» se reintenta; si no, se recargan las finanzas, como mucho una
     * vez cada [RESUME_INTERVAL_MS] y nunca con otra carga en marcha. [now] es el reloj monótono en ms.
     */
    suspend fun resume(now: Long) {
        if (state is State.Offline) return start()
        val model = finance ?: return
        if (model.isLoading || lastResumeLoad?.let { now - it < RESUME_INTERVAL_MS } == true) return
        lastResumeLoad = now
        // La pareja puede haber cambiado en otro dispositivo, y lo pendiente sube ahora. A la vez que los datos: no los retrasa.
        profile?.let { colores.carga(it.id) }
        model.load()
    }

    companion object {
        /** Lo mínimo entre dos recargas al volver a primer plano. */
        const val RESUME_INTERVAL_MS = 30_000L
    }

    /** Mientras la app está abierta: si la sesión se pierde (el servidor rechaza el refresco), vuelve al login. */
    suspend fun watchSession() {
        backend.sessionEnded.collect {
            if (state == State.Loading || state == State.SignedOut) return@collect
            salirEnEsteDispositivo(rechazada = true)
            signOutNotice = AppError.NotSignedIn.message
        }
    }

    /**
     * Sólo AppError.NotSignedIn (no hay sesión o el servidor la rechaza) lleva al login.
     * Cualquier otro fallo no descarta la sesión guardada: se lanza como AppError para avisar y,
     * si aún no había un hogar abierto, se pasa a «sin conexión» con reintento.
     */
    suspend fun refresh() {
        signOutNotice = null
        val quien = cuenta
        var usuario: String? = null
        var rechazada = false
        val next = try {
            usuario = backend.currentUserId()
            if (usuario == null) {
                // Supabase borra la sesión guardada cuando rechaza el refresco: no se sabe si fue un rechazo o se salió. Lo
                // decide lo que se apuntó aquí: si la cuenta que tenía la sesión no llegó a salir, es un rechazo (ORC-555).
                rechazada = avisosDeCuenta.teniaSesion
                State.SignedOut
            } else {
                isOpening = true
                val profile = backend.myProfile()
                val homes = backend.households()
                // Si falla (sin red, o un servidor que aún no tiene la función) no se bloquea la entrada: no se enseña la lista.
                val anteriores = try {
                    backend.removedHouseholds()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
                if (cuenta != quien) return
                // Antes de cargar nada: los avisos que programe esta carga ya son de esta cuenta.
                avisosDeCuenta.entra(profile.id, alArrancar)
                alArrancar = false
                households = homes
                removedHouseholds = anteriores
                val elegido = hogarElegido(profile.id)
                val home = homes.firstOrNull { it.id == elegido } ?: homes.firstOrNull { it.id == profile.defaultHouseholdId } ?: homes.firstOrNull()
                if (home != null) State.Ready(profile, home) else State.NeedsHousehold(profile)
            }
        } catch (e: AppError.NotSignedIn) {
            rechazada = true
            State.SignedOut
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Cualquier otro fallo, también uno no previsto, se enseña en vez de cerrar la app.
            val error = e as? AppError ?: AppError.Unknown("app")
            // Sin red no se puede saber. Si se borró y la app se cerró antes de enterarse, la sesión guardada aún parece buena.
            // Con el turno cogido: mientras se pregunta no se puede salir y entrar con otra cuenta, que sería la que se cerrara.
            if (error != AppError.Network) {
                turno.withLock { if (cuenta == quien && olvidaSiNoExiste()) cuentaBorrada(usuario) }
            }
            // Mientras se cargaba se salió, se borró o se entró con otra cuenta: esto ya no es de nadie.
            if (cuenta != quien) return
            // Con un hogar ya abierto se queda donde estaba; quien llamó enseña el aviso.
            if (state !is State.Ready) state = State.Offline(error.message)
            throw error
        }
        if (cuenta != quien) return
        // También al arrancar: si la app se cerró a mitad de salir, los avisos de esa cuenta seguían programados.
        // Si es el servidor quien rechaza la sesión, sigue guardada y puede volver a valer: se cambia de pantalla y se apagan
        // sus avisos, que se encienden si vuelve la misma cuenta (ORC-555).
        if (next == State.SignedOut && !rechazada) return salirEnEsteDispositivo()
        if (rechazada) alRechazarse()
        if (next is State.Ready) {
            // Se carga antes de cambiar de estado para que Inicio no aparezca a ceros. Otro día de inicio del mes
            // también da modelos nuevos: presupuestos e informes van por otros periodos.
            if (finance?.household?.id != next.household.id || finance?.household?.monthStartDay != next.household.monthStartDay) {
                val model = FinanceModel(next.household, financeService, today, avisosDe(quien), panelAbierto(next.profile.id, next.household.id))
                if (state == State.Loading) opening = model
                model.load()
                if (cuenta != quien) return
                // Ahora y no al pedirlo: mientras cargaba, la pantalla de antes seguía apuntando lo que enseñaba.
                if (finance?.household?.id != next.household.id) UltimoVisto.olvida()
                finance = model
            }
        } else {
            UltimoVisto.olvida()
            finance = null
        }
        opening = null
        state = next
        // Después de enseñar la app, que ya sale con la última pareja de esta cuenta: la de la cuenta llega por detrás, sin que
        // quien llamó espere.
        when (next) {
            is State.Ready -> colores.carga(next.profile.id)
            is State.NeedsHousehold -> colores.carga(next.profile.id)
            // El servidor rechazó la sesión: sin sesión, «Original».
            State.SignedOut -> colores.alSalir()
            else -> {}
        }
        // Lo que la IA guarda de cada cuenta (permiso, clave elegida) va con su id: otra cuenta no lo hereda.
        when (next) {
            is State.Ready -> ia.cuenta = next.profile.id
            is State.NeedsHousehold -> ia.cuenta = next.profile.id
            State.SignedOut -> ia.cuenta = null
            else -> {}
        }
    }

    suspend fun signIn(username: String, password: String) {
        val usuario = Username.parse(username, forSignIn = true).getOrThrow()
        turno.withLock {
            // Antes de cambiar el token: lo que fuera por la IA de la cuenta de antes se corta aquí, y una clave sin cuenta
            // (de antes de ORC-550) no pasa a esta.
            ia.entraOtraVez()
            val id = backend.signIn(usuario, password)
            cuenta++
            // Si es la cuenta dueña de los avisos dormidos, se encienden ya: aunque la carga falle por la red, no se queda sin
            // ellos hasta reabrir la app (ORC-555).
            avisosDeCuenta.vuelve(id)
            // La cuenta que llegue no es la de la sesión con que se abrió la app.
            alArrancar = false
        }
        refresh()
    }

    suspend fun signUp(form: SignUpForm) {
        form.firstIssue?.let { throw AppError.InvalidInput(it) }
        val usuario = Username.parse(form.username).getOrThrow()
        turno.withLock {
            // Antes de cambiar el token: lo que fuera por la IA de la cuenta de antes se corta aquí, y una clave sin cuenta
            // (de antes de ORC-550) no pasa a esta.
            ia.entraOtraVez()
            backend.signUp(usuario, form.password, form.trimmedDisplayName)
            cuenta++
            // La cuenta que llegue no es la de la sesión con que se abrió la app.
            alArrancar = false
        }
        refresh()
    }

    /** Oculta o enseña los importes, también en los avisos ya programados (ORC-443). */
    fun setIncognito(on: Boolean) {
        Vista.setIncognito(on)
        if (on) notifier.hideAmounts() else finance?.reschedule()
    }

    /** La contraseña se ha cambiado, para decirlo en Ajustes aunque su diálogo ya no esté. */
    var passwordChanged by mutableStateOf(false)
        private set

    /** Por qué no se pudo cambiar la contraseña o borrar la cuenta, si la pantalla que lo pidió ya no está para decirlo. */
    var accountError by mutableStateOf<String?>(null)
        private set

    /** Lo de antes ya se ha visto. */
    fun forgetAccountResult() {
        passwordChanged = false
        accountError = null
    }

    /**
     * Cambiar la contraseña y borrar la cuenta: terminan aunque se cierre el diálogo o se salga de la pantalla (ORC-450).
     * Si al llegarle el turno ya no está abierta la cuenta que lo pidió, no se hace nada.
     */
    private suspend fun cambioDeCuenta(block: suspend () -> Unit) {
        val quien = cuenta
        escritura({ if (cuenta == quien) accountError = (it as? AppError)?.message ?: AppError.Unknown("app").message }) {
            turno.withLock {
                if (cuenta != quien) return@withLock
                forgetAccountResult()
                block()
            }
        }
    }

    /** La sesión de este dispositivo sigue abierta; el servidor cierra las de los demás. */
    suspend fun changePassword(form: ChangePasswordForm) {
        form.firstIssue?.let { throw AppError.InvalidInput(it) }
        val quien = cuenta
        cambioDeCuenta {
            backend.changePassword(form.currentPassword, form.newPassword)
            // Si la sesión se perdió mientras tanto, no se le dice a quien entre después.
            passwordChanged = cuenta == quien
        }
    }

    /** Se guarda en el perfil, así sigue a la persona en sus otros dispositivos. */
    suspend fun setTheme(theme: AppTheme) {
        val actual = profile ?: return
        val nuevo = backend.updateProfile(actual.displayName, theme)
        state = when (val s = state) {
            is State.Ready -> s.copy(profile = nuevo)
            is State.NeedsHousehold -> s.copy(profile = nuevo)
            else -> s
        }
    }

    /** Nombre visible: vacío vuelve al nombre de usuario; como al crear la cuenta, como mucho 60 caracteres. */
    suspend fun setDisplayName(name: String) {
        val actual = profile ?: return
        val nuevo = backend.updateProfile(SignUpForm(displayName = name).trimmedDisplayName, actual.theme)
        state = when (val s = state) {
            is State.Ready -> s.copy(profile = nuevo)
            is State.NeedsHousehold -> s.copy(profile = nuevo)
            else -> s
        }
    }

    /** Si el cierre no llegó al servidor. Este dispositivo ya está desconectado; el aviso se ve en la pantalla de entrar. */
    var signOutNotice by mutableStateOf<String?>(null)
        private set

    /** Espera a lo que esté en marcha con la cuenta y termina aunque se salga de la pantalla. */
    suspend fun signOut() {
        val quien = cuenta
        val yaDicho = accountError
        escritura {
            turno.withLock {
                // Se esperaba a un borrado que salió bien: ya no hay nada que cerrar.
                if (cuenta != quien) return@withLock
                // Lo pedido antes ha fallado mientras se esperaba; después de salir ya no habría dónde decirlo.
                val pendiente = accountError?.takeIf { yaDicho == null }?.let { "No se ha hecho el último cambio que pediste en tu cuenta. $it" }
                // Antes de cerrarla: si la app muere sin sesión y sin haber borrado, al volver se sabe que se salió.
                avisosDeCuenta.vaASalir()
                val fallo = try {
                    backend.signOut()
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    "No se ha podido cerrar la sesión en el servidor. " + ((e as? AppError)?.message ?: AppError.Unknown("app").message)
                }
                // Se borra aunque el servidor no haya contestado: el dispositivo ya no es de esa cuenta.
                salirEnEsteDispositivo()
                signOutNotice = listOfNotNull(pendiente, fallo).joinToString(" ").ifEmpty { null }
            }
        }
    }

    /**
     * Borra la cuenta en el servidor y, si ha ido bien, lo que queda de ella en este dispositivo (ORC-74).
     * Si falla (contraseña equivocada, sin red) no se borra nada y la sesión sigue como estaba.
     */
    suspend fun deleteAccount(currentPassword: String) {
        val usuario = profile?.id
        cambioDeCuenta {
            // Antes de borrarla, como al cerrar sesión: si la app muere con la cuenta ya borrada, al volver no se toma por un
            // rechazo y se borra lo suyo (ORC-555).
            avisosDeCuenta.vaASalir()
            try {
                backend.deleteAccount(currentPassword)
            } catch (e: CancellationException) {
                avisosDeCuenta.sigue()
                throw e
            } catch (e: Exception) {
                // La respuesta pudo perderse con la cuenta ya borrada; al reintentar, la contraseña tampoco valdría.
                if (!olvidaSiNoExiste()) {
                    // No se ha borrado (sin red, contraseña equivocada): la sesión sigue y no se pierde nada suyo.
                    avisosDeCuenta.sigue()
                    throw e
                }
            }
            cuentaBorrada(usuario)
        }
    }

    /**
     * true solo si el servidor dice que la cuenta de esta sesión ya no existe, y entonces borra la sesión guardada.
     * Si no contesta no se sabe: false.
     */
    private suspend fun olvidaSiNoExiste(): Boolean {
        val existe = try {
            backend.accountExists()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            true
        }
        if (existe) return false
        avisosDeCuenta.vaASalir()
        try {
            backend.signOut()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // El servidor ya no conoce esa sesión; la guardada se borra igual.
        }
        return true
    }

    /** La cuenta ya no existe en el servidor: que no quede nada de ella en este dispositivo. */
    private fun cuentaBorrada(usuario: String?) {
        salirEnEsteDispositivo()
        usuario?.let(olvidaHogar)
        // Si [watchSession] vio antes la sesión borrada, que no quede su aviso de «sesión caducada».
        signOutNotice = null
    }

    /**
     * Lo que queda de la cuenta en este dispositivo: avisos, exportados, la clave de Anthropic y lo cargado en memoria. Deja la
     * app sin sesión. Si el servidor ha [rechazada] la sesión, sus avisos y preferencias se guardan apagados, y la clave y lo
     * de la IA se quedan atados a su cuenta: al volver la misma persona los tiene y otra no los ve (ORC-550 y ORC-555).
     */
    private fun salirEnEsteDispositivo(rechazada: Boolean = false) {
        cuenta++
        if (rechazada) {
            // Sin vaciar los pendientes: al volver la misma cuenta, los de tarjetas, préstamos e inversiones siguen ahí.
            alRechazarse()
            ia.cuenta = null
        } else {
            notifier.replaceReminders(emptyList())
            avisosDeCuenta.borra()
            ia.borra()
        }
        borrarLocal()
        finance = null
        households = emptyList()
        removedHouseholds = emptyList()
        forgetAccountResult()
        colores.alSalir()
        state = State.SignedOut
    }

    /**
     * Los avisos de unas finanzas de la cuenta [quien]. Lo que programe una carga que acaba después de salir o de entrar otra
     * cuenta no se guarda: ya no es de quien tiene la sesión (ORC-555).
     */
    private fun avisosDe(quien: Int): Notifier = object : Notifier by notifier {
        override fun replaceReminders(reminders: List<PlannedReminder>, prefix: String) {
            if (cuenta == quien) notifier.replaceReminders(reminders, prefix)
        }

        override fun hideAmounts() {
            if (cuenta == quien) notifier.hideAmounts()
        }

        override fun budgetAlerts(alerts: List<BudgetAlert>) {
            if (cuenta == quien) notifier.budgetAlerts(alerts)
        }
    }

    /** El servidor rechaza la sesión: nada de esa cuenta sale ni queda a mano de quien entre después. */
    private fun alRechazarse() {
        alArrancar = false
        avisosDeCuenta.rechazada()
        borrarExportados()
    }

    suspend fun createHousehold(name: String) {
        backend.createHousehold(name)
        refresh()
    }

    /** Tras unirse se abre el hogar nuevo; si ya tenía otro, sigue en los dos y puede volver a él con [open]. */
    suspend fun join(code: InviteCode) {
        val joined = backend.acceptInvite(code)
        pendingInvite = null
        profile?.let { eligeHogar(it.id, joined.id) }
        refresh()
    }

    /**
     * Abre otro de sus hogares y lo recuerda en este dispositivo. Las finanzas son nuevas y se cargan antes de
     * cambiar de estado: nada del hogar anterior se ve con el nuevo.
     */
    suspend fun open(household: Household) {
        val s = state as? State.Ready ?: return
        if (s.household.id == household.id || households.none { it.id == household.id }) return
        eligeHogar(s.profile.id, household.id)
        refresh()
    }

    /** Sólo el dueño. No cambia ningún dato guardado: las finanzas se rehacen y todo se recalcula con los meses nuevos. */
    suspend fun setMonthStartDay(day: Int) {
        val h = household ?: return
        val updated = backend.setMonthStartDay(h.id, day)
        households = households.map { if (it.id == updated.id) updated else it }
        val s = state
        if (s is State.Ready && s.household.id == updated.id) {
            val nuevo = FinanceModel(updated, financeService, today, avisosDe(cuenta), panelAbierto(s.profile.id, updated.id)).also { it.load() }
            // Si mientras cargaba se abrió otro hogar, no se pisa.
            val ahora = state
            if (ahora is State.Ready && ahora.household.id == updated.id) {
                finance = nuevo
                state = ahora.copy(household = updated)
            }
        }
    }

    /** Sólo el dueño; el nombre nuevo se ve enseguida en la app. */
    suspend fun renameHousehold(household: Household, name: String) {
        val renamed = backend.renameHousehold(household.id, name)
        val s = state
        households = households.map { if (it.id == renamed.id) renamed else it }
        if (s is State.Ready && s.household.id == renamed.id) {
            finance?.household = renamed
            state = s.copy(household = renamed)
        }
    }

    suspend fun leaveHousehold(household: Household) {
        backend.leave(household.id)
        refresh()
    }
}

val LocalSession = staticCompositionLocalOf<Session> { error("Sin sesión") }
