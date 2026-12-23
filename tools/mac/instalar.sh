#!/bin/bash
# Instala las pruebas de iPhone y Mac en este Mac, sólo para el usuario actual y sin sudo.
# Se puede repetir para actualizar el programa. Guía: docs/pruebas-en-mac.md
set -eu

origen=$(cd "$(dirname "$0")" && pwd)
base="${HOME:?}/Library/SaveTheMoney-pruebas"
servicio=savethemoney.pruebas
dominio="gui/$(id -u)"
plist="$HOME/Library/LaunchAgents/$servicio.plist"

if [ "$(uname -s)" != Darwin ]; then
  echo "Esto sólo se instala en un Mac."
  exit 1
fi
if ! /bin/bash "$origen/probar.sh" comprobar; then
  echo
  echo "No se ha instalado nada. Arregla lo que pone FALTA y vuelve a ejecutar este instalador."
  exit 1
fi

# Si ya estaba, se para antes de cambiarlo; la prueba que hubiera a medias se repite después.
launchctl bootout "$dominio/$servicio" 2>/dev/null || true
for _ in $(seq 30); do
  launchctl print "$dominio/$servicio" >/dev/null 2>&1 || break
  sleep 1
done

mkdir -p "$base" "$HOME/Library/LaunchAgents"
cp "$origen/probar.sh" "$origen/desinstalar.sh" "$base/"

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

launchctl enable "$dominio/$servicio"
launchctl bootstrap "$dominio" "$plist"
echo
echo "Instalado. En unos minutos empezará a probar lo pendiente. Para ver cómo va:"
echo "  ~/Library/SaveTheMoney-pruebas/probar.sh estado"
