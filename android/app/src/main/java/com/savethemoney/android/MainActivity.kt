package com.savethemoney.android

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.savethemoney.android.data.AppTheme
import com.savethemoney.android.data.Backend
import com.savethemoney.android.data.ClaveIa
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.InMemoryBackend
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.InviteCode
import com.savethemoney.android.data.SupabaseBackend
import com.savethemoney.android.data.SupabaseFinance
import com.savethemoney.android.data.TransporteKtor
import com.savethemoney.android.data.TransporteServidor
import com.savethemoney.android.data.TransporteSupabase
import com.savethemoney.android.ui.Bloqueo
import com.savethemoney.android.ui.IaModel
import com.savethemoney.android.ui.LocalDeshacer
import com.savethemoney.android.ui.LocalNotifier
import com.savethemoney.android.ui.LocalPantallaSegura
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.LocalSinGuardar
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.OpenPanel
import com.savethemoney.android.ui.PreguntaSinGuardar
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.Session
import com.savethemoney.android.ui.TapaBloqueo
import com.savethemoney.android.ui.borrarExportados
import com.savethemoney.android.ui.components.LocalFuenteCristal
import com.savethemoney.android.ui.components.LocalHayCristal
import com.savethemoney.android.ui.components.TeclaEscape
import com.savethemoney.android.ui.components.fuenteCristal
import com.savethemoney.android.ui.components.recuerdaFuenteCristal
import com.savethemoney.android.ui.movimiento.CapaDinero
import com.savethemoney.android.ui.movimiento.Dinero
import com.savethemoney.android.ui.movimiento.LocalDinero
import com.savethemoney.android.ui.movimiento.LocalPaso
import com.savethemoney.android.ui.movimiento.PasoDePantalla
import com.savethemoney.android.ui.movimiento.PrimeraVez
import com.savethemoney.android.ui.movimiento.UltimoVisto
import com.savethemoney.android.ui.screens.PanelAbriendo
import com.savethemoney.android.ui.screens.ScreenFor
import com.savethemoney.android.ui.screens.SinConexion
import com.savethemoney.android.ui.screens.UnirseDesdeEnlace
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmTheme
import com.savethemoney.android.ui.theme.StmType
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var session: Session
    private var cancelaDesbloqueo: CancellationSignal? = null

    /** Android 9: no hay diálogo con huella y código, se pide el código con la pantalla del sistema. */
    private val confirmaCodigo = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        Bloqueo.app.terminaAutenticar(it.resultCode == RESULT_OK)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        TeclaEscape.recoge(this)
        // Las capturas de pantalla no pasan por aquí: tienen su actividad en src/debug (CapturasActivity).
        session = (application as StmApp).session()
        // Antes de pintar nada y de abrir el enlace: si el bloqueo está activado, la app sale ya bloqueada.
        Bloqueo.app.load(getSharedPreferences("ajustes", MODE_PRIVATE), Bloqueo.seguro(this))
        if (savedInstanceState == null) {
            handleLink(intent)
        } else if (session.pendingInvite == null) {
            // Al recrearse, el enlace con que se abrió ya se ha atendido. Si Android cerró la app con él en espera, sigue esperando.
            savedInstanceState.getString(INVITACION)?.let(InviteCode::parse)?.let { session.invitacion.llega(it, yaPreguntada = true) }
        }
        val ajustes = getSharedPreferences("ajustes", MODE_PRIVATE)
        com.savethemoney.android.ui.Vista.load(ajustes)
        // Al girar el móvil se queda la que había: lo que solo está en memoria también ha entrado ya hoy.
        if (PrimeraVez.app == null) PrimeraVez.app = PrimeraVez({ ajustes.getString(PrimeraVez.CLAVE, null) }) { ajustes.edit { putString(PrimeraVez.CLAVE, it) } }
        setContent {
            val prefs = remember { getSharedPreferences("ajustes", MODE_PRIVATE) }
            // Hasta que carga el perfil se usa el último tema, para que no parpadee al abrir.
            val theme = session.profile?.theme ?: AppTheme.entries.firstOrNull { it.name == prefs.getString("tema", null) } ?: AppTheme.System
            val dark = when (theme) {
                AppTheme.Light -> false
                AppTheme.Dark -> true
                AppTheme.System -> isSystemInDarkTheme()
            }
            SideEffect {
                prefs.edit().putString("tema", theme.name).apply()
                WindowCompat.getInsetsController(window, window.decorView).run {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            // Tapa la app en recientes y no deja hacer capturas con el bloqueo activado o con la clave de Anthropic en pantalla.
            val pantallaSegura = Bloqueo.app.activo || session.ia.conClaveEnPantalla
            SideEffect {
                if (pantallaSegura) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            StmTheme(dark, session.colores.pareja) {
                val bloqueada = Bloqueo.app.bloqueada
                val foco = LocalFocusManager.current
                // Que el teclado no siga escribiendo en el formulario de debajo (lo escrito se conserva).
                LaunchedEffect(bloqueada) { if (bloqueada) foco.clearFocus(force = true) }
                Box(Modifier.fillMaxSize()) {
                    // Bloqueada, lo de debajo no se lee con TalkBack ni se alcanza con el teclado.
                    Box(if (bloqueada) Modifier.sinAlcance {} else Modifier) {
                        val scope = rememberCoroutineScope()
                        val dinero = remember { Dinero(scope) }
                        CompositionLocalProvider(LocalSession provides session, LocalDinero provides dinero, LocalPantallaSegura provides pantallaSegura) {
                            App()
                            CapaDinero(dinero)
                        }
                    }
                    TapaBloqueo(bloqueada, ::pedirDesbloqueo)
                }
            }
        }
    }

    /** Al volver a la app, lo que haya apuntado la pareja; si estaba «sin conexión», se reintenta. */
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { session.resume(SystemClock.elapsedRealtime()) }
    }

    override fun onStart() {
        super.onStart()
        if (Bloqueo.app.alVolver(SystemClock.elapsedRealtime(), Bloqueo.seguro(this))) {
            window.decorView.post { pedirDesbloqueo() }
        }
    }

    override fun onStop() {
        super.onStop()
        // Al recrear la actividad (tema, tamaño de letra) la edición sigue.
        if (!isChangingConfigurations) session.finance?.dashboards?.let { lifecycleScope.launch { it.saveOnLeave() } }
        Bloqueo.app.alSalir(SystemClock.elapsedRealtime())
    }

    /** Si la actividad se recrea con el diálogo abierto, que el botón «Desbloquear» vuelva a funcionar. */
    override fun onDestroy() {
        cancelaDesbloqueo?.cancel()
        Bloqueo.app.terminaAutenticar(false)
        super.onDestroy()
    }

    /** Huella o cara y, si no hay o falla, el PIN, patrón o contraseña del dispositivo. */
    private fun pedirDesbloqueo() {
        if (!Bloqueo.app.empiezaAutenticar(Bloqueo.seguro(this))) return
        val titulo = getString(R.string.bloqueo_desbloquea_save_the_money)
        if (Build.VERSION.SDK_INT >= 29) {
            val prompt = BiometricPrompt.Builder(this).setTitle(titulo)
            if (Build.VERSION.SDK_INT >= 30) {
                prompt.setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
            } else {
                @Suppress("DEPRECATION")
                prompt.setDeviceCredentialAllowed(true)
            }
            val cancela = CancellationSignal().also { cancelaDesbloqueo = it }
            prompt.build().authenticate(
                cancela,
                mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = Bloqueo.app.terminaAutenticar(true)

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = Bloqueo.app.terminaAutenticar(false)
                },
            )
        } else {
            @Suppress("DEPRECATION")
            val intent = getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent(titulo, null)
            // Sin código no hay nada que pedir: nunca deja fuera.
            if (intent == null) Bloqueo.app.terminaAutenticar(true) else confirmaCodigo.launch(intent)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(INVITACION, session.pendingInvite?.value)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    /** Enlace de invitación savethemoney://unirse/4K9Q2X: queda pendiente para la pantalla «Tu hogar». */
    private fun handleLink(intent: Intent) {
        val code = intent.dataString?.let(InviteCode::parse) ?: return
        // Con la app bloqueada, el enlace espera a que se desbloquee.
        Bloqueo.app.cuandoAbierta(SystemClock.elapsedRealtime(), Bloqueo.seguro(this)) { session.pendingInvite = code }
    }
}

private const val INVITACION = "invitacion"
private const val PANEL_ABIERTO = "panel_abierto_"
private const val HOGAR_ABIERTO = "hogar_abierto_"

/** Una sola sesión por proceso, para que sobreviva a girar la pantalla o recrear la actividad. */
class StmApp : android.app.Application() {
    private var session: Session? = null

    override fun onCreate() {
        super.onCreate()
        // Lo exportado en una sesión anterior no debe seguir en la caché.
        borrarExportados(this)
        // Si la app murió mientras apagaba o borraba los avisos de una cuenta, se termina ahora (ORC-555).
        com.savethemoney.android.ui.AvisosPorCuenta(LocalNotifier(this)).terminaLoPendiente()
    }

    fun session(): Session = session ?: run {
        val demo = BuildConfig.SUPABASE_ANON_KEY.isBlank() || BuildConfig.SUPABASE_URL.isBlank()
        val backend: Backend
        val finance: FinanceService
        // La IA compartida (ORC-550). En modo demo no hay servidor: nunca se le llama.
        var servidorIa: TransporteServidor? = null
        if (demo) {
            backend = InMemoryBackend()
            finance = InMemoryFinance(backend)
        } else {
            val remote = SupabaseBackend(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY)
            backend = remote
            finance = SupabaseFinance(remote)
            servidorIa = TransporteSupabase(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY, remote.client.auth)
        }
        val avisos = LocalNotifier(this)
        // El hogar elegido se recuerda por persona en este dispositivo, con el resto de ajustes.
        val ajustes = getSharedPreferences("ajustes", MODE_PRIVATE)
        Session(
            backend, finance, isDemo = demo, notifier = avisos,
            avisosDeCuenta = com.savethemoney.android.ui.AvisosPorCuenta(avisos),
            borrarExportados = { borrarExportados(this) },
            borrarLocal = {
                borrarExportados(this)
                UltimoVisto.olvida()
                PrimeraVez.app?.olvida()
                // La clave lleva los ids de la persona y de sus hogares.
                ajustes.edit {
                    ajustes.all.keys.filter { it.startsWith(PANEL_ABIERTO) }.forEach { remove(it) }
                    remove(PrimeraVez.CLAVE)
                }
            },
            hogarElegido = { usuario -> ajustes.getString("$HOGAR_ABIERTO$usuario", null) },
            eligeHogar = { usuario, hogar -> ajustes.edit { putString("$HOGAR_ABIERTO$usuario", hogar) } },
            olvidaHogar = { usuario ->
                ajustes.edit {
                    remove("$HOGAR_ABIERTO$usuario")
                    remove("pareja.$usuario")
                    remove("pareja_pendiente.$usuario")
                }
            },
            panelAbierto = { usuario, hogar ->
                val clave = "$PANEL_ABIERTO${usuario}_$hogar"
                OpenPanel({ ajustes.getString(clave, null) }) { ajustes.edit { putString(clave, it) } }
            },
            ia = IaModel(ClaveIa.de(this), TransporteKtor(), servidorIa, ClaveIa.almacen(this, IaModel.ARCHIVO_CUENTA)),
            // En modo demo las cuentas se pierden al cerrar: sus colores también.
            almacenColores = if (demo) com.savethemoney.android.ui.AlmacenColoresEnMemoria() else com.savethemoney.android.ui.AlmacenColoresEnAjustes(ajustes),
            // El hilo principal, que no se cancela con ninguna pantalla: un guardado termina aunque se salga de «Colores».
            coloresScope = kotlinx.coroutines.MainScope(),
        ).also { session = it }
    }
}

/** Raíz: sin sesión lleva a «Iniciar sesión» (01), sin hogar a «Tu hogar» (03) y con hogar a «Inicio» (04). */
@Composable
fun App() {
    val session = LocalSession.current
    val nav = rememberSaveable(saver = Nav.Saver) { Nav(Route.IniciarSesion) }
    LaunchedEffect(Unit) { session.start() }
    LaunchedEffect(Unit) { session.watchSession() }
    // Con sesión guardada se va derecho al panel, sin pasar por «Iniciar sesión». Si luego no vale, lo corrige lo de debajo.
    LaunchedEffect(session.isOpening) {
        if (session.isOpening && session.state == Session.State.Loading && nav.current.screen in 1..3) nav.reset(Route.Inicio)
    }
    LaunchedEffect(session.state) {
        when (session.state) {
            Session.State.Loading -> Unit
            Session.State.SignedOut -> if (nav.current.screen !in 1..2) nav.reset(Route.IniciarSesion)
            is Session.State.Offline -> Unit
            is Session.State.NeedsHousehold -> nav.reset(Route.TuHogar)
            is Session.State.Ready -> if (nav.current.screen in 1..3) nav.reset(Route.Inicio)
        }
    }
    // Se pide el permiso cuando hay algo de lo que avisar, no al abrir la app.
    val activity = LocalContext.current as ComponentActivity
    val hayAvisos = session.finance?.planning?.activeSeries.orEmpty().any { it.remindDaysBefore != null } ||
        session.finance?.cards?.terms.orEmpty().values.any { it.remindDaysBefore != null || it.alertPercent != null }
    LaunchedEffect(hayAvisos) {
        val permiso = Manifest.permission.POST_NOTIFICATIONS
        if (hayAvisos && Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(permiso) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(permiso), 1)
        }
    }
    if (session.state == Session.State.Loading) {
        // Si Android cerró la app en otra pantalla, se vuelve a ella: el panel no pinta nada ahí.
        if (session.isOpening && (nav.current == Route.Inicio || nav.current.screen in 1..3)) Abriendo(session) else Box(Modifier.fillMaxSize().background(Stm.colors.surface))
        return
    }
    (session.state as? Session.State.Offline)?.let {
        SinConexion(it.message)
        return
    }
    val dinero = LocalDinero.current
    LaunchedEffect(nav.stack) { dinero?.cambiaLaPantalla() }
    BackHandler(enabled = nav.canGoBack) { nav.back() }
    // Lo que desenfoca el diálogo de «Salir sin guardar», que es otra ventana (ORC-532). Solo se graba si hay cambios sin guardar,
    // que es cuando puede salir: así ya está grabado cuando se abre, aunque esa ventana se pinte antes que la de la app.
    val fuente = recuerdaFuenteCristal()
    val conCambios by remember(nav) { derivedStateOf { nav.sinGuardar.hayCambios() } }
    Column(Modifier.fillMaxSize().fuenteCristal(fuente.takeIf { LocalHayCristal.current && conCambios }).background(Stm.colors.surface)) {
        if (session.isDemo) AvisoDemo()
        Box(Modifier.weight(1f)) {
            // Cada pantalla mueve lo suyo: la barra de abajo se queda quieta.
            val conBarra = remember { booleanArrayOf(false) }
            AnimatedContent(EnPantalla(nav.current, hogarDe(session, nav)), transitionSpec = { EnterTransition.None togetherWith ExitTransition.None using null }, label = "pantalla") { vista ->
                CompositionLocalProvider(
                    LocalPaso provides remember { PasoDePantalla(this, { nav.lado }, conBarra) },
                    LocalDeshacer provides session.finance?.deshacer,
                    LocalSinGuardar provides nav.sinGuardar,
                ) { ScreenFor(vista.ruta, nav) }
            }
            // Un enlace de invitación con un hogar ya abierto: nunca se une solo, pregunta antes.
            if (session.state is Session.State.Ready) InvitacionDeEnlace(session, nav)
        }
    }
    CompositionLocalProvider(LocalFuenteCristal provides fuente) { PreguntaSinGuardar(nav.sinGuardar) }
}

