# Pagos: estados y pagos de una vez

La pestaña Pagos y la tarjeta Pagos del panel enseñan los pagos fijos (`recurring_series`) con sus cargos (`recurring_charges`). No hay tablas ni columnas nuevas.

## Estados

| Estado | Cuándo |
| --- | --- |
| Pagado | El cargo está confirmado. Vale el importe del cargo, que es el de su movimiento, no el previsto. |
| Vencido | Su día pasó y sigue pendiente. |
| Vence | Le quedan de 0 a 6 días. |
| Programado | Le quedan 7 días o más. |
| Sin confirmar | Su día pasó, pero el pago fijo no pide confirmación ese día: no se sabe si se pagó, y no se da por vencido. |

- Lo saltado no sale. Un pago fijo archivado sólo sale en los días que tienen cargo.
- «Por pagar» y «Pagado» suman gastos. El mes en curso arrastra lo vencido de meses anteriores.
- Los ingresos, los cargos de tarjeta y las inversiones salen aparte, en «También previsto», y en el calendario llevan sólo un punto.

## Marcar como pagado

Apunta el cargo si aún no existe y lo confirma con `confirm_recurring_charge`, que crea el movimiento. Antes de su día, el movimiento lleva la fecha de hoy; después, la del vencimiento. Repetirlo cuando ya estaba pagado con ese importe lo da por hecho, sin otro movimiento. Solo ofrece «Deshacer» si el movimiento es el de este pago: misma cuenta, día, importe y concepto, y no importado. Si otro dispositivo emparejó el cargo con otro movimiento, sale pagado y ese movimiento no se toca.

«Deshacer» suelta primero el cargo y borra después el movimiento. Si lo segundo falla, la app los vuelve a emparejar, y mientras tanto ese movimiento no se empareja con ningún otro pago, aunque coincidan cuenta, importe y fechas; si no puede (un pago adelantado más de 5 días), recuerda el movimiento y lo borra antes de volver a pagarlo, también si entretanto cambia de día. Eso no sobrevive a cerrar la app: entonces el movimiento sigue en la lista y se borra a mano. Quitar ese resto pide una función del servidor que haga las dos cosas a la vez.

## Emparejar con lo ya apuntado

Un cargo pendiente se confirma solo con un movimiento que ya está (del CSV o a mano) de la misma cuenta, el mismo signo y como mucho a 5 días. Para cada movimiento se mira a qué pagos nombra: los que más palabras suyas lleva el texto y, a igualdad, los de importe parecido (±25 %). El mismo importe vale, salvo que nombre a otro pago de importe parecido y no a este; un importe parecido solo vale si nombra a este pago y a ningún otro. Primero se reparten los importes exactos de todos los pagos y después los parecidos. Con la duda no se empareja y el pago sigue en «Por confirmar», porque un pago mal emparejado no se puede corregir desde la app. Los traspasos y los movimientos excluidos también se emparejan: un ahorro fijo se apunta como transferencia, y lo excluido está pagado aunque no cuente en el presupuesto. Los detalles, las palabras que no cuentan y los casos están en [charge_matches.json](../../testdata/vectors/charge_matches.json). Lo cumple Android (`PendingCharges.kt`); iPhone y Mac están pendientes (ORC-457).

Un cargo pagado lleva siempre el importe de su movimiento, si tiene el mismo signo que el previsto, y al volver a «por pagar» recupera el previsto (ORC-465). Lo hace la base con dos disparadores, igual al pagarlo a mano, al emparejarlo, si después cambia el importe del movimiento y con las apps sin actualizar. El previsto queda en `expected_minor`, que las apps leen para enseñarlo al devolver un pago a «por pagar» (ORC-490). Si cambia el importe de un cargo por pagar, ese es el nuevo previsto. Si se borra el movimiento, el cargo vuelve a «por pagar», salvo al borrar la cuenta entera (ORC-490, abajo). Al cambiar de día un pago de una vez ya pagado, el cargo del día nuevo se lleva el previsto del viejo y el importe del movimiento.

## Pago de una vez

Es un pago fijo con `ends_on` igual a `starts_on`. Una suscripción siempre se repite. Al cambiarlo de día, el cargo pendiente del día anterior se salta; si ya estaba pagado, lo sigue estando en el día nuevo, con el mismo movimiento, y se puede deshacer igual. Antes de cambiarlo se vuelven a leer los cargos, por si lo pagó otro dispositivo; si no se puede, no se cambia. Si se corta en medio, la app lo recuerda y lo acaba al volver a cargar o antes de pagarlo; mientras no pueda, no deja pagarlo otra vez. Eso no sobrevive a cerrar la app, ni lo sabe otro dispositivo que pague antes de que acabe el cambio: solo se arregla si los dos cargos ya tenían ese movimiento; si no, el día nuevo sale por pagar y se puede pagar dos veces. Cerrarlo del todo pide una función del servidor (ORC-447).

