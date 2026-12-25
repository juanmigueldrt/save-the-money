#!/bin/bash
# Comprueba una app compilada por .github/workflows/instalables.yml antes de empaquetarla.
# Uso: comprobar-app.sh ios|mac <ruta a SaveTheMoney.app>
# Lee del entorno SUPABASE_HOST, SUPABASE_PUBLICABLE, IDENTIFICADOR, VERSION y NUMERO.
set -u
plataforma=$1 app=$2
mal=0
bien() { echo "bien  $*"; }
falla() { echo "::error::$*"; mal=1; }
igual() { # qué esperado real
  if [ "$2" = "$3" ]; then bien "$1: $3"; else falla "$1: se esperaba «$2» y es «$3»"; fi
}

case $plataforma in
  ios) plist="$app/Info.plist" binario="$app/SaveTheMoney" recursos=$app ;;
  mac) plist="$app/Contents/Info.plist" binario="$app/Contents/MacOS/SaveTheMoney" recursos="$app/Contents/Resources" ;;
  *) echo "Uso: $0 ios|mac <app>"; exit 2 ;;
esac
[ -f "$plist" ] && [ -f "$binario" ] || { echo "::error::No encuentro la app en $app"; exit 1; }
valor() { /usr/libexec/PlistBuddy -c "Print :$1" "$plist" 2>/dev/null; }

igual Identificador "$IDENTIFICADOR" "$(valor CFBundleIdentifier)"
igual Versión "$VERSION" "$(valor CFBundleShortVersionString)"
igual Número "$NUMERO" "$(valor CFBundleVersion)"
# La app de Release no arranca sin una URL https y una clave: que lleve las de la nube.
url=$(valor SupabaseURL)
igual 'URL de Supabase' "https://$SUPABASE_HOST" "$url"
case $url in
  *127.0.0.1* | *localhost* | *0.0.0.0* | http://*) falla "La URL de Supabase apunta a local: $url" ;;
esac
if [ "$(valor SupabaseAnonKey)" = "$SUPABASE_PUBLICABLE" ]; then bien 'Clave publicable'; else falla 'La clave de Supabase no es la publicable esperada'; fi
case $(valor SupabaseAnonKey) in sb_secret_* | '') falla 'La clave de Supabase está vacía o es la secreta' ;; esac

arquitecturas=$(lipo -archs "$binario")
[ "$(valor CFBundleIconName)" = AppIcon ] || [ "$(valor CFBundleIcons:CFBundlePrimaryIcon:CFBundleIconName)" = AppIcon ] ||
  falla 'Info.plist no dice el icono AppIcon'
[ -f "$recursos/Assets.car" ] && bien 'Iconos: Assets.car' || falla 'Falta Assets.car, con los iconos'

if [ "$plataforma" = ios ]; then
  case " $arquitecturas " in *' arm64 '*) bien "Arquitecturas: $arquitecturas" ;; *) falla "Sin arm64: $arquitecturas" ;; esac
  igual 'iOS mínimo' 17.0 "$(valor MinimumOSVersion)"
  ls "$app"/AppIcon*.png >/dev/null 2>&1 && bien "Iconos de la pantalla de inicio: $(cd "$app" && ls AppIcon*.png | tr '\n' ' ')" ||
    falla 'Faltan los AppIcon*.png de la pantalla de inicio'
  [ ! -e "$app/embedded.mobileprovision" ] && bien 'Sin perfil de aprovisionamiento' || falla 'Lleva embedded.mobileprovision'
  [ ! -e "$app/_CodeSignature" ] && bien 'Sin _CodeSignature' || falla 'Lleva _CodeSignature'
  if codesign -dv "$app" >/dev/null 2>&1; then falla 'La app está firmada'; else bien 'Sin firma'; fi
else
  case " $arquitecturas " in *' arm64 '*) tiene_arm=sí ;; *) tiene_arm=no ;; esac
  case " $arquitecturas " in *' x86_64 '*) tiene_intel=sí ;; *) tiene_intel=no ;; esac
  if [ "$tiene_arm$tiene_intel" = sísí ]; then bien "Universal: $arquitecturas"; else falla "No es universal: $arquitecturas"; fi
  igual 'macOS mínimo' 14.0 "$(valor LSMinimumSystemVersion)"
  if codesign --verify --deep --strict --verbose=2 "$app"; then bien 'codesign --verify --deep --strict'; else falla 'La firma no se verifica'; fi
  firma=$(codesign -dvv "$app" 2>&1)
  case $firma in *'Signature=adhoc'*) bien 'Firma ad hoc' ;; *) falla 'No está firmada ad hoc' ;; esac
  permisos=$(codesign -d --entitlements - --xml "$app" 2>/dev/null)
  for permiso in com.apple.security.app-sandbox com.apple.security.network.client; do
    case $permisos in *"$permiso"*) bien "Entitlement $permiso" ;; *) falla "Falta el entitlement $permiso" ;; esac
  done
fi
exit "$mal"
