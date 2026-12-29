package com.savethemoney.android

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.AiRequest
import com.savethemoney.android.data.Budget
import com.savethemoney.android.data.BudgetCategory
import com.savethemoney.android.data.BudgetGroup
import com.savethemoney.android.data.CardInstallment
import com.savethemoney.android.data.CardPaymentMode
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.ClaveIa
import com.savethemoney.android.data.CreditCardTerms
import com.savethemoney.android.data.CreditScore
import com.savethemoney.android.data.CsvImporter
import com.savethemoney.android.data.CsvMapping
import com.savethemoney.android.data.CsvTable
import com.savethemoney.android.data.Goal
import com.savethemoney.android.data.GoalContribution
import com.savethemoney.android.data.GoalKind
import com.savethemoney.android.data.Holding
import com.savethemoney.android.data.InMemoryBackend
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.InvestmentKind
import com.savethemoney.android.data.InvestmentPlan
import com.savethemoney.android.data.InvestmentTrade
import com.savethemoney.android.data.InviteCode
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.Orbita
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.RecurringSeries
import com.savethemoney.android.data.RespuestaHttp
import com.savethemoney.android.data.TransporteIa
import com.savethemoney.android.data.Username
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.IaModel
import com.savethemoney.android.ui.ImportacionCsv
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.Session
import com.savethemoney.android.ui.components.TeclaEscape
import com.savethemoney.android.ui.parejaDe
import com.savethemoney.android.ui.screens.SCREEN_COUNT
import com.savethemoney.android.ui.screens.ScreenFor
import com.savethemoney.android.ui.theme.Pareja
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger

/**
 * Solo depuración: abre la pantalla N del diseño con datos de muestra, para tools/capturar.sh.
 * adb shell am start -n com.savethemoney.android/.CapturasActivity --ei pantalla 14
 * Extras: --es pareja chicle (la otra pareja de colores) y --ez ocultos true (los importes ocultos).
 *
 * Usa su propia sesión en memoria, con fecha fija: nunca la del usuario, ni su bloqueo, su vista,
 * sus avisos o el aviso de modo demo. Las pantallas no saben que es una captura.
 */
class CapturasActivity : ComponentActivity() {
    // Escape, antes que a nadie, a la pantalla de encima (ORC-532).
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean = TeclaEscape.atiende(event) || super.dispatchKeyEvent(event)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val pantalla = capturaPedida(BuildConfig.CAPTURAS, intent.getIntExtra("pantalla", 0))
        // Sin el gancho (-Pentrega), se cierra antes de leer nada más: ni la IA de mentira ni la clave.
        if (pantalla == null) {
            finish()
            return
        }
        iaCapturas = intent.getStringExtra("ia")
        if (intent.getBooleanExtra("claveReal", false)) claveCapturas = ClaveIa.de(applicationContext)
        // --es pareja chicle: la pantalla con esa pareja de colores (ORC-529), elegida como la elegiría Ana.
        parejaCapturas = parejaDe(intent.getStringExtra("pareja"))
        // --ez ocultos true: con los importes ocultos (ORC-531), como con «Ocultar importes» en Vista, que aquí no se lee.
        Money.display = Money.Display(hidesAmounts = intent.getBooleanExtra("ocultos", false))
        setContent {
            val dark = isSystemInDarkTheme()
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).run {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            StmTheme(dark, sesionCapturas.colores.pareja) {
                CompositionLocalProvider(LocalSession provides sesionCapturas) { Capturas(pantalla) }
            }
        }
    }
}

/** Pantalla que pide el extra de capturas, o nulo si el gancho no va compilado (-Pentrega) o el número no existe. */
internal fun capturaPedida(habilitado: Boolean, extra: Int): Int? =
    extra.takeIf { habilitado && (it in 1..SCREEN_COUNT || it in setOf(Route.ClaveIa.screen, Route.Apariencia.screen, Route.Colores.screen, Route.Pagos.screen)) }

/** Día que muestra el diseño. */
internal val CAPTURE_DAY: LocalDate = LocalDate.of(2026, 11, 5)

/** Una por proceso, como la de StmApp; tools/capturar.sh cierra la app antes de cada pantalla. */
private val sesionCapturas by lazy { sesionDeMuestra() }

