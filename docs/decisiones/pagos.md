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

## Cambiar de día un pago que se repite

Decisión del dueño, 24 de diciembre (ORC-491): cada periodo, un solo pago. Se aplica al guardar el cambio de día, si la serie se sigue repitiendo igual (mismos `every` y `unit`); si cambia cómo se repite no se salta nada, porque esconder un pago es peor que enseñar uno de más.

- **Periodo:** la semana de lunes a domingo si se repite por semanas; el mes natural si se repite por meses o por años.
- **Cargo del día viejo pagado:** se saltan los días nuevos de su periodo. Si se repite cada 2 semanas, cada 2 meses, por años o más, tapa también el día nuevo que cae antes que él a menos de medio intervalo: un pago no puede ser de un vencimiento posterior y dejar abierto el anterior. No vale para los de cada mes o cada semana, porque taparía un mes anterior sin pagar.
- **Sin pagar:** lo que estaba por pagar antes del cambio, con cargo o sin él, se muda a su día nuevo. Su día nuevo es el de su mismo periodo; si ahí no hay y se repite cada 2 semanas, cada 2 meses, por años o más, el que cae a menos de medio intervalo, antes o después. Nunca uno tapado por uno pagado. Ese día tiene que quedar por pagar: si su cargo está saltado vuelve a pendiente, y si no tiene cargo y ya ha llegado se crea, pero solo si la serie pide confirmación («Apuntarlo como pendiente al llegar el día») o si el viejo ya tenía su cargo pendiente; si no, queda «Sin confirmar», como cualquier otro día suyo ya pasado. Si la serie no pide confirmación, un día viejo ya pasado sin cargo de los últimos 62 días también cuenta como por pagar, porque sale «Sin confirmar» (ORC-497). Solo después se salta el viejo. Si no hay día nuevo para él, el viejo se queda. Si en su periodo ya hay algo pagado, el viejo se salta y no se muda nada.
- **Saltado:** no había nada por pagar; el día nuevo sale como saldría sin el cambio.
- Un día nuevo posterior, en otro mes u otra semana, sale siempre.

Con eso, después de cada cambio, un periodo que tenía algo por pagar lo sigue enseñando, nunca enseña dos y, si ya está pagado, no enseña ninguno. Lo comprueba una prueba por fuerza bruta con todos los pares de días de dos meses o de varias semanas, dos cambios seguidos, sin pagar, pagado y saltado, pidiendo confirmación y sin pedirla. Sin pedirla, «enseñar» incluye salir «Sin confirmar».

Lo pagado se guarda como un cargo saltado en el día nuevo. Todo lo que enseña, crea o avisa de un pago ya respeta los saltados.

**Lo hace el servidor (ORC-497).** Un disparador de `recurring_series` (`20261224120000_orc497_cambio_de_dia.sql`) pone al día los cargos en la misma transacción que guarda el cambio de día: todo o nada, con los cargos de la serie bloqueados para que otro dispositivo no los pague a mitad, y vale con cualquier app, también sin actualizar. Si falla, el cambio de día no se guarda. «Hoy» es el día en UTC del servidor: cerca de medianoche puede no ser el del teléfono, y entonces apunta un día antes o después, pero no esconde nada. Las apps no tienen regla propia: después de guardar el cambio vuelven a leer los cargos. Si esa lectura falla, sale un pago de más hasta la siguiente carga.

Un choque que aceptamos: si una persona borra una cuenta mientras otra cambia de día un pago que se repite de esa misma cuenta, Postgres puede cortar una de las dos operaciones con `40P01` (bloqueo cruzado). El borrado bloquea primero los cargos (al borrar los movimientos) y después la serie; el cambio de día, al revés. No se pierde nada: la operación cortada no se guarda, sale un error y repetirla funciona. Es raro y no se arregla.

Lo que miran del pago, además de los días: un día de cargo después de la fecha de fin no es día nuevo, y lo que estaba por pagar ese día se queda. Con «Desde» posterior a hoy, un día ya pasado sin cargo no cuenta como por pagar y no se muda; uno que aún no había llegado, sí, y si su día nuevo ya ha pasado se apunta pendiente. Un pago archivado, antes o después del cambio, solo enseña los cargos que ya tiene: un día sin cargo no cuenta como por pagar, haya llegado o no. Si queda archivado, un cargo por pagar solo se muda si su día nuevo ya ha llegado o ya tiene cargo; si no, se queda donde está, porque nadie lo apuntaría al llegar. Lo pagado sigue tapando los días nuevos de su periodo, por si el pago se reactiva. Un cargo nuevo, saltado o pendiente, lleva el precio de su día en el calendario nuevo, con la oferta contada desde el primer día nuevo; un cargo que vuelve a estar pendiente lleva su propio importe previsto. Un pago que pasa al 29, 30 o 31 cae el último día de los meses más cortos.

