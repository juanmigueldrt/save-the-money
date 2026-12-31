# Pagos: estados y pagos de una vez

La pestaña Pagos y la tarjeta Pagos del panel enseñan los pagos fijos (`recurring_series`) con sus cargos (`recurring_charges`). Los estados no se guardan: salen de ahí.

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

«Deshacer» es un solo paso del servidor, `undo_recurring_charge` (abajo), en Android y en iPhone y Mac: el cargo vuelve a «por pagar» y se borra el movimiento, o no cambia nada. Lleva la versión leída del movimiento. Busca el cargo por su movimiento, así que vale aunque el pago haya cambiado de día. Si el movimiento ha cambiado en otro dispositivo, no se borra y sale el aviso de siempre. Si el movimiento ya no está, o se pierde la respuesta y se repite, no hace nada más: la app vuelve a leer los cargos. Sin conexión no cambia nada y el aviso ofrece «Reintentar».

Mientras se deshace, ese movimiento no se empareja con ningún otro pago, aunque coincidan cuenta, importe y fechas (ORC-456): está a punto de borrarse. Antes de ORC-490, iPhone y Mac soltaban el cargo y borraban el movimiento en dos llamadas, y un «Deshacer» cortado entre las dos dejaba el movimiento suelto. Con un solo paso eso ya no pasa.

## Emparejar con lo ya apuntado

Un cargo pendiente se confirma solo con un movimiento que ya está (del CSV o a mano) de la misma cuenta, el mismo signo y como mucho a 5 días. Para cada movimiento se mira a qué pagos nombra: los que más palabras suyas lleva el texto y, a igualdad, los de importe parecido (±25 %). El mismo importe vale, salvo que nombre a otro pago de importe parecido y no a este; un importe parecido solo vale si nombra a este pago y a ningún otro. Primero se reparten los importes exactos de todos los pagos y después los parecidos. Con la duda no se empareja y el pago sigue en «Por confirmar», porque un pago mal emparejado no se puede corregir desde la app. Los traspasos y los movimientos excluidos también se emparejan: un ahorro fijo se apunta como transferencia, y lo excluido está pagado aunque no cuente en el presupuesto. Los detalles, las palabras que no cuentan y los casos están en [charge_matches.json](../../testdata/vectors/charge_matches.json). Lo cumplen Android (`PendingCharges.kt`) e iPhone y Mac (`PendingCharges.swift`), con los mismos casos.

Un cargo pagado lleva siempre el importe de su movimiento, si tiene el mismo signo que el previsto, y al volver a «por pagar» recupera el previsto (ORC-465). Lo hace la base con dos disparadores, igual al pagarlo a mano, al emparejarlo, si después cambia el importe del movimiento y con las apps sin actualizar. El previsto queda en `expected_minor`, que las apps leen para enseñarlo al devolver un pago a «por pagar» (ORC-490). Si cambia el importe de un cargo por pagar, ese es el nuevo previsto. Si se borra el movimiento, el cargo vuelve a «por pagar», salvo al borrar la cuenta entera (ORC-490, abajo). Al cambiar de día un pago de una vez ya pagado, el cargo del día nuevo se lleva el previsto del viejo y el importe del movimiento. Por eso las apps vuelven a leer los cargos después de guardar o borrar un movimiento: Android en `FinanceModel.reloadAll`, iPhone y Mac en `RootView` (`syncCharges` con `reread`).

## Pago de una vez

Es un pago fijo con `ends_on` igual a `starts_on`. Una suscripción siempre se repite. Al cambiarlo de día, el cargo pendiente del día anterior se salta; si ya estaba pagado, lo sigue estando en el día nuevo, con el mismo movimiento, y se puede deshacer igual. Antes de cambiarlo se vuelven a leer los cargos, por si lo pagó otro dispositivo; si no se puede, no se cambia. El cargo lo mueve el servidor en el mismo guardado (ORC-447, abajo), así que no se queda a medias. Las apps conservan sus pasos de antes, que ya lo encuentran hecho.

Lo pagado cuando la serie se repetía no cuenta como pago del de una vez.

## Cambiar de día un pago que se repite

Decisión del dueño, 24 de diciembre (ORC-491): cada periodo, un solo pago. Se aplica al guardar el cambio de día, si la serie se sigue repitiendo igual (mismos `every` y `unit`); si cambia cómo se repite no se salta nada, porque esconder un pago es peor que enseñar uno de más.