Lo pagado cuando la serie se repetía no cuenta como pago del de una vez.

## En un solo paso (ORC-447)

`20261224090000_orc447_un_solo_paso.sql` cierra en el servidor lo que las apps hoy hacen en varias llamadas. **Las apps aún no la usan:** lo harán cuando esté en la base real.

- **`undo_recurring_charge`** («Deshacer» un pago recién marcado): desde ORC-490 lleva la versión leída del movimiento y hace lo mismo que devolver el pago a «por pagar». Está abajo, en «Devolver a «por pagar» (ORC-490)».
- **Cambiar de día un pago de una vez** mueve su cargo en la misma transacción que guarda el pago (`private.move_one_off_charge`, un trigger). No hay función nueva: con una aparte, otro dispositivo podría ver el pago en su día nuevo, por pagar, antes de que llegara la segunda llamada.
  - Pagado: el cargo del día nuevo queda confirmado con el mismo movimiento y su importe.
  - Sin pagar: la app lo apunta en el día nuevo cuando toca, con el importe de ahora.
  - En los dos casos el cargo del día anterior queda saltado, y un dispositivo que no ha leído el cambio no puede pagarlo.
  - Si el día nuevo ya tenía otro pago, de cuando la serie se repetía, se quedan los dos.

Queda un caso: el pago aún no tiene cargo, cambia de día, y otro dispositivo que no lo ha leído lo paga en el día anterior. Sale pagado allí y por pagar en el nuevo.

**Orden de despliegue.** Con la migración aplicada, una app que no vuelva a leer los cargos después de guardar enseña el pago en el día anterior hasta la siguiente carga. iPhone y Mac ya los leen antes de mover nada, así que valen con el servidor de antes y con el nuevo. Android tiene que hacer lo mismo antes de aplicarla.


## Devolver a «por pagar» (ORC-490)

Decisión del dueño, 25 de diciembre: un pago que la app dio por pagado y no lo está se puede devolver a «por pagar». Los textos y las pantallas son los aprobados en ORC-490. `20261224130000_orc490_por_pagar.sql` lo hace en el servidor, así que vale en las tres apps y también con una versión de antes.

### Lo que se guarda

- **`recurring_charges.movement_origin`**: de dónde salió el movimiento que paga el cargo. `created`: lo apuntó la app al marcarlo (`confirm_recurring_charge`). `matched`: ya estaba (del CSV o a mano) y se emparejó. `null`: sin movimiento, o pagado antes de este cambio, cuando no se guardaba. Lo pone la base; las apps lo leen y no lo escriben. Con `null` no se dice por qué se unieron y el movimiento nunca se borra.
- **`recurring_charge_rejections`** (`series_id`, `due_on`, `transaction_id`): el movimiento que una persona ha dicho que no es del cargo de ese día. Es de quien lo rechaza (RLS como los cargos: nadie más lo ve). Las apps lo leen, y pueden apuntar rechazos para un movimiento nuevo de su mismo hogar (ver «Al borrar un movimiento»). Cada persona solo ve, apunta y borra los suyos.
- **A qué cargos vale el rechazo:** a los de esa serie que caen en el mismo periodo que `due_on` (la semana de lunes a domingo, o el mes) o a menos de medio intervalo de ese día, antes o después (`private.period_start` y `private.close_before`, las de ORC-497). En un pago de una vez, a todos sus cargos. Así sigue al cargo cuando cambia de día, también si el día nuevo aún no tiene cargo, y un movimiento que está entre dos vencimientos de un pago semanal sigue pudiendo pagar el otro.
- **El servidor no acepta unirlos:** si un cargo se enlaza con un movimiento rechazado para él, por cualquier camino (`update_recurring_charge`, un `update` directo, una app sin actualizar), falla con `STM09` y no cambia nada. Otro movimiento sí puede pagarlo. Las apps no copian la regla: intentan unirlos y, si sale `STM09`, apartan ese par (cargo y movimiento), no avisan y prueban con el siguiente movimiento. Las apps de ahora recogen el fallo y vuelven a leer los cargos, así que `STM09` no rompe una sin actualizar.

### Funciones

