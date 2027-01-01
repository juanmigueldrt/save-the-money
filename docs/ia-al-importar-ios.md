# IA al importar en iPhone y Mac (ORC-518)

Lo que necesita quien haga en iPhone y Mac lo que Android ya tiene. Las reglas y su porqué están en [decisiones/ia-al-importar.md](decisiones/ia-al-importar.md): aquí solo va lo que falta en la app.

## Lo que ya está en STMCore

`Packages/STMCore/Sources/STMCore/AIImport.swift` hace lo mismo que `AiImport.kt` y pasa los mismos vectores (`testdata/vectors/ai_*.json`):

| Pieza | Para qué |
| --- | --- |
| `ConceptMask.mask` | Tapar cuentas y tarjetas en los conceptos y en la petición |
| `AIRequest.body`, `AIRequest.chunks` | El cuerpo de `POST /v1/messages` y las tandas de 150 filas |
| `AIResponse.failure`, `.text`, `.answer`, `.merge` | Leer la respuesta y comprobar cada fila que devuelve la IA |
| `AIProposal.build`, `.payments` | La propuesta: pagos, frecuencia, si ya existen, la razón y las dudas |
| `CSVImportPlan.make(…payments:)` y `.skipped` | Crear los pagos al importar sin perder ninguno en silencio |

No hace falta tocar STMCore. Si una regla tiene que cambiar, se cambia también en Android y se añade el caso al vector.

La frecuencia (`AIProposal.recurrence`) solo sale si más de la mitad de los huecos entre fechas caen en la franja de la mediana. Si no, el pago va a «No lo tengo claro» con «Las fechas no siguen un ritmo fijo.», sin marcar. Al quitar filas de un pago se vuelve a calcular; si ya no se sostiene, se pregunta. Detalle en [Cada cuánto se repite](decisiones/ia-al-importar.md#cada-cuánto-se-repite).

## Lo que falta en la app

1. **La clave en el Llavero.** Un `kSecClassGenericPassword` con `kSecAttrAccessibleWhenUnlockedThisDeviceOnly` y `kSecAttrSynchronizable` a `false`, para que no vaya a iCloud ni a otro dispositivo. Con ella se guardan el día en que Anthropic la aceptó y si la persona ya dio permiso para enviar las filas. Se borra al quitarla, al cerrar sesión y al borrar la cuenta, en el mismo sitio donde hoy se borra lo local de la cuenta.
2. **Comprobarla** con la llamada más pequeña: `max_tokens` 1 y el mensaje «Hola». 200 o un 400 sin código la dan por buena; 401 o 403, por mala; 402, sin saldo; 429 con `enforced_spend_limit_reached`, tope de gasto. Sin red o con 529, no se sabe: se dice y no se guarda. Android: `ClienteIa.comprueba`.
3. **La petición** con `URLSession` y la clave en la cabecera `x-api-key`, nunca en la URL ni en el cuerpo. Las tandas van una detrás de otra. Si una falla por la clave, el saldo, el tope o la red, se para; si no, se sigue y sus filas se dicen como «no se han podido mirar». Cancelar la `Task` tiene que cortar la llamada en curso (`URLSession.data(for:)` lo hace). Android: `ClienteIa.pide`.
4. **Nada en los registros.** Los fallos van solo por `ErrorLog`, con el tipo y el estado HTTP. Ni el mensaje de un `URLError` (puede llevar la URL), ni el cuerpo, ni los conceptos.
5. **Capturas y recientes.** Mientras la pantalla de la clave está abierta, se tapa la app en el selector de apps, como con el bloqueo. iOS no deja impedir una captura de pantalla; por eso la clave guardada nunca se vuelve a enseñar, solo sus cuatro últimos caracteres.
6. **La propuesta vive en el modelo de la importación**, no en la vista. Girar el iPhone, cambiar el tamaño de la ventana en el Mac o ir a la pantalla de la clave y volver no pueden borrar lo escrito, la propuesta ni los cambios de la persona. La petición en marcha sigue aunque la vista se vaya. Salir de la importación de verdad la cancela. Android: `PeticionIa` dentro de `ImportacionCsv`.
7. **Nada se guarda hasta «Importar».** Al importar se pasan los pagos de la propuesta a `CSVImportPlan.make(…payments:)`. El pago va en la última fila del pago que entra como gasto y no es una compra con tarjeta. Los que salen en `skipped`, y los marcados que no se han creado por otra razón, se dicen en un solo aviso encima de los botones. Android: `Propuesta.alImportar` y `Propuesta.sinCrear`, con una prueba de propiedad en `RevisionIaTest`: pagos marcados = creados + omitidos.
8. **Lo marcado a mano manda.** Las filas marcadas o quitadas mientras la IA piensa, o antes de «Recuperar» y «Deshacer», no entran en ningún pago: se miran al aplicar la respuesta, no al enviarla. Las quitadas no se envían.
9. **Deshacer devuelve la categoría.** Cambiar la categoría en la hoja de un pago se recuerda en el pago. Quitarlo o «Deshacer todo» devuelve a cada fila la que tenía, salvo si se ha cambiado después a mano; «Recuperar» y «Deshacer» la vuelven a poner. «Deshacer» tras quitar un pago repone solo ese pago, en su sitio.
10. **Quitar la clave corta lo que esté en marcha.** Cerrar sesión o quitarla cancela la petición y la comprobación, y lo que llegue después no guarda ni cambia nada. Android: `IaModel.borra`.
11. **Una clave con caracteres que no caben en una cabecera** (comillas tipográficas, tildes, un salto) es «no válida», sin salir a la red: `URLSession` la rechazaría y saldría «sin conexión».

## Pantallas

El diseño aprobado está en las capturas de iPhone y Mac del diseño de ORC-518 (las tiene el dueño). Android sirve de referencia para el comportamiento: `Pantalla68.kt` es la de la clave e `ImportarConIa.kt` la de la importación (la tarjeta «Pídeselo a la IA», la hoja del permiso, la propuesta y la hoja de cada pago).

Los textos son los de `android/app/src/main/res/values/strings.xml` que empiezan por `ia_`, aprobados por el dueño el 2026-12-26; «No se ha podido crear «X». Puedes añadirlo en Pagos.» (`ia_no_creado_sin_fila`), el 2027-01-01. Hay que copiarlos a `App/Localizable.xcstrings`. Al abrir una dudosa sale arriba el motivo de la duda en lugar de la razón. La espera de «Demasiadas peticiones» va en segundos hasta 90 y, si es más, en minutos hacia arriba.

## Cómo probarlo

- Lógica: `swift test --package-path Packages/STMCore --filter AIImport` (o `tools/test-stmcore-linux.sh --filter AIImport`).
- Sin clave real: un `URLProtocol` falso que conteste como las pruebas de Android (`ClienteIaTest.kt`, `IaTest.kt`, `RevisionIaTest.kt`, `AiCsvTest.kt`).
- Con una clave real, a mano: los extractos inventados de `testdata/ia/` (los CSV, en `Fixtures/`), con la petición y el resultado esperados en su `.json`. Gasta céntimos de la cuenta de quien pruebe.
