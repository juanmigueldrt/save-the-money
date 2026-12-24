# Pagos: estados y pagos de una vez

La pestaña Pagos y la tarjeta Pagos del panel enseñan los pagos fijos (`recurring_series`) con sus cargos (`recurring_charges`). No hay tablas ni columnas nuevas.

## Estados

| Estado | Cuándo |
| --- | --- |
| Pagado | El cargo está confirmado. Vale el importe del cargo, no el previsto. |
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

## Pago de una vez

Es un pago fijo con `ends_on` igual a `starts_on`. Una suscripción siempre se repite. Al cambiarlo de día, el cargo pendiente del día anterior se salta; si ya estaba pagado, lo sigue estando en el día nuevo, con el mismo movimiento, y se puede deshacer igual. Antes de cambiarlo se vuelven a leer los cargos, por si lo pagó otro dispositivo; si no se puede, no se cambia. Si se corta en medio, la app lo recuerda y lo acaba al volver a cargar o antes de pagarlo; mientras no pueda, no deja pagarlo otra vez. Eso no sobrevive a cerrar la app, ni lo sabe otro dispositivo que pague antes de que acabe el cambio: solo se arregla si los dos cargos ya tenían ese movimiento; si no, el día nuevo sale por pagar y se puede pagar dos veces. Cerrarlo del todo pide una función del servidor (ORC-447).

Lo pagado cuando la serie se repetía no cuenta como pago del de una vez.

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

`testdata/vectors/payment_status.json`. Lo cumplen Android (`PaymentSchedule.kt`) y iPhone y Mac (`PaymentSchedule.swift`). Marcar, deshacer y mover un pago de una vez, también con la respuesta perdida o cortados a mitad, se prueban en las dos, en `PagosTest.kt` y `PagosTests.swift`; lo del apartado anterior, sólo en iPhone y Mac. `testdata/vectors/monthly_bills.json`: el PDF de pagos, de momento sólo en iPhone y Mac.
