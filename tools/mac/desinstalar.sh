#!/bin/bash
# Quita las pruebas de iPhone y Mac de este Mac. Sólo borra lo que puso el instalador.
set -u

# Todo dentro de una función: el script borra también su propia copia.
quitar() {
  local base="${HOME:?}/Library/SaveTheMoney-pruebas" servicio=savethemoney.pruebas dominio
  dominio="gui/$(id -u)"
  launchctl bootout "$dominio/$servicio" 2>/dev/null
  for _ in $(seq 40); do
    launchctl print "$dominio/$servicio" >/dev/null 2>&1 || break
    sleep 1
  done
  rm -f "$HOME/Library/LaunchAgents/$servicio.plist"
  xcrun simctl delete 'Save the Money (pruebas)' >/dev/null 2>&1
  rm -rf "$base"
  echo "Quitado."
  exit 0
}
quitar
