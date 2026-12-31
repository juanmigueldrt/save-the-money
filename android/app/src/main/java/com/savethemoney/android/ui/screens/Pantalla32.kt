package com.savethemoney.android.ui.screens

import android.content.Context
import android.content.res.Resources
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.AmountColumns
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.CategoryLearner
import com.savethemoney.android.data.CodigoIa
import com.savethemoney.android.data.CsvImportRow
import com.savethemoney.android.data.CsvImporter
import com.savethemoney.android.data.CsvMapping
import com.savethemoney.android.data.CsvRowReview
import com.savethemoney.android.data.CsvSavedFormat
import com.savethemoney.android.data.CsvTable
import com.savethemoney.android.data.DateOrder
import com.savethemoney.android.data.ErrorIa
import com.savethemoney.android.data.FalloIa
import com.savethemoney.android.data.ImportMark
import com.savethemoney.android.data.MerchantDirectory
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.MovementText
import com.savethemoney.android.data.Region
import com.savethemoney.android.data.SkippedSeries
import com.savethemoney.android.data.Via
import com.savethemoney.android.ui.Carga
import com.savethemoney.android.ui.EstadoIa
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.ImportacionCsv
import com.savethemoney.android.ui.Importado
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Alerta
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.Eleccion
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.FilaCambia
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.Filas
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.HojaElegir
import com.savethemoney.android.ui.components.IconoGrande
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.LineaFila
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.duracionDeAviso
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.components.tapToggle
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.CambiaDeLado
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.panel.anuncia
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.IOException

