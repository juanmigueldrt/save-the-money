# Diseño y accesibilidad

El diseño sigue el manual «Estilo Monarch» v2, citado en el README y en el código. El manual y el archivo de diseño original no están en el repositorio.

## Fuentes de verdad

| Qué | iPhone y Mac | Android |
| --- | --- | --- |
| Colores | `Packages/STMUI/Sources/STMUI/Palette.swift` | `ui/theme/Palette.kt`, generado: no se edita a mano |
| Tipografía y medidas | `Metrics.swift` y `Fonts.swift` de STMUI | `ui/theme/Theme.kt` |
| Componentes | STMUI y `App/Sources/Components.swift` | `ui/components/` |
| Navegación | `App/Sources/RootView.swift` | `ui/Nav.kt` y `ui/Route.kt` |

- Las rutas de Android cuelgan de `android/app/src/main/java/com/savethemoney/android/`.
- `android/design/screens.json` es una exportación del diseño que usan los scripts de `android/tools/`. Regenerar `Palette.kt` necesita además un JSON de variables que no está en el repositorio.
- Cada `Route` de Android lleva el número de su pantalla en el diseño (1 a 47).

## Reglas

- Usa los tokens semánticos, no colores sueltos.
- Títulos en Source Serif 4. El resto: fuente del sistema en Apple y Roboto Flex en Android.
- Claro y oscuro, con sus versiones de más contraste: cuatro temas en Apple y seis en Android.
- El acento es sólo para lo interactivo. Positivo y negativo llevan signo o símbolo, nunca sólo color.
- En Apple, los estilos de texto siguen Dynamic Type y el área táctil no baja de 44 pt.
- iPhone y Android, en vertical. En iPhone hay pestañas; en Mac, barra lateral.
- El modo incógnito debe ocultar cualquier importe nuevo.
- Formato español de importes y fechas en las dos plataformas.

## Revisar una pantalla

Mira claro, oscuro, texto grande, lector de pantalla y los estados vacío, cargando y error. Ayudas, sólo en depuración y con datos inventados:

- Apple: `ScreenshotMode.swift`, con `-STMScreenshotSection <sección>`.
- Android: `android/tools/capturar.sh <carpeta> <claro|oscuro> <n>…`, con un emulador en marcha.

No constan una auditoría de accesibilidad ni pruebas automáticas de interfaz con capturas de referencia. Una búsqueda en el código tampoco encontró un tratamiento explícito de «Reducir movimiento».