- **Periodo:** la semana de lunes a domingo si se repite por semanas; el mes natural si se repite por meses o por años.
- **Cargo del día viejo pagado:** se saltan los días nuevos de su periodo. Si se repite cada 2 semanas, cada 2 meses, por años o más, tapa también el día nuevo que cae antes que él a menos de medio intervalo: un pago no puede ser de un vencimiento posterior y dejar abierto el anterior. No vale para los de cada mes o cada semana, porque taparía un mes anterior sin pagar.
- **Sin pagar:** lo que estaba por pagar antes del cambio, con cargo o sin él, se muda a su día nuevo. Su día nuevo es el de su mismo periodo; si ahí no hay y se repite cada 2 semanas, cada 2 meses, por años o más, el que cae a menos de medio intervalo, antes o después. Nunca uno tapado por uno pagado. Ese día tiene que quedar por pagar: si su cargo está saltado vuelve a pendiente, y si no tiene cargo y ya ha llegado se crea, pero solo si la serie pide confirmación («Apuntarlo como pendiente al llegar el día») o si el viejo ya tenía su cargo pendiente; si no, queda «Sin confirmar», como cualquier otro día suyo ya pasado. Si la serie no pide confirmación, un día viejo ya pasado sin cargo de los últimos 62 días también cuenta como por pagar, porque sale «Sin confirmar» (ORC-497). Solo después se salta el viejo. Si no hay día nuevo para él, el viejo se queda. Si en su periodo ya hay algo pagado, el viejo se salta y no se muda nada.
- **Saltado:** no había nada por pagar; el día nuevo sale como saldría sin el cambio.
- Un día nuevo posterior, en otro mes u otra semana, sale siempre.

Con eso, después de cada cambio, un periodo que tenía algo por pagar lo sigue enseñando, nunca enseña dos y, si ya está pagado, no enseña ninguno. Lo comprueba una prueba por fuerza bruta con todos los pares de días de dos meses o de varias semanas, dos cambios seguidos, sin pagar, pagado y saltado, pidiendo confirmación y sin pedirla. Sin pedirla, «enseñar» incluye salir «Sin confirmar».

Lo pagado se guarda como un cargo saltado en el día nuevo. Todo lo que enseña, crea o avisa de un pago tiene que respetar los saltados.

**El próximo cargo (ORC-513).** Es el primero desde hoy que no está pagado ni saltado. En Android sale siempre de `PaymentSchedule` (`nextDue`): Pagos fijos, el panel, Suscripciones, los avisos y los totales al mes y de los próximos 12 meses, que ya no cuentan lo pagado por adelantado. `RecurringSeries.nextDue` solo mira el calendario y no vale para enseñar nada. La excepción es el presupuesto flexible: aparta los pagos fijos de todo el periodo, pagados o no. iPhone y Mac lo respetan en «Próximos cargos», el calendario y los avisos; en la fila de cada pago fijo, en Suscripciones y en los totales, **pendiente**.

**Lo hace el servidor (ORC-497).** Un disparador de `recurring_series` (`20261224120000_orc497_cambio_de_dia.sql`) pone al día los cargos en la misma transacción que guarda el cambio de día: todo o nada, con los cargos de la serie bloqueados para que otro dispositivo no los pague a mitad, y vale con cualquier app, también sin actualizar. Si falla, el cambio de día no se guarda. «Hoy» es el día en UTC del servidor: cerca de medianoche puede no ser el del teléfono, y entonces apunta un día antes o después, pero no esconde nada. Las apps no tienen regla propia: después de guardar el cambio vuelven a leer los cargos. Si esa lectura falla, sale un pago de más hasta la siguiente carga.

Un choque que aceptamos: si una persona borra una cuenta mientras otra cambia de día un pago que se repite de esa misma cuenta, Postgres puede cortar una de las dos operaciones con `40P01` (bloqueo cruzado). El borrado bloquea primero los cargos (al borrar los movimientos) y después la serie; el cambio de día, al revés. No se pierde nada: la operación cortada no se guarda, sale un error y repetirla funciona. Es raro y no se arregla.