Las tres corren con los permisos de quien llama, como todas las que tocan movimientos y cargos: el RLS decide, así que nadie toca un cargo ni un movimiento de otra persona, tampoco del mismo hogar. Lo que quien llama no puede escribir (`movement_origin` y el previsto) lo ponen los disparadores de `recurring_charges`. Las piezas de la regla de ORC-497 que usan solo calculan con lo que reciben y no leen tablas, y `authenticated` puede llamarlas; el esquema `private` no se publica. Cada una es una sola transacción: queda hecho entero o no queda nada. Devuelven los cargos que han cambiado, para que la app los ponga sin volver a leer todo.

- **`unpay_recurring_charge(charge uuid, movement uuid, seen timestamptz, origin text) returns setof recurring_charges`.** Devuelve a «por pagar» el cargo `charge`, que la persona vio pagado con `movement` (nulo si estaba «Pagado, sin movimiento») en la versión `seen` (`updated_at` del movimiento, tal cual llegó; nulo si no hay movimiento) y con el origen `origin` (el `movement_origin` que la app leyó en el cargo: `created`, `matched` o nulo, como en `relink_recurring_charge`). Lo que se borra depende del origen, así que tiene que ser el que vio la persona: el origen puede cambiar sin que cambie la versión del movimiento (otro móvil deshace y, entre apuntar otra vez el movimiento y unirlo, este lo empareja).
  - El cargo queda pendiente, sin movimiento y con el previsto (`expected_minor`).
  - Si `movement_origin` es `created`, borra el movimiento («No está pagado»). Si no, el movimiento se queda en su sitio, el saldo no cambia y queda rechazado para ese cargo («No es este movimiento»).
  - Si el día del cargo sigue siendo un día del pago, vuelve siempre a «por pagar», aunque su periodo tenga otro pagado: la persona acaba de decir que no está pagado.
  - Si el pago cambió de día después de pagarse (el día del cargo ya no es un día del pago), sale por pagar en su día nuevo y el viejo se salta, con la regla de ORC-497 para un solo cargo (`20261224120000_orc497_cambio_de_dia.sql`). Solo en ese caso se salta sin mudarse, si su periodo ya está cubierto por otro pagado. Si no hay día nuevo, o si queda archivado y su día nuevo no ha llegado ni tiene cargo, se queda por pagar donde está.
  - Repetir la llamada ya hecha devuelve los cargos como quedaron y no hace nada más. Si el cargo se saltó al salir en su día nuevo, devuelve también el del día nuevo, como la primera vez: si se pierde la respuesta y la app repite, ve el pago por pagar sin recargar. Lo reconoce porque los dos cambiaron en la misma transacción y llevan el mismo `updated_at`.
  - `STM05`: el movimiento ha cambiado (otra versión), el cargo ya no está pagado con ese movimiento, o su `movement_origin` no es `origin` (otro dispositivo lo cambió). No se suelta ni se borra nada. La repetición de una llamada ya hecha se reconoce antes y no da `STM05`. Es el aviso de siempre: «Esto ha cambiado en otro dispositivo…», y la app vuelve a leer los cargos.
  - `P0002`: el cargo no existe o no es tuyo. `22023`: `origin` no es uno de esos tres.
- **`undo_recurring_charge(movement uuid, seen timestamptz) returns setof recurring_charges`.** «Deshacer» un pago recién marcado: lo mismo que `unpay_recurring_charge` con el cargo que tiene ese movimiento y el origen que tiene el cargo, que se busca por el movimiento porque el pago puede haber cambiado de día en otro dispositivo. Sustituye a `undo_recurring_charge(movement)` de ORC-447, que ninguna app usa todavía y se borra: ahora, si el movimiento ha cambiado, no se borra y sale `STM05`, como en el resto de «Deshacer». Si el movimiento ya no existe no devuelve filas: la app vuelve a leer los cargos.
- **`relink_recurring_charge(charge uuid, movement uuid, origin text, amount bigint) returns setof recurring_charges`.** El «Deshacer» de las dos cosas de arriba y del borrado de un movimiento: quita el rechazo de `movement` para ese cargo y vuelve a pagar el cargo con él, con el importe del movimiento. `origin` es el `movement_origin` que la app leyó en el cargo (`created`, `matched` o nulo), para que quede igual: si era `created` y la app apunta otra vez el movimiento borrado (con otro id), «No está pagado» lo vuelve a borrar; si era nulo (un pago de antes), sigue sin decir por qué se unieron. Un movimiento importado (con `import_hash`) no se acepta como `created`. Con `movement` nulo (deshacer «Pagado, sin movimiento»), `amount` es el importe que tenía el cargo; si no, va nulo. Si el pago había vuelto en su día nuevo, el cargo vuelve a su día y el nuevo se salta otra vez.
  - El cargo tiene que estar por pagar o saltado y sin movimiento. Repetirla ya hecha devuelve el cargo. Nunca salta un cargo pagado.
  - Si el cargo ya está pagado con ese mismo movimiento (entre apuntar otra vez el movimiento y llamar a `relink`, otro dispositivo lo emparejó con él y quedó `matched`), le pone el `origin` que recibe y devuelve el cargo, con las mismas comprobaciones (`created` no vale con un movimiento importado). No cambia nada más.
  - `STM05`: el cargo está pagado con otro movimiento, o el pago había vuelto en su día nuevo y ese ya está pagado. No cambia nada. `P0002`: el cargo o el movimiento no existen o no son tuyos. `22023`: `origin` no es uno de esos tres, es `created` con un movimiento importado, o falta `amount` sin movimiento.