internal fun sesionDeMuestra() = Session(
    InMemoryBackend(), InMemoryFinance(), isDemo = true, today = { CAPTURE_DAY },
    ia = claveCapturas?.let { IaModel(it, transporteCapturas()) } ?: IaModel.enMemoria(transporteCapturas()),
)

/** Con `--ez claveReal true`, la clave se guarda cifrada como en la app (para ver que se borra al salir). */
private var claveCapturas: ClaveIa? = null

/** La pareja de colores que pidió `--es pareja`. */
private var parejaCapturas = Pareja.Original

/** Girar recrea la actividad: lo de muestra se prepara una vez por proceso, como la sesión. */
private var preparada = false

@Composable
private fun Capturas(pantalla: Int) {
    val session = LocalSession.current
    var nav by remember { mutableStateOf<Nav?>(null) }
    LaunchedEffect(Unit) {
        if (preparada) {
            nav = Nav(if (pantalla == 32) Route.ImportarCsv() else rutaSinArgumentos(pantalla))
            return@LaunchedEffect
        }
        preparada = true
        seedSample(session)
        session.start()
        session.colores.elige(parejaCapturas)
        session.finance?.let { prepararIa(session, it, pantalla) }
        nav = Nav(session.finance?.let { prepararPantalla(it, pantalla) } ?: rutaSinArgumentos(pantalla))
    }
    val abierta = nav
    if (abierta == null) {
        Box(Modifier.fillMaxSize().background(Stm.colors.surface))
        return
    }
    BackHandler(enabled = abierta.canGoBack) { abierta.back() }
    AnimatedContent(abierta.current, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "pantalla") { route ->
        ScreenFor(route, abierta)
    }
}

/** La ruta de la pantalla [pantalla] con lo que el diseño enseña ya elegido o abierto, como la abriría la app al tocar. */
internal suspend fun prepararPantalla(finance: FinanceModel, pantalla: Int): Route {
    val primero = finance.recent.first()
    finance.categories.firstOrNull { it.name == "Comida" }?.let { finance.movementFilter = finance.movementFilter.copy(categoryId = it.id) }
    val visa = finance.accounts.first { it.name == "Visa" }
    return when (pantalla) {
        5 -> {
            // El aviso «Movimiento eliminado» con «Deshacer».
            finance.add(MovementDraft(finance.activeAccounts.first().id, primero.categoryId, CAPTURE_DAY, -350, "Café"))
            finance.delete(finance.recent.first { it.description == "Café" })
            Route.Movimientos
        }
        6 -> Route.Cuenta(finance.activeAccounts.first().id)
        // La ruta no lleva importes ni textos: el formulario sale con la cuenta elegida y lo demás vacío.
        7 -> Route.FormMovimiento(accountId = primero.accountId)
        8 -> Route.AccionesMovimiento(primero.id)
        34 -> Route.DetalleMovimiento(primero.id)
        9 -> Route.FormCuenta(kind = AccountKind.Savings)
        11 -> Route.Tarjeta(visa.id)
        12 -> Route.CondicionesTarjeta(visa.id)
        13 -> Route.AplazarCompra(visa.id, finance.recent.first { it.description == "Restaurante Sol" }.id)
        15 -> Route.EditarPresupuesto()
        21 -> Route.FormPagoFijo(finance.planning.series.first { it.name == "Streaming" }.id)
        23 -> Route.Meta(finance.planning.goals.first().id)
        24 -> Route.FormMeta(finance.planning.goals.first { it.name == "Viaje a Lisboa" }.id)
        26 -> Route.Activo(finance.investments.holdings.first { it.name == "Fondo indexado mundial" }.id)
        32 -> Route.ImportarCsv()
        43 -> {
            pagosDeLaOrbita(finance)
            Route.Pagos
        }
        else -> rutaSinArgumentos(pantalla)
    }
}

/**
 * Pagos (43) en «Próximos» (ORC-531): los casos de la Órbita en los 14 días desde [CAPTURE_DAY]. Uno vencido, dos para hoy,
 * dos el mismo día, uno justo a 14 días y siete en el plazo, uno más de los que se dibujan. Solo para esta pantalla: las demás
 * capturas no cambian.
 */
