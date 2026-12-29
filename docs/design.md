# Diseño y accesibilidad

Hay un rediseño en curso: azul, lima y negro, con Figtree y Outfit (Inter en Apple hasta ORC-493) y dibujos a mano alzada. El naranja se quitó el 28 de diciembre de 2026 y cada persona elige su pareja de colores (ORC-529). La base visual (colores, letra, formas e icono de la app) ya está puesta en **Android** y en **iPhone y Mac**; la marca nueva (azul, logotipo dibujado e icono con degradado) solo en Android, y en Apple sigue pendiente (ORC-493); las pantallas conservan su estructura y se rehacen después. Los iconos a mano sólo están en Android; Apple sigue con SF Symbols. Los archivos de diseño no están en el repositorio.

## Fuentes de verdad

| Qué | iPhone y Mac | Android |
| --- | --- | --- |
| Colores | `Packages/STMUI/Sources/STMUI/Palette.swift`, con los mismos valores que `Palette.kt` | `ui/theme/Palette.kt` y `Parejas.kt`, generados: no se editan a mano |
| Logotipo | — | `ui/theme/Logotipo.kt`; sus trazados, en `LogotipoTrazos.kt`, generado |
| Iconos | SF Symbols | `ui/icons/Iconos.kt`, generado: no se edita a mano |
| Tipografía y medidas | `Metrics.swift` y `Fonts.swift` de STMUI | `ui/theme/Theme.kt` |
| Componentes | STMUI y `App/Sources/Components.swift` | `ui/components/` |
| Navegación | `RootView.swift` y `Navigation.swift` de `App/Sources` | `ui/Nav.kt` y `ui/Route.kt` |

- Las rutas de Android cuelgan de `android/app/src/main/java/com/savethemoney/android/`.
- `Palette.kt`, `Parejas.kt`, `LogotipoTrazos.kt` e `Iconos.kt` se regeneran con `python3 -I android/tools/build_tokens.py <carpeta del diseño> <carpeta ui>`. La carpeta del diseño (`TOKENS.md`, los SVG de los iconos y el del logotipo) no está en el repositorio.
- `android/design/screens.json` es una exportación del diseño anterior.
- Cada `Route` de Android lleva el número de su pantalla en el diseño (1 a 49).

## Reglas

- Usa los tokens semánticos, no colores sueltos.
- Letra (ORC-530, «Tipografía» en `TOKENS.md`): Figtree en los textos y Outfit en las cifras, siempre con cifras tabulares. En Apple sigue Inter hasta ORC-493. Las licencias van junto a las fuentes: en `Fonts/` de STMUI y en `assets/licencias/` de Android. En Android:
  - Los estilos de `StmType` son Figtree; `estilo.numeros` es la variante en Outfit para una cifra suelta que no es dinero (porcentaje, día, contador) y para lo que se escribe en un campo de cifras.
  - Un importe suelto (fila, total, tarjeta) se pinta solo con `ImporteSuelto` (`ui/components/ImporteSuelto.kt`) a partir de `Money.escrito`: el signo y la parte entera en Outfit 700, lo demás en 400, sea cual sea el estilo. El corte sale de los trozos del formato (`ImporteEscrito`), nunca de buscar la coma; la regla está en `testdata/vectors/amount_parts.json`. «X de Y» y «X/mes» se hacen con `ImporteEscrito.conPlantilla`. Un importe dentro de una frase o de un botón va como texto, en Figtree.
  - Un importe suelto nunca se corta ni se sale, igual en las tres apps: si no cabe al lado de su nombre, o al nombre no le queda sitio para su palabra más larga, `AlLadoODebajo` lo baja, con todo el ancho de la fila (el nombre nunca se parte dentro de una palabra; en iOS y macOS, pendiente de comprobar); si «X de Y» no cabe en una línea, `ImporteSuelto` lo pasa a dos, solo entre los dos importes («1.234,56 €» / «de 1.500,00 €»; «X/mes» y «de X» no se parten; la regla está en `testdata/vectors/amount_lines.json`); y si un importe solo no cabe ni con todo el ancho, encoge lo justo, en una línea. TalkBack lee el importe entero. Las tarjetas del panel (`Cifra`) encogen por su cuenta, porque tienen un tamaño fijo.
  - Un título de cabecera nunca se parte dentro de una palabra (`TituloSinPartir` en Android): pasa a otra línea entre palabras y, si una palabra sola no cabe, encoge lo justo, sin tope; solo lleva «…» si ni así cabe en sus líneas. En iOS y macOS, pendiente de comprobar.
  - Dos botones juntos de una hoja, un diálogo o un pie van a la par, la mitad cada uno, solo si a los dos les cabe en su mitad su palabra más larga; si no, o con la letra grande, uno debajo del otro (`DosBotones` en Android). Ninguna palabra de un botón se parte. En iOS y macOS, pendiente de comprobar.
  - El PDF y las notificaciones usan la letra del sistema.
