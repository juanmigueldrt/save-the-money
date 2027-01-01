# Save the Money

App de presupuesto personal, pensada para dos personas que comparten hogar (el
servidor no fija un máximo de miembros). Cada una ve y cambia sólo lo que ha
creado; [compartir algo concreto](docs/decisiones/compartir-entre-miembros.md)
está diseñado, pero no hecho.

Incluye cuentas, movimientos, presupuesto 50/30/20, flujo de caja, suscripciones,
metas de ahorro y de deudas. Nativa en SwiftUI para iPhone y Mac, y en Kotlin con
Jetpack Compose para Android, con Supabase de backend.

> Este repositorio es público. No contiene claves ni datos de nadie: todo lo que
> hay en `testdata/` y en las pruebas es inventado. Lee [SECURITY.md](SECURITY.md)
> antes de contribuir.

## Estructura

| Carpeta | Qué hay |
| --- | --- |
| `App/` | La app multiplataforma (iOS 17 y macOS 14) |
| `Packages/STMCore` | Lógica sin interfaz: `Money`, plantilla 50/30/20, usuarios, invitaciones |
| `Packages/STMData` | Cliente Supabase que implementa los servicios de `STMCore` (supabase-swift) |
| `Packages/STMUI` | Colores, tipografías y componentes del diseño, en claro y oscuro |
| `android/` | La app Android (Kotlin, Compose, minSdk 28): lógica en `data/`, pantallas en `ui/` |
| `supabase/` | Migraciones SQL, políticas RLS y sus pruebas pgTAP en `tests/database/` |
| `testdata/vectors/` | Vectores de prueba compartidos por iOS y Android (ver abajo) |
| `Config/` | Ajustes de compilación; los secretos van en `Secrets.xcconfig`, que git ignora |
| `tools/mac/` | Pruebas de iPhone y Mac en el MacBook del dueño ([guía](docs/pruebas-en-mac.md)) |
| `.github/workflows/` | CI (`ci.yml`), aplicación de migraciones (`deploy-db.yml`), medición de carga, sólo a mano (`medicion.yml`), e IPA y DMG sin firma de Apple (`instalables.yml`, [guía](docs/instalables-sin-firma.md)) |

## Empezar en el Mac