internal suspend fun pagosDeLaOrbita(finance: FinanceModel) {
    val serie = RecurringSeries("", finance.household.id, "", amountMinor = 0, startsOn = "", remindDaysBefore = 2)
    fun dia(dias: Long) = CAPTURE_DAY.plusDays(dias).toString()
    listOf(
        // Vencido: su día pasó y se pide desde antes, así que sigue por pagar.
        serie.copy(name = "Comunidad", kind = RecurringKind.Essential, amountMinor = 5_500, startsOn = dia(-4), pendingFrom = dia(-30)),
        serie.copy(name = "Seguro del coche", kind = RecurringKind.Essential, amountMinor = 32_400, startsOn = dia(0)),
        serie.copy(name = "Teléfono", amountMinor = 2_990, startsOn = dia(0)),
        serie.copy(name = "Música", amountMinor = 699, startsOn = dia(2)),
        serie.copy(name = "Revista", amountMinor = 450, startsOn = dia(4)),
        serie.copy(name = "Clases de inglés", amountMinor = 6_000, startsOn = dia(7)),
        serie.copy(name = "Seguro del hogar", kind = RecurringKind.Essential, amountMinor = 18_750, startsOn = dia(7)),
        serie.copy(name = "Préstamo", kind = RecurringKind.Essential, amountMinor = 27_300, startsOn = dia(Orbita.PLAZO.toLong())),
    ).forEach { finance.planning.save(it) }
}

/** Las pantallas que se abren sin elegir nada antes. */
internal fun rutaSinArgumentos(pantalla: Int): Route = Route.decode("$pantalla") ?: Route.IniciarSesion