/** 32 Importar del banco: el archivo y sus columnas, revisar las filas y lo importado. El archivo no sale del móvil. */
@Composable
fun Pantalla32(nav: Nav, accountId: String?) {
    val session = LocalSession.current
    val finance = session.finance ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tarjetas = finance.cards.cardAccounts
    // En el modelo y no aquí: girar el móvil no borra el archivo, lo ya guardado ni los ids de los pagos fijos.
    val e = remember(finance) {
        finance.importacion ?: ImportacionCsv(accountId ?: finance.defaultAccount?.id, tarjetas.firstOrNull()?.id).also { finance.importacion = it }
    }
    val actividad = LocalActivity.current
    // Al girar o al ir a «Tu clave de Anthropic» se queda; al salir de verdad, se corta lo que estuviera pidiendo a la IA.
    DisposableEffect(e) {
        onDispose {
            if (actividad?.isChangingConfigurations != true && finance.importacion === e && nav.stack.none { it is Route.ImportarCsv }) {
                e.ia.cancela()
                finance.importacion = null
            }
        }
    }
    var selector by remember { mutableStateOf<String?>(null) }
    // La fila con las opciones abiertas.
    var tocada by remember { mutableStateOf<CsvImportRow?>(null) }
    // El pago de la propuesta con su hoja abierta, y la hoja del permiso. Sobreviven al giro.
    var pagoAbierto by rememberSaveable { mutableStateOf<String?>(null) }
    // El permiso que se pregunta: el de la propia clave o el del servidor (ORC-550). Nulo, ninguno.
    var preguntaPermiso by rememberSaveable { mutableStateOf<String?>(null) }
    // Si lo que espera al permiso era «Reintentar» o «Usar mi clave» tras un corte: entonces solo sale lo que falta.
    var loQueFaltaAlEnviar by rememberSaveable { mutableStateOf(false) }
    val ia = session.ia
    val pet = e.ia
    val foco = LocalFocusManager.current

    fun quitar() {
        if (!e.enCurso) e.quitar()
    }
    fun cargar(texto: String, archivo: String) {
        if (e.enCurso) return
        e.quitar()
        val conocido = CsvSavedFormat.match(texto, FormatosCsv.load(context))
        val leida = conocido?.second ?: CsvTable.parse(texto)
        val columnas = conocido?.first?.mapping
        e.textoCsv = texto
        e.nombre = archivo
        e.tabla = leida
        e.mapeo = columnas ?: CsvMapping.detect(leida)
        e.formatoGuardado = columnas != null
        conocido?.first?.accountId?.takeIf { id -> finance.activeAccounts.any { it.id == id } }?.let(e::eligeCuenta)
    }
    // Vuelve a leer el archivo con el separador elegido y detecta las columnas, como en iOS.
    fun cambiarSeparador(separador: Char) {
        val texto = e.textoCsv ?: return
        if (separador == e.tabla?.delimiter) return
        val leida = CsvTable.parse(texto, separador)
        e.tabla = leida
        e.mapeo = CsvMapping.detect(leida)
        e.formatoGuardado = false
        e.otrasFilas()
    }
    val elegir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val leido = withContext(Dispatchers.IO) { leerCsv(context, uri) }
            leido.onSuccess { (texto, archivo) -> cargar(texto, archivo) }.onFailure { e.aviso = it.message }
        }
    }
    val abrir = { elegir.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream")) }

    val t = e.tabla
    val m = e.mapeo
    val cuenta = e.cuenta
    val revision = e.revision
    val marcas = e.marcas
    val revisando = e.revisando
    val filas = remember(t, m, cuenta) {
        if (t != null && m != null && cuenta != null) {
            MerchantDirectory.categorize(CsvImporter.rows(t, m, cuenta), finance.categories, CategoryLearner(finance.recent))
        } else emptyList()
    }
    LaunchedEffect(filas) { e.revision = e.revision.keep(filas.map { it.line }.toSet()) }
    // Las filas con lo decidido al revisarlas: sin las descartadas y con su categoría o «excluido».
    val revisadas = revision.apply(filas)
    val validas = revisadas.mapNotNull { it.draft }

    val porLinea = remember(filas) { filas.associateBy { it.line } }
    // Lo que sale hacia Anthropic: las filas que no se han quitado.
    val salen = e.salen(filas)
    // Si puede usar la compartida y lo que ha gastado: se lee al abrir y al pasar a revisar.
    LaunchedEffect(ia, revisando) { ia.cargaEstado() }
    fun enviar(via: Via, loQueFalta: Boolean) {
        foco.clearFocus()
        val moneda = finance.account(cuenta)?.currency ?: Region.CURRENCY
        // Las filas quitadas no salen; lo marcado o quitado mientras piensa se mira al llegar la respuesta.
        scope.launch { pet.pide(ia, salen, moneda, finance.planning.series, via, loQueFalta) { e.aMano } }
    }
    // [loQueFalta]: «Reintentar» o «Usar mi clave» tras una respuesta a medias, que mandan solo lo que falta
    // (PeticionIa.pide). «Enviar» y «Pedir otra cosa» lo mandan todo.
    fun pedir(loQueFalta: Boolean) {
        // «Reintentar» repite lo pedido aunque el campo esté vacío.
        if ((pet.texto.isNotBlank() || (loQueFalta && pet.pedida != null)) && !pet.pensando) {
            foco.clearFocus()
            scope.launch {
                // Si no se sabe aún por dónde va, se pregunta al servidor antes de enviar nada.
                if (ia.estado !is Carga.Lista) ia.cargaEstado()
                loQueFaltaAlEnviar = loQueFalta
                when (val via = pet.via(ia)) {
                    Via.Propia -> if (ia.permiso) enviar(via, loQueFalta) else preguntaPermiso = PERMISO_PROPIA
                    Via.Compartida -> if (ia.permisoServidor) enviar(via, loQueFalta) else preguntaPermiso = PERMISO_SERVIDOR
                    // Había elegido la compartida y ya no tiene acceso: no se usa su clave sin preguntar.
                    Via.Retirada -> pet.falla(FalloIa.DelServidor(ErrorIa(CodigoIa.SinAutorizar)))
                    // No se ha podido comprobar: no se llama a nadie.
                    Via.NoSeSabe -> pet.falla(FalloIa.DelServidor(ErrorIa(CodigoIa.IaNoDisponible)))
                    Via.PonerClave -> Unit
                }
            }
        }
    }
    // «Usar mi clave»: se toca y se vuelve a pedir; solo entonces paga esa persona, y solo en esta importación. Para dejarla
    // fija está «Qué clave se usa» en Ajustes › IA. Sin clave, a ponerla.
    val usarPropia: () -> Unit = {
        if (ia.guardada) {
            pet.conMiClave = true
            pedir(true)
        } else {
            nav.go(Route.ClaveIa)
        }
    }

    val importar: () -> Unit = {
        scope.launch {
            e.importar(finance, revisadas) { if (t != null && m != null) FormatosCsv.remember(context, CsvSavedFormat.of(t, m, cuenta)) }
        }
    }

    e.hecho?.let { return CsvImportado(nav, it, ::quitar) }

    recuerdaCambios(e.nombre, e.tabla?.delimiter, e.mapeo, e.revision, e.marcas, e.cuenta, e.tarjeta, ocupado = e.enCurso)
    BackHandler(enabled = revisando) { e.revisando = false }
    // Cada paso empieza arriba.
    val scroll = remember(revisando) { ScrollState(0) }
    StmScreen(
        scrollState = scroll,
        topBar = {
            CabeceraInterna(
                stringResource(if (revisando) R.string.importar_csv_revisar_filas else R.string.importar_csv_importar_del_banco), { if (revisando) e.revisando = false else nav.back() },
            )
        },
        bottomBar = when {
            revisando -> {
                {
                    PieAccion(
                        if (e.enCurso) stringResource(R.string.importar_csv_importando) else if (validas.isEmpty()) stringResource(R.string.importar_csv_importar) else tituloImportar(validas.size),
                        enabled = validas.isNotEmpty() && !e.enCurso, onClick = importar,
                    )
                }
            }
            t != null -> {
                {
                    PieAccion(
                        if (filas.isEmpty()) stringResource(R.string.importar_csv_revisar_filas) else pluralStringResource(R.plurals.importar_csv_revisar_n_filas, filas.size, filas.size),
                        enabled = filas.isNotEmpty(),
                    ) { e.revisando = true }
                }
            }
            else -> null
        },
        snackbar = e.error?.let { fallo -> { Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { Snackbar(fallo) } } }
            ?: pet.quitado?.let { q ->
                { AvisoIaConBoton(stringResource(R.string.ia_ya_no_es_un_pago, q.nombre), stringResource(R.string.comun_deshacer), { e.deshazQuitar(filas) }, pet::olvidaAvisos) }
            }
            ?: pet.deshecha?.let {
                { AvisoIaConBoton(stringResource(R.string.ia_propuesta_deshecha), stringResource(R.string.ia_recuperar), { e.recupera(filas) }, pet::olvidaAvisos) }
            },
        overlay = if (preguntaPermiso != null && revisando) {
            {
                val servidor = preguntaPermiso == PERMISO_SERVIDOR
                HojaPermiso(salen.count { it.draft != null }, {
                    if (servidor) ia.cambiaPermisoServidor(true) else ia.cambiaPermiso(true)
                    preguntaPermiso = null
                    enviar(if (servidor) Via.Compartida else Via.Propia, loQueFaltaAlEnviar)
                }, { preguntaPermiso = null }, servidor, ia.conAcceso?.esDueno == true)
            }
        } else pet.propuesta?.pagos?.firstOrNull { it.id == pagoAbierto }?.takeIf { revisando }?.let { pago ->
            {
                HojaPago(pago, porLinea, revision, { e.revision = it }, finance, { cambio -> pet.cambia(pago.id, cambio) }, {
                    pagoAbierto = null
                    e.quitaPago(pago.id)
                }) { pagoAbierto = null }
            }
        } ?: tocada?.let { fila ->
            {
                HojaFila(fila, revision, { e.revision = it }, marcas[fila.line] ?: ImportMark.None, { e.marca(fila.line, it) }, tarjetas.isNotEmpty(), e.empezada, finance) { tocada = null }
            }
        } ?: selector?.let { campo ->
            {
                val cerrar = { selector = null }
                if (campo == "tarjeta") {
                    HojaElegir(stringResource(R.string.importar_csv_tarjeta_de_las_compras), tarjetas.map { a -> Eleccion(a.name, e.tarjeta == a.id) { e.eligeTarjeta(a.id) } }, cerrar)
                } else if (campo == "cuenta") {
                    HojaElegir(stringResource(R.string.comun_cuenta), finance.activeAccounts.map { a -> Eleccion(a.name, cuenta == a.id) { e.eligeCuenta(a.id) } }, cerrar)
                } else if (campo == "separador") {
                    HojaElegir(stringResource(R.string.importar_csv_separador), SEPARADORES.map { s -> Eleccion(etiquetaSeparador(s), t?.delimiter == s) { cambiarSeparador(s) } }, cerrar)
                } else if (t != null && m != null) {
                    HojaColumna(campo, t, m, { e.mapeo = it }, cerrar)
                }
            }
        },
    ) {
        CambiaDeLado(if (revisando) 1 else 0) { puesto ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (puesto == 1) {
                    val propuesta = pet.propuesta
                    if (propuesta == null || pet.pidiendoOtra) {
                        CajaIa(pet, ia, salen.count { it.draft != null }, { pedir(false) }, { nav.go(Route.ClaveIa) }, usarPropia) { pedir(true) }
                    }
                    if (propuesta != null) {
                        ResumenPropuesta(propuesta, pet.estado as? EstadoIa.Parcial, ia, { pet.pidiendoOtra = true }, e::deshazTodo, { pedir(true) }, usarPropia)
                        PagosPropuestos(propuesta, porLinea, { pago, si ->
                            // Marcar un dudoso abre su hoja para decir qué es.
                            if (si && pago.dudoso) pagoAbierto = pago.id else pet.cambia(pago.id) { it.copy(marcado = si, tuyo = true) }
                        }) { pagoAbierto = it.id }
                    }
                    val enPagos = propuesta?.lineas.orEmpty()
                    FilasCsv(
                        filas.filter { it.line !in enPagos }, revision, { e.revision = it }, marcas, finance,
                        titulo = if (propuesta != null) stringResource(R.string.ia_las_demas) else null,
                    ) { tocada = it }
                    if (tarjetas.size > 1 && ImportMark.Card in marcas.values) {
                        Grupo(null, {
                            FilaDestino(R.string.importar_csv_tarjeta_de_las_compras, finance.account(e.tarjeta)?.name ?: stringResource(R.string.importar_csv_elige_una_tarjeta), e.empezada) { selector = "tarjeta" }
                        })
                    }
                } else {
                    Grupo(
                        null,
                        {
                            val archivo = e.nombre
                            if (archivo == null) {
                                FilaElegir(stringResource(R.string.importar_csv_elegir_archivo_csv), icono = Iconos.fileText, onClick = abrir)
                            } else {
                                FilaArchivo(archivo, if (e.formatoGuardado) stringResource(R.string.importar_csv_columnas_como_la_ultima_vez_con) else null, abrir, ::quitar)
                            }
                        },
                        {
                            if (finance.activeAccounts.isEmpty()) {
                                FilaElegir(stringResource(R.string.importar_csv_crear_una_cuenta), icono = Iconos.plus) { nav.go(Route.FormCuenta()) }
                            } else {
                                FilaDestino(R.string.comun_cuenta, finance.account(cuenta)?.name ?: stringResource(R.string.comun_elige_una_cuenta), e.empezada) { selector = "cuenta" }
                            }
                        },
                    )
                    e.aviso?.let { Alerta(it, error = true) }
                    // Con otras columnas las filas ya guardadas no se reconocerían y entrarían otra vez.
                    if (t != null && !e.empezada) {
                        if (m == null) Alerta(stringResource(R.string.importar_csv_no_he_reconocido_las_columnas_de), stringResource(R.string.importar_csv_si_las_columnas_salen_mal_prueba), error = true)
                        ColumnasCsv(t, m, { e.mapeo = it }) { selector = it }
                    }
                    // Solo para quien usa la compartida: sus filas pasan por nuestro servidor.
                    Ayuda(stringResource(if (pet.via(ia) == Via.Compartida) R.string.importar_csv_el_archivo_pasa_por_el_servidor else R.string.importar_csv_el_archivo_no_se_sube_solo), Iconos.lock)
                }
            }
        }
    }
}

