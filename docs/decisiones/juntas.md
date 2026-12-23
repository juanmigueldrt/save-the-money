# Juntas (ORC-424)

Estado: servidor hecho (`20261221130000_orc424_juntas.sql`, pruebas en `32_orc424_juntas.test.sql`). Las apps todavía no lo usan.

## Decisión del dueño (2026-12-21)

- Hay dos formas: **bote común** con un objetivo y **por turnos** (cada periodo cobra una persona).
- **No se comparten.** Cada junta es un apunte privado de quien la crea: sus aportes, una nota libre y los nombres de las demás personas escritos por ella. Sin invitaciones, sin cuentas de otras personas y sin datos ajenos. Nadie más del hogar la ve, tampoco el propietario.
- La app no mueve dinero: solo lo apunta («Save the Money no mueve el dinero: solo lo apunta.»).

## Qué se guarda

`savings_circles`, una fila por junta:

| Columna | Bote común (`pot`) | Por turnos (`rotating`) |
| --- | --- | --- |
| `name`, `note` | Nombre y nota libre (hasta 500 letras) | Igual |
| `cadence` | Cada cuánto aporta: `week`, `fortnight` (15 días) o `month` | Cada cuánto es un turno |
| `starts_on` | Primer aporte previsto | Primer turno |
| `my_target_minor` | «Tu parte»: lo que pone esta persona en total. Obligatorio | — |
| `people` | Cuántas personas son (opcional, solo informativo) | — |
| `contribution_minor` | — (cada aporte elige su importe) | Lo que pone cada persona en cada turno. Obligatorio |
| `turns`, `my_turn` | — | Nombres en orden de cobro (de 2 a 50, también el hueco propio) y cuál es el propio, desde 1 |
| `payout_received_on` | — | Día en que dijo «Ya lo he recibido» en su turno |
| `archived_at` | Archivada | Igual |

`savings_circle_contributions`: los aportes de esta persona (importe y día). No se cambian: se apuntan o se borran, como las aportaciones a metas.

Los importes van en la moneda del hogar ([varias-monedas.md](varias-monedas.md)). El tipo no cambia después de crearla.

Lo demás se calcula en la app: progreso (aportes frente a «Tu parte»), lo que cobra en su turno (`contribution_minor` × número de turnos), cuándo le toca, cuánto lleva puesto y cuánto le falta. Cuando las apps lo enseñen, esas reglas van con un vector en `testdata/vectors/`.

## Cómo escriben las apps

Siguen [escrituras-idempotentes.md](escrituras-idempotentes.md):

- `create_savings_circle(circle, household, label, circle_kind, cadence_kind, starts, my_target, people_count, contribution, turn_names, mine, remark)`: un alta repetida vale si coinciden hogar, nombre y tipo; si no, `STM01`.
- `update_savings_circle(circle, seen, label, cadence_kind, starts, my_target, people_count, contribution, turn_names, mine, received, remark, archived)`: también para «Cambiar el orden», «Ya lo he recibido» (`received` = hoy) y «Aún no me ha llegado» (`null`). `STM05` si cambió.
- `create_savings_circle_contribution(contribution, household, circle, amount, made)`: un aporte repetido vale con la misma junta, importe y día.
- Borrar una junta o un aporte: `delete` directo. Borrar una junta se lleva sus aportes.

Se añaden a `testdata/vectors/rpc_escrituras.json` cuando una app las llame.

## Al salir del hogar o empezar de cero

Se borran con el resto de datos de la persona: las dos funciones recorren las tablas con `household_id` y `created_by` ([paneles.md](paneles.md), [prestamos.md](prestamos.md)).

Si el propietario quita a alguien del hogar, en los 30 días esa persona puede exportar también sus juntas y sus aportes (`removed_household_export` devuelve `savings_circles` y `savings_circle_contributions`); después se borran.