/** Datos de muestra del diseño, solo en memoria: Ana y Leo comparten hogar y entra Ana. */
internal suspend fun seedSample(session: Session) {
    val backend = session.backend
    val finance = session.financeService
    if (backend.currentUserId() != null) return
    val password = "muestra-capturas"
    backend.signUp(Username.parse("ana").getOrThrow(), password, "Ana")
    val home = backend.createHousehold("Casa de Ana")
    val code = InviteCode.parse(backend.createInvite(home.id).code)!!
    backend.signOut()
    backend.signUp(Username.parse("leo").getOrThrow(), password, "Leo")
    backend.acceptInvite(code)
    backend.signOut()
    backend.signIn(Username.parse("ana").getOrThrow(), password)

    val categories = finance.categories(home.id)
    val comida = finance.createCategory(BudgetCategory("", home.id, "Comida", CategoryKind.Expense, BudgetGroup.Needs, "cart"))
    fun cat(name: String) = categories.first { it.name == name }.id
    // Saldos iniciales para que el total y cada cuenta den las cifras del diseño.
    val main = finance.createAccount(AccountDraft("Cuenta principal", AccountKind.Checking, 341258L - 114_475L - 27_000L), home.id)
    val card = finance.createAccount(AccountDraft("Tarjeta compartida", AccountKind.CreditCard), home.id)
    val visa = finance.createAccount(AccountDraft("Visa", AccountKind.CreditCard, -31200L + 19_835L), home.id)
    val cash = finance.createAccount(AccountDraft("Efectivo", AccountKind.Cash, 4_519_362L + 1_620L), home.id)
    val sample = listOf(
        MovementDraft(card.id, comida.id, CAPTURE_DAY, -6420, "Supermercado Día"),
        MovementDraft(cash.id, comida.id, CAPTURE_DAY, -380, "Panadería La Espiga"),
        MovementDraft(visa.id, comida.id, CAPTURE_DAY.minusDays(1), -8235, "Mercadona"),
        MovementDraft(cash.id, comida.id, CAPTURE_DAY.minusDays(1), -1240, "Frutería Lola"),
        MovementDraft(visa.id, comida.id, CAPTURE_DAY.minusDays(2), -5600, "Restaurante Sol"),
        MovementDraft(visa.id, cat("Transporte"), CAPTURE_DAY.minusDays(3), -6000, "Repsol"),
        MovementDraft(main.id, cat("Suministros"), CAPTURE_DAY.minusDays(2), -6120, "Luz"),
        MovementDraft(main.id, cat("Vivienda"), CAPTURE_DAY.minusDays(4), -85000, "Alquiler"),
        MovementDraft(main.id, cat("Compras"), CAPTURE_DAY.minusDays(4), -9405, "Compras varias"),
        MovementDraft(main.id, cat("Otros ingresos"), CAPTURE_DAY.minusDays(4), 27000, "Bizum familia"),
        MovementDraft(main.id, cat("Nómina"), CAPTURE_DAY.minusDays(4), 215000, "Nómina"),
    )
    val movimientos = sample.map { finance.addMovement(it, home.id) }
    val serie = RecurringSeries("", home.id, "", amountMinor = 0, startsOn = "", remindDaysBefore = 2)
    listOf(
        serie.copy(name = "Alquiler", kind = RecurringKind.Essential, amountMinor = 85_000, startsOn = "2026-12-01"),
        serie.copy(name = "Streaming", amountMinor = 1_299, startsOn = "2026-12-08", introMinor = 599, introCharges = 3),
        serie.copy(name = "Gimnasio", amountMinor = 3_990, startsOn = "2026-12-10"),
        serie.copy(name = "Agua", kind = RecurringKind.Essential, amountMinor = 4_210, startsOn = "2026-12-15", every = 2),
        serie.copy(name = "Nómina", kind = RecurringKind.Income, amountMinor = 215_000, startsOn = "2026-12-01"),
    ).forEach { finance.createRecurring(it) }
    val fondo = finance.createGoal(Goal("", home.id, "Fondo de emergencia", targetMinor = 600_000, startingMinor = 315_000, monthlyPlanMinor = 30_000))
    finance.createGoal(Goal("", home.id, "Viaje a Lisboa", targetMinor = 120_000, startingMinor = 78_000, targetOn = "2027-06-30"))
    finance.createGoal(Goal("", home.id, "Préstamo del coche", GoalKind.Debt, targetMinor = 900_000, startingMinor = 410_000, monthlyPlanMinor = 27_300))
    finance.addContribution(GoalContribution("", home.id, fondo.id, 30_000, "2026-11-01", "Mensual"))
    finance.addContribution(GoalContribution("", home.id, fondo.id, 15_000, "2026-10-15", "Extra"))
    finance.saveBudget(
        Budget(home.id, YearMonth.from(CAPTURE_DAY), expectedIncome = 240_000, limits = mapOf(comida.id to 45_000, categories.first { it.name == "Ocio" }.id to 20_000)),
    )
    // Tarjetas (10–13): la Visa con sus condiciones y el Restaurante Sol aplazado a 3 meses; la compartida con cuota fija.
    finance.saveCreditCard(CreditCardTerms(visa.id, home.id, creditLimit = 300_000, payFromAccountId = main.id))
    finance.saveCreditCard(CreditCardTerms(card.id, home.id, creditLimit = 150_000, paymentMode = CardPaymentMode.Fixed, fixedPayment = 10_000, payFromAccountId = main.id))
    val restaurante = movimientos.first { it.description == "Restaurante Sol" }
    finance.saveInstallment(CardInstallment("", home.id, visa.id, restaurante.id, months = 3, rate = 14.0))
    // Inversiones (25–27): un fondo indexado con su historial de precios y dos aportaciones periódicas, una en pausa.
    val indexado = finance.createHolding(Holding("", home.id, "Fondo indexado mundial", kind = InvestmentKind.Fund))
    val bonos = finance.createHolding(Holding("", home.id, "Fondo de bonos", kind = InvestmentKind.Bond))
    finance.addTrade(InvestmentTrade("", home.id, indexado.id, "2025-11-03", quantity = BigDecimal("112.4"), price = BigDecimal("154.34")))
    listOf("2026-05-04" to "158.10", "2026-07-01" to "163.40", "2026-09-01" to "168.95", "2026-11-04" to "174.85", "2026-11-05" to "176.25")
        .forEach { (dia, precio) -> finance.recordPrice(BigDecimal(precio), LocalDate.parse(dia), indexado.id) }
    finance.createPlan(InvestmentPlan("", home.id, indexado.id, main.id, amountMinor = 30_000, startsOn = "2026-12-01"))
    finance.createPlan(InvestmentPlan("", home.id, bonos.id, main.id, amountMinor = 10_000, startsOn = "2026-11-20", pausedAt = "2026-11-01T00:00:00Z"))
    // Score crediticio (19): tres apuntes del banco.
    listOf("2026-10-15" to 742, "2026-07-15" to 730, "2026-04-15" to 735)
        .forEach { (dia, score) -> finance.addCreditScore(CreditScore("", score, provider = "Informe del banco", recordedOn = dia)) }
}

