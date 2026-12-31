package com.savethemoney.android.ui.screens

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.AppTheme
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.HabitSettings
import com.savethemoney.android.data.MovementsCsv
import com.savethemoney.android.data.Via
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.FilaBloqueo
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.LocalNotifier
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.Vista
import com.savethemoney.android.ui.compartir
import com.savethemoney.android.ui.components.Alerta
import com.savethemoney.android.ui.components.Avatar
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.Chip
import com.savethemoney.android.ui.components.ChipRow
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.Eleccion
import com.savethemoney.android.ui.components.FilaCambia
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.HojaElegir
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.duracionDeAviso
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.detalle
import com.savethemoney.android.ui.ficheroExportar
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.nombre
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** 49 Ajustes: las secciones, la sesión y lo que no se puede deshacer. */
@Composable
fun Pantalla49(nav: Nav) {
    val session = LocalSession.current
    val finance = session.finance
    val t = Stm.tokens
    val action = rememberAction()
    // Lo que se dice de la contraseña o de la cuenta es de esta visita.
    DisposableEffect(session) { onDispose { session.forgetAccountResult() } }
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.mas_ajustes), nav::back) },
        destino = Destino(Tab.Mas, nav),
        snackbar = avisoDeCuenta(action.error),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Secciones(
                nav,
                Seccion(Iconos.moon, stringResource(R.string.mas_apariencia_y_vista), stringResource(R.string.mas_apariencia_detalle), Route.Apariencia),
                Seccion(Iconos.bell, stringResource(R.string.mas_avisos_y_recordatorios), stringResource(R.string.mas_avisos_detalle), Route.Avisos),
                Seccion(Iconos.lock, stringResource(R.string.bloqueo_seguridad), stringResource(R.string.mas_seguridad_detalle), Route.Seguridad),
            )
            val gastos = finance?.categories(CategoryKind.Expense).orEmpty().size
            val ingresos = finance?.categories(CategoryKind.Income).orEmpty().size
            val categorias = Seccion(Iconos.tag, stringResource(R.string.categorias_categorias), stringResource(R.string.mas_categorias_detalle, gastos, ingresos), Route.Categorias)
            val datos = Seccion(Iconos.fileText, stringResource(R.string.mas_datos), stringResource(R.string.mas_datos_detalle), Route.Datos)
            val anteriores = session.removedHouseholds
            // Ajustes › IA (ORC-550): sustituye a «Tu clave de Anthropic», que estaba en Más.
            LaunchedEffect(session.ia) { session.ia.cargaEstado() }
            val ia = Seccion(Iconos.sparkles, stringResource(R.string.ia_titulo), stringResource(resumenIa(session.ia.via)), Route.ClaveIa)
            if (anteriores.isEmpty()) {
                Secciones(nav, categorias, datos, ia)
            } else {
                val cuantos = pluralStringResource(R.plurals.hogares_anteriores_disponibles, anteriores.size, anteriores.size)
                Secciones(nav, categorias, datos, Seccion(Iconos.house, stringResource(R.string.hogares_anteriores_hogares_anteriores), cuantos, Route.HogaresAnteriores), ia)
            }
            session.profile?.let { yo ->
                StmCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            // La inicial no se lee: ya va el nombre.
                            Box(Modifier.clearAndSetSemantics {}) { Avatar(yo.name.take(1).uppercase(), t.relleno, t.texto, 44.dp) }
                            Column(Modifier.weight(1f)) {
                                Text(yo.name, style = StmType.cuerpoFuerte, color = t.texto)
                                Text(stringResource(R.string.mas_sesion_iniciada_como, yo.username), style = StmType.detalle, color = t.texto2)
                            }
                        }
                        Boton(stringResource(R.string.acceso_cerrar_sesion), { action.run { session.signOut() } }, Modifier.fillMaxWidth(), TipoBoton.Secundario, Iconos.logOut, accion = action, cargando = stringResource(R.string.comun_un_momento))
                    }
                }
            }
            Grupo(
                null,
                { FilaPeligro(Iconos.rotateCw, stringResource(R.string.borrar_datos_borrar_datos_y_empezar_de_cero)) { nav.go(Route.BorrarDatos) } },
                { FilaPeligro(Iconos.trash2, stringResource(R.string.mas_borrar_mi_cuenta)) { nav.go(Route.BorrarCuenta) } },
            )
        }
    }
}

/** Lo que dice la fila «IA» de Ajustes. Sin acceso no hay ninguna pista de la compartida; si no se sabe, tampoco «pon tu clave». */
internal fun resumenIa(via: Via): Int = when (via) {
    Via.Propia, Via.Compartida, Via.Retirada -> R.string.ia_lista_para_usar
    Via.PonerClave -> R.string.ia_para_usarla_pon_tu_clave
    Via.NoSeSabe -> R.string.ia_para_usar
}

