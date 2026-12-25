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

«Deshacer» suelta primero el cargo y borra después el movimiento. Si lo segundo falla, la app los vuelve a emparejar; si no puede (un pago adelantado más de 5 días), recuerda el movimiento y lo borra antes de volver a pagarlo, también si entretanto cambia de día. Eso no sobrevive a cerrar la app: entonces el movimiento sigue en la lista y se borra a mano. Quitar ese resto pide una función del servidor que haga las dos cosas a la vez.

Un cargo pagado lleva siempre el importe de su movimiento, si tiene el mismo signo que el previsto, y al volver a «por pagar» recupera el previsto (ORC-465). Lo hace la base con dos disparadores, igual al pagarlo a mano, al emparejarlo, si después cambia el importe del movimiento y con las apps sin actualizar. El previsto queda en `expected_minor`, que las apps no leen. Si cambia el importe de un cargo por pagar, ese es el nuevo previsto. Si se borra el movimiento, el cargo se queda como estaba (ORC-490). Al cambiar de día un pago de una vez ya pagado, el cargo del día nuevo se lleva el previsto del viejo y el importe del movimiento.

## Pago de una vez

Es un pago fijo con `ends_on` igual a `starts_on`. Una suscripción siempre se repite. Al cambiarlo de día, el cargo pendiente del día anterior se salta; si ya estaba pagado, lo sigue estando en el día nuevo, con el mismo movimiento, y se puede deshacer igual. Antes de cambiarlo se vuelven a leer los cargos, por si lo pagó otro dispositivo; si no se puede, no se cambia. Si se corta en medio, la app lo recuerda y lo acaba al volver a cargar o antes de pagarlo; mientras no pueda, no deja pagarlo otra vez. Eso no sobrevive a cerrar la app, ni lo sabe otro dispositivo que pague antes de que acabe el cambio: solo se arregla si los dos cargos ya tenían ese movimiento; si no, el día nuevo sale por pagar y se puede pagar dos veces. Cerrarlo del todo pide una función del servidor (ORC-447).

Lo pagado cuando la serie se repetía no cuenta como pago del de una vez.

## En un solo paso (ORC-447)

`20261224090000_orc447_un_solo_paso.sql` cierra en el servidor lo que las apps hoy hacen en varias llamadas. **Las apps aún no la usan:** lo harán cuando esté en la base real.

- **`undo_recurring_charge(movement)`** suelta el cargo y borra su movimiento en una transacción. Recibe el movimiento y no el cargo, porque el pago puede haber cambiado de día en otro dispositivo. Devuelve el cargo, ya por pagar. Si el movimiento ya no existe, no hace nada y no devuelve filas: la app vuelve a leer los cargos. Si existe pero ningún cargo lo tiene, no lo borra: `STM05`.
- **Cambiar de día un pago de una vez** mueve su cargo en la misma transacción que guarda el pago (`private.move_one_off_charge`, un trigger). No hay función nueva: con una aparte, otro dispositivo podría ver el pago en su día nuevo, por pagar, antes de que llegara la segunda llamada.
  - Pagado: el cargo del día nuevo queda confirmado con el mismo movimiento y su importe.
  - Sin pagar: la app lo apunta en el día nuevo cuando toca, con el importe de ahora.
  - En los dos casos el cargo del día anterior queda saltado, y un dispositivo que no ha leído el cambio no puede pagarlo.
  - Si el día nuevo ya tenía otro pago, de cuando la serie se repetía, se quedan los dos.

Queda un caso: el pago aún no tiene cargo, cambia de día, y otro dispositivo que no lo ha leído lo paga en el día anterior. Sale pagado allí y por pagar en el nuevo.

**Orden de despliegue.** Con la migración aplicada, una app que no vuelva a leer los cargos después de guardar enseña el pago en el día anterior hasta la siguiente carga. iPhone y Mac ya los leen antes de mover nada, así que valen con el servidor de antes y con el nuevo. Android tiene que hacer lo mismo antes de aplicarla.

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