/**
 * Estado de la IA para las capturas de ORC-518 (`--es ia …`). Con la pantalla 68: `guardada` o `sin-saldo`. Con la 32,
 * la importación de [CSV_DE_MUESTRA] revisando sus filas: `caja`, `pensando`, `propuesta`, `clave-mala` u `ocupado`.
 * Sin el extra, como antes: sin clave. Para probar a mano, con la caja escrita y sin pedir aún: `lento` (contesta a los
 * 30 s), `sin-red` (no llega), `largo` ([CSV_LARGO], la segunda tanda falla) y `dudas` ([CSV_DUDAS], filas dudosas,
 * un pago que ya existe y una fila marcada a mano).
 */
internal var iaCapturas: String? = null

private const val CLAVE_DE_MUESTRA = "sk-ant-api03-muestra-de-capturas-k7Qm"

/** Extracto inventado, de antes del día de las capturas. */
internal val CSV_DE_MUESTRA =
    """
    Fecha;Concepto;Importe
    01/08/2026;COMUNIDAD PROPIETARIOS;-55,00
    05/08/2026;SPOTIFY;-10,99
    14/08/2026;LUZ ENERGIA FRA 5501;-42,10
    17/08/2026;NETFLIX.COM 17/08;-12,99
    20/08/2026;Recibo 0482;-14,50
    22/08/2026;Supermercado Lúpulo;-64,15
    01/09/2026;COMUNIDAD PROPIETARIOS;-55,00
    05/09/2026;SPOTIFY;-10,99
    10/09/2026;IBI AYTO EJEMPLO;-345,60
    14/09/2026;LUZ ENERGIA FRA 5502;-39,80
    17/09/2026;NETFLIX.COM 17/09;-12,99
    20/09/2026;Recibo 0482;-14,50
    25/09/2026;Pago 7731;-6,00
    01/10/2026;COMUNIDAD PROPIETARIOS;-55,00
    05/10/2026;SPOTIFY;-10,99
    09/10/2026;Panadería Ñandú;-3,80
    14/10/2026;LUZ ENERGIA FRA 5503;-44,75
    17/10/2026;NETFLIX.COM 17/10;-12,99
    28/10/2026;NOMINA EJEMPLO SL;2.150,00
    """.trimIndent()

private val DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/**
 * Para `--es ia dudas`: una dudosa por fechas, dos pólizas con otro número, un pago que ya existe (Gimnasio), uno cuyo
 * importe cambia y «STREAMING», que la IA no marca: marcado a mano, al importar no se crea porque ya existe.
 */
internal val CSV_DUDAS =
    """
    Fecha;Concepto;Importe
    03/08/2026;PELUQUERIA ROSA;-18,00
    05/08/2026;SPOTIFY;-10,99
    10/08/2026;GIMNASIO;-39,90
    05/09/2026;SPOTIFY;-10,99
    09/09/2026;AGUA CANAL;-36,15
    10/09/2026;GIMNASIO;-39,90
    15/09/2026;SEGURO POLIZA 123;-32,75
    20/09/2026;Recibo 0482;-14,50
    21/09/2026;PELUQUERIA ROSA;-18,00
    28/09/2026;PELUQUERIA ROSA;-18,00
    05/10/2026;SPOTIFY;-10,99
    09/10/2026;AGUA CANAL;-38,40
    10/10/2026;GIMNASIO;-39,90
    12/10/2026;STREAMING;-12,99
    15/10/2026;SEGURO POLIZA 456;-32,75
    22/10/2026;Supermercado Lúpulo;-64,15
    """.trimIndent()

/** 320 filas inventadas: tres tandas. */
internal val CSV_LARGO: String = buildString {
    append("Fecha;Concepto;Importe\n")
    var dia = LocalDate.of(2026, 1, 1)
    var n = 0
    while (n < 320) {
        if (dia.dayOfMonth == 5) append("${dia.format(DIA)};SPOTIFY;-10,99\n").also { n++ }
        append("${dia.format(DIA)};Tienda ${'A' + n % 26} ${n % 7};-${3 + n % 40},${10 + n % 89}\n")
        n++
        dia = dia.plusDays(1)
    }
}

