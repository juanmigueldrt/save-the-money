# Entorno y comprobaciones

Estado a 22-12-2026. Rutas genéricas a propósito: el repositorio es público.

## Servidor Linux

| Herramienta | Estado |
| --- | --- |
| JDK 17 | Instalado. Puede no ser el `java` por defecto: define `JAVA_HOME` |
| SDK de Android, plataforma 36 | Instalado. Define `ANDROID_HOME` |
| CLI de Supabase 3.0.0 | Instalada, la misma versión que CI. No la actualices por tu cuenta |
| gitleaks 8.21.2 | Instalado, la misma versión que CI |
| pre-commit | Instalado. Falta `pre-commit install` en cada clon |
| Docker | **No instalado** |
| Swift 6.0.3 | Instalado en `~/.local/opt/swift-6.0.3`, sólo para el usuario y fuera del `PATH`. La misma versión que la imagen de CI |
| Deno 2.9.10 | Instalado en `~/.local/deno-dl`, sólo para el usuario y fuera del `PATH`. La misma versión que CI. Para la función `ia-importar` |

### Se puede hacer

- Editar todo el código, las migraciones y los documentos.
- Pasar gitleaks.
- Pasar las pruebas de la función `ia-importar` con Deno (sin la de integración, que necesita el Supabase local).
- Pasar las pruebas de STMCore con `tools/test-stmcore-linux.sh`. `STMData`, `STMUI` y la app necesitan un Mac.
- Compilar Android y ejecutar sus pruebas, Lint y ktlint. Con recursos compartidos, espera tu turno para Gradle y no arranques más de un emulador.

### Cuando haya Docker

- `supabase start`, `supabase test db` y los scripts de `supabase/tests/api/`.
- SwiftLint, con el comando del [README](../README.md#pruebas-compartidas-y-ci).

Hasta entonces, esas comprobaciones sólo corren en CI o en otra máquina.

### Swift sin sudo

Para repetir la instalación en Ubuntu x86_64. Todo queda en `~/.local/opt/swift-6.0.3`:

1. Descarga de `https://download.swift.org/swift-6.0.3-release/ubuntu2204/swift-6.0.3-RELEASE/` el archivo `swift-6.0.3-RELEASE-ubuntu22.04.tar.gz` y su `.sig`. Comprueba la firma con las claves de `https://www.swift.org/keys/all-keys.asc`; la huella es `52BB7E3DE28A71BE22EC05FFEF80A866B47A981F`.
2. Extráelo en `~/.local/opt/swift-6.0.3` con `--strip-components=1`.
3. Si no hay GCC, baja `libgcc-13-dev` y `libstdc++-13-dev` con `apt-get download`, ábrelos con `dpkg-deb -x` y copia su `usr/lib/gcc` en `usr/lib/gcc` de la carpeta de Swift. Hace falta `libc6-dev` en el sistema.
4. Si falta `libxml2.so.2` (Ubuntu 26.04), copia `libxml2.so.2*`, `libicuuc.so.70*` y `libicudata.so.70*` de los paquetes `libxml2` y `libicu70` de Ubuntu 22.04 en la subcarpeta `compat`. El script la añade a `LD_LIBRARY_PATH` sólo para las pruebas.

Para deshacerla: `rm -rf ~/.local/opt/swift-6.0.3 ~/.cache/org.swift.swiftpm ~/.swiftpm` y, en el repositorio, `rm -rf Packages/STMCore/.build`. No se ha tocado el sistema ni el perfil de la shell.

## Mac con Xcode

Exige un Mac con Xcode 16 o posterior y XcodeGen:

- Generar y abrir el proyecto, y compilar para iPhone o Mac.
- Pruebas de la app y de `STMData`.
- Simulador de iPhone, vistas previas, capturas y firma.

Un cambio de `App/`, `STMUI` o `STMData` hecho en Linux queda **sin compilar** hasta pasar por un Mac. En un PR del dueño lo hace [su MacBook](pruebas-en-mac.md). Dilo en la entrega.

## Sólo el dueño

Aprobar el entorno `produccion`, gestionar los secretos de GitHub, comprobar las copias y tocar el proyecto real de Supabase. Las claves de firma tampoco están en el repositorio.

## Preparación para agentes

| Pieza | Estado |
| --- | --- |
| Plantillas de vibe-coding-toolkit, revisión `7ef68dd` | Copiadas y adaptadas; el README existente se conserva |
| Superpowers, Ponytail y Caveman | Activados en `.claude/settings.json`, sólo para este proyecto |
| Graphify | Sólo `.graphifyignore` y la entrada de `.gitignore`; no se ha generado ningún grafo |

Las reglas de la plantilla sobre Next.js, Drizzle, Zod y Vercel se han quitado: no se aplican a este proyecto.

## Comprobado al preparar esto

- gitleaks sobre el historial y sobre los archivos.
- Lectura del código, los flujos de CI y los documentos.

No se ejecutaron Gradle, el emulador, las pruebas de Swift, las de Supabase ni SwiftLint. Los comandos de estos documentos salen del README y de CI. Las pruebas de STMCore se pasaron después en Linux, el 22-12-2026.
