# Primeros pasos

1. Lee [AGENTS.md](../AGENTS.md) y [SECURITY.md](../SECURITY.md).
2. Mira en [setup.md](setup.md) qué puedes hacer en tu máquina.
3. Activa la búsqueda de secretos en tu clon: `pre-commit install`.

## iPhone y Mac

Los pasos están en [Empezar en el Mac](../README.md#empezar-en-el-mac). `Config/Secrets.xcconfig` se crea desde `Config/Secrets.example.xcconfig` y git lo ignora. Con la clave de ejemplo, la compilación de depuración arranca en modo demo.

## Android

```sh
export JAVA_HOME=<ruta-del-JDK-17>
export ANDROID_HOME=<ruta-del-SDK-de-Android>
cd android
./gradlew testDebugUnitTest lintDebug ktlintCheck
```

No hace falta ninguna clave: sin `android/local.properties`, la app de depuración arranca en modo demo. Valores que admite ese archivo, que git ignora:

| Nombre | Para |
| --- | --- |
| `supabase.url`, `supabase.anonKey` | Conectar con Supabase |
| `logodev.token` | Logos de comercios (clave publicable, opcional) |
| `release.storeFile`, `release.storePassword`, `release.keyAlias`, `release.keyPassword` | Firmar la release |

Desde el emulador, el Supabase local está en `http://10.0.2.2:54321`, la única dirección sin cifrar que admite la compilación de depuración.

## Base de datos local

Con Docker en marcha:

```sh
supabase start      # muestra la URL y la clave anon locales
supabase test db    # pruebas pgTAP
python3 supabase/tests/api/filtros_postgrest.py
python3 supabase/tests/api/escrituras_idempotentes.py
```

No hay datos de ejemplo: `supabase start` crea la base vacía con las migraciones. Producción nunca se usa para probar, y los scripts sólo se ejecutan contra el Supabase local.

## Por dónde seguir

- [PRODUCT.md](../PRODUCT.md): qué hace la app y qué falta por decidir.
- [architecture.md](architecture.md): cómo encajan las piezas.
- [design.md](design.md): interfaz.
- [quality.md](quality.md): qué comprobar antes de entregar.
