# La app en tu Mac y en tu iPhone

`tools/mac/empaquetar.sh` hace en el MacBook del dueño, con una sola orden, lo que se instala: un **DMG** para el Mac y un **IPA** para el iPhone. Siempre a partir de `main`.

## Qué necesitas

- Xcode 16 o posterior, abierto al menos una vez, y XcodeGen (`brew install xcodegen`).
- Tu Apple ID puesto en Xcode, en Ajustes > Cuentas. Vale la cuenta gratuita.
- 10 GB libres. Es una estimación hasta medirlo en el Mac.
- La URL y la clave **publicable** de tu proyecto de Supabase en la nube. El programa las lee del `Config/Secrets.xcconfig` de tu copia del proyecto. Si no tienes copia, o la tuya apunta al Supabase local de desarrollo, está vacía o sólo tiene el ejemplo, dice que esa no sirve para instalar. Entonces usa lo que contestaste la otra vez o te las pregunta, y las guarda en su carpeta, sin tocar tu archivo. De tu archivo usa igualmente el identificador, el equipo y la clave de logo.dev. Nunca la clave secreta (`service_role`): con ella para.
- Para el iPhone, el cable.

## La orden

Abre Terminal en el Mac, conecta el iPhone por cable, desbloquéalo y pega esto:

```sh
c=0bc4794a437c68d623fc1d60d2bc5f7bba999915; s=7d7d820d2a0ec5b5ea527a0156ee7ae495e04da545c201de1055de98120fffdd; d=$(mktemp -d) &&
curl -fsSL "https://raw.githubusercontent.com/juanmigueldrt/save-the-money/$c/tools/mac/empaquetar.sh" -o "$d/empaquetar.sh" &&
echo "$s  $d/empaquetar.sh" | shasum -a 256 -c - && /bin/bash "$d/empaquetar.sh"
```

Baja el programa de un commit fijo y comprueba que es exactamente ese antes de ejecutarlo. Si `shasum` dice `FAILED`, no se ejecuta nada. Para que lea tu `Secrets.xcconfig` sin preguntarte dónde está, añade al final la carpeta de tu copia, por ejemplo `/bin/bash "$d/empaquetar.sh" ~/ruta/de/tu/copia`.

Tarda lo que dos compilaciones de Release. Si el Mac está pasando las pruebas de un cambio ([pruebas-en-mac.md](pruebas-en-mac.md)), espera a que acaben, para no compilar dos cosas a la vez.

Al acabar abre `Descargas/Save the Money`, con `Save the Money <versión> (<número>).dmg` y, si se ha podido, el `.ipa`. La última línea dice qué ha salido, qué no y por qué. Las versiones anteriores no se borran.

## Con la cuenta gratuita de Apple