/** Nunca se une solo ni sale encima de un formulario: antes se cierra, como dice [Invitacion]. */
@Composable
private fun BoxScope.InvitacionDeEnlace(session: Session, nav: Nav) {
    val invitacion = session.invitacion
    LaunchedEffect(invitacion, nav) {
        snapshotFlow { Triple(invitacion.paso(nav.sinGuardar, Bloqueo.app.bloqueada), invitacion.codigo, nav.sinGuardar.vivos) }
            .collect { invitacion.mira(nav, Bloqueo.app.bloqueada) }
    }
    if (invitacion.sale) UnirseDesdeEnlace()
}

/** Lo que se ve: con otro [hogar], la misma ruta es otra pantalla y ninguna cifra rueda desde las del anterior. */
private data class EnPantalla(val ruta: Route, val hogar: String?)

/** El hogar abierto. Mientras no hay ninguno se queda el último, para no crear otra vez la pantalla al cerrar sesión. */
@Composable
private fun hogarDe(session: Session, nav: Nav): String? {
    val ultimo = remember { arrayOfNulls<String>(1) }
    session.finance?.household?.id?.let { ultimo[0] = it }
    // Al entrar en la cuenta el hogar llega con el formulario todavía a la vista.
    return ultimo[0].takeIf { nav.current.screen !in 1..3 }
}

