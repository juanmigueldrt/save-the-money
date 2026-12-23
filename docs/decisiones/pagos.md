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

Apunta el cargo si aún no existe y lo confirma con `confirm_recurring_charge`, que crea el movimiento. Antes de su día, el movimiento lleva la fecha de hoy; después, la del vencimiento. «Deshacer» suelta primero el cargo y borra después el movimiento: si lo segundo falla, la app los vuelve a emparejar.

## Pago de una vez

Es un pago fijo con `ends_on` igual a `starts_on`. Una suscripción siempre se repite. Al cambiarlo de día, el cargo pendiente del día anterior se salta.

## Pruebas

`testdata/vectors/payment_status.json`. Android lo cumple (`PaymentSchedule.kt`). **Pendiente en iPhone y Mac:** estos estados y el nombre «Una vez»; hasta entonces un pago de una vez se ve allí como mensual con fecha de fin, y se cobra una sola vez igualmente.