### Al borrar un movimiento

- **Al borrar el movimiento que paga un cargo, el cargo vuelve a «por pagar»**, con el previsto y, si cambió de día, en su día nuevo, igual que arriba. Lo hace un disparador de `transactions`: vale al borrar uno, varios o una transferencia, y desde cualquier app. Su «Deshacer» apunta otra vez el movimiento (con otro id) y llama a `relink_recurring_charge`.
- **Un movimiento rechazado que se borra y se deshace** vuelve con otro id, y sus rechazos se borran con él. Antes de borrarlo, la app lee sus rechazos (`recurring_charge_rejections` con ese `transaction_id`); al deshacer, los apunta para el movimiento nuevo con un `insert` directo (`household_id`, `series_id`, `due_on`, `transaction_id`). El RLS solo deja apuntarlos para una serie y un movimiento propios del mismo hogar.
- **Al borrar la cuenta entera, no:** sus movimientos se borran en cascada y sus cargos siguen pagados, sin movimiento. Si no, volverían como vencidos todos los de antes. Tampoco al borrar a una persona o un hogar.
- **Los que ya están «Pagado, sin movimiento» no cambian solos:** puede que estén pagados. Se devuelven con `unpay_recurring_charge`, con `movement` y `origin` nulos.

`confirm_recurring_charge` no cambia de firma; ahora guarda `movement_origin = created`. Emparejar sigue siendo `update_recurring_charge` (o el `update` de las apps de antes), y guarda `matched`. El origen va con el movimiento: cuando un pago de una vez cambia de día y su movimiento pasa al cargo del día nuevo (`move_one_off_charge`), ese cargo se lleva también su `movement_origin`. Solo dentro del mismo pago: un cargo de otro pago que se une al mismo movimiento queda `matched`, así que su «por pagar» no borra el movimiento con el que se pagó el primero.

## PDF de pagos

Salen los gastos que enseña Pagos en ese mes, con las mismas reglas: vale el importe del cargo, lo saltado no sale y el mes en curso arrastra lo vencido de antes. El total suma todas las filas; «Quedan por pagar», las que siguen abiertas. Lo pagado sale con su casilla marcada.

Un pago «Sin confirmar» (ya pasó su día y no pide confirmación) sale con la casilla vacía: suma en el total y no en «Quedan por pagar», porque no se sabe si se pagó. No pasa al mes siguiente. Por eso el total puede ser mayor que lo pagado más lo que queda.

## Diferencias en Android

La regla es la de arriba en las dos. Pendiente allí (ORC-450, si no dice otra cosa):

- El PDF de pagos sale aún de lo previsto, no de los cargos (ORC-453).
- Antes de cambiar de día un pago no se vuelven a leer los cargos: si lo pagó otro dispositivo, en el día nuevo sale por pagar.
- «Deshacer» no encuentra el pago si ha cambiado de día.
- Si «Deshacer» se quedó a medias y el pago cambia de día, el movimiento que quedaba no se borra al volver a pagarlo.

## Pruebas

`testdata/vectors/payment_status.json`. Lo cumplen Android (`PaymentSchedule.kt`) y iPhone y Mac (`PaymentSchedule.swift`). Marcar, deshacer y mover un pago de una vez, también con la respuesta perdida o cortados a mitad, se prueban en las dos, en `PagosTest.kt` y `PagosTests.swift`; lo de «Diferencias en Android», sólo en iPhone y Mac. Lo del servidor, en `33_orc447_un_solo_paso.test.sql` y, con varias peticiones a la vez, en `supabase/tests/api/escrituras_idempotentes.py`. `testdata/vectors/monthly_bills.json`: el PDF de pagos, de momento sólo en iPhone y Mac.