- Claro y oscuro, con sus versiones de más contraste: cuatro temas en Apple y seis en Android. El rediseño solo define claro y oscuro; `palette()` en Android y `Tokens.tema()` en Apple sacan los demás con los mismos colores un paso más fuertes. «Aumentar contraste» de Apple usa el paso alto de Android.
- El acento es sólo para lo interactivo o lo que vence, y siempre relleno, nunca texto. Positivo y negativo llevan signo o símbolo, nunca sólo color.
- En Apple, los estilos de texto siguen Dynamic Type y el área táctil no baja de 44 pt.
- iPhone y Android, en vertical, con la barra de navegación y «+». En Mac, barra lateral.
- El modo incógnito debe ocultar cualquier importe nuevo, y también las participaciones de la persona (con el precio se sabría cuánto hay invertido, ORC-492). El precio, que es del mercado, se ve.
- Formato español de importes y fechas en las dos plataformas.

## Rediseño en Android

- **Pantallas nuevas:** `Stm.tokens`, los estilos en español de `StmType`, `StmShapes` e `Iconos`. `Stm.colors`, los nombres Material de `StmType` y `StmIcons` son puentes para las pantallas sin rehacer; se borran con la última.
- **Acento macizo con texto o icono blanco** (`sobreAcento`) se toca. **Texto frambuesa** (`gasto`) es gasto, y sólo sale del componente `Importe`: gasto con ▼ y −, ingreso con ▲ y +. Las transferencias van en color de texto.
- **Parejas de colores** (`Pareja`): «Original», azul y lima, la de serie, y «Chicle», rosa y amarillo. Solo cambian `acento`, `acentoFuerte`, `acentoSuave`, `lima` y `limaFuerte`; se pasan a `StmTheme(pareja = …)`. Ingreso, gasto, error, el logotipo y el icono de la app no cambian. Se elige en Ajustes › «Apariencia y vista» › Colores (pantalla 69) y se guarda en la cuenta ([colores-de-la-cuenta.md](decisiones/colores-de-la-cuenta.md)); en Android lo lleva `ColoresModel` (`ui/Colores.kt`), que recuerda la última de cada cuenta para abrir sin enseñar otra y guarda sin conexión.
- **Color de apoyo**, `lima` (amarillo en «Chicle»). No llega a 3:1 sobre blanco: todo relleno suyo que informe lleva borde de 1 en `texto`.
- **Logotipo:** `Logotipo()`, un dibujo, sin el icono al lado. Su moneda es `moneda` (azul en claro, lima en oscuro) y no cambia con la pareja. El lector de pantalla lo lee como «Save the Money».
- **Icono de la app:** fondo, delante y una sola tinta en `drawable-*/ic_launcher_*.png`, copiados de `exportar/icono-app/android` del diseño. Las notificaciones usan la capa de una tinta, en blanco (`ic_aviso.xml`).
- **Iconos:** `StmIcon` elige el dibujo por tamaño: sólo trazo hasta 31 dp y mancha lima desde 32. Signos y avisos, nunca con mancha.
- **Letra grande:** los altos de los componentes son mínimos (`heightIn`), no fijos.
- **Panel de inicio** (`ui/panel/`): `Rejilla.kt` coloca y decide a qué puesto va lo que se arrastra; `RejillaPanel.kt` pinta, anima y recoge el gesto. Con la letra por encima del 130 % pasa a una columna de alto libre. Todo lo que se hace arrastrando está también en «Más opciones» de cada tarjeta.
- **Tarjeta nueva del panel:** su entrada en `WidgetKind`, su ficha en `Catalogo.kt`, sus datos en `Datos.kt` (sin pantalla, con prueba) y su contenido en `Tarjetas.kt`, en los tres tamaños, con letra grande y con los estados cargando, vacía y error.
- **Navegación** (`ui/components/Navegacion.kt`): una pantalla pide la barra con `StmScreen(destino = …)`. La barra flota sobre el contenido y trae el «+», que abre «Añadir». Una sección nueva se suma a `Pantalla30.kt` (Más) y, si se puede apuntar, a `HojaCrear`; sólo cuando funciona.
- **Cristal esmerilado** (ORC-532, `CRISTAL.md` del diseño): sólo con `Cristal(TipoCristal.…)` de `ui/components/Cristal.kt`, que decide si es cristal o macizo; ninguna pantalla lo decide. Lo llevan la barra de abajo, la barra de acciones al seleccionar, la cabecera fija (al pasar algo por debajo), menús, hojas, diálogos y lo fijo de abajo (`StmScreen(bottomBar = …)`). Macizo, con las mismas medidas, antes de Android 12, con el ahorro de batería y con el texto de alto contraste (`hayCristal`), también si cambian con la app abierta. El desenfoque es el de Compose (`GraphicsLayer` con `BlurEffect`), sin bibliotecas: `StmScreen` graba lo de debajo y el cristal lo repinta desenfocado. Los menús se pintan dentro de `StmScreen` (no son otra ventana). Con un menú, una hoja o un diálogo encima, Escape hace lo mismo que Atrás y no llega a lo de debajo; mientras algo se va, solo se consume (`escapeConAlgoEncima`). El calendario de fecha es otra ventana: lo desenfoca el sistema (`DesenfocaVentana`), y macizo si el fabricante lo apaga. Dentro de un cristal, todo es macizo y `relleno` pasa a `rellenoFuerte`. Las otras ventanas copian la pantalla segura de la app (`MismaPantallaSegura`).
- `ContrasteTest` comprueba 4,5:1 en texto y 3:1 en controles en los seis temas, con las dos parejas de colores, y el texto sobre cristal con la tarjeta entera debajo.

