# IPA y DMG sin Apple ID

`.github/workflows/instalables.yml` compila en un Mac de GitHub, sin firma de Apple ni secretos del repositorio:

- **IPA** para iPhone, sin firmar, para instalarlo con sideload (AltStore, SideStore, Sideloadly o parecido), que lo firma con tu Apple ID.
- **DMG** para Mac, universal (Apple Silicon e Intel), firmado ad hoc.

Se lanza a mano desde Actions > Instalables > Run workflow. Hasta que el flujo esté en `main`, se lanza con cada push a la rama `instalables-sin-firma`. Los archivos, sus SHA-256 y las capturas quedan como artefacto de la ejecución.

## Qué lleva

- La URL y la clave publicable del proyecto de Supabase en la nube. Las dos son públicas: van dentro de la app y los datos los protege RLS. Nunca la clave secreta.
- Identificador fijo `com.savethemoney.app`, para que cada versión se instale encima de la anterior.
- Versión 0.9.0, la misma que Android, pasada por la orden de `xcodebuild` sin cambiar `project.yml`. El número de compilación es el de la ejecución.

## Qué comprueba

`tools/instalables/comprobar-app.sh`, antes de empaquetar:

- identificador, versión y número;
- que el Info.plist lleva la URL y la clave de la nube, y no una local;
- iconos (`Assets.car` y, en iPhone, los `AppIcon*.png`);
- iPhone: arm64, iOS 17 como mínimo, sin perfil de aprovisionamiento y sin firma;
- Mac: arm64 y x86_64, macOS 14 como mínimo, firma ad hoc que pasa `codesign --verify --deep --strict` y los entitlements del sandbox y de la red.

Después abre la app de verdad. `abrir-en-mac.sh` la saca del DMG, la abre en el Mac de GitHub, comprueba que sigue viva a los 20 segundos y que no hay informe de cierre, y saca una captura. `abrir-en-simulador.sh` compila la misma versión para el simulador de iPhone, la instala, la abre y saca una captura de la pantalla de entrar. No entra ni crea cuentas: es la base de datos real.

## Instalar el IPA con sideload

1. Instala AltStore (o SideStore) en el iPhone, o Sideloadly en el ordenador, y entra con tu Apple ID. Vale el gratuito.
2. Abre el IPA con la herramienta: en AltStore, Mis apps > +; en Sideloadly, arrastra el IPA con el iPhone conectado.
3. La primera vez, en el iPhone: Ajustes > General > VPN y gestión de dispositivos > tu Apple ID > Confiar. En iOS 16 o posterior, activa además Ajustes > Privacidad y seguridad > Modo de desarrollador.

Con un Apple ID gratuito, la firma dura **7 días**: después la app no abre hasta que la vuelvas a firmar. AltStore y SideStore la renuevan solos si los abres a tiempo; con Sideloadly, vuelve a instalar el mismo IPA. Al renovar con el mismo Apple ID, los datos se quedan. La cuenta gratuita admite 3 apps instaladas así a la vez (AltStore cuenta como una).

**Si la herramienta cambia el identificador** (AltStore, por ejemplo, le añade el de tu equipo):

- **Llavero:** la sesión guardada va con el identificador y el equipo con que se firma. Mientras firmes siempre con el mismo Apple ID y la misma herramienta, se conserva. Si cambias de Apple ID o de herramienta, la app no la encuentra y hay que volver a entrar. Los datos están en la nube y no se pierden.
- **Face ID:** funciona igual. Sólo necesita el texto de permiso del Info.plist, que va incluido.
- **Enlaces `savethemoney://`:** funcionan igual. Van en el Info.plist y no dependen del identificador.
- La app de iPhone no usa grupos de apps, notificaciones push, iCloud ni enlaces asociados, así que no hace falta incrustar permisos con `ldid` ni con nada parecido.

## Abrir el DMG bajado de internet

La app no está notarizada: sin Developer ID no se puede. Al abrirla la primera vez:

- **macOS 15 o posterior:** dice que no se puede abrir porque Apple no puede comprobar que no tenga software malicioso. Pulsa «Aceptar», ve a Ajustes del Sistema > Privacidad y seguridad y, en Seguridad, pulsa «Abrir igualmente». Confirma con tu contraseña y vuelve a abrirla.
- **macOS 14:** dice que es de un desarrollador no identificado. En Aplicaciones, haz clic con la tecla Control sobre la app y elige «Abrir»; en el aviso, «Abrir».

Sólo hace falta la primera vez. Antes, arrastra la app a Aplicaciones desde el DMG.

## Sin comprobar

Se compila en `macos-26` (Apple Silicon) con el Xcode más nuevo que haya; en la primera ejecución en verde fue Xcode 26.6. Los Mac arm64 de GitHub van a veces sin sitio: si el trabajo sale cancelado con «not acquired by Runner», basta con relanzarlo.

No se ha comprobado en un iPhone ni con AltStore o Sideloadly de verdad:

- que la herramienta firme e instale el IPA sin pedir nada más;
- qué identificador le pone y si, al renovar, conserva la sesión del Llavero;
- Face ID y los enlaces `savethemoney://` en la app firmada así;
- el aviso de macOS al abrir el DMG bajado de internet: en el Mac de GitHub la app se abre sin descargarla, así que no lleva cuarentena.