Lo que miran del pago, además de los días: un día de cargo después de la fecha de fin no es día nuevo, y lo que estaba por pagar ese día se queda. Con «Desde» posterior a hoy, un día ya pasado sin cargo no cuenta como por pagar y no se muda; uno que aún no había llegado, sí, y si su día nuevo ya ha pasado se apunta pendiente. Un pago archivado, antes o después del cambio, solo enseña los cargos que ya tiene: un día sin cargo no cuenta como por pagar, haya llegado o no. Si queda archivado, un cargo por pagar solo se muda si su día nuevo ya ha llegado o ya tiene cargo; si no, se queda donde está, porque nadie lo apuntaría al llegar. Lo pagado sigue tapando los días nuevos de su periodo, por si el pago se reactiva. Un cargo nuevo, saltado o pendiente, lleva el precio de su día en el calendario nuevo, con la oferta contada desde el primer día nuevo; un cargo que vuelve a estar pendiente lleva su propio importe previsto. Un pago que pasa al 29, 30 o 31 cae el último día de los meses más cortos.

Los casos están en [day_change.json](../../testdata/vectors/day_change.json). Los prueban la base (`36_orc497_cambio_de_dia.test.sql`, con una copia del vector que pone al día `tools/vector_cambio_de_dia.py`, y la fuerza bruta en `37_orc497_todos_los_pares.test.sql`) y Android, cuyo servidor en memoria usa la misma regla (`DayChange.kt`, con la fuerza bruta en `DayChangeTest.kt` y el modelo en `CambioDeDiaTest.kt`). iPhone y Mac solo vuelven a leer los cargos después de cambiar el día (`PlanningModel.save`).

## En un solo paso (ORC-447)

`20261224090000_orc447_un_solo_paso.sql` cierra en el servidor lo que las apps hacían en varias llamadas. **Ya está en la base real.** El cambio de día vale con cualquier app, también sin actualizar. Una app que aún no llame a las funciones nuevas sigue funcionando con sus pasos de antes.

- **`undo_recurring_charge`** («Deshacer» un pago recién marcado): desde ORC-490 lleva la versión leída del movimiento y hace lo mismo que devolver el pago a «por pagar». Está abajo, en «Devolver a «por pagar» (ORC-490)».
- **Cambiar de día un pago de una vez** mueve su cargo en la misma transacción que guarda el pago (`private.move_one_off_charge`, un trigger). No hay función nueva: con una aparte, otro dispositivo podría ver el pago en su día nuevo, por pagar, antes de que llegara la segunda llamada.
  - Pagado: el cargo del día nuevo queda confirmado con el mismo movimiento y su importe.
  - Sin pagar: la app lo apunta en el día nuevo cuando toca, con el importe de ahora.
  - En los dos casos el cargo del día anterior queda saltado, y un dispositivo que no ha leído el cambio no puede pagarlo.
  - Si el día nuevo ya tenía otro pago, de cuando la serie se repetía, se quedan los dos.

Queda un caso: el pago aún no tiene cargo, cambia de día, y otro dispositivo que no lo ha leído lo paga en el día anterior. Sale pagado allí y por pagar en el nuevo.

**Al guardar.** Una app que no vuelva a leer los cargos después de guardar enseña el pago en el día anterior hasta la siguiente carga. iPhone, Mac y Android ya los leen antes de mover nada.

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

- **Al borrar el movimiento que paga un cargo, el cargo vuelve a «por pagar»**, con el previsto y, si cambió de día, en su día nuevo, igual que arriba. Lo hace un disparador de `transactions`: vale al borrar uno, varios o una transferencia, y desde cualquier app. Su «Deshacer» apunta otra vez el movimiento (con otro id) y llama a `relink_recurring_charge`. Antes de borrarlo, la app vuelve a leer los cargos, por si otro dispositivo lo unió a un pago, y sus rechazos; si no llegan, no lo borra, porque «Deshacer» los perdería. Si la conexión se corta a mitad del «Deshacer», el aviso ofrece «Reintentar», que sigue con la misma copia y no la apunta dos veces. Mientras se deshace o se ofrece «Reintentar», la copia no se empareja con ningún pago; cuando el aviso se va, ya sí: si no, la recarga la uniría al pago del que se dijo que no era antes de que vuelva su rechazo.
- **Un movimiento rechazado que se borra y se deshace** vuelve con otro id, y sus rechazos se borran con él. Antes de borrarlo, la app lee sus rechazos (`recurring_charge_rejections` con ese `transaction_id`); al deshacer, los apunta para el movimiento nuevo con un `insert` directo (`household_id`, `series_id`, `due_on`, `transaction_id`). El RLS solo deja apuntarlos para una serie y un movimiento propios del mismo hogar.
- **Al borrar la cuenta entera, no:** sus movimientos se borran en cascada y sus cargos siguen pagados, sin movimiento. Si no, volverían como vencidos todos los de antes. Tampoco al borrar a una persona o un hogar.
- **Los que ya están «Pagado, sin movimiento» no cambian solos:** puede que estén pagados. Se devuelven con `unpay_recurring_charge`, con `movement` y `origin` nulos.

