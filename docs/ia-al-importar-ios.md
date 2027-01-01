# IA al importar en iPhone y Mac (ORC-518 y ORC-550)

Dónde está cada cosa en la app de iPhone y Mac. Las reglas y su porqué están en [decisiones/ia-al-importar.md](decisiones/ia-al-importar.md), y el contrato de la clave compartida, en [ia-en-el-servidor.md](ia-en-el-servidor.md).

## Las reglas comunes, en STMCore

`Packages/STMCore/Sources/STMCore/AIImport.swift` hace lo mismo que `AiImport.kt` y pasa los mismos vectores (`testdata/vectors/ai_*.json`):

| Pieza | Para qué |
| --- | --- |
| `ConceptMask.mask` | Tapar cuentas y tarjetas en los conceptos y en la petición |
| `AIRequest.body`, `AIRequest.chunks` | El cuerpo de `POST /v1/messages` y las tandas de 150 filas |
| `AIResponse.failure`, `.text`, `.answer`, `.merge` | Leer la respuesta y comprobar cada fila que devuelve la IA |
| `AIProposal.build`, `.payments` | La propuesta: pagos, frecuencia, si ya existen, la razón y las dudas |
| `CSVImportPlan.make(…payments:)` y `.skipped` | Crear los pagos al importar sin perder ninguno en silencio |

Si una regla tiene que cambiar, se cambia también en Android y se añade el caso al vector.

La frecuencia (`AIProposal.recurrence`) solo sale si más de la mitad de los huecos entre fechas caen en la franja de la mediana. Si no, el pago va a «No lo tengo claro» con «Las fechas no siguen un ritmo fijo.», sin marcar. Al quitar filas de un pago se vuelve a calcular; si ya no se sostiene, se pregunta. Detalle en [Cada cuánto se repite](decisiones/ia-al-importar.md#cada-cuánto-se-repite).

## Pedir por tandas, también en STMCore

| Archivo | Qué hace |
| --- | --- |
| `SharedAI.swift` | Lo que viaja con la compartida: el cuerpo de una tanda, el estado, el panel y cada `codigo` de error (`SharedAIFailure`). Decide por el código, no por el estado HTTP; uno desconocido o una respuesta que no se entiende es un fallo más |
| `AIRunner.swift` | Las tandas, una detrás de otra, con cualquiera de las dos claves (`OwnAIClient` y `SharedAIClient`): qué fallo para las siguientes, la espera de `demasiadas_seguidas`, partir una tanda demasiado grande y qué filas quedan sin mirar |
| `AIReview.swift` | La propuesta mientras la persona la revisa: marcar, cambiar, quitar, deshacer y lo que se crea al importar (`PeticionIa` y `Propuesta` en Android) |
| `AIKeyStore.swift` | La clave propia guardada. Su descripción no la lleva |

## La red y el Llavero, en STMData

- `SupabaseSharedAI.swift` llama a `ia-importar` y a las funciones del panel. Cada tanda espera hasta 160 s. Ni el SDK ni `URLSession` repiten el POST. Solo se vuelve a mandar una tanda que el servidor dice no haber mirado: con `sin_sesion`, una vez y tras renovar la sesión, o con `demasiadas_seguidas`, tras esperar. Tras un corte no se repite, porque pudo cobrarse.
- `AnthropicTransport.swift` llama a Anthropic con la clave propia, solo en la cabecera `x-api-key`, sin caché, cookies ni redirecciones.
- `KeychainAIKeyStore.swift` guarda la clave con `kSecAttrAccessibleWhenUnlockedThisDeviceOnly` y sin iCloud, junto a la cuenta de la que es, el día en que Anthropic la aceptó y el permiso para enviar las filas. Se borra al quitarla, al cerrar sesión, al borrar la cuenta y al entrar con otra.
- Los fallos van solo por `ErrorLog`: ni el mensaje, ni el cuerpo, ni los conceptos.

## La app

- `AIModel` (de `SessionModel`, no del hogar) sabe qué clave se usa. Nunca cambia sola: si la compartida falla, sale el aviso y la persona toca «Usar mi clave». El permiso para enviar es uno por clave y va con la cuenta. No haber podido leer el estado no es «sin acceso».
- `AIRequestModel` lleva una petición. Cada petición, archivo, cuenta o cierre cambia su turno, y una respuesta de antes no pisa nada. Vive en la importación: salir de ella la corta.
- `AISettingsView`, `AIKeyView` y `AIPanelView` son «Ajustes › IA», la clave propia y «Quién puede usar mi clave». Quien no tiene acceso solo ve `AIKeyView`, que no habla de nadie más.
- `AIImportSection` es la caja, el permiso, los avisos y la propuesta al importar. «Importar» no depende de nada de ello.
- Con la clave a la vista, al dejar la app se vuelve a ocultar, para que no salga en el selector de apps. iOS no deja impedir una captura de pantalla; por eso la guardada nunca se enseña, solo sus cuatro últimos caracteres.
- En el modo demo, `InMemoryBackend` y `NoAITransport` no llaman a nadie.

Los textos nuevos de ORC-550 salen de las láminas que el dueño aprobó el 2026-12-31. El 2027-01-01 aprobó además «No podemos cargar la IA.», «Puedes usar tu clave o seguir a mano.», «No podemos cargar tu gasto.», «No se ha podido guardar. Prueba otra vez.», «No se ha podido encender. Prueba otra vez.» y todos los demás que no están en las láminas, también los que solo lee VoiceOver, como «dólares» en los importes. Ese día decidió que el aviso de la sesión caducada sea «Tu sesión ha caducado» con «Vuelve a entrar para usar la IA.», sin decir que la petición sigue ahí: al volver a entrar, la pantalla de importar empieza de cero. Los de la clave propia y la propuesta son los de Android (`strings.xml`, los que empiezan por `ia_`).

## Cómo probarlo

- Lógica: `swift test --package-path Packages/STMCore --filter AIImport` (o `tools/test-stmcore-linux.sh --filter AIImport`).
- Sin clave real: `IACompartidaTests` e `IARevisionTests` (STMCore), `IACompartidaRedTests` (STMData, con un `URLProtocol` falso) e `IAAppTests` (app, con un servidor falso).
- Las pantallas: `IAPantallasTests` pinta en el simulador las de las láminas, en claro, en oscuro y con letra muy grande. Con `TEST_RUNNER_STM_CAPTURAS=<carpeta>` las guarda como imágenes; no se suben al repositorio.
- Con una clave real, a mano: los extractos inventados de `testdata/ia/` (los CSV, en `Fixtures/`), con la petición y el resultado esperados en su `.json`. Gasta céntimos de la cuenta de quien pruebe.