/** Fila en rojo que lleva a algo que no se puede deshacer. */
@Composable
private fun FilaPeligro(icono: Icono, texto: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 52.dp).tap(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    StmIcon(icono, Stm.tokens.error, size = 20.dp)
    Text(texto, Modifier.weight(1f), style = StmType.cuerpo, color = Stm.tokens.error)
    StmIcon(Iconos.chevronRight, Stm.tokens.texto2, size = 18.dp)
}

/**
 * Lo que ha pasado con la contraseña o la cuenta cuando su pantalla ya se ha cerrado, o [error]. Los fallos se quedan hasta
 * salir; la contraseña cambiada se dice un rato.
 */
@Composable
internal fun avisoDeCuenta(error: String?): (@Composable () -> Unit)? {
    val session = LocalSession.current
    val duracion = duracionDeAviso()
    LaunchedEffect(session.passwordChanged) {
        if (session.passwordChanged) {
            delay(duracion)
            session.forgetAccountResult()
        }
    }
    val texto = error ?: session.accountError ?: if (session.passwordChanged) stringResource(R.string.mas_contrasena_cambiada_esta_sesion) else null
    return texto?.let { { AvisoAbajo(it) } }
}

/** Opciones a la vez a la vista. Con la letra grande no caben en una línea: saltan a la siguiente. */
@Composable
internal fun Segmentos(opciones: List<String>, elegida: Int, onElige: (Int) -> Unit) {
    if (letraGrande()) {
        ChipRow { opciones.forEachIndexed { i, o -> Chip(o, selected = i == elegida, onClick = { onElige(i) }) } }
    } else {
        Segmented(opciones, elegida, onElige)
    }
}

/** 59 Apariencia y vista: el tema va en el perfil; lo demás, solo en este dispositivo. */
@Composable
fun Pantalla59(nav: Nav) {
    val session = LocalSession.current
    val action = rememberAction()
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.mas_apariencia_y_vista), nav::back) },
        destino = Destino(Tab.Mas, nav),
        snackbar = action.error?.let { e -> { AvisoAbajo(e) } },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Lista(stringResource(R.string.mas_tema)) {
                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val temas = AppTheme.entries
                    Segmentos(temas.map { stringResource(it.titulo) }, temas.indexOf(session.profile?.theme ?: AppTheme.System)) { i -> action.run { session.setTheme(temas[i]) } }
                    Ayuda(stringResource(R.string.mas_tema_ayuda))
                }
            }
            Grupo(null, { FilaElegir(stringResource(R.string.colores_titulo), stringResource(session.colores.pareja.nombre), stringResource(session.colores.pareja.detalle)) { nav.go(Route.Colores) } })
            Grupo(
                stringResource(R.string.mas_vista),
                { FilaCambia(stringResource(R.string.comun_ocultar_importes), Vista.incognito, stringResource(R.string.mas_tambien_con_el_ojo), onChange = session::setIncognito) },
                { FilaCambia(stringResource(R.string.mas_sin_centimos), Vista.sinCentimos, onChange = Vista::setSinCentimos) },
                { FilaCambia(stringResource(R.string.mas_mostrar_en_los_ingresos), Vista.signoMas, onChange = Vista::setSignoMas) },
                { FilaCambia(stringResource(R.string.mas_ingresos_en_verde), Vista.ingresosEnVerde, onChange = Vista::setIngresosEnVerde) },
            )
            Ayuda(stringResource(R.string.mas_solo_en_este_dispositivo_los_pdf))
        }
    }
}

/** 60 Avisos y recordatorios de este dispositivo. */
@Composable
fun Pantalla60(nav: Nav) {
    val finance = LocalSession.current.finance ?: return
    val planning = finance.planning
    val context = LocalContext.current
    var pagos by remember(finance) { mutableStateOf(planning.alertsEnabled) }
    var limites by remember(finance) { mutableStateOf(planning.budgetAlertsEnabled) }
    var habitos by remember(finance) { mutableStateOf(planning.habits) }
    var elige by remember { mutableStateOf<String?>(null) }
    // Sin permiso, Android descarta los avisos sin decir nada: que se vea aquí. Al volver de sus ajustes se mira otra vez.
    var seVen by remember { mutableStateOf(LocalNotifier(context).canShow) }
    val ajustesDelTelefono = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { seVen = LocalNotifier(context).canShow }
    val cambia = { nuevos: HabitSettings ->
        habitos = nuevos
        planning.habits = nuevos
    }
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.mas_avisos_y_recordatorios), nav::back) },
        destino = Destino(Tab.Mas, nav),
        overlay = elige?.let { campo ->
            {
                if (campo == "hora") {
                    HojaElegir(stringResource(R.string.mas_hora), (6..23).map { h -> Eleccion("$h:00", h == habitos.logHour) { cambia(habitos.copy(logHour = h)) } }) { elige = null }
                } else {
                    HojaElegir(
                        stringResource(R.string.mas_apuntar_gastos),
                        HabitSettings.LogReminder.entries.map { r -> Eleccion(stringResource(r.titulo), r == habitos.logReminder) { cambia(habitos.copy(logReminder = r)) } },
                    ) { elige = null }
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!seVen) {
                Alerta(stringResource(R.string.mas_android_no_deja_mostrar), stringResource(R.string.mas_no_los_veras_hasta))
                Boton(
                    stringResource(R.string.mas_abrir_ajustes_del_telefono),
                    { ajustesDelTelefono.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) },
                    Modifier.fillMaxWidth(), TipoBoton.Contraste,
                )
            }
            Grupo(
                stringResource(R.string.mas_avisos),
                {
                    FilaCambia(stringResource(R.string.mas_pagos_fijos), pagos, stringResource(R.string.mas_antes_de_cada_cargo)) {
                        pagos = it
                        planning.alertsEnabled = it
                        finance.cards.reschedule()
                        finance.investments.reschedule()
                        finance.loans.reschedule()
                    }
                },
                {
                    FilaCambia(stringResource(R.string.mas_limites_del_presupuesto), limites, stringResource(R.string.mas_al_llegar_al_80_o_pasarse)) {
                        limites = it
                        planning.budgetAlertsEnabled = it
                    }
                },
            )
            Grupo(
                stringResource(R.string.mas_recordatorios),
                { FilaElegir(stringResource(R.string.mas_apuntar_gastos), stringResource(habitos.logReminder.titulo)) { elige = "cuando" } },
                if (habitos.logReminder == HabitSettings.LogReminder.Off) null else ({ FilaElegir(stringResource(R.string.mas_hora), "${habitos.logHour}:00") { elige = "hora" } }),
                { FilaCambia(stringResource(R.string.mas_resumen_semanal), habitos.weeklySummary, stringResource(R.string.mas_los_lunes_a_las_9)) { cambia(habitos.copy(weeklySummary = it)) } },
            )
            Ayuda(stringResource(R.string.mas_los_lanza_este_dispositivo))
        }
    }
}

