# Suscripciones (ORC-423)

Estado: decidido y servidor hecho (`20261221120000_orc423_suscripciones.sql`, pruebas en `31_orc423_suscripciones.test.sql`). iPhone y Mac (ORC-427) y Android tienen la pantalla y la tarjeta `subscriptions` del panel.

## Decisión: salen de los pagos fijos

Las suscripciones son los pagos fijos de tipo «Suscripción» (`recurring_series` con `kind = 'subscription'`). No tienen datos propios aparte. Así una suscripción es la misma cosa en Pagos fijos, en el calendario de pagos, en el PDF del mes y en la lista nueva, y no hay dos sitios donde apuntarla.

Todo lo que dibuja el diseño ya existe salvo el icono:

| En la pantalla | De dónde sale |
| --- | --- |
| Nombre | `name` |
| Ciclo (Mensual, Anual…) y filtros «Mensuales» y «Anuales» | `every` y `unit` |
| Día de cobro («día 30», «4 mar») | el próximo cargo sin pagar ni saltar ([pagos.md](pagos.md)) |
| Cuota «al mes» y ranking de más cara a más barata | `monthlyAmount(on:)` en iOS y su equivalente en Android, con la oferta inicial y el fin; vector `monthly_total.json` |
| «Total al mes» y cuántas son | suma de las cuotas al mes de las activas (`monthlyTotal`) |
| «al año» | lo que cobrarán en los próximos 12 meses (`yearlyTotal`) las mismas que suman en «Total al mes». Las que empiezan después de este mes no cuentan; en Pagos fijos sí |
| Icono | **nuevo**: `recurring_series.icon` |

Las archivadas y las terminadas no salen, igual que en el total de Pagos fijos. Si dos cuestan lo mismo al mes, van por nombre. Las que empiezan después de este mes no suman ni entran en el orden, pero salen debajo, en «Empiezan más adelante»: si no, al apuntar una desde aquí parecería que se ha perdido. Si solo hay de esas, la tarjeta del panel enseña la primera y qué día empieza. El orden, los filtros y los totales están en `testdata/vectors/subscriptions.json`, para que iOS y Android den lo mismo.

«Mensuales» son las de cada mes; «Anuales», las de una vez al año. Las demás (cada semana, cada trimestre…) solo salen en «Todas».

## El icono

- Columna `icon` en `recurring_series` (hasta 40 letras, como en metas y categorías). Vale para cualquier pago fijo, no solo suscripciones. Empieza vacío. Sin icono, la app enseña el de su categoría o el de su tipo; Android, antes, el que dice el nombre si es «agua» o «gimnasio». Se elige en el formulario del pago fijo: «Automático» lo quita.
- Se guarda el nombre de símbolo, como en metas y categorías. Los que se pueden elegir: `tv`, `music.note`, `dumbbell`, `newspaper`, `cloud`, `wifi`, `house`, `bolt`, `drop`, `car`, `bus`, `cart`, `fork.knife`, `heart`, `shield`, `briefcase`, `gift` y `repeat`. Uno que la app no conozca se trata como si no hubiera, y se conserva mientras no se elija otro.
- Se guarda con `set_recurring_series_icon(series, seen, icon_name)`, con la versión leída (`STM05`). No se ha añadido a `create_recurring_series` ni a `update_recurring_series` para no cambiar las claves que mandan las apps (`rpc_escrituras.json`); cambiar el pago fijo no le quita el icono.
- El pago se guarda primero y el icono después. Si solo falla el icono, el pago queda guardado y la app lo dice, para volver a elegirlo.
- Sus parámetros están en `testdata/vectors/rpc_suscripciones.json`, que leen las pruebas de las dos plataformas.
- **Sin la migración aplicada**, iPhone y Mac siguen cargando los pagos fijos, porque piden todas las columnas en vez de nombrar `icon`; solo falla elegir el icono, y lo dicen. Android pide `icon` por su nombre: allí la migración tiene que estar aplicada en producción **antes** de publicar la versión que lo pide; si no, no cargan los pagos fijos.

## Quién lo ve

Como todos los pagos fijos: solo quien lo creó.