Necesitas Xcode 16 o posterior, [XcodeGen](https://github.com/yonaskolb/XcodeGen)
y, para el backend local, Docker y la [CLI de Supabase](https://supabase.com/docs/guides/cli).

```sh
brew install xcodegen supabase/tap/supabase pre-commit
pre-commit install                      # busca secretos antes de cada commit
cp Config/Secrets.example.xcconfig Config/Secrets.xcconfig   # y rellénalo
xcodegen generate
open SaveTheMoney.xcodeproj
```

Backend local con datos de prueba:

```sh
supabase start        # muestra la URL y la clave anon locales
supabase test db      # pruebas de RLS
```

Pruebas de la lógica, sin simulador:

```sh
swift test --package-path Packages/STMCore
```

Pruebas de la app en el Mac (las mismas que corre el MacBook del dueño; requiere el `Secrets.xcconfig` de arriba):

```sh
xcodebuild test -project SaveTheMoney.xcodeproj -scheme SaveTheMoney -destination 'platform=macOS,arch=arm64' CODE_SIGN_IDENTITY=- CODE_SIGN_STYLE=Manual DEVELOPMENT_TEAM=
```

Las mismas pruebas en un iPhone simulado, y capturas de sus pantallas (los instalados: `xcrun simctl list devices available`).
El MacBook del dueño las pasa también así, en un simulador propio:

```sh
xcodebuild test -project SaveTheMoney.xcodeproj -scheme SaveTheMoney -destination 'platform=iOS Simulator,name=iPhone 18 Pro' -derivedDataPath build/dd-sim CODE_SIGNING_ALLOWED=NO
scripts/capturar-iphone.sh <carpeta> claro summary movements budget more
```

Las que tocan la pantalla del iPhone simulado (la barra, «Añadir» y el teclado), con datos inventados del modo demo.
Van en su propio esquema y piden el teclado de la pantalla: quita el teclado físico del simulador antes de arrancarlo.

```sh
defaults write com.apple.iphonesimulator ConnectHardwareKeyboard -bool false
xcodebuild test -project SaveTheMoney.xcodeproj -scheme SaveTheMoneyUITests -destination 'platform=iOS Simulator,name=iPhone 18 Pro' -derivedDataPath build/dd-sim CODE_SIGNING_ALLOWED=NO
```

## Android

Necesitas JDK 17 (`brew install openjdk@17`) y el SDK de Android. Apunta
`JAVA_HOME` y `ANDROID_HOME` a ellos (en Homebrew, por ejemplo,
`/opt/homebrew/share/android-commandlinetools`).

```sh
cd android
./gradlew testDebugUnitTest lintDebug ktlintCheck
```

Sin `android/local.properties` la app compila y arranca en modo demo, sin datos
ni claves. Para usar el Supabase local, pasa la URL y la clave anon con
`-Psupabase.url=…` y `-Psupabase.anonKey=…` (el `supabase start` las muestra). Las
claves reales van sólo en `android/local.properties`, que git ignora.

Las líneas base de Android Lint y ktlint (`android/app/lint-baseline.xml` y
`android/app/config/ktlint/baseline.xml`) ocultan los avisos que ya había: sólo
fallan los nuevos.

## Versiones

Cada app lleva su propio número de versión y hoy no coinciden: el de iPhone y Mac es
`MARKETING_VERSION`, en `project.yml`, y el de Android es `appVersionName`, en
`android/app/build.gradle.kts`.

## Base de datos

`supabase start` levanta Postgres, Auth y Studio en Docker. `supabase test db`
ejecuta las pruebas pgTAP de `supabase/tests/database/`, que comprueban RLS y las
funciones SQL. Las migraciones de producción sólo se aplican desde GitHub Actions
(`deploy-db.yml`), con aprobación manual.

## Pruebas compartidas y CI

Casi todos los archivos de `testdata/vectors/` los leen `SharedVectorsTests.swift`
(STMCore) y `SharedVectorsTest.kt` (Android). Dos tienen pruebas propias en STMData
y en Android, y además los usan los scripts de `supabase/tests/api/` contra un
PostgREST real: `postgrest_filters.json` y `rpc_escrituras.json`.

Si un comportamiento debe ser igual en las dos plataformas, añade el caso en
`testdata/vectors/`, no dos pruebas separadas.

Las pruebas de iPhone y Mac no las hace GitHub: las hace el MacBook del dueño, que
prueba el último commit de `main` y de cada PR suyo y publica el estado «MacBook (iOS y
macOS)». Un cambio no está terminado hasta que ese estado está en verde. Qué prueba y
cómo se instala: [docs/pruebas-en-mac.md](docs/pruebas-en-mac.md).

El resto lo hace GitHub: `ci.yml` ejecuta seis trabajos en cada PR:

| Trabajo | Qué comprueba | Cómo reproducirlo |
| --- | --- | --- |
| Secretos | gitleaks en todo el historial | `docker run --rm -v "$PWD:/repo" zricethezav/gitleaks:v8.21.2 git /repo --config /repo/.gitleaks.toml --redact --verbose` |
| STMCore (Linux) | pruebas y cobertura de `STMCore` | `swift test --package-path Packages/STMCore` |
| Supabase | migraciones, RLS y llamadas de las apps por PostgREST; reservas de la IA a la vez y la función de la IA contra el Supabase local | `supabase start`, `supabase test db`, `python3 supabase/tests/api/filtros_postgrest.py`, `python3 supabase/tests/api/escrituras_idempotentes.py`, `python3 supabase/tests/api/ia_compartida.py` y, en `supabase/functions/ia-importar`, `IA_PRUEBA_INTEGRACION=1 deno test --allow-read --allow-env --allow-net=127.0.0.1,localhost --allow-run=supabase,psql pruebas/integracion_test.ts` |
| Función de la IA (Deno) | la función `ia-importar` con un Anthropic falso | en `supabase/functions/ia-importar`: `deno fmt --check`, `deno lint` y `deno test --allow-read=../../../testdata --allow-env pruebas/` |
| Android | pruebas unitarias, Lint y ktlint | `./gradlew testDebugUnitTest lintDebug` y `./gradlew ktlintCheck` |
| SwiftLint | estilo de Swift con `--strict` | `docker run --rm -v "$PWD:/repo" -w /repo ghcr.io/realm/swiftlint:0.65.0 lint --strict` |

SwiftLint usa `.swiftlint.yml` y `.swiftlint-baseline.json`. La línea base guarda
rutas bajo `/repo`, por eso CI y el comando de arriba montan el repo en esa ruta.

## Fuentes

Las dos apps usan Figtree en los textos y Outfit en las cifras (las dos con licencia SIL OFL 1.1),
siempre con cifras tabulares. En iPhone y Mac van incluidas en `Packages/STMUI/Sources/STMUI/Fonts`,
con el texto de cada licencia al lado, y siguen Dynamic Type. En Android, las licencias están en
`android/app/src/main/assets/licencias`. Detalle en [docs/design.md](docs/design.md).
