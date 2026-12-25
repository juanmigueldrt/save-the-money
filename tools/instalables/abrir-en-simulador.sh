#!/bin/bash
# Compila la app para el simulador de iPhone con la misma configuración que el IPA, la instala, la abre
# y saca una captura de la pantalla de entrar. No entra ni crea ninguna cuenta.
# Uso: abrir-en-simulador.sh <captura.png>
set -u -o pipefail
captura=$1
sim=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
d = json.load(sys.stdin)["devices"]
ios = sorted((k for k in d if "iOS" in k), key=lambda k: [int(x) for x in k.rsplit("iOS-", 1)[1].split("-")])
for k in reversed(ios):
    for x in d[k]:
        if x["name"].startswith("iPhone"):
            print(x["udid"]); sys.exit()')
[ -n "$sim" ] || { echo "::error::No hay ningún simulador de iPhone"; exit 1; }
xcrun simctl boot "$sim" 2>/dev/null
xcrun simctl bootstatus "$sim" -b >/dev/null || exit 1

xcodebuild build -project SaveTheMoney.xcodeproj -scheme SaveTheMoney -configuration Release \
  -sdk iphonesimulator -destination "id=$sim" -derivedDataPath build/sim CODE_SIGNING_ALLOWED=NO \
  MARKETING_VERSION="$VERSION" CURRENT_PROJECT_VERSION="$NUMERO" | tail -n 20 || exit 1
app=build/sim/Build/Products/Release-iphonesimulator/SaveTheMoney.app
[ "$(/usr/libexec/PlistBuddy -c 'Print :SupabaseURL' "$app/Info.plist")" = "https://$SUPABASE_HOST" ] ||
  { echo "::error::La app del simulador no lleva la URL de la nube"; exit 1; }

marca=$(mktemp)
xcrun simctl install "$sim" "$app" || exit 1
xcrun simctl launch "$sim" "$IDENTIFICADOR" || exit 1
sleep 15
vivo=no
xcrun simctl spawn "$sim" launchctl list 2>/dev/null | grep -q "UIKitApplication:$IDENTIFICADOR" && vivo=sí
xcrun simctl io "$sim" screenshot "$captura"
informes=$(find "$HOME/Library/Logs/DiagnosticReports" -newer "$marca" -iname '*SaveTheMoney*' 2>/dev/null)
xcrun simctl shutdown "$sim"
if [ "$vivo" != sí ] || [ -n "$informes" ]; then
  echo "::error::La app de iPhone no sigue abierta en el simulador o ha dejado un informe de cierre."
  for i in $informes; do echo "--- $i"; head -n 60 "$i"; done
  exit 1
fi
echo "La app de iPhone sigue abierta en el simulador a los 15 segundos."