### En las apps

Android lo hace en `ui/PorPagar.kt` y `ui/TextosPago.kt`. iPhone y Mac, en `App/Sources/PorPagar.swift` (los textos, la hoja del pago pagado y su «Deshacer») y `PlanningModel` (`unpay`, `relink`, el «Deshacer» de un pago recién marcado con `undo_recurring_charge`, borrar un movimiento y deshacerlo, y apartar el par que da `STM09`). Las pantallas, como en las láminas 54 a 56: «· con …» en la fila (`PaymentLists.swift`), «Pagado con» y «Cambiar el pago» en la tarjeta del día (`PaymentDayDetail.swift`), «Es el pago de…» en el movimiento (`MovementFormView.swift`) y qué pagos vuelven en la pregunta de borrar. Mientras se ve el aviso, el pago sigue «Pagado» en su fila, en el calendario y los totales de Pagos y en la tarjeta del panel (`ReturnedPayment`, `Payments.holding`). En Android solo la fila: el calendario, los totales y la tarjeta del panel, **pendiente**. «Deshacer» de «No está pagado» vuelve a leer los cargos antes de apuntar otra vez el movimiento borrado, como `requireFree` en Android: si el pago ya está pagado con otro movimiento (lo pagó otro dispositivo, o la app lo unió al de verdad), no lo apunta y sale el aviso de siempre, y si lo pagan justo entre medias, la copia se borra, también si se apuntó en un intento que se cortó y se reintenta. Si el servidor sí lo volvió a pagar con la copia y se perdió la respuesta, «Reintentar» lo da por hecho y la copia se queda. Si el pago cambió de día y entre intentos la copia ya paga el cargo del día nuevo (la unió la recarga u otro dispositivo), «Reintentar» también lo da por hecho y no la borra. Solo vale el mismo pago (`samePayment`: su periodo o a menos de medio intervalo). Si la copia paga el cargo de otra semana u otro mes, por ejemplo en un pago semanal marcado antes de su día, se borra igual, y ese cargo vuelve a «por pagar»: lo hace el servidor al borrar el movimiento (`transactions_charge_back`), y la app vuelve a leer los cargos. En Android esto no pasa, porque «Reintentar» borra la copia siempre. En Android, la copia sigue apartada mientras se ve el aviso, así que este dispositivo no la une; pero si la une otro, «Reintentar» la borra y el pago vuelve a «por pagar»: **pendiente** en `vuelveAPagar`. Si la hoja del pago se abrió desde la ficha de su movimiento y ese movimiento se borra, la ficha se cierra con ella. Si su mes ya lo cubre otro pagado, el aviso lo dice y no hay «Deshacer». El servidor en memoria (`InMemoryPlanning.swift`) hace lo mismo que la migración, también mudar el cargo a su día nuevo si el pago cambió de día, al devolverlo o al borrar su movimiento (`UnpaidDay.swift`, la regla de `DayChange.unpaid` de Android); lo prueban `PorPagarTests` (STMCore) y `PorPagarAppTests`.

`confirm_recurring_charge` no cambia de firma; ahora guarda `movement_origin = created`. Emparejar sigue siendo `update_recurring_charge` (o el `update` de las apps de antes), y guarda `matched`. El origen va con el movimiento: cuando un pago de una vez cambia de día y su movimiento pasa al cargo del día nuevo (`move_one_off_charge`), ese cargo se lleva también su `movement_origin`. Solo dentro del mismo pago: un cargo de otro pago que se une al mismo movimiento queda `matched`, así que su «por pagar» no borra el movimiento con el que se pagó el primero.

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

`testdata/vectors/payment_status.json`. Lo cumplen Android (`PaymentSchedule.kt`) y iPhone y Mac (`PaymentSchedule.swift`). Marcar, deshacer y mover un pago de una vez, también con la respuesta perdida o cortados a mitad, se prueban en las dos, en `PagosTest.kt` y `PagosTests.swift`. Lo del servidor, en `33_orc447_un_solo_paso.test.sql` y, con varias peticiones a la vez, en `supabase/tests/api/escrituras_idempotentes.py`. `testdata/vectors/monthly_bills.json`: el PDF de pagos, también en las dos (`MonthlyBills`, en `Export.kt` y `Export.swift`).
