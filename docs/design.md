# Diseño y accesibilidad

Hay un rediseño en curso: dirección naranja, negro y lima, con Figtree y Outfit y dibujos a mano alzada. La base visual (colores, letra, formas e icono de la app) ya está puesta en **Android** y en **iPhone y Mac**; las pantallas conservan su estructura y se rehacen después. Los iconos a mano sólo están en Android; Apple sigue con SF Symbols. Los archivos de diseño no están en el repositorio.

## Fuentes de verdad

| Qué | iPhone y Mac | Android |
| --- | --- | --- |
| Colores | `Packages/STMUI/Sources/STMUI/Palette.swift`, con los mismos valores que `Palette.kt` | `ui/theme/Palette.kt`, generado: no se edita a mano |
| Iconos | SF Symbols | `ui/icons/Iconos.kt`, generado: no se edita a mano |
| Tipografía y medidas | `Metrics.swift` y `Fonts.swift` de STMUI | `ui/theme/Theme.kt` |
| Componentes | STMUI y `App/Sources/Components.swift` | `ui/components/` |
| Navegación | `RootView.swift` y `Navigation.swift` de `App/Sources` | `ui/Nav.kt` y `ui/Route.kt` |

- Las rutas de Android cuelgan de `android/app/src/main/java/com/savethemoney/android/`.
- `Palette.kt` e `Iconos.kt` se regeneran con `python3 -I android/tools/build_tokens.py <carpeta del diseño> <carpeta ui>`. La carpeta del diseño (`TOKENS.md` y los SVG) no está en el repositorio.
- `android/design/screens.json` es una exportación del diseño anterior.
- Cada `Route` de Android lleva el número de su pantalla en el diseño (1 a 49).

## Reglas

- Usa los tokens semánticos, no colores sueltos.
- Letra (ORC-530, «Tipografía» en `TOKENS.md`): Figtree en los textos y Outfit en las cifras, siempre con cifras tabulares. Las licencias van junto a las fuentes: en `Fonts/` de STMUI y en `assets/licencias/` de Android. En iPhone y Mac:
  - Los estilos de `TextStyle` son Figtree; `numberStyle(_:)` (o `estilo.numbers`) es la variante en Outfit para una cifra suelta que no es dinero (porcentaje, día, contador) y lo que se escribe en un campo de importe (`AmountField`).
  - Un importe suelto (fila, total, tarjeta) se pinta solo con `AmountText` (STMUI) a partir de `Money.written`: el signo y la parte entera en Outfit 700, lo demás en 400, sea cual sea el estilo, al tamaño del `textStyle` que lo rodea. El corte sale de los atributos del formato del número (`WrittenAmount`), nunca de buscar la coma; la regla está en `testdata/vectors/amount_parts.json`. «X de Y» y «X/mes» se hacen con `WrittenAmount.template`. Un importe dentro de una frase o de un botón va como texto, en Figtree.
  - Los miles se agrupan también con cuatro cifras («1.234,56 €»), como en Android, aunque el formato de España del sistema no lo haga.
  - Un importe suelto nunca se corta ni se sale: `BesideOrBelow` lo baja bajo su nombre, con todo el ancho de la fila, si no cabe o con las letras grandes de accesibilidad (filas de movimientos, cuentas, pendientes, presupuesto e informes). Si «X de Y» no cabe en una línea, pasa a dos entre los dos importes, nunca dentro de uno. Si un importe solo no cabe ni en todo el ancho (letra de accesibilidad máxima en un iPhone de 375 puntos), encoge lo justo en una línea: «−1.234.567,89 €» se queda al 90 % en una fila y al 50 % en `cifraEnorme`. En las tarjetas del panel (`MainFigure`), que tienen un tamaño fijo, encoge siempre que haga falta.
  - Android (`ImporteSuelto`) aún pone el importe en una línea sin encoger: con la letra máxima en un teléfono estrecho puede salirse.
  - Pendiente: hay filas que aún ponen el importe con `HStack` y `Spacer` en vez de `BesideOrBelow`.
- Claro y oscuro, con sus versiones de más contraste: cuatro temas en Apple y seis en Android. El rediseño solo define claro y oscuro; `palette()` en Android y `Tokens.tema()` en Apple sacan los demás con los mismos colores un paso más fuertes. «Aumentar contraste» de Apple usa el paso alto de Android.
- El acento es sólo para lo interactivo o lo que vence, y siempre relleno, nunca texto. Positivo y negativo llevan signo o símbolo, nunca sólo color.
- En Apple, los estilos de texto siguen Dynamic Type y el área táctil no baja de 44 pt.
- iPhone y Android, en vertical, con la barra de navegación y «+». En Mac, barra lateral.
- El modo incógnito debe ocultar cualquier importe nuevo, y también las participaciones de la persona (con el precio se sabría cuánto hay invertido, ORC-492). El precio, que es del mercado, se ve.
- Formato español de importes y fechas en las dos plataformas.

