# Pruebas de iPhone y Mac en el MacBook

Un programa pequeño instalado en el MacBook del dueño mira GitHub cada dos minutos. Si hay un cambio sin probar, lo prueba y publica el resultado con el nombre **MacBook (iOS y macOS)**.

Sólo prueba la rama `main` y los pull requests del dueño hechos desde este mismo repositorio. Nunca ejecuta código de otras personas ni el de los pull requests de Dependabot.

## Qué necesitas

- Un Mac con **Xcode 16 o posterior**, abierto al menos una vez.
- **XcodeGen** y **gh** (el programa de GitHub), con la sesión del dueño iniciada con `gh auth login`. Una clave puesta en una variable de la terminal, como `GH_TOKEN`, no sirve: el programa trabaja sin la terminal.
- **15 GB libres** en el disco. Es una estimación hasta medirlo en el Mac. Con menos, no prueba y lo dice. El Finder puede enseñar más espacio libre, porque cuenta lo que macOS podría borrar.
- **Un simulador de iPhone.** Si no hay ninguno, el instalador lo dice y no sigue. Se descarga con `xcodebuild -downloadPlatform iOS` y ocupa varios gigas.

## Cómo se instala

Abre Claude Code en el Mac y pega esto:

```text
Instala en este Mac las pruebas automáticas de Save the Money y comprueba que funcionan.

1. Descarga https://github.com/juanmigueldrt/save-the-money (rama main) en una carpeta temporal
   nueva. No uses ni cambies ninguna copia del proyecto que ya tenga.
2. Lee docs/pruebas-en-mac.md y los programas de tools/mac/ antes de ejecutar nada.
3. Ejecuta tools/mac/instalar.sh. Puede tardar tres minutos. Si dice que FALTA algo o que NO FUNCIONA, explícamelo en palabras sencillas,
   pídeme permiso para arreglarlo y vuelve a ejecutarlo. Si hay que iniciar sesión en GitHub,
   dime que ejecute yo `gh auth login`; no me pidas ninguna contraseña ni token.
4. No uses sudo, no cambies ajustes de GitHub y no toques la app Save the Money si está instalada.
5. Ejecuta ~/Library/SaveTheMoney-pruebas/probar.sh estado cada pocos minutos hasta que acabe la
   primera prueba. Comprueba en GitHub que el commit tiene el estado «MacBook (iOS y macOS)».
6. Borra la carpeta temporal y dime qué se ha probado, si ha salido bien y, si ha fallado, por qué.
   No arregles el código de la app en esta tarea.
```

El instalador espera a que el programa hable con GitHub por su cuenta, sin la terminal. Sólo entonces dice «Funciona». Si no, dice «NO FUNCIONA», por qué y qué hacer.

macOS puede avisar de que se ha añadido un elemento que se ejecuta en segundo plano. Es este programa y puede salir como «sh» o «bash»; tiene que quedarse activado en Ajustes del Sistema > General > Ítems de inicio y extensiones.

Para actualizar el programa, pega el mismo texto: el instalador cambia la versión anterior por la nueva.

## Cómo saber que funciona

En GitHub, cada pull request tuyo enseña abajo **MacBook (iOS y macOS)**:

- **Amarillo:** se está probando o está esperando. Si al Mac le falta algo, como espacio en el disco, un simulador de iPhone o aceptar la licencia de Xcode, el texto de al lado dice qué. Cuando lo arregles, se prueba solo.
- **Verde:** todo bien.
- **Rojo:** algo ha fallado. Un comentario del pull request dice qué, con las líneas que hacen falta para arreglarlo.

En el Mac, escribe esto en Terminal para ver si está en marcha, cuándo miró GitHub por última vez y qué ha hecho:

```sh
~/Library/SaveTheMoney-pruebas/probar.sh estado
```

Mientras prueba, puede abrirse y cerrarse sola una ventana de Save the Money. Es una copia de prueba, con datos inventados.

## Con el Mac cerrado

No se prueba nada, y los cambios esperan. Al abrirlo e iniciar sesión, prueba lo pendiente en unos dos minutos: de cada rama, sólo lo último. Si lo cierras a mitad, la prueba sigue al abrirlo o se repite.

Mientras prueba, el Mac no se duerme solo. Cada cambio tiene un máximo de hora y media; si lo pasa, sale en rojo.

## Pausar, seguir y repetir

```sh
~/Library/SaveTheMoney-pruebas/probar.sh pausar
~/Library/SaveTheMoney-pruebas/probar.sh seguir
~/Library/SaveTheMoney-pruebas/probar.sh repetir 123    # el número del pull request, o main
```

Al pausar, la prueba que esté en marcha termina y no empieza otra. La pausa se mantiene aunque reinicies.

## Quitarlo

```sh
~/Library/SaveTheMoney-pruebas/desinstalar.sh
```

Borra el programa, su copia del proyecto y su simulador. Queda en `~/Library/Containers` una carpeta pequeña por cada prueba, con un nombre que empieza por `com.example.savethemoney.pruebas`: macOS protege esas carpetas y el programa no las toca. Puedes borrarlas a mano.

Si `main` sigue exigiendo «MacBook (iOS y macOS)», sin el programa nada podrá fusionarse con normalidad: antes hay que quitar esa exigencia.

## Qué toca y qué no

- Trabaja en `~/Library/SaveTheMoney-pruebas`, con su propia copia del proyecto y de lo que compila. Swift y Xcode guardan además sus descargas en sus cachés de siempre. No entra en la carpeta donde programas.
- La app de prueba tiene un identificador propio, distinto en cada prueba. Así no comparte preferencias ni archivos con la app instalada. Arranca en modo demo: no se conecta a Supabase ni usa el Llavero.
- Si un corte de luz estropea su copia del proyecto, la borra y la baja otra vez. Aunque tu carpeta personal sea un repositorio de git, no la toca.
- Usa su propio simulador, «Save the Money (pruebas)». Si no consigue crearlo o encenderlo, el cambio queda en amarillo con el motivo, nunca en verde. Prueba a reiniciar el Mac; si sigue igual, bórralo con `xcrun simctl delete 'Save the Money (pruebas)'` y el programa crea otro.
- Usa la sesión de `gh` que ya existe. No pide, guarda ni enseña claves.
- Antes de publicar un error quita el nombre de usuario, el del Mac, las rutas personales, los correos y las direcciones IP. Los registros completos se quedan en el Mac.

## Para quien programa

- El Mac prueba STMCore, STMData y STMUI, y pasa las pruebas de la app en un iPhone simulado y en el Mac. Los pasos y sus argumentos están en `tools/mac/probar.sh`. El Mac ejecuta la versión instalada, no la del pull request.
- `tools/mac/probar-simulado.sh` prueba la lógica en Linux, con las herramientas de Apple simuladas.
- `tools/mac/empaquetar.sh`, que hace el DMG y el IPA ([guía](instalables-en-mac.md)), usa el mismo turno: nunca compilan los dos a la vez. Las versiones de este programa anteriores a ella no lo respetan; para que lo haga, se instala otra vez.
- Los pull requests de Dependabot no reciben este estado. Si uno interesa, el dueño lo fusiona con su permiso de administrador o lleva el cambio a una rama suya, que sí se prueba.
