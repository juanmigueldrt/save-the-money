# Entorno y comprobaciones

Estado a 21-12-2026. Rutas genéricas a propósito: el repositorio es público.

## Servidor Linux

| Herramienta | Estado |
| --- | --- |
| JDK 17 | Instalado. Puede no ser el `java` por defecto: define `JAVA_HOME` |
| SDK de Android, plataforma 36 | Instalado. Define `ANDROID_HOME` |
| CLI de Supabase 3.0.0 | Instalada, la misma versión que CI. No la actualices por tu cuenta |
| gitleaks 8.21.2 | Instalado, la misma versión que CI |
| pre-commit | Instalado. Falta `pre-commit install` en cada clon |
| Docker | **No instalado** |
| Swift | **No instalado** |

### Se puede hacer

- Editar todo el código, las migraciones y los documentos.
- Pasar gitleaks.
- Compilar Android y ejecutar sus pruebas, Lint y ktlint. Con recursos compartidos, espera tu turno para Gradle y no arranques más de un emulador.

### Cuando haya Docker

- `supabase start`, `supabase test db` y los scripts de `supabase/tests/api/`.
- SwiftLint, con el comando del [README](../README.md#pruebas-compartidas-y-ci).
- Pruebas de STMCore con la imagen que usa CI, `swift:6.0-jammy`.

Hasta entonces, esas tres comprobaciones sólo corren en CI o en otra máquina.

## Mac con Xcode

Exige un Mac con Xcode 16 o posterior y XcodeGen:

- Generar y abrir el proyecto, y compilar para iPhone o Mac.
- Pruebas de la app y de `STMData`.
- Simulador de iPhone, vistas previas, capturas y firma.

Un cambio de `App/`, `STMUI` o `STMData` hecho en Linux queda **sin compilar** hasta pasar por un Mac o por CI. Dilo en la entrega.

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

No se ejecutaron Gradle, el emulador, las pruebas de Swift, las de Supabase ni SwiftLint. Los comandos de estos documentos salen del README y de CI.