Es la que tiene el dueño. Según [Apple](https://developer.apple.com/support/compare-memberships), una app firmada con ella dura **7 días**, cada iPhone admite 3 apps de este tipo y la cuenta da de alta hasta 3 dispositivos.

- **iPhone.** Primero intenta exportar un IPA para desarrollo. Con la cuenta gratuita, Xcode no suele dejar hacerlo: si no puede, lo dice. Con el iPhone conectado, además, **la instala directamente** por el cable. Así sale siempre, haya IPA o no.
- **Renovar.** Cuando pasen los 7 días la app ya no abre. Vuelve a pegar la orden con el iPhone conectado: se instala encima, con el mismo identificador, y los datos se quedan en el iPhone y en la nube.
- **La primera vez, en el iPhone:**
  1. Al conectarlo, desbloquéalo y pulsa «Confiar» en este ordenador.
  2. Activa Ajustes > Privacidad y seguridad > Modo de desarrollador. La opción sale después de conectarlo a un Mac con Xcode, y pide reiniciar.
  3. Si al abrir la app dice «Desarrollador no fiable», ve a Ajustes > General > VPN y gestión de dispositivos, toca tu Apple ID y pulsa «Confiar».
- **Qué se pierde.** Nada. La app no usa grupos de apps, notificaciones push, enlaces asociados ni iCloud, que esta cuenta no permite. Los recordatorios son notificaciones locales, Face ID, la cámara, el Llavero y los enlaces `savethemoney://` funcionan igual.
- **Mac.** Sin Developer ID, que sólo da la cuenta de pago, no hay notarización. El DMG sale igual, firmado con tu cuenta de desarrollo. En este Mac lo normal es que abra sin aviso, porque el DMG no viene de internet. Si macOS dice que no puede verificar la app, en macOS 15 o posterior pulsa «Aceptar» y ve a Ajustes del Sistema > Privacidad y seguridad. Ahí, en Seguridad, pulsa «Abrir igualmente» y confirma con tu contraseña. En macOS 14, haz clic con Control sobre la app y elige «Abrir». Sólo hace falta la primera vez. El programa dice cuál de las dos según tu versión.

## Con otras cuentas

El programa lee de las preferencias de Xcode qué cuenta tienes. Si no la encuentra ahí, usa el `DEVELOPMENT_TEAM` de tu `Secrets.xcconfig` y, si no, el equipo de tu certificado «Apple Development» del llavero.

- **No se sabe de qué tipo es.** Prueba a exportar el IPA de las dos formas y, con el iPhone conectado, lo instala por cable. No dice ni 7 días ni un año: dice la fecha en que caduca la firma, que lee del perfil que va dentro de la app. Con la cuenta gratuita y la de pago también dice esa fecha.

- **De pago.** El IPA sale para los dispositivos dados de alta en tu equipo, con un año de validez. El DMG sale firmado con Developer ID. Se notariza si has guardado una vez tu acceso con `xcrun notarytool store-credentials SaveTheMoney`; si no, el programa te dice cómo.
- **No encuentra ninguna cuenta.** El DMG sale firmado sin identidad de Apple. Puede que la app no recuerde la sesión. El IPA no puede salir. El programa dice los pasos: comprobar que tu Apple ID está en Xcode, conectar el iPhone y repetir.

## Qué toca y qué no

- Trabaja en `~/Library/SaveTheMoney-instalables`, con su propia copia de `main`. Si un corte la estropea, la vuelve a bajar. Sólo borra dentro de esa carpeta, y en Descargas sólo sus propios archivos a medias.
- De tu copia del proyecto sólo lee `Config/Secrets.xcconfig`. No la cambia. Si tu carpeta personal es un repositorio de git, tampoco la toca.
- No enseña la clave. Si lo que contestas es una URL local o vacía, para y lo dice: la app no sale en modo demostración sin avisar.
- **Identificador.** Si tu `Secrets.xcconfig` tiene un `STM_BUNDLE_ID` tuyo, usa ese. Si no, crea uno la primera vez y lo guarda. Así cada versión se instala encima de la anterior.
- **Número.** Cada vez sube en uno (`CURRENT_PROJECT_VERSION`). La versión (`MARKETING_VERSION`) es la de `project.yml`.
- Si lo cortas, para lo que esté compilando y no deja nada a medias. La vez siguiente empieza de cero.

## Para quien programa

`tools/mac/empaquetar-simulado.sh` prueba el programa en Linux, con las herramientas de Apple simuladas. Cubre las cuentas gratuita, de pago, de tipo desconocido y no encontrada, un corte a mitad de cada paso, falta de espacio, la configuración de la nube, el turno compartido con `probar.sh` y una carpeta personal que es un repositorio. Con `BASH_PRUEBA=<ruta>` usa otro bash, por ejemplo el 3.2.

No está comprobado en un Mac de verdad:

- si la cuenta gratuita puede exportar el IPA de desarrollo;
- dónde guarda Xcode 16 las cuentas y cómo marca la gratuita, que el programa lee de sus preferencias;
- la lectura del equipo del certificado y de la caducidad del perfil con `security` y `openssl` de macOS;
- la salida de `xcrun devicectl` y la instalación por cable;
- la notarización;
- si el IPA se puede arrastrar al iPhone en el Finder.