/** La cuenta o la tarjeta a la que van las filas. [fija]: ya se ha empezado a importar y no se cambia; dice por qué. */
@Composable
private fun FilaDestino(@StringRes nombre: Int, valor: String, fija: Boolean, onClick: () -> Unit) =
    if (fija) FilaDato(stringResource(nombre), valor, stringResource(R.string.importar_csv_ya_empezada)) else FilaElegir(stringResource(nombre), valor, onClick = onClick)

@Composable
private fun CsvImportado(nav: Nav, hecho: Importado, onOtro: () -> Unit) = StmScreen(
    topBar = { CabeceraInterna(stringResource(R.string.importar_csv_importar_del_banco), nav::back) }, destino = Destino(Tab.Mas, nav),
) {
    val n = hecho.filas.inserted
    val repetidos = hecho.filas.duplicates
    val detalle = listOfNotNull(
        if (repetidos > 0) pluralStringResource(R.plurals.importar_csv_ya_estaban, repetidos, repetidos) else null,
        when {
            hecho.fijos == 0 -> null
            hecho.conIa -> pagosCreados(hecho)
            else -> pluralStringResource(R.plurals.importar_csv_pagos_fijos_creados, hecho.fijos, hecho.fijos)
        },
    ).joinToString(" ")
    val titulo = pluralStringResource(R.plurals.importar_csv_movimientos_importados, n, n)
    Column(Modifier.anuncia("$titulo. $detalle"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Los pagos que no se han creado, en un solo aviso encima de los botones: nunca se pierde uno sin decirlo.
        // El título cuenta pagos; el detalle lleva una línea por nombre (tres «Seguro del hogar» dan una sola).
        val sinCrear = hecho.lineasSinCrear.map { (razon, nombre) ->
            when (razon) {
                SkippedSeries.Reason.AlreadyExists -> stringResource(R.string.ia_no_creado_existe, nombre)
                SkippedSeries.Reason.RepeatedInFile -> stringResource(R.string.ia_no_creado_repetido, nombre)
                null -> stringResource(R.string.ia_no_creado_sin_fila, nombre)
            }
        }
        val cuantos = hecho.cuantosSinCrear
        val aviso: (@Composable () -> Unit)? = if (cuantos == 0) {
            null
        } else {
            { Alerta(pluralStringResource(R.plurals.ia_pagos_sin_crear, cuantos, cuantos), sinCrear.joinToString("\n"), icono = Iconos.info) }
        }
        EstadoPantalla(Iconos.circleCheck, titulo, detalle, stringResource(R.string.movimientos_ver_movimientos), antesDeLaAccion = aviso) { nav.tab(Tab.Movimientos) }
        if (hecho.conIa && hecho.fijos > 0) Boton(stringResource(R.string.ia_ver_pagos), { nav.go(Route.PagosFijos) }, tipo = TipoBoton.Secundario)
        Boton(stringResource(R.string.importar_csv_importar_otro_archivo), onOtro, tipo = TipoBoton.Texto)
    }
}

/** «Se han creado 6 pagos: 3 suscripciones, 2 recurrentes y 1 impuesto.» */
@Composable
private fun pagosCreados(hecho: Importado): String {
    // De un solo tipo: «Se han creado 3 suscripciones.», sin repetir «1 pago: 1 suscripción».
    val n = hecho.fijos
    when (n) {
        hecho.suscripciones -> return pluralStringResource(R.plurals.ia_creadas_solo_suscripciones, n, n)
        hecho.recurrentes -> return pluralStringResource(R.plurals.ia_creados_solo_recurrentes, n, n)
        hecho.deImpuestos -> return pluralStringResource(R.plurals.ia_creados_solo_impuestos, n, n)
    }
    val partes = listOfNotNull(
        hecho.suscripciones.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.ia_n_suscripciones, it, it) },
        hecho.recurrentes.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.ia_n_recurrentes, it, it) },
        hecho.deImpuestos.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.ia_n_impuestos, it, it) },
    )
    var lista = partes.lastOrNull().orEmpty()
    if (partes.size >= 2) {
        val antes = partes.dropLast(1).reduce { a, b -> stringResource(R.string.ia_lista_coma, a, b) }
        lista = stringResource(R.string.ia_lista_y, antes, lista)
    }
    return stringResource(R.string.ia_pagos_creados_detalle, pluralStringResource(R.plurals.ia_se_han_creado, hecho.fijos, hecho.fijos), lista)
}

