#!/bin/sh
# Captura pantallas de la app en un simulador de iPhone: scripts/capturar-iphone.sh <carpeta> <claro|oscuro> <sección> [sección…]
# Las secciones son los casos de AppSection (summary, movements, budget…). Datos inventados y sin red (ScreenshotMode).
# Otro simulador: SIMULADOR="iPhone 17e". Otro tamaño de letra: LETRA=accessibility-extra-large.
# Otro estado del panel: OPCIONES="-STMPanelEstado varias -STMPanelTarjetas cards:2x2" (ver ScreenshotMode).
# Otra pareja de colores: OPCIONES="-STMColorPair chicle".
# -lastTheme system: la app recuerda el último tema, y el que dejen las pruebas saldría en la carga.
# Usa la última compilación de build/dd-sim, la carpeta de las pruebas en simulador del README.
set -eu
[ $# -ge 3 ] || { sed -n '2,3p' "$0" >&2; exit 2; }
salida=$1; modo=$2; shift 2
sim=${SIMULADOR:-iPhone 18 Pro}
app=$(dirname "$0")/../build/dd-sim/Build/Products/Debug-iphonesimulator/SaveTheMoney.app
[ -d "$app" ] || { echo "Falta $app: compila antes con -derivedDataPath build/dd-sim" >&2; exit 1; }
id=$(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' "$app/Info.plist")

mkdir -p "$salida"
xcrun simctl bootstatus "$sim" -b >/dev/null
xcrun simctl ui "$sim" appearance "$([ "$modo" = oscuro ] && echo dark || echo light)"
xcrun simctl ui "$sim" content_size "${LETRA:-large}"
xcrun simctl status_bar "$sim" override --time 9:41 --batteryState charged --batteryLevel 100
xcrun simctl install "$sim" "$app"
for seccion in "$@"; do
    xcrun simctl launch --terminate-running-process "$sim" "$id" -STMScreenshotSection "$seccion" -lastTheme system ${OPCIONES:-} >/dev/null
    sleep 5
    xcrun simctl io "$sim" screenshot "$salida/$seccion-$modo.png" 2>/dev/null
done
xcrun simctl terminate "$sim" "$id"
