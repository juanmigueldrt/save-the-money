# IA al importar un CSV (ORC-518)

Estado: decidido por el dueño el 2026-12-26 y ampliado el 2026-12-31 con la clave compartida en el servidor (ORC-550, [abajo](#clave-compartida-en-el-servidor-orc-550)). Con la clave propia está hecho en Android, iPhone y Mac. Con la compartida están hechos el servidor, iPhone y Mac; Android, pendiente.

Cada persona pone su propia clave de la API de Anthropic, o usa la del dueño si él la ha autorizado. Al revisar las filas de un CSV, le pide a la IA con sus palabras qué buscar («marca mis suscripciones»). La IA propone, la persona revisa y nada se guarda hasta tocar «Importar». Sin clave o sin conexión, importar funciona como antes.

## Decisiones

- **La clave propia** se guarda cifrada en cada dispositivo y se borra al quitarla, al cerrar sesión y al borrar la cuenta. Nunca sale en registros, informes de error, exportaciones, copias ni capturas.
- **Qué se envía:** la fecha, el concepto y el importe de las filas del archivo, y la petición de la persona, todo con los números de cuenta y de tarjeta tapados. Nada más: ni categorías, ni saldos, ni cuentas, ni los pagos que ya hay.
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

**Lo que cambia en iPhone y Mac.** Antes de ORC-518, iPhone y Mac comparaban el concepto entero, plegado por `folding` y con los espacios juntados. Ahora, como en Android, «Netflix com» y «Netflixcom» son el mismo pago, y dos conceptos que solo cambian después del carácter 60 también. Android, por su parte, cortaba a 60 unidades UTF-16 y ahora corta a 60 puntos de código.

### Tapar

Solo en lo que sale del dispositivo: los conceptos y la petición. La petición se tapa antes de cortarla a 500 puntos de código, para que el corte no deje media cuenta sin tapar. Se tapan:
- las tarjetas que el banco ya enmascara («**** 1234», «4111.XXXX.XXXX.1111»);
- los IBAN de un país conocido, con su longitud y su dígito de control bueno, en mayúsculas o minúsculas;
- fuera de las fechas, toda tira de 10 cifras o más que no sea parte de un importe.

Entre dos cifras, o dos caracteres de un IBAN, se admite como separador uno o dos espacios (también el de no separación, el de cifra y los finos), o un punto, barra, guion, guion bajo, guion tipográfico o signo menos, con un espacio opcional a cada lado. La coma no separa, porque es la de los decimales.

Una tira de 13 a 19 cifras con Luhn bueno es una tarjeta; cualquier otra, una cuenta. Se quedan sin tapar las fechas de los extremos de la tira y el importe del final («17.12.2026», «1.234.567,89»), si van separados del resto por un espacio. Tras la coma de un importe solo van una o dos cifras: con más, lo de detrás de la coma es otra tira y se tapa si llega a 10 («REF 24,[cuenta]»). Ante la duda se tapa: una fecha pegada a una cuenta sin espacio se tapa con ella. `ai_mask.json` recorre todos los separadores con una cuenta, una tarjeta y un IBAN, y comprueba que no queda ninguna tira de 10 cifras.

### Cada cuánto se repite

La frecuencia sale de los días entre una fecha y la siguiente (sin repetir fechas). Se toma la mediana de esos huecos (con un número par, la menor de las dos del centro) y se mira en qué franja cae: 6 a 8 días, cada semana; 13 a 16, cada dos semanas; 26 a 35, cada mes; 55 a 66, cada dos meses; 84 a 98, cada tres; 172 a 193, cada seis; 350 a 380, cada año.

Solo hay frecuencia si más de la mitad de los huecos caen en esa franja; con dos huecos, tienen que caer los dos. Si no, las fechas no siguen un ritmo fijo: el pago va a «No lo tengo claro» (`irregular`), sin marcar. Así, 3/8, 21/9 y 28/9 (49 y 7 días) no son «cada semana», ni 7, 7, 30 y 30 días son nada. Un mes saltado con solo tres cargos (30 y 61 días) se pregunta. Con 30, 30 y 61 sigue siendo cada mes, y un cargo suelto a los 3 días entre cuatro mensuales, también.

Si la persona quita filas de un pago, la frecuencia se vuelve a calcular con las que quedan. Si ya no se sostiene, el pago sigue como estaba y se pregunta (`PagoPropuesto.sin`).

### Recibos con números distintos

Las filas se juntan por el concepto sin las palabras con cifras, para que «NETFLIX.COM 17/10» y «Netflix.com 17/11» sean el mismo pago. Pero «SEGURO POLIZA 123» y «SEGURO POLIZA 456» son dos pólizas, y juntarlas perdería una. Por eso, dentro de un mismo recibo se miran sus números: las palabras con cifras que no son fechas. Solo es fecha una con día y mes válidos, mes y un año de 1900 a 2099, o las dos cosas («12/10», «12/2026», «17.12.26»); «45/67» es un número.

0. Se quitan los números que llevan todas las filas (un año, un contrato, el final de una tarjeta): no distinguen nada.
1. Un número de los que quedan que sale en dos fechas o más es fijo (una póliza). Si hay números fijos, cada uno es un recibo aparte y cada grupo vuelve a pasar por estas reglas. Las filas sin ninguno van a las dudosas.
2. Si ningún número se repite, puede ser una referencia que cambia cada mes («FRA 5501», «FRA 5502», «FRA 5503»). Solo se juntan si son tres filas o más, en fechas distintas y cada mes o menos a menudo.
3. Si no, no se puede saber: dos filas el mismo día, el 1 y el 15, o una sola fila de cada número. Cada número va aparte y a las dudosas (`otherNumbers`).

Así, «SEGURO 2026 POLIZA 123» y «SEGURO 2026 POLIZA 456» no se juntan por el año, y «LUZ CONTRATO 99 FRA 5501, 5502, 5503» sigue siendo un pago. Una prueba de propiedad recorre miles de combinaciones de recibos, números y fechas y comprueba que dos filas con números distintos solo acaban en el mismo pago sin duda por la regla 2.

Si ya hay un pago fijo del mismo recibo, es ese el trozo con los mismos números. Si ninguno los tiene iguales, vale el único trozo cuyos números contienen los del pago o al revés (un pago sin número y un solo trozo, por ejemplo). Si hay varios, no se sabe cuál es y van a las dudosas (`existingUnclear`). Si los números no tienen nada que ver, tampoco se da por existente: va a las dudosas (`existingOtherNumber`). En estas dos dudas la propuesta lleva el nombre del pago que ya existe (`existingName`), para decirlo en el texto. Si valen varios, se elige el primero por la clave del nombre (plegado y sin espacios, como para saber si ya existe) y, si empatan, por el nombre, comparando puntos de código. Así sale el mismo en Android y en iOS.

Si dos recibos distintos acaban con el mismo nombre de pago (60 caracteres), se juntan solo si cuestan lo mismo y llevan los mismos números. Si no, y también si son trozos del mismo recibo, el segundo va a las dudosas (`nameClash`). Nada se junta ni se da por existente sin decirlo.

Con dos filas de números distintos (por ejemplo «AGUA CANAL REF 0012» y «REF 0013») no hay forma de saber si es una referencia o dos recibos, así que van a las dudosas.

### Tipo que pide la persona

Si la petición dice de qué tipo es un pago («el gimnasio ponlo como recurrente»), vale el de la petición aunque las definiciones del prompt digan otro. Lo dice el prompt de sistema.

### Las órdenes ocultas en los conceptos

Los conceptos son texto de terceros. Van como cadenas JSON dentro de `<filas>`, con «<», «>» y «&» escapados para que ninguno pueda cerrar el bloque. El prompt de sistema dice que son datos y nunca instrucciones, y la salida estructurada solo admite filas, tipos y seguridades. Lo peor que puede hacer un concepto es cambiar el tipo de filas que existen, y eso lo revisa la persona antes de importar.

### Tandas

Un archivo largo se parte en tandas de como mucho 150 filas. Cada fila va en una sola tanda. Las filas que la persona ha quitado no se envían. Tras un 429 que no es el tope de gasto, las tandas siguientes no se lanzan: sus filas quedan como «no se han podido mirar». Con un 529 o un 5xx suelto se sigue con las demás. Las del mismo recibo van juntas si caben, para que la IA vea que se repiten. Se envían todas las filas, sin juntarlas, así que se puede pedir cualquier cosa de ellas («los gastos de más de 50 € de octubre»).

Si quedan filas sin mirar, la propuesta ofrece cómo seguir: «Usar mi clave» tras un límite, con la IA apagada o sin acceso, solo para esa importación, y «Reintentar» en los demás casos. Los dos mandan solo lo que falta y lo suman a lo ya mirado, sin volver a pagarlo ni tocar lo marcado a mano. Cortarlo o que vuelva a fallar no pierde nada. En iPhone lo prueba `App/UITests/IAUITests.swift`, que toca los botones contra un servidor simulado (`AIRehearsal`, solo en depuración).

Además, con las dos claves:

- Cancelar o parar corta en el acto: no sale ninguna tanda más. Lo ya mirado se conserva como propuesta a medias, con «Reintentar» para lo que falta. Si no trae ningún pago, o no se ha mirado nada, se vuelve a lo escrito; al volver a pedir el mismo texto sobre las mismas filas y con la misma clave, lo ya mirado no se manda otra vez. «Pedir otra cosa» desde una propuesta sí lo manda todo.
- Nunca hay dos peticiones en marcha para la misma importación: la nueva espera a que la cortada se suelte. Si mientras espera cambia la cuenta, se quita su permiso o se cambia o quita la clave propia, no llega a salir.
- «Reintentar» repite lo que se pidió, aunque el campo se haya vaciado o diga otra cosa. Un pago quitado de la propuesta no vuelve al reintentar; si se recupera con «Deshacer», sigue.
- Si una tanda suelta falla y otra se encuentra con algo que impide seguir (límite, IA apagada, sin acceso), se dice lo segundo, con su botón.
- Poner la clave desde el aviso no lo borra: su botón pasa a «Usar mi clave» y manda solo lo que falta.
- «Deshacer todo», importar y cambiar de archivo, de columnas o de cuenta cortan lo que se esté pidiendo, y lo que llegue tarde no cuenta. «Deshacer todo» descarta también lo ya mirado.
- Salir de la pantalla corta como cancelar. Cambiar o quitar la clave propia, o quitar su permiso, corta lo que se pide con ella.

### Errores

| Respuesta | Fallo |
| --- | --- |
| 401 o 403, o una clave con caracteres que no caben en una cabecera (no sale a la red) | Clave que no vale |
| 402 | Sin saldo |
| 429 con `enforced_spend_limit_reached` | Tope de gasto; no se reintenta |
| 429, 5xx o 529 | Ocupado, con los segundos de `retry-after` si los hay |
| Otro 4xx | Rechazada (también un tope de gasto puesto en la consola, que llega como 400 sin código) |
| `stop_reason` `refusal` | Rechazada por la IA |
| `max_tokens`, `schema_enforcement_failed` o un JSON que no vale | Respuesta ilegible |

Fuentes: [errores](https://platform.claude.com/docs/en/api/errors) y [salida estructurada](https://platform.claude.com/docs/en/build-with-claude/structured-outputs), leídas el 2026-12-26. Sin una clave real no se ha comprobado qué devuelve una cuenta sin saldo.

## Clave compartida en el servidor (ORC-550)

Cambia la decisión del 2026-12-26, que era guardar la clave sólo en cada dispositivo. Decidido por el dueño el 2026-12-31, con las pantallas y los textos aprobados ese día:

- **Dónde:** en Supabase, en la Edge Function `ia-importar`. La clave es un secreto de la función; las apps nunca la ven. Contrato, errores y puesta en marcha: [ia-en-el-servidor.md](../ia-en-el-servidor.md).
- **Quién:** sólo las cuentas que autoriza el dueño, desde su panel en la app. El dueño se fija una vez desde el editor SQL de Supabase, con su usuario, para que no se escriba en el repositorio. Su cuenta no tiene límite propio.
- **Cuánto:** 100 $ al mes como máximo entre todos, y 20 $ por persona salvo que el dueño ponga otro (de 1 a 100 $). Además, un tope de 100 $ en el espacio de trabajo de Anthropic de esa clave, por si falla el nuestro.
- **Qué se envía:** lo mismo que con la propia clave, con el mismo modelo, instrucciones y esquema. El servidor vuelve a tapar los números. Se guarda quién, cuándo, tokens y coste, nunca el contenido.
- **El mes** se cuenta en UTC, como la facturación de Anthropic.
- **La propia clave** sigue funcionando igual, llamando directamente a Anthropic. La app no cambia sola de una a otra.
- **Sesión caducada** (el servidor la rechaza y no se puede renovar): el aviso dice «Tu sesión ha caducado. Vuelve a entrar para usar la IA.», sin «Tu petición sigue aquí», en las tres apps. Para volver a entrar se sale de la importación y lo escrito, el archivo y la propuesta se pierden. Lo decidió el dueño el 2027-01-01. En los demás avisos (sin conexión, IA apagada, no responde) la petición sí sigue y la frase se queda.

## Diferencias con el diseño en Android

- **TalkBack al llegar la propuesta.** El diseño dice que el foco va a «N pagos en M filas». En Android se anuncia ese título (región viva), pero el foco no se mueve. Llevar el foco con `FocusRequester` no lo movía para TalkBack, y además dejaba de anunciarse. Lo aceptó el coordinador el 2026-12-26.

## Pendiente

- La clave compartida en Android: «Ajustes › IA», «Quién puede usar mi clave», el permiso antes del primer envío por el servidor y los avisos al importar, con el contrato de [ia-en-el-servidor.md](../ia-en-el-servidor.md). iPhone y Mac ya lo tienen: [ia-al-importar-ios.md](../ia-al-importar-ios.md).
- Probar con una clave real los extractos inventados de `testdata/ia/`. Sin clave, `AiCsvTest` los pasa con un servidor falso.