/** Un aviso con su botón que se cierra solo pasado el tiempo de [duracionDeAviso]. */
@Composable
private fun AvisoIaConBoton(texto: String, boton: String, onBoton: () -> Unit, onSeVa: () -> Unit) {
    val dura = duracionDeAviso(conBoton = true)
    LaunchedEffect(texto) {
        delay(dura)
        onSeVa()
    }
    Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { Snackbar(texto, boton, Iconos.circleCheck, onBoton) }
}

/** El archivo elegido: tocarlo abre otro y la ✕ lo quita. */
@Composable
private fun FilaArchivo(nombre: String, detalle: String?, onElegir: () -> Unit, onQuitar: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Row(Modifier.weight(1f).heightIn(min = 68.dp).tap(onClick = onElegir).padding(start = 16.dp, end = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        IconoGrande(Iconos.fileText)
        Column(Modifier.weight(1f)) {
            Text(nombre, style = StmType.cuerpoFuerte, color = Stm.tokens.texto, maxLines = if (letraGrande()) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
            if (detalle != null) Text(detalle, style = StmType.detalle, color = Stm.tokens.texto2)
        }
    }
    BotonIcono(Iconos.x, stringResource(R.string.importar_csv_quitar_archivo), onQuitar)
}

/** «Columna B · Concepto», o solo la letra si el archivo no trae cabecera. */
private fun nombreColumna(i: Int, t: CsvTable, m: CsvMapping, resources: Resources): String {
    val letra = resources.getString(R.string.importar_csv_columna, if (i < 26) ('A' + i).toString() else (i + 1).toString())
    val cabecera = m.headerRow?.let { t.rows.getOrNull(it) }?.getOrNull(i)?.takeIf { it.isNotEmpty() }
    return if (cabecera == null) letra else "$letra · $cabecera"
}

/** Qué columna es cada dato. Sin [m] (no se han reconocido) solo se puede probar otro separador. */
@Composable
private fun ColumnasCsv(t: CsvTable, m: CsvMapping?, onCambia: (CsvMapping) -> Unit, abrir: (String) -> Unit) {
    val resources = LocalResources.current
    val a = m?.amount
    val columna = @Composable { rotulo: Int, i: Int, campo: String -> FilaElegir(stringResource(rotulo), nombreColumna(i, t, m!!, resources)) { abrir(campo) } }
    Grupo(
        stringResource(R.string.importar_csv_que_columna_es_cada_dato),
        { FilaElegir(stringResource(R.string.importar_csv_separador), etiquetaSeparador(t.delimiter)) { abrir("separador") } },
        if (m == null) null else ({ columna(R.string.comun_fecha, m.date, "fecha") }),
        if (m == null) null else ({ FilaElegir(stringResource(R.string.importar_csv_formato_de_fecha), stringResource(m.dateOrder.titulo)) { abrir("formato") } }),
        if (m == null) null else ({ columna(R.string.comun_concepto, m.description, "concepto") }),
        if (m == null) null else ({
            FilaCambia(stringResource(R.string.importar_csv_cargos_y_abonos_en_columnas), a is AmountColumns.Split) { separadas ->
                onCambia(
                    when (a) {
                        is AmountColumns.Signed -> if (separadas) m.copy(amount = AmountColumns.Split(a.column, a.column)) else m
                        is AmountColumns.Split -> if (!separadas) m.copy(amount = AmountColumns.Signed(a.debit)) else m
                        null -> m
                    },
                )
            }
        }),
        if (a !is AmountColumns.Signed) null else ({ columna(R.string.comun_importe, a.column, "importe") }),
        if (a !is AmountColumns.Split) null else ({ columna(R.string.importar_csv_cargos_gastos, a.debit, "cargos") }),
        if (a !is AmountColumns.Split) null else ({ columna(R.string.importar_csv_abonos_ingresos, a.credit, "abonos") }),
    )
}

/** Elegir la columna de [campo] o el formato de la fecha. */
@Composable
private fun BoxScope.HojaColumna(campo: String, t: CsvTable, m: CsvMapping, onCambia: (CsvMapping) -> Unit, onDismiss: () -> Unit) {
    val resources = LocalResources.current
    if (campo == "formato") {
        return HojaElegir(stringResource(R.string.importar_csv_formato_de_fecha), DateOrder.entries.map { o -> Eleccion(stringResource(o.titulo), m.dateOrder == o) { onCambia(m.copy(dateOrder = o)) } }, onDismiss)
    }
    val signo = m.amount as? AmountColumns.Signed
    val partes = m.amount as? AmountColumns.Split
    val (titulo, puesta) = when (campo) {
        "fecha" -> R.string.comun_fecha to m.date
        "concepto" -> R.string.comun_concepto to m.description
        "cargos" -> R.string.importar_csv_cargos_gastos to partes?.debit
        "abonos" -> R.string.importar_csv_abonos_ingresos to partes?.credit
        else -> R.string.comun_importe to signo?.column
    }
    val anchura = t.rows.maxOfOrNull { it.size } ?: 0
    HojaElegir(
        stringResource(titulo),
        (0 until anchura).map { i ->
            Eleccion(nombreColumna(i, t, m, resources), i == puesta) {
                onCambia(
                    when (campo) {
                        "fecha" -> m.copy(date = i)
                        "concepto" -> m.copy(description = i)
                        "cargos" -> m.copy(amount = AmountColumns.Split(i, partes?.credit ?: i))
                        "abonos" -> m.copy(amount = AmountColumns.Split(partes?.debit ?: i, i))
                        else -> m.copy(amount = AmountColumns.Signed(i))
                    },
                )
            }
        },
        onDismiss,
    )
}

/** Las filas del archivo: tocar una la quita o la vuelve a poner y «···» abre lo demás. Debajo, las que no se pueden importar. */
@Composable
private fun FilasCsv(
    filas: List<CsvImportRow>,
    revision: CsvRowReview,
    onRevision: (CsvRowReview) -> Unit,
    marcas: Map<Int, ImportMark>,
    finance: FinanceModel,
    titulo: String? = null,
    onOpciones: (CsvImportRow) -> Unit,
) {
    var todas by remember { mutableStateOf(false) }
    val previas = filas.filter { it.draft != null }
    val problemas = filas.filter { it.issue != null }
    if (previas.isNotEmpty()) {
        StmCard(padding = 0.dp) {
            Text(
                titulo ?: pluralStringResource(R.plurals.movimientos_movimientos_2, previas.size, previas.size), Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 2.dp).semantics { heading() },
                style = StmType.cabecera, color = Stm.tokens.texto,
            )
            (if (todas) previas else previas.take(FILAS_A_LA_VISTA)).forEachIndexed { i, fila ->
                if (i > 0) LineaFila()
                FilaCsv(fila, revision, marcas[fila.line] ?: ImportMark.None, finance, { si -> onRevision(revision.importa(fila.line, si)) }) { onOpciones(fila) }
            }
            if (!todas && previas.size > FILAS_A_LA_VISTA) {
                Boton(stringResource(R.string.importar_csv_ver_las_n_filas, previas.size), { todas = true }, Modifier.padding(horizontal = 4.dp), TipoBoton.Texto)
            }
        }
    }
    if (problemas.isNotEmpty()) {
        Alerta(
            pluralStringResource(R.plurals.importar_csv_filas_que_no_se_importaran, problemas.size, problemas.size),
            problemas.take(FILAS_A_LA_VISTA).map { stringResource(R.string.importar_csv_fila, it.line, it.issue.orEmpty()) }.joinToString("\n"),
        )
    }
}

private const val FILAS_A_LA_VISTA = 10

private fun CsvRowReview.importa(linea: Int, si: Boolean) = copy(skipped = if (si) skipped - linea else skipped + linea)

@Composable
private fun FilaCsv(fila: CsvImportRow, revision: CsvRowReview, marca: ImportMark, finance: FinanceModel, onImporta: (Boolean) -> Unit, onOpciones: () -> Unit) {
    val d = revision.apply(fila.draft ?: return, fila.line)
    val entra = fila.line !in revision.skipped
    val grande = letraGrande()
    val nombre = MovementText.display(d.description)
    val que = when (marca) {
        ImportMark.Recurring -> stringResource(R.string.importar_csv_recurrente_cada_mes)
        ImportMark.Subscription -> stringResource(R.string.importar_csv_suscripcion_cada_mes)
        ImportMark.Card -> stringResource(R.string.importar_csv_compra_con_tarjeta)
        ImportMark.None -> finance.category(d.categoryId)?.name ?: stringResource(R.string.comun_sin_categoria)
    }
    val detalle = listOfNotNull(Fechas.corto(d.bookedOn), if (entra) que else stringResource(R.string.importar_csv_no_se_importara), if (entra && d.excluded) stringResource(R.string.movimientos_excluido) else null)
    Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).heightIn(min = 60.dp).tapToggle(entra, Role.Checkbox, onImporta).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            MarcaElegido(entra)
            Column(Modifier.weight(1f)) {
                Text(nombre, style = StmType.cuerpoFuerte, color = Stm.tokens.texto, maxLines = if (grande) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
                Text(detalle.joinToString(" · "), style = StmType.detalle, color = Stm.tokens.texto2, maxLines = if (grande) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
                if (grande) Importe(d.amountMinor, neutro = !entra || d.excluded)
            }
            if (!grande) Importe(d.amountMinor, neutro = !entra || d.excluded)
        }
        BotonIcono(Iconos.ellipsis, stringResource(R.string.importar_csv_opciones_de, nombre), onOpciones)
    }
}