## Rediseño en Android

- **Pantallas nuevas:** `Stm.tokens`, los estilos en español de `StmType`, `StmShapes` e `Iconos`. `Stm.colors`, los nombres Material de `StmType` y `StmIcons` son puentes para las pantallas sin rehacer; se borran con la última.
- **Naranja macizo con texto negro** se toca. **Texto naranja** es gasto, y sólo sale del componente `Importe`: gasto con ▼ y −, ingreso con ▲ y +. Las transferencias van en color de texto.
- **Una sola lima**, `#B4F03C`. No llega a 3:1 sobre blanco: todo relleno lima que informe lleva borde de 1 en `texto`.
- **Iconos:** `StmIcon` elige el dibujo por tamaño: sólo trazo hasta 31 dp y mancha lima desde 32. Signos y avisos, nunca con mancha.
- **Letra grande:** los altos de los componentes son mínimos (`heightIn`), no fijos.
- **Panel de inicio** (`ui/panel/`): `Rejilla.kt` coloca y decide a qué puesto va lo que se arrastra; `RejillaPanel.kt` pinta, anima y recoge el gesto. Con la letra por encima del 130 % pasa a una columna de alto libre. Todo lo que se hace arrastrando está también en «Más opciones» de cada tarjeta.
- **Tarjeta nueva del panel:** su entrada en `WidgetKind`, su ficha en `Catalogo.kt`, sus datos en `Datos.kt` (sin pantalla, con prueba) y su contenido en `Tarjetas.kt`, en los tres tamaños, con letra grande y con los estados cargando, vacía y error.
- **Navegación** (`ui/components/Navegacion.kt`): una pantalla pide la barra con `StmScreen(destino = …)`. La barra flota sobre el contenido y trae el «+», que abre «Añadir». Una sección nueva se suma a `Pantalla30.kt` (Más) y, si se puede apuntar, a `HojaCrear`; sólo cuando funciona.
- `ContrasteTest` comprueba 4,5:1 en texto y 3:1 en controles en los seis temas.

## Rediseño en iPhone y Mac