/** Cuántas tandas se han pedido en este proceso. Va a logcat solo el número, para ver que girar no repite la petición. */
private val tandasPedidas = AtomicInteger()

/** Anthropic de mentira: acepta la clave y marca las filas por su concepto, o falla como pida [iaCapturas]. */
private fun transporteCapturas() = TransporteIa { _, cuerpo ->
    val comprobar = cuerpo.contains("\"max_tokens\":1,")
    val tanda = if (comprobar) 0 else tandasPedidas.incrementAndGet().also { Log.i("CapturasIa", "tanda pedida $it") }
    when {
        iaCapturas == "sin-saldo" -> RespuestaHttp(402, "{}")
        comprobar -> RespuestaHttp(200, "{}")
        iaCapturas == "pensando" -> awaitCancellation()
        iaCapturas == "sin-red" -> throw IOException()
        iaCapturas == "largo" && tanda == 2 -> RespuestaHttp(500, "{}")
        iaCapturas == "clave-mala" -> RespuestaHttp(401, "{}")
        iaCapturas == "ocupado" -> RespuestaHttp(529, "{}", "30")
        else -> {
            if (iaCapturas == "lento") delay(30_000)
            val filas = Regex("\\{\\\\\"fila\\\\\":(\\d+),.*?\\\\\"concepto\\\\\":\\\\\"(.*?)\\\\\"").findAll(cuerpo).mapNotNull { m ->
                val concepto = m.groupValues[2]
                val (tipo, seguridad) = when {
                    concepto.startsWith("NETFLIX") || concepto.startsWith("SPOTIFY") -> "suscripcion" to "alta"
                    concepto.startsWith("IBI") -> "impuesto" to "alta"
                    concepto.startsWith("COMUNIDAD") || concepto.startsWith("LUZ") -> "recurrente" to "alta"
                    listOf("PELUQUERIA", "SEGURO", "GIMNASIO", "AGUA").any { concepto.startsWith(it) } -> "recurrente" to "alta"
                    concepto.startsWith("Recibo") || concepto.startsWith("Pago") -> "recurrente" to "baja"
                    else -> return@mapNotNull null
                }
                "{\"fila\":${m.groupValues[1]},\"tipo\":\"$tipo\",\"seguridad\":\"$seguridad\"}"
            }
            val texto = "{\"entendida\":true,\"filas\":[${filas.joinToString(",")}]}"
            RespuestaHttp(200, "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":${AiRequest.jsonString(texto)}}]}")
        }
    }
}

/** Deja la clave y la importación como pide [iaCapturas]. La petición en marcha («pensando») no se espera. */
private suspend fun prepararIa(session: Session, finance: FinanceModel, pantalla: Int) {
    val estado = iaCapturas ?: return
    if (estado != "sin-clave") session.ia.comprueba(CLAVE_DE_MUESTRA)
    if (pantalla != 32) return
    val texto = when (estado) {
        "largo" -> CSV_LARGO
        "dudas" -> CSV_DUDAS
        else -> CSV_DE_MUESTRA
    }
    session.ia.cambiaPermiso(true)
    val cuenta = finance.activeAccounts.first().id
    val tabla = CsvTable.parse(texto)
    val mapeo = CsvMapping.detect(tabla)!!
    val e = ImportacionCsv(cuenta, null).apply {
        textoCsv = texto
        nombre = if (estado == "largo") "extracto-anual.csv" else "extracto-octubre.csv"
        this.tabla = tabla
        this.mapeo = mapeo
        revisando = true
        ia.texto = "Marca mis suscripciones, los recibos y los impuestos"
    }
    finance.importacion = e
    if (estado in setOf("caja", "lento", "sin-red", "largo")) return
    val filas = CsvImporter.rows(tabla, mapeo, cuenta)
    val pide: suspend () -> Unit = { e.ia.pide(session.ia, filas, "EUR", finance.planning.series) { emptySet() } }
    if (estado == "pensando") CoroutineScope(Dispatchers.Main).launch { pide() } else pide()
}
