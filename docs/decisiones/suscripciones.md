# Suscripciones (ORC-423)

Estado: decidido y servidor hecho (`20261221120000_orc423_suscripciones.sql`, pruebas en `31_orc423_suscripciones.test.sql`). Las apps todavía no tienen la pantalla.

## Decisión: salen de los pagos fijos

Las suscripciones son los pagos fijos de tipo «Suscripción» (`recurring_series` con `kind = 'subscription'`). No tienen datos propios aparte. Así una suscripción es la misma cosa en Pagos fijos, en el calendario de pagos, en el PDF del mes y en la lista nueva, y no hay dos sitios donde apuntarla.

Todo lo que dibuja el diseño ya existe salvo el icono:

| En la pantalla | De dónde sale |
| --- | --- |
| Nombre | `name` |
| Ciclo (Mensual, Anual…) y filtros «Mensuales» y «Anuales» | `every` y `unit` |
| Día de cobro («día 30», «4 mar») | el próximo cargo, a partir de `starts_on` |
| Cuota «al mes» y ranking de más cara a más barata | `monthlyAmount(on:)` en iOS y su equivalente en Android, con la oferta inicial y el fin; vector `monthly_total.json` |
| «Total al mes», «al año» y cuántas son | suma de las cuotas al mes de las activas (`monthlyTotal`) |
| Icono | **nuevo**: `recurring_series.icon` |

Las archivadas y las terminadas no salen, igual que en el total de Pagos fijos. Si dos cuestan lo mismo al mes, van por nombre. Cuando la pantalla se haga, el orden va con un caso en `testdata/vectors/` para que iOS y Android den lo mismo.

## El icono

- Columna `icon` en `recurring_series` (hasta 40 letras, como en metas y categorías). Vale para cualquier pago fijo, no solo suscripciones. Empieza vacío. Sin icono, la app enseña el de su categoría o uno genérico.
- Se guarda con `set_recurring_series_icon(series, seen, icon_name)`, con la versión leída (`STM05`). No se ha añadido a `create_recurring_series` ni a `update_recurring_series` para no cambiar las claves que mandan las apps (`rpc_escrituras.json`); cambiar el pago fijo no le quita el icono.
- Cuando la pantalla lo use, la función se añade a `rpc_escrituras.json`.

## Quién lo ve

Como todos los pagos fijos: solo quien lo creó.
