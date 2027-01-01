# La IA con la clave del dueño, en el servidor (ORC-550)

Estado: la parte del servidor está hecha (función `supabase/functions/ia-importar` y migración `20261231090000_orc550_ia_compartida.sql`). iPhone y Mac ya la usan ([ia-al-importar-ios.md](ia-al-importar-ios.md)); Android está pendiente. Los textos y reglas de las pantallas, aprobados por el dueño el 2026-12-31, están en el diseño de ORC-550. La decisión está en [ia-al-importar.md](decisiones/ia-al-importar.md#clave-compartida-en-el-servidor-orc-550).

Las cuentas que autoriza el dueño usan la IA al importar sin poner ninguna clave: la app manda las filas a la función `ia-importar`, que llama a Anthropic con la clave del dueño y apunta lo que cuesta. Quien tenga su propia clave puede seguir usándola como hasta ahora; las dos formas mandan lo mismo a Anthropic.

## Lo que hace la función

1. Comprueba la sesión con el servidor de auth de Supabase. El usuario sale del token, nunca del cuerpo.
2. Lee el cuerpo y comprueba sus límites. Lo que no encaja se rechaza entero, sin arreglarlo.
3. Construye la petición a Anthropic: modelo, instrucciones, esquema y salida máxima son los del servidor, los mismos de `AiRequest` y `AIRequest` (`testdata/vectors/ai_request.json`). Vuelve a tapar los números de cuenta y de tarjeta de los conceptos y de la petición (`ai_mask.json`). Los conceptos van como datos en JSON escapado, nunca como instrucciones.
4. Reserva en la base de datos lo más que puede costar la llamada. Si la base de datos no contesta, no llama.
5. Llama a Anthropic sin reintentos, con un tiempo máximo de 100 s.
6. Apunta lo que ha costado de verdad y devuelve sólo las filas que pasan la comprobación de `ai_response.json`.

## Petición

`POST {SUPABASE_URL}/functions/v1/ia-importar`, con la sesión de la persona en `Authorization: Bearer <access token>`, como cualquier llamada a Functions con supabase-kt o supabase-swift (`functions.invoke`). Cada llamada es una tanda.

```json
{
  "peticion": "Marca mis suscripciones y recibos, y busca impuestos",
  "moneda": "EUR",
  "filas": [
    { "fila": 3, "fecha": "2026-10-17", "concepto": "NETFLIX.COM 17/10", "importe": -1299 }
  ]
}
```

| Campo | Regla |
| --- | --- |
| `peticion` | Lo que ha escrito la persona, tal cual, hasta 2000 puntos de código (más larga, `demasiado_grande`). El servidor quita los espacios de los extremos, la tapa y la corta a 500 puntos de código |
| `moneda` | Código ISO de la cuenta, tres letras mayúsculas |
| `filas` | De 1 a 150, las de una tanda de `AiRequest.chunks` / `AIRequest.chunks`. Sólo las que se pueden importar |
| `fila` | Número de fila del archivo, entero desde 1, sin repetir |
| `fecha` | `AAAA-MM-DD`, una fecha que existe |
| `concepto` | Texto del banco, hasta 300 puntos de código. Puede ir sin tapar: el servidor lo tapa |
| `importe` | Entero en unidades menores (céntimos). Negativo es un gasto |

No se admiten más claves, ni en el cuerpo ni en las filas. El cuerpo no puede pasar de 256 KiB.

## Respuesta

`200`:

```json
{
  "entendida": true,
  "filas": [{ "fila": 3, "tipo": "suscripcion", "seguridad": "alta" }],
  "descartadas": 0,
  "queda_centimos": 1120
}
```

`entendida`, `filas` y `descartadas` son lo mismo que hoy da `AiResponse.answer` con la propia clave: la app puede pasar `{"entendida", "filas"}` por esa misma comprobación y seguir con la propuesta como ahora. `queda_centimos` es lo que le queda a la persona este mes después de esta llamada, en céntimos de dólar; nulo si no se ha podido apuntar el gasto o si el dueño le ha quitado el acceso mientras la llamada estaba en marcha.

## Errores

Siempre `{"error": {"codigo": "...", ...}}`. La app decide por `codigo`, no por el estado HTTP. Ninguno bloquea: las filas, lo escrito y lo marcado se quedan como estaban, e «Importar» sigue ahí.

Un 5xx sin ese JSON (la página de error de un proxy, un cuerpo vacío o un 504 al pasar los 150 s) se trata como `ia_no_disponible`: «La IA no responde», con «Reintentar». Un 4xx sin ese JSON es un código que no se conoce: «No ha salido bien».

| `codigo` | HTTP | Qué pasa | Datos | En la app |
| --- | --- | --- | --- | --- |
| `sin_sesion` | 401 | Sin token, o uno que no vale (también si la cuenta se ha borrado) | | Renovar la sesión y repetir la misma tanda una vez; si vuelve a fallar, volver a iniciar sesión |
| `sin_autorizar` | 403 | La cuenta no puede usar la clave del dueño, o se le ha quitado | | «Ya no tienes acceso a la IA» |
| `ia_desactivada` | 403 | El dueño la ha apagado para todos | | «La IA está apagada por ahora» |
| `limite_persona` | 402 | Lo que le queda a la persona no llega para lo más que puede costar esta llamada | `tope_centimos`, `queda_centimos`, `coste_maximo_centimos`, `mes`, `renueva` | «Has llegado a tu límite de este mes» o, si `queda_centimos` > 0, «Te quedan 0,03 $ y esta petición puede costar más» |
| `limite_total` | 402 | Lo mismo con los 100 $ de todos | `queda_centimos`, `coste_maximo_centimos`, `mes`, `renueva` | «La IA ha llegado a su límite de este mes» |
| `demasiadas_seguidas` | 429 | Más de 10 llamadas en un minuto de la misma persona | `reintentar_en` (segundos; también en `retry-after`) | Ningún error: espera esos segundos y vuelve a mandar la misma tanda ([un archivo largo](#un-archivo-largo)) |
| `demasiado_grande` | 413 | Más de 150 filas, una petición de más de 2000 caracteres, un concepto de más de 300, un cuerpo de más de 256 KiB o una tanda que podría pasar de 90 000 tokens de entrada | | Partir en tandas más pequeñas |
| `peticion_no_valida` | 400 | El cuerpo no encaja con el contrato | | Es un fallo de la app |
| `ia_no_disponible` | 503 | No se ha podido comprobar la sesión o el límite, Anthropic no contesta o falla, falta la clave o Anthropic no la acepta | | «La IA no responde», con «Reintentar» |
| `ia_rechaza` | 422 | La IA no ha querido contestar (`refusal`) | | Como `AiFailure.Refused` |
| `respuesta_ilegible` | 502 | La respuesta no se puede leer | | Como `AiFailure.BadAnswer` |

Una cuenta sin autorizar sólo puede recibir `sin_sesion`, `sin_autorizar`, `peticion_no_valida`, `demasiado_grande` e `ia_no_disponible` (si falla la base de datos o el servidor de auth). Ninguno depende de lo que hagan otras cuentas, ni del interruptor, ni de los límites: no puede averiguar si otras están autorizadas, ni cuánto se gasta.

### Un archivo largo

La app manda las tandas una detrás de otra, como hoy. Cada tanda es una llamada con su propia reserva, así que el límite puede llegar a mitad de un archivo: lo ya mirado se queda y se enseña con «No se han podido mirar 12 filas. Vuelve a pedirlo o márcalas a mano.». Tras `sin_sesion`, la app renueva la sesión y repite esa misma tanda una vez: el servidor la rechaza antes de reservar nada, así que no se cobra dos veces. Si no se puede renovar o vuelve a dar `sin_sesion`, para. Tras `sin_autorizar`, `ia_desactivada`, `limite_persona`, `limite_total` o `ia_no_disponible` no se lanzan las tandas siguientes; tras `ia_rechaza` o `respuesta_ilegible`, se sigue con las demás.

Como mucho van 10 llamadas por minuto y persona. Un archivo que necesita más de 10 tandas (más de 1500 filas) no da error: tras `demasiadas_seguidas`, la app espera `reintentar_en` segundos sin decir nada más que el avance de siempre y vuelve a mandar la misma tanda. Esa tanda no se ha reservado ni cobrado. Si la persona cancela mientras espera, se queda lo ya mirado y el resto son filas sin mirar.

El tiempo máximo de una Edge Function en el plan gratuito es de 150 s ([límites](https://supabase.com/docs/guides/functions/limits)). Por eso cada llamada lleva una sola tanda y la función espera a Anthropic como mucho 100 s. Una tanda de 150 filas con Haiku 5.5 y esfuerzo bajo debería caber de sobra, pero no se ha medido con una clave real. La app debe esperar al menos 150 s a cada llamada.

## Cómo sabe la app si puede usarla

`POST /rest/v1/rpc/ia_estado` (sin argumentos), con la sesión. Sin autorizar:

```json
{ "autorizada": false }
```

Autorizada:

```json
{
  "autorizada": true, "activa": true, "es_dueno": false,
  "tope_centimos": 2000, "gastado_centimos": 880, "queda_centimos": 1120, "limita": "persona",
  "mes": "2026-12", "renueva": "2027-01-01T00:00:00Z"
}
```

- `tope_centimos` nulo: sin límite propio (la cuenta del dueño); sólo cuenta el de todos.
- `queda_centimos` es lo menor entre lo que le queda a la persona y lo que queda entre todos. `limita` dice cuál de los dos es.
- `mes` y `renueva` salen del servidor, no del dispositivo. El mes se cuenta en UTC, como Anthropic: se renueva el día 1 a las 00:00 UTC. `renueva` es ese instante en ISO 8601 con zona (`Z`); la app lo pasa a su hora local para enseñarlo («Se renueva el 1 de enero»; en Madrid es la 1:00 en invierno y las 2:00 en verano). En América, el instante cae aún el último día del mes anterior en la hora local: la app enseña la fecha local que salga, sin corregirla. El mismo campo va en los errores de límite y en el panel del dueño.

## El panel del dueño

Sólo la cuenta que el dueño ha fijado como dueña (ver «Puesta en marcha»). Lo comprueba la base de datos con la sesión: a cualquier otra cuenta, PostgREST le contesta 403 con el código `42501`, sin más detalle.

| Llamada | Argumentos | Devuelve |
| --- | --- | --- |
| `rpc/ia_panel` | | `activa`, `clave_rechazada`, `tope_total_centimos`, `gastado_total_centimos`, `queda_total_centimos`, `mes`, `renueva` y `personas`: `id`, `usuario`, `nombre`, `es_dueno`, `tope_centimos` (nulo, sin límite propio), `gastado_centimos`, `en_su_limite`. Primero el dueño y luego por usuario |
| `rpc/ia_dar_acceso` | `p_usuario` (el usuario exacto con el que entra), `p_tope_centimos` (de 100 a 10000; nulo, 20 $) | `{"id", "usuario", "nombre"}` o `{"error": "no_existe" \| "ya_tiene_acceso" \| "cantidad_no_valida"}` |
| `rpc/ia_cambiar_limite` | `p_id`, `p_tope_centimos` (de 100 a 10000) | `{"id": ...}` o `{"error": "no_existe" \| "cantidad_no_valida" \| "es_dueno"}` |
| `rpc/ia_quitar_acceso` | `p_id` | `{"id": ...}` o `{"error": "no_existe" \| "es_dueno"}` |
| `rpc/ia_interruptor` | `p_activa` | `{"activa": ...}` |

- Buscar un usuario sólo vale con el nombre exacto: no hay búsqueda parcial ni lista de cuentas.
- `nombre` es el nombre visible de la persona (texto, puede ser nulo). Es nulo si no lo tiene puesto, y también si está vacío o sólo tiene espacios. Con nulo, la app enseña `usuario`.
- El usuario es del primero que lo coge al registrarse, así que alguien podría registrar antes el que vas a escribir. El nombre visible tampoco lo confirma: lo escribe cada persona y lo puede cambiar cuando quiera, así que quien coja antes el usuario puede poner también «María». Lo único que vale es que la persona te diga su usuario exacto por una vía que ya conozcas (en persona, por teléfono, por el chat de siempre). `ia_dar_acceso` devuelve `usuario` y `nombre` para que la app enseñe a quién se ha dado el acceso, no como prueba. Si te has equivocado, se quita con `ia_quitar_acceso`.
- `gastado_total_centimos` incluye lo gastado por cuentas a las que se ha quitado el acceso o que se han borrado, aunque ya no salgan en `personas`.
- `clave_rechazada` es verdadero si la última vez Anthropic contestó 401 o 403, o faltaba el secreto con la clave. Se borra con la siguiente llamada que va bien. A los demás sólo les llega `ia_no_disponible`.
- Los límites de cada persona pueden sumar más de 100 $: manda siempre el de todos. El de todos no se cambia desde la app.
- Quitar el acceso vale desde la petición siguiente; la que esté en marcha termina y su gasto cuenta.

## Dinero

- La base de datos cuenta en nanodólares (1 $ = 10⁹) en enteros de 64 bits, y los precios en nanodólares por token. Nada pasa por coma flotante.
- A las apps les llegan céntimos de dólar, enteros: lo gastado redondeado hacia arriba y lo que queda hacia abajo.
- El precio de Haiku 5.5 está en la tabla `private.ia_precios`, leído de la [página de precios](https://platform.claude.com/docs/en/about-claude/pricing) el 2026-12-31. Si Anthropic lo cambia, se cambia esa fila. Un modelo sin fila no se llama.

### La reserva

Antes de llamar se reserva lo más que puede costar: los tokens de entrada como mucho son los bytes de todo lo que se manda más 4000 (un token nunca es menos de un byte, y el margen cubre lo que añade la salida estructurada), y los de salida, `max_tokens` (16 000). La reserva, el ritmo y los dos límites se comprueban con la fila de ajustes bloqueada, así que dos reservas a la vez no se pasan: la segunda ve la primera (`supabase/tests/api/ia_compartida.py` lo prueba con 25 a la vez; la prueba depende del orden en que lleguen, así que sin el cerrojo lo normal es que falle, pero no es seguro). Una cuenta sin autorizar contesta antes de coger el cerrojo, así que no espera a nadie ni puede saber por el tiempo que alguien la está usando; también lo prueba ese archivo.

### Qué se cuenta como gastado

Ante la duda, gastado.

| Qué pasa | Qué cuenta |
| --- | --- |
| Anthropic contesta con el uso | El uso real, aunque pase de lo reservado. Los tokens de caché, que la función no pide, al precio de salida |
| Contesta sin un uso que se pueda leer | Lo reservado |
| Un 4xx (también el tope del espacio de trabajo) o un 529 | 0 |
| Otro 5xx | Lo reservado |
| Sin respuesta, tiempo agotado o la respuesta cortada a mitad | Lo reservado |
| La función muere con la reserva hecha | Lo reservado, para siempre |
| No se puede apuntar el gasto después de llamar | Lo reservado (la reserva se queda abierta) |
| Cambia el mes entre la reserva y el cierre | Cuenta en el mes de la reserva |

## Lo que se guarda y lo que no

- Se guarda, en `private.ia_uso`: quién, cuándo, el modelo, los tokens, el coste y el estado. Nunca las filas, la petición ni la respuesta.
- La función no escribe en sus registros nada de lo que entra o sale: sólo un código fijo cuando algo falla (`ia-importar: reserva_fallida`, `ia-importar: anthropic_529`…), sin mensajes de error, cuerpos, ids ni tokens. El SDK de Anthropic va con sus registros apagados. Las pruebas lo comprueban.
- Supabase registra de cada invocación lo de cualquier petición (hora, estado, duración), no el cuerpo.
- Al borrar una cuenta se borra su acceso y su uso deja de ser suyo (`user_id` nulo), pero su gasto sigue contando en el total del mes.

## Seguridad

- La clave de Anthropic es un secreto de las Edge Functions (`IA_ANTHROPIC_CLAVE`). No está en el repositorio, ni en ninguna tabla, ni en las apps, ni sale en respuestas ni registros. El SDK la manda sólo a `https://api.anthropic.com`, fijado en el código.
- Las tablas están en el esquema `private`, que PostgREST no publica, con RLS y sin permisos para nadie. Sólo las tocan sus funciones.
- `ia_reservar` e `ia_cerrar` sólo las puede llamar `service_role`, la clave que Supabase pone en la función. Nadie puede autorizarse, subirse el límite ni borrar su uso desde la app.
- Las dependencias directas de la función van con versión exacta en `deno.json`, y las de `@supabase/supabase-js` también lo son. Pero `supabase functions deploy --use-api` empaqueta en Supabase sin leer `deno.lock` (la CLI sólo mira `deno.json`), así que las indirectas con rango se resuelven al desplegar: las de `@anthropic-ai/sdk` (`standardwebhooks`, `json-schema-to-ts`, `@opentelemetry/api` y las suyas) y `iceberg-js`, de `@supabase/storage-js`. Ponerlas en `imports` no las fija; se ha probado con Deno 2.9.10. Lo que queda: cada despliegue puede llevar una versión menor nueva de esas, dentro del rango que pide su paquete, y no cambia hasta el despliegue siguiente, que siempre pasa por tu aprobación. Para fijarlas del todo habría que empaquetar con Docker en el flujo o copiar las dependencias al repositorio (`vendor`), y ninguna de las dos está probada.
- La función comprueba la sesión ella misma (`verify_jwt = false` en `config.toml`) con `auth.getUser`, que pregunta al servidor de auth: así una cuenta borrada deja de valer aunque su token no haya caducado, y las respuestas llevan los códigos de este contrato.

## Puesta en marcha (dueño)

Ningún agente hace estos pasos. La migración nace apagada y sin nadie autorizado: se puede fusionar antes que las apps sin cambiar nada de lo que funciona.

1. **Una clave sólo para esto, con tope.** En la [consola de Anthropic](https://platform.claude.com), crea un espacio de trabajo («Settings › Workspaces») para Save the Money, déjalo con el enrutado global (sin residencia de datos sólo en EE. UU.: con ella todo cuesta 1,1 veces más y lo apuntado quedaría un 10 % por debajo de lo real, porque `private.ia_precios` tiene el precio del enrutado global) y ponle un límite de gasto mensual en «[Spend limits](https://platform.claude.com/spending/spend-limits)» › «Workspace limits» de 100 $. Si el nuestro fallara, Anthropic para ahí ([espacios de trabajo](https://platform.claude.com/docs/en/manage-claude/workspaces)). Crea dentro de ese espacio una clave nueva; una clave de un espacio de trabajo sólo vale para ese espacio.
2. **Pegarla en Supabase, sin pasar por ningún chat.** Copia la clave en la consola de Anthropic y pégala directamente en el panel de Supabase: «Edge Functions › Secrets», nombre `IA_ANTHROPIC_CLAVE` ([secretos](https://supabase.com/docs/guides/functions/secrets)). No la pongas en un archivo del repositorio, ni en un correo, ni en la línea de órdenes (quedaría en el historial). Se puede hacer antes o después del paso 3: sin la clave, la función contesta `ia_no_disponible` y no gasta nada.
3. **Fusionar el PR y aprobar el despliegue.** `deploy-db.yml` pide tu aprobación en el entorno `produccion`, aplica la migración y, en el mismo trabajo y sólo si la migración ha ido bien, despliega la función `ia-importar` (`supabase functions deploy ia-importar --use-api --no-verify-jwt`). Si no apruebas o la migración falla, la función no se despliega. Usa los secretos de GitHub que ya tiene ese flujo (`SUPABASE_ACCESS_TOKEN` y `SUPABASE_PROJECT_REF`), y cada uno lo ve sólo el paso que lo usa; no hace falta ninguno nuevo. Ojo: mientras esos secretos estén en el repositorio y no en el entorno `produccion`, tu aprobación protege este flujo, pero no los secretos: otro flujo de cualquier rama los podría leer sin aprobación. Pasarlos al entorno es un ajuste de GitHub que decides tú. Después, cada cambio en `supabase/functions/` que llegue a `main` vuelve a pedir tu aprobación por el mismo camino.
4. **Comprobar** en el resumen del flujo que salen las migraciones aplicadas y «Función desplegada: ia-importar».
5. **Decir quién es el dueño**, en el editor SQL del panel de Supabase, con tu usuario de la app (no se escribe en el repositorio):

   ```sql
   select private.ia_fijar_dueno('tu_usuario');
   update private.ia_ajustes set activa = true;
   ```

   Tu cuenta queda autorizada sin límite propio. Si algún día cambias de dueño con la misma función, el anterior pierde el acceso; lo que gastó sigue contando.
6. **Probar una vez, con poco.** Justo después de encenderla, haz tú una importación pequeña con la IA: un CSV inventado de 3 o 4 filas, una de ellas de una suscripción (por ejemplo `NETFLIX.COM`), y la petición «Marca mis suscripciones». Lo que tiene que pasar:
   - La propuesta marca la fila de la suscripción. El resto se importa como siempre.
   - En el editor SQL, `select estado, tokens_entrada, tokens_salida, coste_nd from private.ia_uso order by creada_en desc limit 1;` da `hecha`, con los tokens y un coste de menos de 17 000 000 nanodólares (menos de 2 céntimos).
   - En «Edge Functions › ia-importar › Logs» no sale ninguna línea `ia-importar: …`.

   Si la app dice «La IA no responde», mira esos registros. `ia-importar: anthropic_400` quiere decir que Anthropic no acepta la petición tal como va. No debería ser el esfuerzo: la [documentación de `effort`](https://platform.claude.com/docs/en/build-with-claude/effort) incluye Haiku 5.5 entre los modelos que lo aceptan en todos sus niveles, también `low`. Pero hasta esta prueba no se ha mandado nunca una petición real, así que hace falta igual. Un 400 no cuesta nada; la IA no funcionará hasta cambiar lo que sea en el código (en `peticion.ts`, y lo mismo en las apps y en `ai_request.json`). `anthropic_401` o `falta_la_clave` es la clave. Si algo va mal, apágala (abajo) hasta arreglarlo.
7. **Dar acceso a los demás.** Desde la app, cuando esté su pantalla. Mientras, desde el editor SQL. Antes, pídele a la persona su usuario exacto por una vía que ya conozcas (en persona, por teléfono, por el chat de siempre) y escribe ése. El nombre visible no confirma nada: lo puede poner cualquiera.

   ```sql
   -- Con el usuario que te ha dicho ella, 20 $ al mes:
   insert into private.ia_autorizadas (user_id, tope_mes_nd)
   select id, 20000000000 from public.profiles where username = 'su_usuario';
   ```

Para apagarla en cualquier momento: `update private.ia_ajustes set activa = false;` en el editor SQL, o el interruptor de la app. Para cortar del todo, borra la clave en Anthropic.

## Fuentes

Leídas el 2026-12-31:

- Supabase: [límites de las funciones](https://supabase.com/docs/guides/functions/limits), [secretos](https://supabase.com/docs/guides/functions/secrets), [autenticación](https://supabase.com/docs/guides/functions/auth), [pruebas con Deno](https://supabase.com/docs/guides/functions/unit-test).
- Anthropic: [modelos](https://platform.claude.com/docs/en/about-claude/models/overview), [precios](https://platform.claude.com/docs/en/about-claude/pricing), [API de mensajes y `usage`](https://platform.claude.com/docs/en/api/messages), [errores](https://platform.claude.com/docs/en/api/errors), [límites y tope del espacio de trabajo](https://platform.claude.com/docs/en/api/rate-limits), [espacios de trabajo](https://platform.claude.com/docs/en/manage-claude/workspaces), [versión 2026-10-21 de la API](https://platform.claude.com/docs/en/api/migration-2026-10-21).

## Pendiente

- Las pantallas y la llamada en Android.
- Probar con una clave real (el paso 6 de la puesta en marcha): que la petición entera se acepta (también `effort: "low"`, que la documentación dice que Haiku 5.5 admite), cuánto tarda una tanda de 150 filas y si la reserva calculada queda por encima del uso real.
- Si Anthropic cambia el precio de Haiku 5.5, cambiar la fila de `private.ia_precios`.