/** El panel mientras llegan los datos al abrir la app: con su forma, pero aún sin nada que tocar. */
@Composable
private fun Abriendo(session: Session) = Column(Modifier.fillMaxSize()) {
    if (session.isDemo) AvisoDemo()
    val cargando = stringResource(R.string.comun_cargando)
    Box(Modifier.weight(1f)) {
        Box(Modifier.sinAlcance { contentDescription = cargando }) { PanelAbriendo(session.opening) }
        // Encima, para que los toques no lleguen a los botones.
        Box(Modifier.matchParentSize().pointerInput(Unit) {})
    }
}

/** Se ve, pero ni TalkBack lo lee ni se llega con el teclado. [lee]: lo que dice en su lugar. */
private fun Modifier.sinAlcance(lee: SemanticsPropertyReceiver.() -> Unit) =
    clearAndSetSemantics(lee).focusProperties { onEnter = { cancelFocusChange() } }.focusGroup()

/** Modo demo (sin Supabase en la compilación de depuración): avisa de que nada se guarda. */
@Composable
private fun AvisoDemo() {
    Text(
        stringResource(R.string.app_modo_demo),
        Modifier.fillMaxWidth().background(Stm.colors.errorContainer).statusBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp),
        color = Stm.colors.onErrorContainer,
        style = StmType.bodySmall,
        textAlign = TextAlign.Center,
    )
}
