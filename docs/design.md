# Diseño y accesibilidad

Hay un rediseño en curso: dirección naranja, negro y lima, con Inter y dibujos a mano alzada. En **Android** ya está puesta la base visual (colores, letra, formas, iconos e icono de la app); las pantallas conservan su estructura y se rehacen después. **iPhone y Mac** siguen con el manual «Estilo Monarch» v2. Los archivos de diseño no están en el repositorio.

## Fuentes de verdad

| Qué | iPhone y Mac | Android |
| --- | --- | --- |
| Colores | `Packages/STMUI/Sources/STMUI/Palette.swift` | `ui/theme/Palette.kt`, generado: no se edita a mano |
| Iconos | SF Symbols | `ui/icons/Iconos.kt`, generado: no se edita a mano |
| Tipografía y medidas | `Metrics.swift` y `Fonts.swift` de STMUI | `ui/theme/Theme.kt` |
| Componentes | STMUI y `App/Sources/Components.swift` | `ui/components/` |
| Navegación | `App/Sources/RootView.swift` | `ui/Nav.kt` y `ui/Route.kt` |

- Las rutas de Android cuelgan de `android/app/src/main/java/com/savethemoney/android/`.
- `Palette.kt` e `Iconos.kt` se regeneran con `python3 -I android/tools/build_tokens.py <carpeta del diseño> <carpeta ui>`. La carpeta del diseño (`TOKENS.md` y los SVG) no está en el repositorio.
- `android/design/screens.json` es una exportación del diseño anterior.
- Cada `Route` de Android lleva el número de su pantalla en el diseño (1 a 49).

## Reglas

- Usa los tokens semánticos, no colores sueltos.
- Apple: títulos en Source Serif 4 y el resto en la fuente del sistema. Android: Inter en todo, con cifras tabulares; su licencia va en `assets/licencias/`.
- Claro y oscuro, con sus versiones de más contraste: cuatro temas en Apple y seis en Android. El rediseño solo define claro y oscuro; `palette()` saca los otros cuatro con los mismos colores un paso más fuertes.
- El acento es sólo para lo interactivo. Positivo y negativo llevan signo o símbolo, nunca sólo color.
- En Apple, los estilos de texto siguen Dynamic Type y el área táctil no baja de 44 pt.
- iPhone y Android, en vertical. En iPhone hay pestañas; en Mac, barra lateral.
- El modo incógnito debe ocultar cualquier importe nuevo.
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

## Revisar una pantalla

Mira claro, oscuro, texto grande, lector de pantalla y los estados vacío, cargando y error. Ayudas, sólo en depuración y con datos inventados:

- Apple: `ScreenshotMode.swift`, con `-STMScreenshotSection <sección>`.
- Android: `android/tools/capturar.sh <carpeta> <claro|oscuro> <n>…`, con un emulador en marcha.

No constan una auditoría de accesibilidad ni pruebas automáticas de interfaz con capturas de referencia. «Reducir movimiento» solo tiene tratamiento propio en el panel de inicio de Android.