Los casos están en [day_change.json](../../testdata/vectors/day_change.json). Los prueban la base (`36_orc497_cambio_de_dia.test.sql`, con una copia del vector que pone al día `tools/vector_cambio_de_dia.py`, y la fuerza bruta en `37_orc497_todos_los_pares.test.sql`) y Android, cuyo servidor en memoria usa la misma regla (`DayChange.kt`, con la fuerza bruta en `DayChangeTest.kt` y el modelo en `CambioDeDiaTest.kt`). iPhone y Mac solo tienen que volver a leer los cargos después de cambiar el día: pendiente.

## Cargos de tarjeta ya pagados

El cargo de un extracto cerrado está pagado cuando los pagos de la tarjeta (ingresos con categoría de transferencia) suman ese cargo o más. Pagado, no sale en la tarjeta, en los totales, en los avisos ni en «También previsto»; al borrar o deshacer el pago, vuelve.

- Cuentan los pagos desde el cierre hasta 5 días después de su cargo, según los días que hayan pasado desde el cargo anterior:
  - Hasta el día 5 no cuentan: son de ese, pagado por adelantado o cobrado tarde por un fin de semana.
  - Del día 6 al 20 pueden ser de ese, apuntado tarde. Pagando todo a fin de mes, solo cuenta el que es justo este cargo, solo o sumado a lo pagado desde el día 21, y si lo permite lo que aún se debe de lo cerrado, según el saldo. Si todo lo pagado desde el día 6 suma justo el cargo, basta con que se deba menos de la mitad de ese pago; si suma otra cosa, no puede deberse nada. Un abono sin categoría no cuenta como pago. Si falta por apuntar el pago de un cargo anterior, o no llega, uno pagado pronto puede seguir por pagar. Con cuota fija o pago mínimo no cuentan, porque la cuota se repite.
  - Desde el día 21 cuentan. Quien paga pronto otro importe lo sigue viendo por pagar.
- Si suman menos, el cargo sigue por pagar entero. Con cuota fija o pago mínimo, la cuota sale de la deuda de antes de pagarla.
- Un pago devuelto por el banco, apuntado en negativo, no quita el pago: entra en el cargo siguiente.
- En la duda sigue por pagar: el extracto abierto, un abono sin categoría o un cargo que no se sabe exacto porque faltan movimientos.

Los casos están en `paidCharges`, en [card_installments.json](../../testdata/vectors/card_installments.json). Lo cumple Android (`CreditCards.kt`); iPhone y Mac están pendientes (ORC-487).

## PDF de pagos

Salen los gastos que enseña Pagos en ese mes, con las mismas reglas: vale el importe del cargo, lo saltado no sale y el mes en curso arrastra lo vencido de antes. El total suma todas las filas; «Quedan por pagar», las que siguen abiertas. Lo pagado sale con su casilla marcada.

Mientras no han llegado los cargos no hay cifras ni se puede crear: lo ya pagado saldría como vencido. Si ya habían llegado y falla una recarga, vale lo último leído.

Un pago «Sin confirmar» (ya pasó su día y no pide confirmación) sale con la casilla vacía: suma en el total y no en «Quedan por pagar», porque no se sabe si se pagó. No pasa al mes siguiente. Por eso el total puede ser mayor que lo pagado más lo que queda.

## Pruebas

`testdata/vectors/payment_status.json`. Lo cumplen Android (`PaymentSchedule.kt`) y iPhone y Mac (`PaymentSchedule.swift`). Marcar, deshacer y mover un pago de una vez, también con la respuesta perdida o cortados a mitad, se prueban en las dos, en `PagosTest.kt` y `PagosTests.swift`. `testdata/vectors/monthly_bills.json`: el PDF de pagos, también en las dos (`MonthlyBills`, en `Export.kt` y `Export.swift`).
