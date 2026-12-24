# Dinero prestado: «Me deben» y «Debo» (ORC-422)

Estado: servidor hecho (`20261221110000_orc422_prestamos.sql`, pruebas en `30_orc422_prestamos.test.sql`). iPhone y Mac (ORC-427) y Android (ORC-428) lo usan: sección Prestado y tarjeta `loans` del panel.

## Qué se guarda

Una fila de `loans` por préstamo:

| Columna | Qué es |
| --- | --- |
| `direction` | `owed_to_me` (me deben: presté yo) o `i_owe` (debo) |
| `person` | El nombre que escribe quien lo apunta (de 1 a 60 letras). No es un usuario de la app |
| `amount_minor` | Importe, mayor que cero, en la moneda del hogar ([varias-monedas.md](varias-monedas.md)) |
| `lent_on`, `due_on` | Fecha del préstamo y fecha acordada (opcional, no anterior al préstamo) |
| `remind` | Avisar el día antes de la fecha acordada, a las 9:00. Exige fecha acordada |
| `settled_on` | Día en que se devolvió. Nulo = pendiente |
| `note` | Nota libre, hasta 200 letras |

No hay devoluciones parciales: el diseño solo tiene «Ya lo devolví». Si hicieran falta, irían en una tabla hija.

El estado se calcula en la app: devuelto si tiene `settled_on`, vencido si la fecha acordada ya pasó, pendiente si no. De lo pendiente, lo que vence entre hoy y dentro de 14 días se enseña con su plazo («Mañana», «En 5 días»); ese margen es provisional, no lo fija el diseño. Esa regla, el orden de las listas y los totales («Te tienen que devolver», «la próxima») están en `testdata/vectors/loans.json`, para que den lo mismo en iOS y Android.

## Quién lo ve

Solo quien lo apunta («Solo la ves tú. No se le avisa.»). Ni el resto del hogar ni la persona nombrada. No hay invitaciones ni datos de otra persona.

## Cómo escriben las apps

Siguen [escrituras-idempotentes.md](escrituras-idempotentes.md):

- `create_loan(loan, household, loan_direction, person_name, amount, lent, due, remind_me, remark)`: un alta repetida vale si coinciden hogar, tipo, persona, importe y fecha del préstamo; si no, `STM01`.
- `update_loan(loan, seen, loan_direction, person_name, amount, lent, due, remind_me, settled, remark)`: también para «Ya lo devolví» (`settled` = hoy), deshacerlo (`null`) y «Cambiar fecha». `STM05` si cambió.
- Borrar: `delete` directo.

Sus parámetros están en `testdata/vectors/rpc_prestamos.json`, aparte de `rpc_escrituras.json`. Repetir un alta no cambia lo guardado: si entre un intento y otro cambió la fecha acordada, el aviso o la nota, la app lo guarda después con `update_loan`.

**Sin la migración aplicada** (los mismos códigos que en [paneles.md](paneles.md#en-las-apps)), Prestado y su tarjeta dicen en iPhone y Mac que aún no está disponible; en Android enseñan el error de carga. El resto de la app sigue igual.

## Avisos

Los programa cada dispositivo, con identificador `stm.loan.`, el día antes de la fecha acordada a las 9:00 y sólo de lo pendiente. Dependen del interruptor «Avisos de pagos fijos» y se borran al cerrar sesión. iOS guarda como mucho 64 avisos por app: los 5 de préstamos salen de los pagos fijos, que pasan de 20 a 15. Android programa como mucho 10, de los próximos 45 días.

## Al salir del hogar o empezar de cero

Se borran con el resto de datos de la persona. Desde esta migración, `reset_household` borra además lo propio (`created_by` = quien lo pide) de cualquier otra tabla de `public` con `household_id` y `created_by`, salvo los paneles ([paneles.md](paneles.md)). Que «Empezar de cero» borre préstamos y juntas, pero no los paneles, lo confirmó el coordinador del rediseño el 2026-12-21. La prueba `30_orc422_prestamos.test.sql` falla si una de esas tablas no deja borrar a `authenticated`.

Si el propietario quita a alguien del hogar, en los 30 días esa persona puede exportar también sus préstamos (`removed_household_export` devuelve `loans`; iPhone y Mac los dan en un segundo CSV); después se borran.