## Rediseño en iPhone y Mac

- **Pantallas nuevas:** los tokens de `Palette` (`fondo`, `texto`, `acento`…), los estilos de `TextStyle` con `textStyle(_:)` y los radios de `Radius`. `Palette.label` y compañía, `Typography`, `titleFont` y `Radius.card` son puentes para las pantallas sin rehacer; se borran con la última.
- **Tinte:** el general es `texto`, porque también pinta el texto de los botones del sistema. Los interruptores van en `acento` (`AccentToggleStyle`).
- **Botones** de `Components.swift`: principal (`acento` con texto negro), secundario (`relleno`), de texto (subrayado, en `texto`) y chip.
- **Pendiente, para cuando se rehagan las pantallas:** fuera del panel, de Pagos, de Prestado, de Comparar, de las juntas y de Suscripciones, los importes aún no llevan ▼ − ni ▲ +, porque cada vista los pinta por su cuenta. Lo que dibuja el sistema (listas y títulos de ventana en Mac; alertas en iPhone) sigue en la fuente del sistema. En Mac las listas van sobre `fondo`, donde el `acento` de una casilla marcada no llega a 3:1. En iPhone, los encabezados y pies de sección de las listas usan el gris del sistema, que en claro se queda en 3,2:1 sobre `fondo`; no se arregla con un color en toda la lista, porque anula el rojo de los botones de borrar y el gris de los desactivados.
- **Navegación** (`Navigation.swift`): las secciones y dónde sale cada una están en `AppSection`; una prueba comprueba que ninguna se queda sin entrada. En iPhone, `TabBar` flota sobre el contenido, también en lo que se abre desde cada pestaña; tocar la abierta vuelve a su principio y editar el panel la esconde. La barra del sistema está oculta: `TabStackReader` reserva el sitio de la nuestra en la pila de UIKit, así que una pantalla no tiene que dejarle hueco. «+» abre «Añadir» (`Adding`). En Mac, `Sidebar`, que se recorre con las flechas. Inversiones, Informes y Score crediticio se abren desde Patrimonio.
- **Panel de inicio** (`Panel*.swift`): `PanelGeometry` coloca y decide a qué puesto va lo que se arrastra; `PanelGrid` pinta, anima y recoge el gesto, con `PanelSurface` para lo que SwiftUI no da (mantener pulsado dentro de un desplazamiento y desplazar cerca de un borde). Dos columnas en iPhone y de 3 a 6 en Mac; 2 en su ventana mínima con la biblioteca abierta. Con la letra por encima del 130 %, una columna de alto libre.
- **Sin arrastrar** se puede lo mismo: «···» y acciones de VoiceOver en los dos; en Mac, además, menú contextual y atajos con la tarjeta enfocada (⌥ y flechas, ⌥ 1, 2 y 3). «Reducir movimiento» quita escalas, giros y recorridos del panel.
- **Tarjeta nueva del panel:** su entrada en `WidgetKind`, su ficha en `PanelCatalog.swift`, sus datos en `PanelCardData.swift` (sin pantalla, con prueba) y su contenido en `PanelCards.swift`, en los tres tamaños, con letra grande y con los estados cargando, vacía y error.
- **Pagos** (`Payment*.swift`): `PaymentDays` pinta los días en la pantalla y en la tarjeta del panel; las reglas están en [pagos.md](decisiones/pagos.md). Dos columnas en Mac desde 760 puntos de contenido; en su ventana mínima, una. En Mac un pago se elige pulsándolo o con el tabulador: espacio lo marca o lo desmarca, Intro lo abre y ⌘Z deshace, también desde el menú Edición. Sólo se desmarca lo que se ha marcado con la pantalla abierta: lo demás puede ser un movimiento importado del banco.
- **Prestado** (`Loan*.swift`): en iPhone, un lado cada vez; en Mac, dos columnas desde 760 puntos de contenido. Las opciones de un préstamo salen al tocarlo en iPhone, y en «···» o con el botón derecho en Mac; lo vencido las lleva además a la vista. En Mac, teclado como en Pagos, y la tecla de borrar pide confirmación.
- **Comparar** (`Compare*.swift`): `ComparisonBars` pinta las barras en la pantalla y en la tarjeta del panel; las reglas están en [comparar.md](decisiones/comparar.md). No usa Swift Charts: su barra no lleva borde, y lo que se le pone encima pierde su tamaño cuando el gráfico se anima. Las barras crecen la primera vez de cada día. En Mac, el detalle sale con el cursor, al pulsar o con las flechas; Escape lo quita. Los filtros van en la barra de la ventana y, por debajo de 760 puntos de contenido, encima del gráfico. Con los importes ocultos, lo que se comparte también los oculta.
- **Ahorro** (`Savings*.swift`, `Circle*.swift`): metas y juntas en la misma sección. En iPhone, una parte cada vez; en Mac, dos columnas desde 760 puntos de contenido. `BlockBar` pinta el progreso y `TurnRow`, los turnos, en la pantalla y en la tarjeta del panel; las reglas están en [juntas.md](decisiones/juntas.md). El detalle y el formulario de una meta siguen con el aspecto de antes.
- **Suscripciones** (`Subscription*.swift`): lista de más cara a más barata con sus filtros; en Mac, tabla desde 760 puntos de contenido y, por debajo, como en iPhone. Se editan en el formulario de pagos fijos. `PaymentSymbol` son los iconos que se pueden elegir; las reglas están en [suscripciones.md](decisiones/suscripciones.md).
- `ContrasteTests`, en STMUI, comprueba 4,5:1 en texto y 3:1 en controles en los cuatro temas.

