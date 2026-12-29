# «Deshacer» al apuntar y al archivar

Reglas de ORC-486, iguales en Android, iPhone y Mac. Las escribe primero Android (partes 4 y 5 de ORC-486); iPhone y Mac van en ORC-487. Todo lo de abajo sale con las operaciones que ya tiene el servidor. Dónde queda un hueco y qué migración lo cerraría está en [Huecos sin migración](#huecos-sin-migración).

## Reglas para todos los casos

1. **Quita lo que creó ese guardado y nada más.** Al guardar, la app apunta en memoria los ids y la versión (`updated_at`, como texto) de cada fila que devolvió el servidor. Eso es lo único que se deshace.
2. **Si ha cambiado, no se deshace.** Vale para cualquier cambio, hecho aquí o en otro dispositivo. Antes de tocar nada se leen las filas y se comparan sus versiones con las apuntadas. Si alguna es otra, no se toca ninguna, se recarga y el aviso dice «No se ha deshecho: ha cambiado desde entonces.».
3. **La comprobación va también dentro del borrado.** Una fila con `updated_at` se borra con `id = … and updated_at = …` y se piden las filas borradas. Si no vuelve ninguna, se lee: si ya no está, está deshecho; si está, ha cambiado.
4. **Repetirlo no borra dos veces.** Una fila creada que ya no existe cuenta como deshecha. Un cambio de estado que ya está como antes, también.
5. **Sin conexión no se deshace.** El aviso lo dice, con «Reintentar», que sigue por donde se quedó. Ese aviso no se va solo.
6. **Si se pierde la respuesta,** «Reintentar» vuelve a mirar y aplica la regla 4. Si el servidor rechaza la versión y tampoco se puede leer qué hay, no se dice que ha cambiado: es un fallo de conexión, con «Reintentar».
7. **Solo lo último.** Hay un aviso cada vez: un guardado nuevo sustituye al anterior. Se ofrece el mismo tiempo que los demás avisos con botón y se olvida al cerrar la app, al cerrar sesión y al cambiar de hogar. Sobrevive a girar el móvil. En Android, TalkBack lo lee una sola vez, aunque se cambie de pantalla con el aviso a la vista; se puede volver a él (ORC-513).
8. **Mientras se deshace no se puede volver a tocar,** y termina aunque se salga de la pantalla. Después se recargan saldos, movimientos y avisos programados.

## Qué se quita en cada caso

El orden importa: si se corta, tiene que sobrar algo a la vista y no faltar algo sin que se note.

| Caso | Qué creó | Cómo se deshace, en orden |
| --- | --- | --- |
| Gasto, ingreso, «Actualizar saldo» y duplicar | Un movimiento | Se borra el movimiento con su versión. El pago fijo que se emparejara con él vuelve a «por pagar» en el mismo borrado |
| Transferencia y pago de tarjeta | Dos movimientos con el mismo `transfer_id` | Se comparan las dos versiones y `delete_transfer` borra los dos. Los pagos emparejados vuelven a «por pagar» |
| Compra a plazos | Un movimiento y su aplazado (`card_installments`) | Se comparan los dos y se borra el movimiento con su versión. El servidor borra el aplazado con él |
| Compra que se repite | Un movimiento y su pago fijo, con los cargos que ya tuviera pendientes | Primero el pago fijo, con su versión; se lleva sus cargos. Después, el movimiento, como un gasto |
| Aportar a una meta o sacar de ella | Una aportación y, si llega al objetivo, la marca de conseguida | Se borra la aportación. Si la marca la puso ese guardado y sin él ya no llega, se quita |
| Aportar a una junta (bote común o por turnos) | Un aporte | Se borra |
| Cobrar tu turno | `payout_received_on` | Vuelve a estar vacío, con `update_savings_circle` y la versión que dejó el guardado |
| Prestar, «Me deben» y «Debo» | Un préstamo | Se borra con su versión. Si ya se dio por devuelto o se editó, ha cambiado |
| Te lo devuelven, «Ya lo devolví» | `settled_on` | Vuelve a estar vacío, con `update_loan` y la versión que dejó el guardado |
| Pagar un recibo y confirmar un cargo | Un movimiento y el cargo confirmado | `undo_recurring_charge`, con la versión del movimiento: el cargo vuelve a «por pagar» y el movimiento se borra, en un solo paso ([pagos.md](pagos.md)) |
| Devolver un pago a «por pagar» (ORC-490) | El cargo por pagar y, según el origen, un rechazo o el movimiento borrado | Si se borró, se apunta otra vez el movimiento. Después, `relink_recurring_charge` con el origen que tenía. Si otro dispositivo ya lo ha pagado, no se apunta |
| Comprar o vender una inversión | Una operación y, si se eligió cuenta, su movimiento (`trade_id`). Al comprar, quizá un plan mensual | La operación, el plan y el movimiento, cada uno con su versión. Si la operación cambia justo antes de borrarla, el plan se queda |
| Archivar y recuperar: cuenta, tarjeta, pago fijo, meta, junta e inversión | `archived_at` | Vuelve a como estaba, con el `update_*` de su tabla y la versión que dejó el guardado |

### Detalles que se olvidan fácil

- **Pago fijo emparejado solo.** Al recargar, un gasto recién apuntado puede dar por pagado un cargo pendiente ([pagos.md](pagos.md)). Al borrar el movimiento, el servidor devuelve ese cargo a «por pagar» en la misma transacción (ORC-490), y la app vuelve a leer los cargos.
- **Mientras se ve un aviso con «Deshacer» de un pago devuelto o de un movimiento borrado,** la app no empareja sola ni ese cargo ni ese movimiento: «Deshacer» chocaría con lo que acaba de hacer.
- **Compra que se repite.** Si se confirmó o se saltó uno de sus cargos después de guardar, ha cambiado y no se deshace. Los que la propia app emparejó al guardar no cuentan: su movimiento ya existía y se queda. Por eso, antes de apuntar cuáles están cerrados, la app crea y empareja sus cargos, como al recargar: con una fecha pasada, si no, diría que ha cambiado sin que nadie tocara nada.
- **Meta conseguida.** La marca se quita sobre la versión recién leída, para no pisar otros cambios de la meta, y solo si es la misma fecha que puso ese guardado. Si otra aportación mantiene el objetivo cumplido, se queda.
- **Venta posterior.** Si se quiere deshacer una compra y ya hay una venta que la necesita, el servidor lo impide (`STM03`). No se borra tampoco su movimiento, y sale el aviso que ya existe para ese caso, sin «Reintentar»: repetirlo no lo arregla. Igual si lo dice la comprobación de la app antes de borrar.
- **Plan mensual de una compra.** Si el plan ha cambiado, no se deshace nada, tampoco la compra. Si cambia a mitad, con la operación ya quitada, el plan se queda como está y se sigue con el movimiento.
- **Deshacer a medias.** Si ya se ha quitado una parte y lo demás cambia entre la lectura y el borrado, el aviso dice «Se ha deshecho solo una parte: algo ha cambiado desde entonces.», sin «Reintentar».
- **Un solo aviso.** Toda escritura deja su «Deshacer» o quita el de antes, también las que no se deshacen (editar, saltar un pago, importar). Si se guarda pero después no se encuentra lo guardado, el formulario se cierra como guardado y no hay «Deshacer». En Mac, ⌘Z hace lo mismo que el botón del aviso. Los ajustes del hogar y del perfil no cuentan, como en Android.
- **Un guardado que falla no sustituye a nada.** Su error se ve en el sitio del aviso, sin quitar lo de antes; al cerrarse, vuelve el aviso de antes con su tiempo entero y ⌘Z sigue siendo suyo. El aviso del movimiento borrado espera mientras tanto. Lo que sí limpia el aviso es que falle el propio «Deshacer».
- **Meta a medias.** Si la aportación ya se ha borrado y al quitar la marca de conseguida la meta ha cambiado, se ha deshecho solo una parte, con ese aviso.
- **Sin cifras en el texto.** El aviso no lleva importes (por ejemplo, «Aporte borrado»): con los importes ocultos se leería en el aviso y, en Mac, en el menú Edición.
- **Compra a plazos o que se repite en Android.** Si el gasto se guarda y el aplazado o el pago fijo no, el «Deshacer» es del gasto, que sustituye al de antes, y el formulario dice qué falta. Si solo se perdió la respuesta, se sigue como si hubiera salido y «Deshacer» quita las dos cosas.
- **El dinero no vuelve a ninguna cuenta** en metas, juntas y préstamos: no salió de ninguna.
- **Aportaciones y aportes no se cambian,** solo se apuntan o se borran. En las juntas ni siquiera tienen versión: basta con el id.
- **Archivar no borra nada,** así que deshacerlo solo toca `archived_at`. Si otro dispositivo ya lo recuperó, está deshecho.

### Diferencias con Android que se quedan

- **La ficha de una compra o venta en otra moneda.** En iPhone y Mac viaja con su moneda; en Android no viaja (`trasladoDeOperacion`), porque la ficha va en euros.

## Lo que no tiene «Deshacer»

- Editar, importar un CSV y borrar varios a la vez.
- Lo que hoy pregunta antes de borrar para siempre.
- Devolver un pago que cambió de día cuando otro pagado ya cubre su periodo: serían dos en el mismo, y el servidor no lo acepta. La pregunta lo dice antes.

Borrar un movimiento ya se deshace, pero al revés: lo vuelve a apuntar con otro id. En orden: se apunta, se ponen sus rechazos para el id nuevo, se une otra vez con el pago que pagaba (`relink_recurring_charge`) y después se recarga y se empareja lo demás. «Reintentar» repite los pasos sin duplicar nada. Si otro dispositivo ya ha pagado ese cargo, el movimiento vuelve igual y el cargo se queda con el otro. Una transferencia y varios a la vez no se deshacen; la pregunta dice qué pagos vuelven a «por pagar».

## Huecos sin migración

Ninguno impide programarlo. Los cuatro se cierran con funciones del servidor que comprueben las versiones y borren en una sola transacción. **No están escritas: hacen falta el permiso y una migración.**

| Caso | Qué puede pasar hoy | Qué lo cerraría |
| --- | --- | --- |
| Transferencia y pago de tarjeta | `delete_transfer` no recibe versiones. Si otro dispositivo cambia una parte entre la lectura y el borrado, se borra con ese cambio | Una función que reciba las dos versiones |
| Compra a plazos | Lo mismo, solo si en ese instante cambian los plazos. El movimiento sí va con su versión | La misma idea, con la versión del aplazado |
| Compra que se repite | Son dos borrados. Si se corta y se cierra la app, queda el gasto sin repetirse. Está a la vista y se borra a mano | Una función que borre los dos |
| Inversión con cuenta | Son dos o tres borrados. Si se corta y se cierra la app, queda el movimiento, y quizá el plan, sin su operación. Están a la vista y se borran a mano | Una función que borre la operación, su movimiento y su plan |

## Pruebas

Qué hacer con cada fila (deshacer, ya está, ha cambiado) es la misma decisión en las tres apps: sus casos irán en `testdata/vectors/undo.json`. En cada app se prueba además, con el servidor en memoria: cada caso de la tabla, un cambio de otro dispositivo antes de deshacer, la respuesta perdida, el corte en cada paso y repetirlo.
