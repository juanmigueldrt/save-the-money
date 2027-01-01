# Save the Money

Presupuesto personal para quienes comparten hogar. Apps nativas: SwiftUI (iPhone y Mac) y Kotlin con Compose (Android), con Supabase de backend. Alcance: [PRODUCT.md](PRODUCT.md). Estructura: [docs/architecture.md](docs/architecture.md).

## Reglas que no se saltan

1. **El repositorio es público.** Nunca se suben secretos, datos reales (importes, nombres, CSV, volcados, capturas de cuentas reales) ni rutas personales, IP o datos de las máquinas. Todo dato de prueba es inventado. Lista completa: [SECURITY.md](SECURITY.md). Un secreto subido se revoca y se cambia; borrarlo del historial no basta.
2. **Una migración ya aplicada no se edita, renombra ni borra.** Producción no la vuelve a ejecutar. Los fallos se arreglan con una migración nueva. Ante la duda, trata como aplicada toda migración que ya esté en `main`.
3. **Producción sólo se migra con `.github/workflows/deploy-db.yml`** y la aprobación del dueño en el entorno `produccion`. Ningún agente aprueba ese paso ni ejecuta `supabase link`, `supabase db push --remote`, SQL o herramientas MCP contra el proyecto real. Fusionar en `main` un cambio de `supabase/migrations/` lanza ese flujo.
4. **Mismo comportamiento en iOS y Android.** Una regla que deba dar lo mismo en las dos se prueba con un caso en `testdata/vectors/`, leído por las dos plataformas, no con dos pruebas separadas. Si cambias la regla en una, cambia la otra en la misma tarea o di claramente que queda pendiente.
5. **La clave `service_role` nunca entra en una app ni en el repositorio.** Las apps usan la clave anon; los datos los protege RLS.

## Comandos

Requisitos y qué máquina sirve para cada uno: [docs/setup.md](docs/setup.md). Qué prueba cada comprobación: [docs/quality.md](docs/quality.md).

| Para | Comando |
| --- | --- |
| Secretos en el historial | `gitleaks git . --config .gitleaks.toml --redact` |
| Secretos en los archivos | `gitleaks dir . --config .gitleaks.toml --redact` |
| Android: pruebas y Lint | `cd android && ./gradlew testDebugUnitTest lintDebug` |
| Android: estilo | `cd android && ./gradlew ktlintCheck` |
| Lógica de Swift | `swift test --package-path Packages/STMCore` |
| Lógica de Swift en el servidor Linux | `tools/test-stmcore-linux.sh` (admite opciones de `swift test`, como `--filter MoneyTests`) |
| Datos de Swift (Mac) | `swift test --package-path Packages/STMData` |
| Colores de Swift (Mac) | `swift test --package-path Packages/STMUI` |
| Base de datos (Docker) | `supabase start` y `supabase test db` |
| Función de la IA (Deno) | `cd supabase/functions/ia-importar && deno test --allow-read=../../../testdata --allow-env pruebas/` |
| App de iPhone y Mac (Mac) | `xcodegen generate` y los `xcodebuild` del [README](README.md) |

No hay un comando único que lo ejecute todo. En cada PR, `ci.yml` hace en GitHub lo que no necesita un Mac; las pruebas de iPhone y Mac las hace el MacBook del dueño ([docs/pruebas-en-mac.md](docs/pruebas-en-mac.md)).

**Un cambio no está terminado hasta que «MacBook (iOS y macOS)» está en verde** en su último commit. Si el MacBook está cerrado, di que queda pendiente. Si falla, lo que hay que arreglar está en un comentario del PR.

## Al cambiar código

- Lee el código y la decisión que toque antes de editar ([docs/decisiones/](docs/decisiones/)). Haz el cambio más pequeño que resuelva la petición y respeta los cambios locales ajenos.
- **Tabla nueva:** RLS activado, sin permisos para `anon` y prueba pgTAP en `supabase/tests/database/` que compruebe que otro hogar no la lee ni la escribe.
- **Función `security definer`:** `set search_path = ''`. Si la puede llamar un usuario, comprueba `auth.uid()`; si es interna, quítale los permisos.
- **Migración que cambia filas existentes:** añade su comprobación previa y posterior a [copias-y-vuelta-atras.md](docs/operaciones/copias-y-vuelta-atras.md) en el mismo PR.
- **Altas y cambios desde formularios:** siguen [escrituras-idempotentes.md](docs/decisiones/escrituras-idempotentes.md). `updated_at` se guarda y se devuelve como texto, sin convertirlo a fecha.
- **Importes:** enteros en unidades menores, nunca coma flotante. No se suman monedas distintas ([varias-monedas.md](docs/decisiones/varias-monedas.md)).
- **Registro de errores:** sólo por `ErrorLog` (iOS y macOS) o `RegistroDeErrores.kt` (Android). Nunca el mensaje del error, el cuerpo de la respuesta ni ids.
- **Archivos generados:** no se editan `android/.../ui/theme/Palette.kt`, `Parejas.kt`, `LogotipoTrazos.kt` ni `ui/icons/Iconos.kt` (salen de `android/tools/build_tokens.py`), `App/Info.plist` ni el `.xcodeproj` (salen de `project.yml` con XcodeGen).
- Las líneas base de SwiftLint, Lint y ktlint no se amplían para tapar avisos nuevos.
- Textos de la interfaz, comentarios, documentos y commits en español.

## Forma de trabajar

- No presentes como hecho lo que no has ejecutado. Si falta Docker, un Mac u otra cosa, dilo y deja la comprobación como pendiente.
- Publicar, gastar dinero, escribir a terceros y borrar datos necesitan autorización expresa. No hagas push ni abras PR si no te lo han pedido. El PR sigue la [plantilla](.github/pull_request_template.md), con su comprobación de privacidad.
- En máquinas compartidas, un solo emulador de Android a la vez, y se apaga al acabar.
- Un escritor por archivo si trabajan varios agentes. Pide revisión independiente para RLS, privacidad, migraciones y dinero.
- Las decisiones marcadas «Necesita al dueño» no las toma un agente.
- Actualiza el documento responsable junto con el código. Enlaza, no copies.

## Complementos

`.claude/settings.json` activa Superpowers, Ponytail y Caveman sólo en este proyecto. Son ayudas de Claude Code: no cambian estas reglas, y el código, los documentos y los commits se escriben en lenguaje normal.
