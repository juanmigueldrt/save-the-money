# Calidad

## Qué comprueba CI

`ci.yml` ejecuta seis trabajos en cada PR y en cada push a `main`. La tabla con los comandos está en el [README](../README.md#pruebas-compartidas-y-ci). Además de lo que dice esa tabla:

- **Supabase** ejecuta también `supabase/tests/api/filtros_postgrest.py`, `escrituras_idempotentes.py` e `ia_compartida.py`, y la prueba de integración de la función `ia-importar`.
- **Función de la IA (Deno)** prueba `supabase/functions/ia-importar` con un Anthropic falso: sin clave real y sin gasto.

## Qué comprueba el MacBook del dueño

El estado «MacBook (iOS y macOS)»: pruebas de STMCore, de STMData y de STMUI (el contraste de los colores), y pruebas de la app en un iPhone simulado y en Mac. Sólo prueba `main` y los PR del dueño, no los de Dependabot. Detalle: [pruebas-en-mac.md](pruebas-en-mac.md).

## Mediciones

`medicion.yml` mide la carga con datos inventados y sólo se lanza a mano.

## Qué ejecutar según el cambio

| Cambio | Comprobaciones |
| --- | --- |
| `Packages/STMCore` | Pruebas de STMCore; si la regla es compartida, vector y pruebas de Android |
| `Packages/STMData` | Pruebas de STMData; con Supabase local, los scripts de `supabase/tests/api/` |
| `App/`, `Packages/STMUI` o `project.yml` | Pruebas en un iPhone simulado y en Mac; si cambia lo que se ve, míralo en los dos ([design.md](design.md#revisar-una-pantalla)). Si es `STMUI`, también sus pruebas |
| `android/` | Pruebas unitarias, Lint y ktlint. Si cambian los avisos o el arranque, las instrumentadas en un emulador (`./gradlew connectedDebugAndroidTest`); CI solo las compila |
| `supabase/` | `supabase test db` y los scripts de la API |
| `supabase/functions/` | `deno fmt --check`, `deno lint` y `deno test` en la carpeta de la función |
| `testdata/vectors/` | Las dos plataformas, y la API si cambian los dos vectores de PostgREST |
| Cualquiera | gitleaks sobre el historial y sobre los archivos |

Si no puedes ejecutar una, dilo en la entrega. CI o el MacBook la cubren cuando haya PR, pero hasta entonces está pendiente.

### A mano: deslizar para volver con algo escrito

Ningún control ejecuta las pruebas de pantalla (`SaveTheMoneyUITests`). Si tocas el gesto de volver de `App/Sources/LeaveGuard.swift`, pasa esta en un iPhone 16 simulado, con el proyecto preparado como dice el [README](../README.md):

```sh
xcodebuild test -project SaveTheMoney.xcodeproj -scheme SaveTheMoneyUITests -destination 'platform=iOS Simulator,name=iPhone 16' -derivedDataPath build/dd-sim CODE_SIGNING_ALLOWED=NO -only-testing:SaveTheMoneyUITests/SalirSinGuardarUITests/testDeslizarParaVolverConAlgoEscritoPregunta
```

Apunta en la descripción del PR el commit, el modelo, la versión de iOS y el resultado. Si falla, busca la causa; no la repitas hasta que pase.

## Reglas

- Una corrección lleva una prueba que falle sin ella. Un cambio trivial no necesita prueba.
- Las líneas base ocultan avisos antiguos: `.swiftlint-baseline.json`, `android/app/lint-baseline.xml` y `android/app/config/ktlint/baseline.xml`. Sólo fallan los nuevos.
- RLS y privacidad: comprueba lo propio, lo de otro miembro del hogar y lo de otro hogar.
- Los datos de prueba son inventados.

## Lo que no hay

- Pruebas de interfaz de extremo a extremo en los controles. Las de pantalla del iPhone (`SaveTheMoneyUITests`) se pasan a mano. De Android solo está `android/app/src/androidTest/`: la IA compartida con un servidor simulado (ORC-550), quitar un pago y «Reintentar» (`QuitarYReintentarEmuladorTest`), dos pagos del mismo recibo que se tocan por separado (`DosPagosDelMismoReciboEmuladorTest`) y los avisos en el móvil (ORC-555, `AvisosEnElMovilTest`). CI la compila, pero se ejecuta a mano con `./gradlew connectedDebugAndroidTest` y un solo emulador en marcha. `AvisosEnElMovilTest` borra los avisos, sus preferencias y los exportados de la app de depuración instalada: no la lances en un móvil con una cuenta de verdad.
- Un mínimo de cobertura: CI publica la de STMCore, pero no exige una cifra.
- Una restauración de la copia de seguridad probada en un proyecto real de Supabase; en local sí se ha probado ([detalle](operaciones/copias-y-vuelta-atras.md#prueba-pendiente)).

## Revisión y seguridad

Revisa el diff con la [plantilla de PR](../.github/pull_request_template.md). RLS, funciones `security definer`, migraciones, sesión y cálculos de dinero piden una revisión independiente. Un fallo de seguridad se comunica en privado, como indica [SECURITY.md](../SECURITY.md), nunca en un issue.

Dependabot propone cada mes cambios de GitHub Actions, Swift (`STMData`) y Gradle.
