# Patrimonio con inversiones

Estado: decidido por el dueño el 2026-12-21. Servidor y cálculo compartido hechos; las pantallas, hechas en Android y pendientes en iPhone y Mac.

## El problema

Hasta ahora el patrimonio sumaba solo los saldos de las cuentas. La cartera (Inversiones) no sumaba, y una cuenta de tipo «Inversión» sumaba su saldo como cualquier otra. Si alguien apunta el saldo de su bróker en una cuenta y además sus activos en la cartera, sumar las dos cosas contaría el mismo dinero dos veces. Si el saldo es solo el efectivo sin invertir, sumarlas es lo correcto. La app no puede distinguir los dos casos sola.

## Regla

1. La cartera suma en «Lo que tienes»: el valor de los activos no archivados con participaciones.
2. Cada cuenta de tipo «Inversión» guarda qué incluye su saldo (`accounts.balance_includes`):
   - **Solo efectivo** (`cash`): suman el saldo y la cartera.
   - **Todo** (`everything`): el saldo no suma; suma la cartera.
   - **Sin contestar** (nulo): se trata como «todo», para no inflar la cifra, y Patrimonio lo pregunta.
3. La regla 2 solo se aplica si hay algún activo con participaciones en esa cuenta o en «Ninguna cuenta». Si no, el saldo suma como siempre.
4. Un activo situado en una cuenta sin «Contar en el patrimonio» no suma.
5. Se guarda en el servidor para que el móvil y el Mac den la misma cifra.
6. Un activo en otra moneda que la del hogar no suma: no se suman monedas distintas sin convertir ([varias-monedas.md](varias-monedas.md)). Sí cuenta para la regla 3.
7. La respuesta solo se guarda en cuentas de tipo inversión: un trigger la borra si la cuenta es de otro tipo o deja de serlo.

Ejemplo: «Bróker» tiene 3.150,00 €, 30,00 € sin invertir y 3.120,00 € en la cartera. Con «todo» o sin contestar, el patrimonio suma 3.120,00 €; con «solo efectivo», 3.150,00 € + 3.120,00 €.

El módulo «Saldo total» del panel sigue siendo lo que hay en las cuentas, sin inversiones.

## Evolución y cambio del mes

- **Evolución:** a fin de cada mes, saldos más participaciones de ese día por el último precio conocido (`PriceHistory`). El mes en curso usa el precio actual de cada activo, igual que el patrimonio de hoy. La regla 2 y 3 se mira con los activos que había ese día.
- **Previsión:** igual que antes (media de los últimos 6 cambios), ahora con las inversiones dentro.
- **«Este mes» del Resumen:** suma los movimientos del mes de las cuentas que suman hoy y sumaban el día antes de empezar el mes, más el cambio de valor de la cartera desde ese día. Así comprar un fondo no parece una pérdida. Una cuenta de inversión que empieza a sumar dentro del mes (se vende toda su cartera) entra con su saldo de hoy, y una que deja de sumar (se apunta su primer activo) sale con su saldo del día antes: así «Este mes» cuadra con la evolución. Para eso la función necesita todos los movimientos de esas cuentas, no solo los del mes.

## Dónde está

| Parte | Dónde |
| --- | --- |
| Servidor | `20261221100000_patrimonio_con_inversiones.sql`: columna `balance_includes` y `set_account_balance_includes(account, seen, includes)`, con la versión leída (`STM05`) y solo para cuentas de tipo inversión. Pruebas en `29_patrimonio_con_inversiones.test.sql`. |
| iOS y macOS | `NetWorth.current`, `NetWorth.history`, `NetWorth.unanswered` y `MonthSummary.netWorthChange` en `Packages/STMCore/Sources/STMCore/Tracking.swift`; `Account.balanceIncludes` en `Finance.swift`. |
| Android | Lo mismo en `data/Tracking.kt` (`MonthSummary` es nuevo en Android) y `Account.balanceIncludes` en `data/Finance.kt`. Lee la columna y guarda con `FinanceModel.setBalanceIncludes`. La pregunta está en Patrimonio (`Pantalla17.kt`) y en la cuenta (`Pantalla06.kt`), que además tiene «Qué incluye el saldo». |
| Vectores | `testdata/vectors/net_worth.json`: `cases` (evolución), `current` (hoy y qué cuentas se preguntan) y `monthChange`. `rpc_patrimonio.json`: la llamada a `set_account_balance_includes`. |

Sin activos, las funciones dan exactamente lo mismo que antes: los parámetros nuevos son opcionales.

## Pendiente (tareas de pantallas)

- **Orden:** Android ya pide `balance_includes`. Una app con este cambio no puede salir antes de que producción tenga `20261221100000_patrimonio_con_inversiones.sql`: sin la columna no cargan las cuentas.
- iPhone y Mac: leer la columna en `SupabaseFinance.swift`, la pregunta «¿El saldo de «Bróker» ya incluye tus inversiones?» y la fila «Qué incluye el saldo». Guardan con `set_account_balance_includes`; «Deshacer» manda `null`. Al hacerlo, `rpc_patrimonio.json` se junta con `rpc_escrituras.json`: está aparte porque las pruebas de Swift exigen que la app llame a todo lo de esa lista.
- iPhone y Mac: pasar activos, operaciones y precios a `NetWorth.current`, `NetWorth.history` y al cambio del mes en Patrimonio y Resumen.
- Android: `FinanceModel.netThisMonth` puede pasar a usar `MonthSummary.netWorthChange`.