/** Lo que se puede cambiar de una fila antes de importarla. */
@Composable
private fun BoxScope.HojaFila(
    fila: CsvImportRow,
    revision: CsvRowReview,
    onRevision: (CsvRowReview) -> Unit,
    marca: ImportMark,
    onMarca: (ImportMark) -> Unit,
    hayTarjetas: Boolean,
    empezada: Boolean,
    finance: FinanceModel,
    onDismiss: () -> Unit,
) {
    var selector by remember { mutableStateOf<String?>(null) }
    val d = revision.apply(fila.draft ?: return, fila.line)
    val sinCategoria = stringResource(R.string.comun_sin_categoria)
    when (selector) {
        "categoria" -> {
            fun pon(id: String?) = onRevision(revision.copy(categories = revision.categories + (fila.line to id)))
            HojaElegir(
                stringResource(R.string.comun_categoria),
                listOf(Eleccion(sinCategoria, d.categoryId == null) { pon(null) }) +
                    (finance.categories(if (d.amountMinor < 0) CategoryKind.Expense else CategoryKind.Income) + finance.categories(CategoryKind.Transfer))
                        .map { cat -> Eleccion(cat.name, d.categoryId == cat.id) { pon(cat.id) } },
            ) { selector = null }
        }
        "marca" -> HojaElegir(
            stringResource(R.string.importar_csv_marcar_como),
            ImportMark.entries.filter { (hayTarjetas && !empezada) || it != ImportMark.Card }.map { x -> Eleccion(stringResource(x.titulo), marca == x) { onMarca(x) } },
        ) { selector = null }
        else -> Hoja(MovementText.display(d.description), onDismiss, "${Fechas.numerica(d.bookedOn)} · ${Money.format(d.amountMinor, signed = true)}") {
            Column {
                Filas(
                    0.dp,
                    { FilaCambia(stringResource(R.string.importar_csv_importar_esta_fila), fila.line !in revision.skipped, lado = 0.dp) { si -> onRevision(revision.importa(fila.line, si)) } },
                    {
                        FilaCambia(stringResource(R.string.acciones_movimiento_excluir_del_presupuesto), fila.line in revision.excluded, lado = 0.dp) { si ->
                            onRevision(revision.copy(excluded = if (si) revision.excluded + fila.line else revision.excluded - fila.line))
                        }
                    },
                    { FilaElegir(stringResource(R.string.comun_categoria), finance.category(d.categoryId)?.name ?: sinCategoria, lado = 0.dp) { selector = "categoria" } },
                    when {
                        d.amountMinor >= 0 -> null
                        // Es la marca que cambia la fila de cuenta.
                        empezada && marca == ImportMark.Card -> {
                            { FilaDato(stringResource(R.string.importar_csv_marcar_como), stringResource(R.string.importar_csv_ya_empezada), 0.dp) { Text(stringResource(marca.titulo), style = StmType.cuerpoFuerte, color = Stm.tokens.texto) } }
                        }
                        else -> {
                            { FilaElegir(stringResource(R.string.importar_csv_marcar_como), stringResource(marca.titulo), lado = 0.dp) { selector = "marca" } }
                        }
                    },
                )
            }
            if (d.amountMinor < 0) Ayuda(stringResource(R.string.importar_csv_que_hace_marcar))
        }
    }
}