/** 61 Seguridad: el bloqueo de este dispositivo y la contraseña de la cuenta. */
@Composable
fun Pantalla61(nav: Nav) = StmScreen(
    topBar = { CabeceraInterna(stringResource(R.string.bloqueo_seguridad), nav::back) },
    destino = Destino(Tab.Mas, nav),
    snackbar = avisoDeCuenta(null),
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Grupo(stringResource(R.string.bloqueo_bloqueo), { FilaBloqueo() })
        Grupo(stringResource(R.string.comun_cuenta), { FilaElegir(stringResource(R.string.mas_cambiar_la_contrasena), icono = Iconos.key) { nav.go(Route.CambiarContrasena) } })
        Ayuda(stringResource(R.string.bloqueo_solo_en_este_dispositivo_tapa_la))
    }
}

/** 63 Datos: meter y sacar movimientos. */
@Composable
fun Pantalla63(nav: Nav) {
    val exporta = rememberExportarCsv()
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.mas_datos), nav::back) },
        destino = Destino(Tab.Mas, nav),
        snackbar = exporta.aviso(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Secciones(
                nav,
                Seccion(Iconos.download, stringResource(R.string.mas_importar_csv), stringResource(R.string.mas_tu_eliges_que_filas), Route.ImportarCsv()),
                Seccion(Iconos.upload, stringResource(R.string.mas_exportar_csv), stringResource(R.string.mas_todos_tus_movimientos)) { exporta.crea() },
                Seccion(Iconos.fileText, stringResource(R.string.mas_pdf_de_pagos_del_mes), stringResource(R.string.mas_suscripciones_y_esenciales), Route.PagosDelMes),
            )
            Ayuda(stringResource(R.string.mas_los_archivos_se_crean_aqui), Iconos.lock)
        }
    }
}

/** El CSV con todos los movimientos: se crea y se ofrece en un aviso con «Compartir». */
internal class ExportarCsv(private val action: Action, private val finance: FinanceModel?, private val context: Context) {
    private var creado by mutableStateOf<File?>(null)
    val ocupado: Boolean get() = action.busy

    fun crea() {
        creado = null
        action.run {
            val modelo = finance ?: return@run
            val datos = modelo.exportCsv()
            val fichero = ficheroExportar(context, MovementsCsv.fileName(modelo.today()))
            withContext(Dispatchers.IO) { fichero.writeBytes(datos) }
            creado = fichero
        }
    }

    @Composable
    fun aviso(): (@Composable () -> Unit)? {
        action.error?.let { e -> return { AvisoAbajo(e) } }
        val fichero = creado ?: return null
        return { AvisoAbajo(stringResource(R.string.mas_csv_creado), stringResource(R.string.mas_compartir)) { compartir(context, fichero, "text/csv") } }
    }
}

@Composable
internal fun rememberExportarCsv(): ExportarCsv {
    val finance = LocalSession.current.finance
    val context = LocalContext.current
    val action = rememberAction()
    return remember(finance, context) { ExportarCsv(action, finance, context) }
}

/** 64 Hogares anteriores (ORC-56). */
@Composable
fun Pantalla64(nav: Nav) = StmScreen(
    topBar = { CabeceraInterna(stringResource(R.string.hogares_anteriores_hogares_anteriores), nav::back) },
    destino = Destino(Tab.Mas, nav),
) { HogaresAnteriores() }
