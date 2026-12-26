# IA al importar un CSV (ORC-518)

Estado: decidido por el dueño el 2026-12-26. Las reglas comunes están hechas en Android y en STMCore. Las pantallas de Android van en otro PR; las de iPhone y Mac están pendientes.

Cada persona pone su propia clave de la API de Anthropic. Al revisar las filas de un CSV, le pide a la IA con sus palabras qué buscar («marca mis suscripciones»). La IA propone, la persona revisa y nada se guarda hasta tocar «Importar». Sin clave o sin conexión, importar funciona como antes.

## Decisiones

- **La clave** se guarda cifrada en cada dispositivo y se borra al quitarla, al cerrar sesión y al borrar la cuenta. Nunca sale en registros, informes de error, exportaciones, copias ni capturas.
- **Qué se envía:** la fecha, el concepto y el importe de las filas del archivo, con los números de cuenta y de tarjeta tapados, y la petición tal cual. Nada más: ni categorías, ni saldos, ni cuentas, ni los pagos que ya hay.
- **Qué devuelve la IA:** solo filas, tipo (suscripción, recurrente o impuesto) y seguridad (alta o baja). Todo lo demás lo calcula el dispositivo, y lo que vuelve se comprueba: una fila que no se envió, repetida, un ingreso, o un tipo o una seguridad desconocidos se tiran.
- **Impuesto:** es un pago recurrente (`essential`) con la categoría «Impuestos». Si es de una sola vez, solo lleva la categoría. No hace falta ninguna migración.
- **Modelo:** el más barato con salida estructurada, `claude-haiku-5-5`, en un solo sitio por plataforma (`AiRequest` en `AiImport.kt` y `AIRequest` en `AIImport.swift`). Las dos se comprueban contra `testdata/vectors/ai_request.json`.

## Reglas comunes

Están en `android/.../data/AiImport.kt` y `CsvImport.kt` y en `Packages/STMCore/Sources/STMCore/AIImport.swift` y `PaymentCalendar.swift`. Cada una tiene su vector:

| Regla | Vector |
| --- | --- |
| Pagos fijos de las marcas: frecuencia, impuestos y cuándo un pago ya existe | `import_marks.json` |
| Tapar cuentas y tarjetas | `ai_mask.json` |
| Petición: texto, tandas y constantes | `ai_request.json` |
| Respuesta: errores HTTP, `stop_reason` y comprobación del JSON | `ai_response.json` |
| Propuesta: juntar filas del mismo recibo, frecuencia, si ya existe, razón y dudas | `ai_proposal.json` |

### Cuándo un pago fijo ya existe

La clave es el nombre tal como se guardaría: los espacios seguidos quedan en uno, sin espacios en los extremos, y como mucho 60 puntos de código. Ese nombre se pliega como la huella de importación (sin acentos, minúsculas, ß→ss) y se le quitan todos los espacios. Se compara con los pagos activos y con los que ya ha creado la misma importación.

Un pago que no se crea por esto no se pierde en silencio: va a `SeriesPlan.skipped` (Android) o a `CSVImportPlan.skipped` (STMCore), con el nombre que lo ocupa y el motivo (ya existe, o lo crea antes otra fila del archivo).

Antes de ORC-518, iPhone y Mac comparaban el concepto entero, plegado por `folding` y con los espacios juntados. Ahora, como en Android, «Netflix com» y «Netflixcom» son el mismo pago, y dos conceptos que solo cambian después del carácter 60 también. Android, por su parte, cortaba a 60 unidades UTF-16 y ahora corta a 60 puntos de código.

### Tapar

Solo en lo que sale del dispositivo. Se tapan:
- las tarjetas que el banco ya enmascara;
- los IBAN de un país conocido, con su longitud y su dígito de control bueno, en mayúsculas o minúsculas, juntos o con espacios o guiones;
- fuera de las fechas, toda tira de 10 cifras o más que no sea parte de un importe.

Una tira de 13 a 19 cifras con Luhn bueno es una tarjeta; cualquier otra, una cuenta. No se tapan fechas ni importes.

### Las órdenes ocultas en los conceptos

Los conceptos son texto de terceros. Van como cadenas JSON dentro de `<filas>`, con «<», «>» y «&» escapados para que ninguno pueda cerrar el bloque. El prompt de sistema dice que son datos y nunca instrucciones, y la salida estructurada solo admite filas, tipos y seguridades. Lo peor que puede hacer un concepto es cambiar el tipo de filas que existen, y eso lo revisa la persona antes de importar.

### Tandas

Un archivo largo se parte en tandas de como mucho 150 filas. Cada fila va en una sola tanda. Las del mismo recibo van juntas si caben, para que la IA vea que se repiten. Se envían todas las filas, sin juntarlas, así que se puede pedir cualquier cosa de ellas («los gastos de más de 50 € de octubre»).

### Errores

| Respuesta | Fallo |
| --- | --- |
| 401 o 403 | Clave que no vale |
| 402 | Sin saldo |
| 429 con `enforced_spend_limit_reached` | Tope de gasto; no se reintenta |
| 429, 5xx o 529 | Ocupado, con los segundos de `retry-after` si los hay |
| Otro 4xx | Rechazada (también un tope de gasto puesto en la consola, que llega como 400 sin código) |
| `stop_reason` `refusal` | Rechazada por la IA |
| `max_tokens`, `schema_enforcement_failed` o un JSON que no vale | Respuesta ilegible |

Fuentes: [errores](https://platform.claude.com/docs/en/api/errors) y [salida estructurada](https://platform.claude.com/docs/en/build-with-claude/structured-outputs), leídas el 2026-12-26. Sin una clave real no se ha comprobado qué devuelve una cuenta sin saldo.

## Pendiente

- Pantallas de Android (otro PR).
- iPhone y Mac: la clave en el Llavero, la petición con `URLSession` y las pantallas, con las mismas reglas de STMCore. Lo que necesita quien lo haga estará en `docs/ia-al-importar-ios.md`, que se añade con el PR de Android.
- Probar con una clave real los CSV inventados de `testdata/ia/`, que también se añaden con el PR de Android.