/** Formatos de banco recordados en este móvil (sólo columnas y cuenta, nunca datos del archivo). */
private object FormatosCsv {
    private const val KEY = "formatos"
    private fun prefs(context: Context) = context.getSharedPreferences("csv", Context.MODE_PRIVATE)

    fun load(context: Context): List<CsvSavedFormat> = try {
        prefs(context).getString(KEY, null)?.let { Json.decodeFromString<List<CsvSavedFormat>>(it) }.orEmpty()
    } catch (_: Exception) {
        emptyList()
    }

    fun remember(context: Context, format: CsvSavedFormat) {
        prefs(context).edit().putString(KEY, Json.encodeToString(CsvSavedFormat.remember(format, load(context)))).apply()
    }
}

/** Lee el archivo en el dispositivo. Devuelve el texto y el nombre, o el motivo en español. */
private fun leerCsv(context: Context, uri: Uri): Result<Pair<String, String>> = try {
    var archivo = "archivo.csv"
    var bytes = -1L
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val n = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val s = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (n >= 0 && !cursor.isNull(n)) archivo = cursor.getString(n)
            if (s >= 0 && !cursor.isNull(s)) bytes = cursor.getLong(s)
        }
    }
    if (bytes > MAX_CSV_BYTES) {
        Result.failure(AppError.InvalidInput(context.getString(R.string.importar_csv_el_archivo_es_demasiado_grande)))
    } else {
        val data = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        if (data == null) Result.failure(AppError.InvalidInput(context.getString(R.string.importar_csv_no_he_podido_abrir_el_archivo)))
        else Result.success(CsvTable.decode(data) to archivo)
    }
} catch (_: IOException) {
    Result.failure(AppError.InvalidInput(context.getString(R.string.importar_csv_no_he_podido_abrir_el_archivo)))
} catch (_: SecurityException) {
    Result.failure(AppError.InvalidInput(context.getString(R.string.importar_csv_no_he_podido_abrir_el_archivo)))
}

private const val MAX_CSV_BYTES = 10L * 1024 * 1024

/** Mismos separadores y orden que en iOS (`CSVTable.delimiters`). */
private val SEPARADORES = listOf(';', '\t', ',')

@Composable private fun etiquetaSeparador(c: Char) = when (c) {
    ';' -> stringResource(R.string.importar_csv_punto_y_coma)
    '\t' -> stringResource(R.string.importar_csv_tabulador_2)
    else -> stringResource(R.string.importar_csv_coma)
}

private const val PERMISO_PROPIA = "propia"
private const val PERMISO_SERVIDOR = "servidor"
