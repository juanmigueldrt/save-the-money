#!/bin/bash
# Abre en este Mac la app que va dentro del DMG y comprueba que sigue viva a los 20 segundos, sin informe de cierre.
# Uso: abrir-en-mac.sh <dmg> <captura.png>
set -u
dmg=$1 captura=$2
montaje=$(mktemp -d) prueba=$(mktemp -d)
hdiutil attach "$dmg" -nobrowse -readonly -mountpoint "$montaje" >/dev/null || exit 1
ls -la "$montaje"
enlace=$(readlink "$montaje/Aplicaciones")
ditto "$montaje/SaveTheMoney.app" "$prueba/SaveTheMoney.app"
hdiutil detach "$montaje" >/dev/null
[ "$enlace" = /Applications ] || { echo "::error::El DMG no lleva el enlace a Aplicaciones ($enlace)"; exit 1; }

marca=$(mktemp)
ejecutable="$prueba/SaveTheMoney.app/Contents/MacOS/SaveTheMoney"
open -n "$prueba/SaveTheMoney.app"
sleep 20
vivo=no
pgrep -f "$ejecutable" >/dev/null && vivo=sí
screencapture -x "$captura" 2>/dev/null || echo "No se ha podido hacer la captura de pantalla del Mac."
informes=$(find "$HOME/Library/Logs/DiagnosticReports" /Library/Logs/DiagnosticReports -newer "$marca" \
  -iname '*SaveTheMoney*' 2>/dev/null)
pkill -f "$ejecutable" 2>/dev/null

if [ "$vivo" != sí ] || [ -n "$informes" ]; then
  echo "::error::La app de Mac no sigue abierta a los 20 segundos o ha dejado un informe de cierre."
  for i in $informes; do echo "--- $i"; head -n 60 "$i"; done
  log show --last 2m --style compact --predicate 'process == "SaveTheMoney"' 2>/dev/null | tail -n 40
  exit 1
fi
echo "La app de Mac sigue abierta a los 20 segundos y no hay informe de cierre."