- **Pantallas nuevas:** los tokens de `Palette` (`fondo`, `texto`, `acento`…), los estilos de `TextStyle` con `textStyle(_:)` y los radios de `Radius`. `Palette.label` y compañía, `Typography`, `titleFont` y `Radius.card` son puentes para las pantallas sin rehacer; se borran con la última.
- **Tinte:** el general es `texto`, porque también pinta el texto de los botones del sistema. Los interruptores van en `acento` (`AccentToggleStyle`).
- **Botones** de `Components.swift`: principal (`acento` con texto blanco, `sobreAcento`), secundario (`relleno`), de texto (subrayado, en `texto`) y chip.
- **Marca** (ORC-529): azul y lima, sin naranja; el gasto, en frambuesa. **Logotipo** (`Logotipo` de `Components.swift`): un dibujo del catálogo (`Assets.xcassets/Logotipo`, los SVG `logotipo-sobre-claro` y `-sobre-oscuro` del diseño), sin el icono al lado, en Iniciar sesión y en la cabecera de la barra lateral de Mac. Su moneda es `moneda` (azul en claro, lima en oscuro) y no cambia con la pareja de colores. VoiceOver lo lee como «Save the Money». **Icono de la app:** `AppIcon`, copiado de `exportar/icono-app/iphone` y `mac` del diseño. **Pareja de colores** (ORC-529): «Original» (azul y lima) o «Chicle» (rosa y amarillo), en Ajustes › Apariencia › Colores (`ColorsView`; en Mac, una hoja). Solo cambian `acento`, `acentoFuerte`, `acentoSuave`, `lima` y `limaFuerte` (`PaletteChoice`). Se guarda en la cuenta, en `profiles.color_pair`, con `ColorsModel`, espejo de `ColoresModel` de Android: cambia al momento, sin conexión se queda en el dispositivo y sube al volver, y vale el último cambio. Sin la columna, con valor nulo o desconocido, «Original», sin fallar ni bloquear la carga del perfil.
- **Pendiente, para cuando se rehagan las pantallas:** fuera del panel, de Pagos, de Prestado, de Comparar, de las juntas y de Suscripciones, los importes aún no llevan ▼ − ni ▲ +, porque cada vista los pinta por su cuenta. Lo que dibuja el sistema (listas y títulos de ventana en Mac; alertas en iPhone) sigue en la fuente del sistema. En Mac las listas van sobre `fondo`, donde el `acento` de una casilla marcada no llega a 3:1. En iPhone, los encabezados y pies de sección de las listas usan el gris del sistema, que en claro se queda en 3,2:1 sobre `fondo`; no se arregla con un color en toda la lista, porque anula el rojo de los botones de borrar y el gris de los desactivados.
- **Navegación** (`Navigation.swift`): las secciones y dónde sale cada una están en `AppSection`; una prueba comprueba que ninguna se queda sin entrada. En iPhone, `TabBar` flota sobre el contenido, también en lo que se abre desde cada pestaña; tocar la abierta vuelve a su principio y editar el panel la esconde. La barra del sistema está oculta: `TabStackReader` reserva el sitio de la nuestra en la pila de UIKit, así que una pantalla no tiene que dejarle hueco. «+» abre «Añadir» (`Adding`). En Mac, `Sidebar`, que se recorre con las flechas. Inversiones, Informes y Score crediticio se abren desde Patrimonio.
- **Panel de inicio** (`Panel*.swift`): `PanelGeometry` coloca y decide a qué puesto va lo que se arrastra; `PanelGrid` pinta, anima y recoge el gesto, con `PanelSurface` para lo que SwiftUI no da (mantener pulsado dentro de un desplazamiento y desplazar cerca de un borde). Dos columnas en iPhone y de 3 a 6 en Mac; 2 en su ventana mínima con la biblioteca abierta. Con la letra por encima del 130 %, una columna de alto libre.
- **Sin arrastrar** se puede lo mismo: «···» y acciones de VoiceOver en los dos; en Mac, además, menú contextual y atajos con la tarjeta enfocada (⌥ y flechas, ⌥ 1, 2 y 3). «Reducir movimiento» quita escalas, giros y recorridos del panel.
- **Tarjeta nueva del panel:** su entrada en `WidgetKind`, su ficha en `PanelCatalog.swift`, sus datos en `PanelCardData.swift` (sin pantalla, con prueba) y su contenido en `PanelCards.swift`, en los tres tamaños, con letra grande y con los estados cargando, vacía y error.
- **Pagos** (`Payment*.swift`): `PaymentDays` pinta los días en la pantalla y en la tarjeta del panel; las reglas están en [pagos.md](decisiones/pagos.md). Dos columnas en Mac desde 760 puntos de contenido; en su ventana mínima, una. En Mac un pago se elige pulsándolo o con el tabulador: espacio lo marca o lo desmarca, Intro lo abre y ⌘Z deshace, también desde el menú Edición. Sólo se desmarca lo que se ha marcado con la pantalla abierta: lo demás puede ser un movimiento importado del banco.
- **Prestado** (`Loan*.swift`): en iPhone, un lado cada vez; en Mac, dos columnas desde 760 puntos de contenido. Las opciones de un préstamo salen al tocarlo en iPhone, y en «···» o con el botón derecho en Mac; lo vencido las lleva además a la vista. En Mac, teclado como en Pagos, y la tecla de borrar pide confirmación.
- **Comparar** (`Compare*.swift`): `ComparisonBars` pinta las barras en la pantalla y en la tarjeta del panel; las reglas están en [comparar.md](decisiones/comparar.md). No usa Swift Charts: su barra no lleva borde, y lo que se le pone encima pierde su tamaño cuando el gráfico se anima. Las barras crecen la primera vez de cada día. En Mac, el detalle sale con el cursor, al pulsar o con las flechas; Escape lo quita. Los filtros van en la barra de la ventana y, por debajo de 760 puntos de contenido, encima del gráfico. Con los importes ocultos, lo que se comparte también los oculta.
- **Ahorro** (`Savings*.swift`, `Circle*.swift`): metas y juntas en la misma sección. En iPhone, una parte cada vez; en Mac, dos columnas desde 760 puntos de contenido. `BlockBar` pinta el progreso y `TurnRow`, los turnos, en la pantalla y en la tarjeta del panel; las reglas están en [juntas.md](decisiones/juntas.md). El detalle de una meta lleva sus monedas (abajo); su formulario sigue con el aspecto de antes.
- **Suscripciones** (`Subscription*.swift`): lista de más cara a más barata con sus filtros; en Mac, tabla desde 760 puntos de contenido y, por debajo, como en iPhone. Se editan en el formulario de pagos fijos. `PaymentSymbol` son los iconos que se pueden elegir; las reglas están en [suscripciones.md](decisiones/suscripciones.md).
- **Gráficos nuevos** (ORC-531, `GRAFICOS.md` del diseño): escalera encima de «Tus cifras» de Presupuesto (`StairsChart.swift`), río en Flujo de caja (`CashFlowView.swift`, en lugar del Sankey), monedas al abrir una meta (`CoinsChart.swift`), mes en puntos en la vista «Por día» de Informes (`MonthDotsChart.swift`) y órbita en la vista «Próximos» de Pagos (`OrbitChart.swift`). El cálculo y la geometría están en STMCore (`Charts.swift`, `ChartsCalendar.swift`), con los vectores compartidos con Android (`rio`, `escalera`, `te_queda`, `monedas`, `mes_en_puntos`, `orbita` y `gastar_hoy`). Lo común (`ChartKit.swift`): la entrada corre la primera vez del día, y con «Reducir movimiento» sale dibujado con un fundido; tocar una parte (en Mac, pasar el puntero) enseña su nombre e importe y baja lo demás al 32 %; cada dibujo es un solo elemento para VoiceOver, con su frase, y las filas de debajo llevan los mismos datos. Con la letra de accesibilidad, el dibujo va sin rótulos y la letra de dentro no pasa de `xxLarge`. «No cuenta» de «Por día» se guarda en el dispositivo, por hogar (`stm.reports.notCounted.<hogar>`); sin elegir, Vivienda. En la órbita, como en Android, ningún pago pisa «Hoy» ni a otro: se aparta hacia fuera, nunca más cerca que uno que vence antes ni más allá del aro de 14 días, y si no cabe así encogen todos a la vez. Un rótulo que pisaría otro, un pago, «Hoy» o los días de un aro prueba al otro lado y, si tampoco cabe, no sale: el pago se ve al tocarlo y en la lista. «Puedes gastar hoy» dice «Para gastar te quedan X, sin tocar el ahorro.» solo si el reparto aparta ahorro y queda algo; si no, «Te quedan X». Pendiente en Android: la regla de los rótulos de la órbita, y los nombres de la escalera recortados al ancho de su barra.
- **Cristal** (ORC-532, `CRISTAL.md` del diseño): Liquid Glass desde iOS 26 y macOS 26; antes, macizo con las mismas medidas. Sólo con `cristal(_:solid:in:)`, `cristalGroup` y `cristalBar` de `Glass.swift`, que deciden con `Cristal.isOn`; ninguna pantalla lo decide. Lo llevan la barra de abajo (tinte `liquido`) y su «+» (`liquidoAcento`, el acento de la pareja), los botones sueltos de la cabecera del panel, fija arriba y sin banda, la barra de acciones al seleccionar movimientos (en Mac sigue negra y maciza), las hojas del rediseño (`PanelSheet`, tinte `liquidoFuerte`, con el radio y la separación del sistema), la zona del botón fijo de abajo al editar el panel (`cristalFondo`), la barra lateral de Mac (la pinta el sistema, 208 de ancho) y los botones de la barra de Mac, que comparten pieza. Los menús y las alertas los pinta el sistema. Dentro de una hoja de cristal, el gris de botones y muestras es `Cristal.relleno` (`rellenoFuerte`). Los avisos (deshacer) son negros y macizos. «Reducir transparencia» y «Aumentar contraste» los resuelve el sistema. Los siete tokens están en `Palette` y `ContrasteTests` comprueba la ficha y el texto sobre cristal con la tarjeta entera debajo, como el `ContrasteTest` de Android. En DEBUG, `-STMSinCristal YES` enseña lo macizo en un simulador con iOS 26 o más.
- `ContrasteTests`, en STMUI, comprueba 4,5:1 en texto y 3:1 en controles en los cuatro temas y las dos parejas de colores.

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
- Android: `android/tools/capturar.sh <carpeta> <claro|oscuro> <n>…`, con un emulador en marcha.

No constan una auditoría de accesibilidad ni pruebas automáticas de interfaz con capturas de referencia. «Reducir movimiento» solo tiene tratamiento propio en el panel de inicio, en Pagos, en Prestado, en Comparar, en las juntas y en Suscripciones.
