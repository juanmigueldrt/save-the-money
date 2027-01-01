# Arquitectura

El mapa de carpetas está en el [README](../README.md#estructura). Aquí, cómo encajan las piezas.

## Tecnologías

| Parte | Versiones observadas | Dónde se fijan |
| --- | --- | --- |
| iPhone y Mac | SwiftUI, Swift 5.10, iOS 17, macOS 14, supabase-swift 2.5.0 o posterior | `project.yml`, `Packages/*/Package.swift` |
| Android | Kotlin 2.2.20, AGP 8.12.3, Gradle 8.13, JDK 17, SDK 36, minSdk 28, supabase-kt 3.2.6 | `android/build.gradle.kts`, `android/app/build.gradle.kts` |
| Backend | Supabase con Postgres 17; CLI 3.0.0 en CI | `supabase/config.toml`, `.github/workflows/` |

## Capas

```text
iPhone y Mac                          Android
App/Sources (vistas y modelos)        ui/ (screens, modelos, Nav y Route)
      |                                     |
STMCore (reglas y protocolos)         data/ (reglas e interfaces)
      |                                     |
STMData (supabase-swift)              data/Supabase*.kt (supabase-kt)
      +------------ PostgREST y Auth -------+
                         |
            Postgres: RLS, funciones y triggers
```

- `STMCore` no depende de SwiftUI ni de Supabase, y por eso se prueba en Linux. Define los servicios que implementan `STMData` y los `InMemory*` del modo demo.
- `STMUI` guarda colores, tipografías y medidas; depende de `STMCore`.
- `App/Sources/Services.swift` y `MainActivity.kt` eligen el servidor o el modo demo.
- Android no comparte código con Swift: repite las reglas en Kotlin. Lo que las mantiene iguales es `testdata/vectors/`.
- No hay servidor propio. Hay una Edge Function, `supabase/functions/ia-importar`: la IA al importar con la clave del dueño ([ia-en-el-servidor.md](ia-en-el-servidor.md)).

## Vectores compartidos

La mayoría los leen `SharedVectorsTests.swift` y `SharedVectorsTest.kt`. Otros van aparte: `dashboard_grid.json` y `rpc_paneles.json` los leen las pruebas de los paneles; `postgrest_filters.json` y `rpc_escrituras.json` los leen `STMDataTests`, las pruebas de Android y los scripts de `supabase/tests/api/`, que los prueban contra un PostgREST real; `rpc_un_solo_paso.json`, de momento solo esos scripts. Los de la IA al importar (`ai_*.json`) e `import_marks.json` los leen `AIImportVectorsTests.swift` y `AiImportVectorsTest.kt`; `ai_mask.json`, `ai_request.json` y `ai_response.json`, también las pruebas de la función `ia-importar`.

## Datos y permisos

- Cada fila es de quien la creó (`created_by`) dentro de un hogar. RLS lo aplica en el servidor.
- El usuario entra con nombre de usuario; el correo es sintético y no recibe mensajes (`supabase/config.toml`).
- En iPhone y Mac, `SessionModel` apunta de qué cuenta es lo guardado en el dispositivo (`ownerKey`, ORC-555). Al cerrar sesión o borrar la cuenta se borra todo (`LocalAccountData.clear`), también la clave de la IA, sus permisos y lo elegido (`AIModel.signOut`), y eso antes de esperar al servidor al cerrar sesión. Si el servidor rechaza la sesión se quitan los avisos y los exportados, y las preferencias esperan: si vuelve la misma cuenta las conserva y sus avisos se programan al cargar; si entra otra, se borra todo antes de pedir nada. Quedarse sin conexión no borra nada. Con datos de una versión que no apuntaba la cuenta, son de quien tenga la sesión abierta; sin sesión, no los hereda nadie. Lo que llega tarde de una sesión acabada se descarta, también sus avisos y, en Mac, su ⌘Z (`NoticeGate`). Con la app abierta no se entera de un rechazo hasta volver a arrancar, unirse a un hogar o crear uno: **pendiente** (ORC-560; Android sí, con `watchSession`). Se quedan en el dispositivo a propósito el tema, la vista de importes, los formatos de CSV y, por cuenta, el hogar abierto y los colores.
- Las altas y los cambios de formularios van por funciones SQL idempotentes.
- Salir de un formulario con algo sin guardar pregunta antes (ORC-466). En Android lo hace `ui/SinGuardar.kt` para todos; cada formulario solo dice sus campos con `recuerdaCambios`, y `FormulariosTest` tiene la lista. Un enlace de invitación también es salir: `ui/Invitacion.kt` cierra el formulario, con la misma pregunta, antes de enseñar la hoja de unirse. En iPhone y Mac es `LeaveGuard.swift`: cada formulario dice sus campos con `asksBeforeLeaving`, y por `LeaveGuard` pasan «Cancelar», la X de las hojas, bajar la hoja, Esc, volver atrás (también deslizando desde el borde), las pestañas, la barra lateral, los menús, los atajos, los enlaces, ⌘W y ⌘Q. En Mac, con una hoja abierta, «Cerrar» lo atiende la hoja; ⌘Q no hace nada mientras haya una hoja abierta, porque macOS no deja salir. El cuadro sale en la hoja de más arriba (un `NSAlert`) de la ventana del formulario que pregunta, aunque lo pregunte un formulario de debajo, como el movimiento bajo la hoja de su pago (el de SwiftUI no salía hasta cerrarla), o haya otra ventana delante. Antes, la app se pone delante (con ⌘Q desde el Dock y la app detrás, el cuadro no se vería) y saca la ventana del Dock si está minimizada. Con la app bloqueada, el cuadro sale en la ventana de bloqueo y no enseña ninguna otra; si se bloquea con el cuadro a la vista, pasa a ella, y al desbloquear vuelve en el formulario. Con el bloqueo pendiente (más de un minuto fuera), salir desde el Dock bloquea antes de traer nada delante. Mientras está bloqueada, `AppLockCoverWindow` esconde al momento cualquier ventana de la app que pase a verse (al dejar de estar oculta, al activarse o al sacarla del Dock, aunque salga tapada: detrás de otra app o con la pantalla apagada). Las minimizadas, con sus hojas, se quedan transparentes mientras está bloqueada (también la que se minimiza ya bloqueada), porque macOS enseña la ventana en la animación de salir del Dock antes de avisar, y recuperan su opacidad al desbloquear. Si se bloquea con la app oculta, esconde ya las que se veían al ocultarla, para que macOS no las vuelva a enseñar, y al dejar de estar oculta se bloquea antes de que se vea nada. Como bloquearse justo al enseñarla (`willUnhide`) no evita que macOS las enseñe y las desvanezca, con el bloqueo activado, al ocultar la app sus ventanas se quedan transparentes, y recuperan su opacidad al enseñarla sin bloquear o al desbloquear. Al activarse tapada pide desbloquear una vez (`appActivated`): con sus ventanas escondidas, SwiftUI no pasa la escena a `.active`. Si se cierra la hoja de encima con el cuadro, AppKit lo acaba como «Seguir aquí». Con «Salir» de ⌘Q, la app vuelve a pedir cerrar fuera de cualquier tarea: desde una, la respuesta de `terminateLater` no llegaba y la app se quedaba abierta. En los campos de importe (`FormAmount`), escribirlo de otra forma («300» y «300,00») no es un cambio, y «0» y vacío solo son lo mismo donde el formulario guarda vacío como 0; en un nombre o una nota, «2024» y «2.024» sí son un cambio. En Android un importe escrito de otra forma es un cambio, **pendiente**. `SalirSinGuardarTests` tiene la lista de formularios y `SalirSinGuardarUITests` toca cada salida en el iPhone.
- En una tarjeta o un préstamo, un saldo escrito sin el menos avisa sin impedir guardar (ORC-502). La regla es `data/DebtWithoutMinus.kt` en Android y `DebtWithoutMinus.swift` en STMCore, y sus casos, `testdata/vectors/debt_without_minus.json`. En iPhone y Mac, el aviso de los dos campos es `DebtWarning.swift`. En el iPhone, si el campo y el aviso entero no caben sobre el teclado (se mide, `DebtWarningFit`), «Ponerle el menos» va en la barra del teclado en lugar de + − × ÷ (decisión del dueño, 30-dic-2026). Al tocarlo, VoiceOver vuelve al campo; el aviso que ya estaba al abrir no se lee solo.
- Los gráficos nuevos (`GRAFICOS.md` del diseño, ORC-531) separan el cálculo (`data/` en Android y `STMCore` en Apple) del dibujo (`ui/graficos/` en Android y `App/Sources/` en Apple). Sus casos van en un vector por gráfico, leídos por las dos plataformas: `testdata/vectors/rio.json` (`RioTest.kt`), `escalera.json` (`EscaleraTest.kt`), `monedas.json` (`MonedasTest.kt`), `mes_en_puntos.json` (`MesEnPuntosTest.kt`) y `orbita.json` (`OrbitaTest.kt`), y todos ellos por `GraficosVectorsTests.swift` en `STMCore`. En la Escalera, también dónde va cada cifra para que no pise barras ni otras cifras (`escalera.json`, «cifras»).
- «Te queda» de Presupuesto son los ingresos previstos menos lo gastado; sin previstos (o a cero), los cobrados (decisión del dueño, 28-dic-2026). Es la primera y la última barra de la Escalera. Sus casos, `testdata/vectors/te_queda.json`, los leen `EscaleraTest.kt` y `GraficosVectorsTests.swift`. En Flujo de caja, «Te queda» sale de lo que ha entrado y salido de verdad.
- «Puedes gastar hoy» de Presupuesto cuenta lo que queda de necesidades y caprichos del reparto, sin el ahorro. Cuando el reparto aparta algo para ahorrar y aún queda algo, dice «Para gastar te quedan X, sin tocar el ahorro.»; si no, «Te quedan X.» o «Te has pasado X.» (decisión del dueño, 28-dic-2026). Si te has pasado, el reparto aparta algo para ahorrar, «Te queda» (la cifra de la Escalera) sigue por encima de cero y lo gastado en el periodo, sin el arrastre ni las categorías de ahorro, pasa de lo que el reparto deja para gastar, dice «Te has pasado X y ya estás usando el ahorro.» (29-dic-2026). Sin esa última condición, un arrastre negativo haría decir que usas un ahorro que no has tocado. Sus casos, `testdata/vectors/gastar_hoy.json`, los leen `GastarHoyTest.kt` y `GraficosVectorsTests.swift`. La tarjeta Presupuesto del panel sigue con «Te quedan», «Quedan» o «Te has pasado»: las frases largas no caben.
- Un trabajo diario de `pg_cron` borra los datos de los miembros quitados cuando vence su plazo.

## Migraciones

1. Archivo nuevo en `supabase/migrations/`, con fecha posterior a la última, y su prueba en `supabase/tests/database/`.
2. CI la aplica a un Supabase local vacío y ejecuta las pruebas.
3. Al fusionar en `main`, `deploy-db.yml` lista los cambios, espera la aprobación del dueño y aplica las pendientes.

Antes de aprobar y cómo volver atrás: [copias-y-vuelta-atras.md](operaciones/copias-y-vuelta-atras.md).

## Decisiones

| Documento | Estado |
| --- | --- |
| [Escrituras idempotentes](decisiones/escrituras-idempotentes.md) | Hecho |
| [Totales en el servidor](decisiones/totales-en-servidor.md) | Lectura acelerada; los totales siguen en el dispositivo |
| [Varias monedas](decisiones/varias-monedas.md) | Sólo los cimientos |
| [Informes de fallos](decisiones/informes-de-fallos.md) | Registro local hecho; lo demás, por decidir |
| [Compartir entre miembros](decisiones/compartir-entre-miembros.md) | Diseño sin implementar |
| [Paneles y módulos](decisiones/paneles.md) | Hecho en Android y en iPhone y Mac |
| [Patrimonio con inversiones](decisiones/patrimonio-con-inversiones.md) | Servidor y cálculo compartido hechos; las pantallas, en Android sí y en iPhone y Mac pendientes |
| [Dinero prestado](decisiones/prestamos.md) | Hecho en Android y en iPhone y Mac |
| [Comparar](decisiones/comparar.md) | Mes, trimestre y año frente al anterior, y lo que entra frente a lo que sale; hecho en Android y en iPhone y Mac |
| [Suscripciones](decisiones/suscripciones.md) | Salen de los pagos fijos. Hecho en Android y en iPhone y Mac |
| [IA al importar un CSV](decisiones/ia-al-importar.md) | Hecha en iPhone y Mac; en Android, falta la clave compartida |
| [Pagos](decisiones/pagos.md) | Hecho en Android y en iPhone y Mac |
| [«Deshacer»](decisiones/deshacer.md) | Hecho en Android. En iPhone y Mac, al apuntar movimientos, «Actualizar saldo», transferencias, pagos de tarjeta, compras a plazos o que se repiten, aportes, préstamos, el cobro de tu turno, compras y ventas de inversiones, y al archivar o recuperar (ORC-487). Falta devolver un pago a «por pagar» (ORC-490), que aún no existe en iPhone y Mac. «Ya lo devolví» y archivar desde Suscripciones siguen con su propio aviso |
| [Juntas](decisiones/juntas.md) | Privadas, de quien las crea. Hecho en Android y en iPhone y Mac |