## Movimiento en Android

Las piezas están en `ui/movimiento/` y ya tienen en cuenta «Quitar animaciones» y los importes ocultos: una pantalla las usa, no lo mira ella.

- Un gráfico entra una vez al día (`recuerdaEntrada`). Su clave se guarda en el dispositivo: sin nombres ni ids. El de una cuenta, una meta o una tarjeta entra una vez por cada una: su id va en `cosa`, que solo está en memoria.
- Una cifra o una barra sale ya puesta y se mueve solo si cambia mientras se ve. Con `clave`, también al volver con «Atrás» de un formulario; eso está solo en memoria (`UltimoVisto`).
- En una lista, cada fila con algo que se mueve necesita su `key`.
- Un botón que guarda recibe su `accion` (`Boton`, `Btn`, `PieAccion`) en vez de apagarse: dice «Guardando…» si tarda, y su ✓ si la acción acaba con `cierra(nav)` o `yaEsta()`. Lo que falta se lanza con `noVale(texto, campo)` y sale en ese campo con `falta`.
- Lo que va dentro de una hoja o un diálogo se cierra con `LocalCierraCapa`, para que salga con su animación.

## Revisar una pantalla

Mira claro, oscuro, texto grande, lector de pantalla y los estados vacío, cargando y error. Ayudas, sólo en depuración y con datos inventados:

- iPhone: `scripts/capturar-iphone.sh <carpeta> <claro|oscuro> <sección>…`, en el simulador. Los estados del panel, con `OPCIONES="-STMPanelEstado <estado>"`.
- Mac: `ScreenshotMode.swift`, con `-STMScreenshotSection <sección>`.
- Android: `android/tools/capturar.sh <carpeta> <claro|oscuro> <n>…`, con un emulador en marcha. Abre las pantallas del diseño (1 a 34), la clave de la IA, Apariencia, Colores y Pagos (43); Pagos trae los casos de la Órbita en «Próximos»: vencido, hoy, dos el mismo día, a 14 días y más de seis. Abriendo `CapturasActivity` con `adb shell am start`, `--es pareja chicle` da la otra pareja de colores y `--ez ocultos true`, los importes ocultos.

No constan una auditoría de accesibilidad ni pruebas automáticas de interfaz con capturas de referencia. «Reducir movimiento» solo tiene tratamiento propio en el panel de inicio, en Pagos, en Prestado, en Comparar, en las juntas y en Suscripciones.
