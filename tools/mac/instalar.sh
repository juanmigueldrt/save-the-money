#!/bin/bash
# Instala las pruebas de iPhone y Mac en este Mac, sólo para el usuario actual y sin sudo.
# Se puede repetir para actualizar el programa. Guía: docs/pruebas-en-mac.md
set -eu

origen=$(cd "$(dirname "$0")" && pwd)
base="${HOME:?}/Library/SaveTheMoney-pruebas"
servicio=savethemoney.pruebas
dominio="gui/$(id -u)"
plist="$HOME/Library/LaunchAgents/$servicio.plist"
espera=${STM_PRUEBAS_ESPERA:-180} # segundos para que la primera ronda diga si funciona

if [ "$(uname -s)" != Darwin ]; then
  echo "Esto sólo se instala en un Mac."
  exit 1
fi

# Dónde están gh y XcodeGen: la terminal lo sabe por su perfil, pero launchd no lo lee.
ruta=''
for programa in gh xcodegen; do
  if donde=$(command -v "$programa"); then ruta="${ruta:+$ruta:}$(dirname "$donde")"; fi
done
if ! STM_PRUEBAS_RUTA="$ruta" /bin/bash "$origen/probar.sh" comprobar; then
  echo
  echo "No se ha instalado nada. Arregla lo que pone FALTA y vuelve a ejecutar este instalador."
  exit 1
fi

# Si ya estaba, se para antes de cambiarlo; la prueba que hubiera a medias se repite después.
launchctl bootout "$dominio/$servicio" 2>/dev/null || true
for _ in $(seq 40); do
  launchctl print "$dominio/$servicio" >/dev/null 2>&1 || break
  sleep 1
done

mkdir -p "$base" "$HOME/Library/LaunchAgents"
cp "$origen/probar.sh" "$origen/desinstalar.sh" "$base/"
echo "$ruta" >"$base/ruta"
rm -f "$base/diagnostico" "$base/diagnostico.nuevo" "$base/ultima-ronda"
touch "$base/recien-instalado"

# Al iniciar sesión y cada dos minutos. launchd nunca abre dos a la vez y, tras dormir, sigue en la siguiente vuelta.
cat >"$plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>Label</key><string>$servicio</string>
  <key>ProgramArguments</key>
  <array>
    <string>/bin/sh</string>
    <string>-c</string>
    <string>exec /bin/bash "\$HOME/Library/SaveTheMoney-pruebas/probar.sh" ronda</string>
  </array>
  <key>RunAtLoad</key><true/>
  <key>StartInterval</key><integer>120</integer>
  <key>LimitLoadToSessionType</key><string>Aqua</string>
  <key>Nice</key><integer>10</integer>
  <key>LowPriorityIO</key><true/>
  <key>ExitTimeOut</key><integer>30</integer>
</dict>
</plist>
PLIST

no_funciona() { # por qué y qué hacer
  echo
  echo "NO FUNCIONA todavía. $1"
  echo
  echo "Después, vuelve a ejecutar este instalador. Si sigue igual, copia esto, que no lleva claves:"
  echo "  launchctl: $(launchctl print "$dominio/$servicio" 2>&1 | grep -E 'state =|last exit code|runs =|Could not' | tr -s '\t\n' ' ')"
  tail -n 5 "$base/programa.log" 2>/dev/null | sed 's/^/  registro: /'
  exit 1
}

launchctl enable "$dominio/$servicio" || true
if ! error=$(launchctl bootstrap "$dominio" "$plist" 2>&1); then
  no_funciona "macOS no ha aceptado el programa: $error
Qué hacer: ejecuta el instalador desde Terminal en el propio Mac, con tu sesión abierta en la pantalla; no por SSH."
fi

echo
echo "Puesto. Ahora se comprueba que funciona solo, sin la terminal. Puede tardar tres minutos."
for _ in $(seq "$espera"); do
  [ ! -e "$base/diagnostico" ] || break
  sleep 1
done

if [ -e "$base/recien-instalado" ]; then
  no_funciona "macOS no ha arrancado el programa.
Qué hacer: abre Ajustes del Sistema > General > Ítems de inicio y extensiones y activa «sh» o «bash» en la lista de lo que puede trabajar en segundo plano."
elif [ ! -e "$base/diagnostico" ]; then
  no_funciona "El programa ha arrancado, pero se ha quedado esperando.
Qué hacer: mira si hay una ventana de macOS pidiendo permiso, quizá detrás de otras, por ejemplo para usar el llavero, y acéptala."
elif ! grep -q '^FUNCIONA' "$base/diagnostico"; then
  if grep -q '^FALTA  entrar en GitHub' "$base/diagnostico"; then
    # La misma comprobación acaba de ir bien en la terminal, así que la sesión existe.
    no_funciona "En la terminal hay sesión de GitHub, pero el programa no puede usarla cuando trabaja solo.
$(grep -A 1 '^FALTA' "$base/diagnostico")
Qué hacer: si hay internet, lo normal es que el llavero no le deje leerla. Cierra la sesión del Mac, vuelve a entrar y acepta la ventana del llavero si sale."
  fi
  no_funciona "Al trabajar solo, el programa dice:
$(grep -v '^BIEN' "$base/diagnostico")"
fi

echo
if [ -e "$base/pausa" ]; then
  echo "Funciona: ha hablado con GitHub. Está en pausa; para seguir: ~/Library/SaveTheMoney-pruebas/probar.sh seguir"
else
  echo "Funciona: ha hablado con GitHub y empieza a probar lo pendiente. Para ver cómo va:"
  echo "  ~/Library/SaveTheMoney-pruebas/probar.sh estado"
fi
