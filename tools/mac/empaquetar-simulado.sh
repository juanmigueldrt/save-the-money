#!/usr/bin/env bash
# Prueba empaquetar.sh sin un Mac: xcodebuild y el resto de Apple son simulados; git es de verdad.
# Uso: tools/mac/empaquetar-simulado.sh [grupo]
# Sin grupo, los ejecuta todos a la vez. Con BASH_PRUEBA=<ruta> se usa otro bash, p. ej. el 3.2.
set -u
grupos='gratis gratis-exporta gratis-sin-iphone pago pago-sin-notario sin-cuenta tipos sin-preferencias preguntas nube espacio
  cortes cortes-pago corte-en-seco candado casa bajar iphone-bloqueado descargas numero'

if [ $# = 0 ]; then
  salidas=$(mktemp -d)
  trap 'rm -rf "$salidas"' EXIT
  mal=0 pids=''
  for g in $grupos; do
    "$0" "$g" >"$salidas/$g" 2>&1 &
    pids="$pids $!"
  done
  for p in $pids; do wait "$p" || mal=1; done
  for g in $grupos; do echo "== $g"; cat "$salidas/$g"; done
  exit "$mal"
fi

aqui=$(cd "$(dirname "$0")" && pwd)
bash_prueba=${BASH_PRUEBA:-/bin/bash}
git_de_verdad=$(command -v git)
tmp=$(mktemp -d)
trap 'pkill -f "$tmp/" 2>/dev/null; rm -rf "$tmp"' EXIT
export S="$tmp/simulado" HOME="$tmp/Users/usuaria-inventada" GIT_DE_VERDAD="$git_de_verdad"
trabajo="$HOME/Library/SaveTheMoney-instalables"
salida="$HOME/Downloads/Save the Money"
pruebas="$HOME/Library/SaveTheMoney-pruebas"
mkdir -p "$S/bin" "$HOME/Downloads"
export STM_EMPAQUETAR_PATH="$S/bin:/usr/bin:/bin" STM_EMPAQUETAR_LATIDO=1 STM_EMPAQUETAR_XCODE="$tmp/Xcode.app"
fallos=0

# Claves inventadas, hechas aquí para que no haya ninguna escrita en el repositorio.
b64() { printf '%s' "$1" | base64 | tr -d '=\n' | tr '+/' '-_'; }
jwt() { echo "$(b64 '{"alg":"HS256","typ":"JWT"}').$(b64 "{\"iss\":\"supabase\",\"role\":\"$1\"}").firmainventada"; }
CLAVE_ANON=$(jwt anon)
CLAVE_SERVICIO=$(jwt service_role)
CLAVE_PUBLICABLE="sb_""publishable_inventada0123456789"
CLAVE_SECRETA="sb_""secret_inventada0123456789"
URL_NUBE='https://inventado.supabase.co'

# --- Programas simulados ---
# Con «$S/lento-<paso>», el paso avisa en «$S/empezado» y se queda esperando, para cortarlo a mitad.
cat >"$S/bin/lento" <<'LENTO'
#!/bin/sh
[ -e "$S/lento-$1" ] || exit 0
echo $$ >"$S/pid-lento"
touch "$S/empezado"
exec sleep 60
LENTO
cat >"$S/bin/git" <<'GIT'
#!/bin/sh
case " $* " in *' fetch '*) lento bajar ;; esac
exec "$GIT_DE_VERDAD" "$@"
GIT
cat >"$S/bin/xcodebuild" <<'XCODE'
#!/usr/bin/env bash
case $1 in
  -version) echo "Xcode 16.4"; exit 0 ;;
  -license | -checkFirstLaunchStatus) exit 0 ;;
esac
echo "xcodebuild $*" >>"$S/ejecutado"
# La cuenta de verdad; «$S/cuenta» también dice cómo la guarda Xcode en sus preferencias.
case $(cat "$S/cuenta") in
  gratis*) cuenta=gratis ;;
  pago* | empresa) cuenta=pago ;;
  desconocida) cuenta=$(cat "$S/real" 2>/dev/null || echo gratis) ;;
  *) cuenta=ninguna ;;
esac
perfil() { # caducidad → perfil simulado, sin firmar
  printf '<plist><dict>\n\t<key>ExpirationDate</key>\n\t<date>%sT10:00:00Z</date>\n</dict></plist>\n' "$1"
}
argumento() { local a; for a in "$@"; do [ "$siguiente" = 1 ] && { echo "$a"; return; }; [ "$a" = "$buscado" ] && siguiente=1; done; }
buscado=-archivePath siguiente=0; archivo=$(argumento "$@")
if [ "$1" = archive ]; then
  buscado=-destination siguiente=0; destino=$(argumento "$@")
  case $destino in *macOS*) que=mac ;; *) que=iphone ;; esac
  if [ "$que" = iphone ]; then
    [ -e "$S/salida-al-iphone" ] || ls "$HOME/Downloads/Save the Money" >"$S/salida-al-iphone"
    case $destino in
      *id=*)
        lento archivo-iphone-id
        [ ! -e "$S/destino-falla" ] || { echo 'xcodebuild: error: Unable to find a destination matching the provided destination specifier'; exit 70; } ;;
    esac
  fi
  lento "archivo-$que"
  grep STM_BUNDLE_ID Config/Secrets.xcconfig >>"$S/identificadores"
  for a in "$@"; do case $a in CURRENT_PROJECT_VERSION=*) echo "${a#*=}" >>"$S/numeros" ;; esac; done
  firma=desarrollo
  [[ " $* " == *' CODE_SIGN_IDENTITY=- '* ]] && firma=sin-identidad
  if [ "$firma" = desarrollo ] && [ "$cuenta" = ninguna ]; then echo 'error: No Accounts: Add a new account in Accounts settings.'; exit 65; fi
  if [ "$que" = iphone ] && [ -e "$S/iphone-desconocido" ] && [[ $* != *allowProvisioningDeviceRegistration* ]]; then
    echo 'error: No profiles for this app were found. Your team has no devices from which to generate a provisioning profile.'
    exit 65
  fi
  mkdir -p "$archivo/Products/Applications/SaveTheMoney.app"
  echo "$firma" >"$archivo/Products/Applications/SaveTheMoney.app/firma"
  if [ "$que" = iphone ]; then
    case $cuenta in gratis) caduca=2027-01-01 ;; *) caduca=2027-12-25 ;; esac
    perfil "$caduca" >"$archivo/Products/Applications/SaveTheMoney.app/embedded.mobileprovision"
  fi
  exit 0
fi
if [ "$1" = -exportArchive ]; then
  buscado=-exportOptionsPlist siguiente=0; opciones=$(argumento "$@")
  buscado=-exportPath siguiente=0; destino=$(argumento "$@")
  metodo=$(sed -n 's/.*<key>method<\/key><string>\(.*\)<\/string>.*/\1/p' "$opciones")
  case "$metodo $cuenta" in
    'developer-id pago')
      [ ! -e "$S/sin-developer-id" ] || { echo 'error: exportArchive: No signing certificate "Developer ID Application" found'; exit 70; }
      mkdir -p "$destino/SaveTheMoney.app"; echo developer-id >"$destino/SaveTheMoney.app/firma" ;;
    'release-testing pago' | 'debugging pago')
      lento exportar; mkdir -p "$destino"; echo ipa >"$destino/SaveTheMoney.ipa"; perfil 2027-12-20 >"$destino/SaveTheMoney.ipa.perfil" ;;
    'debugging gratis')
      lento exportar
      [ -e "$S/gratis-exporta" ] || { echo 'error: exportArchive: Personal development teams do not support the Development distribution method.'; exit 70; }
      mkdir -p "$destino"; echo ipa >"$destino/SaveTheMoney.ipa"; perfil 2027-01-02 >"$destino/SaveTheMoney.ipa.perfil" ;;
    *) echo "error: exportArchive: método $metodo con cuenta $cuenta"; exit 70 ;;
  esac
  exit 0
fi
exit 0
XCODE
cat >"$S/bin/xcodegen" <<'XCODEGEN'
#!/bin/sh
lento preparar
mkdir -p SaveTheMoney.xcodeproj
XCODEGEN
cat >"$S/bin/xcrun" <<'XCRUN'
#!/usr/bin/env bash
echo "xcrun $*" >>"$S/ejecutado"
case "$1 $2 $3" in
  'devicectl list devices')
    lento lista
    if [ -e "$S/iphone" ]; then
      echo '{"result":{"devices":[{"identifier":"AAAA-CORE","deviceProperties":{"name":"iPhone de Inventada"},
        "hardwareProperties":{"platform":"iOS","udid":"00008110-INVENTADO"},
        "connectionProperties":{"pairingState":"paired","transportType":"wired","tunnelState":"disconnected"}}]}}' >"$5"
    else echo '{"result":{"devices":[]}}' >"$5"; fi ;;
  'devicectl device install') lento instalar; echo "$*" >>"$S/instalado" ;;
  'notarytool history '*) [ -e "$S/notario" ] ;;
  'notarytool submit '*) lento notarizar; echo '  status: Accepted' ;;
esac
XCRUN
cat >"$S/bin/defaults" <<'DEFAULTS'
#!/bin/sh
# Lo que guarda Xcode de las cuentas, con datos inventados.
equipo() { printf '<dict><key>isFreeProvisioningTeam</key><%s/><key>teamID</key><string>%s</string><key>teamName</key><string>Persona Inventada</string><key>teamType</key><string>Individual</string></dict>' "$1" "$2"; }
sin_tipo() { printf '<dict><key>teamID</key><string>%s</string><key>teamName</key><string>%s</string><key>teamType</key><string>%s</string></dict>' "$1" "$2" "$3"; }
entero() { printf '<dict><key>isFreeProvisioningTeam</key><integer>%s</integer><key>teamID</key><string>%s</string><key>teamName</key><string>Persona Inventada</string></dict>' "$1" "$2"; }
printf '<?xml version="1.0"?><plist version="1.0"><dict><key>Otra</key><data>AAAA</data><key>IDEProvisioningTeamByIdentifier</key><dict><key>x</key><array>'
[ -e "$S/sin-preferencias" ] || case $(cat "$S/cuenta") in
  gratis) equipo true GRATIS1234 ;;
  pago) equipo true GRATIS1234; equipo false PAGO123456 ;;
  gratis-entero) entero 1 GRATIS1234 ;;
  pago-entero) entero 0 PAGO123456 ;;
  gratis-nombre) sin_tipo GRATIS1234 'Persona Inventada (Personal Team)' Individual ;;
  empresa) sin_tipo PAGO123456 'Empresa Inventada' Company/Organization ;;
  desconocida) sin_tipo OTRO123456 'Persona Inventada' Individual ;;
esac
printf '</array></dict></dict></plist>\n'
DEFAULTS
cat >"$S/bin/codesign" <<'CODESIGN'
#!/bin/sh
if [ "$1" = -dvv ]; then
  case $(cat "$2/firma" 2>/dev/null) in
    developer-id) echo 'Authority=Developer ID Application: Persona Inventada (PAGO123456)' >&2 ;;
    desarrollo) echo 'Authority=Apple Development: Persona Inventada (XXXXXXXXXX)' >&2 ;;
    *) echo 'Signature=adhoc' >&2 ;;
  esac
fi
exit 0
CODESIGN
cat >"$S/bin/security" <<'SECURITY'
#!/bin/sh
case $1 in
  cms) cat "$4" ;;
  find-certificate) [ -e "$S/certificado" ] && printf -- '-----BEGIN CERTIFICATE-----\nINVENTADO\n-----END CERTIFICATE-----\n' ;;
esac
exit 0
SECURITY
cat >"$S/bin/openssl" <<'OPENSSL'
#!/bin/sh
grep -q INVENTADO || exit 1
echo 'subject=UID = XXXXXXXXXX, CN = Apple Development: Persona Inventada (XXXXXXXXXX), OU = LLAVERO123, O = Persona Inventada, C = ES'
OPENSSL
printf '#!/bin/sh\n[ "$1" = -p ] && cat "$2.perfil"\n' >"$S/bin/unzip"
cat >"$S/bin/hdiutil" <<'HDIUTIL'
#!/bin/sh
lento dmg
for ultimo; do :; done
for a; do [ "$previo" = -srcfolder ] && origen=$a; previo=$a; done
ls -A "$origen" >"$ultimo"
cat "$origen"/*.app/firma >>"$ultimo"
HDIUTIL
printf '#!/bin/sh\ncp -R "$1" "$2"\n' >"$S/bin/ditto"
printf '#!/bin/sh\necho "$*" >>"$S/abierto"\n' >"$S/bin/open"
printf '#!/bin/sh\necho "${MACOS:-15.2}"\n' >"$S/bin/sw_vers"
printf '#!/bin/sh\nexit 0\n' >"$S/bin/caffeinate"
# shellcheck disable=SC2016 # la variable es para el programa que se crea
printf '#!/bin/sh\n[ "${1:-}" = -m ] && echo arm64 || echo Darwin\n' >"$S/bin/uname"
cat >"$S/bin/df" <<'DF'
#!/bin/sh
libre=50000000
[ -e "$S/lleno" ] && libre=5000000
case "$*" in *Downloads*) [ -e "$S/lleno-descargas" ] && libre=0 ;; esac
echo 'Filesystem 1024-blocks Used Available Capacity Mounted on'
echo "/dev/disk3s5 482797652 400000000 $libre 90% /System/Volumes/Data"
DF
chmod +x "$S/bin/"*

# --- Repositorio de mentira, en el lugar del de GitHub ---
export GIT_CONFIG_GLOBAL="$tmp/gitconfig"
git config --global user.name Prueba
git config --global user.email prueba@example.com
git config --global init.defaultBranch main
git config --global "url.$tmp/github.insteadOf" https://github.com/juanmigueldrt/save-the-money.git
git init -q "$tmp/github"
mkdir "$tmp/github/Config"
printf 'name: SaveTheMoney\nsettings:\n  base:\n    MARKETING_VERSION: "0.3.0"\n' >"$tmp/github/project.yml"
echo 'STM_BUNDLE_ID = com.tu-nombre.savethemoney' >"$tmp/github/Config/Secrets.example.xcconfig"
git -C "$tmp/github" add -A && git -C "$tmp/github" commit -qm main

# Su copia de trabajo, con su Secrets.xcconfig.
copia="$HOME/Proyectos/save-the-money"
mkdir -p "$copia/Config"
cp "$tmp/github/project.yml" "$copia/"
secretos() { # url clave [identificador] [equipo] [logo]
  {
    echo "LOGO_DEV_TOKEN = ${5:-}"
    echo '// Mis ajustes'
    echo "SUPABASE_URL = $(echo "$1" | sed 's|//|/$()/|')"
    echo "SUPABASE_ANON_KEY = $2 // la publicable"
    echo "STM_BUNDLE_ID = ${3:-com.tu-nombre.savethemoney}"
    echo "DEVELOPMENT_TEAM = ${4:-TU_TEAM_ID}"
  } >"$copia/Config/Secrets.xcconfig"
}
secretos "$URL_NUBE" "$CLAVE_ANON"

# Lo que hay fuera de su carpeta antes de empezar: nada de eso puede desaparecer ni cambiar.
mkdir -p "$salida" "$pruebas"
echo mio >"$HOME/Downloads/otra-cosa.txt"
echo mio >"$salida/notas.txt"
echo instalado >"$pruebas/probar.sh"
# Su Secrets.xcconfig lo cambian las pruebas; que no lo toque el programa lo mira empaquetar(), en cada vez.
huella() {
  (cd "$HOME" && find . -path ./Library/SaveTheMoney-instalables -prune -o -path ./Proyectos/save-the-money/Config -prune \
    -o -type f -print | LC_ALL=C sort | tr '\n' '\0' | xargs -0 cksum | LC_ALL=C sort)
}
huella >"$tmp/antes"
cd "$tmp" || exit 1 # nunca desde el repositorio de verdad: el programa busca la copia de trabajo donde se ejecuta

# --- Comprobaciones ---
empaquetar() { # → salida en $S/salida y código en $codigo
  local suyo
  suyo=$(cksum <"$copia/Config/Secrets.xcconfig")
  codigo=0
  ls "$salida" >"$S/antes-salida"
  "$bash_prueba" "$aqui/empaquetar.sh" "$@" >"$S/salida" 2>&1 || codigo=$?
  ls "$salida" | LC_ALL=C comm -13 "$S/antes-salida" - >"$S/nuevos"
  [ "$suyo" = "$(cksum <"$copia/Config/Secrets.xcconfig")" ] || echo "$*" >>"$S/tocado"
}
limpiar() { rm -f "$S/ejecutado" "$S/instalado" "$S/abierto" "$S/identificadores" "$S/numeros"; touch "$S/ejecutado"; }
es() { # nombre esperado real
  if [ "$2" = "$3" ]; then echo "bien  $1"; else
    echo "MAL   $1"; echo "        esperado: $2"; echo "        real:     $3"; fallos=$((fallos + 1)); fi
}
tiene() { if grep -q -- "$2" "$1" 2>/dev/null; then echo sí; else echo no; fi; }
hay() { if [ -e "$1" ]; then echo sí; else echo no; fi; }
ultima() { grep . "$S/salida" | tail -n 1; }
sin_claves() { # que no se vea ninguna clave
  local c
  for c in "$CLAVE_ANON" "$CLAVE_SERVICIO" "$CLAVE_PUBLICABLE" "$CLAVE_SECRETA"; do
    if grep -qF -- "$c" "$S/salida"; then es "$1: no enseña ninguna clave" no sí; return; fi
  done
  es "$1: no enseña ninguna clave" no no
}
nada_hecho() { # nombre
  es "$1: para y no sale nada" "1 " "$codigo $(cat "$S/nuevos")"
  es "$1: no compila" no "$(tiene "$S/ejecutado" '^xcodebuild archive')"
}

echo gratis >"$S/cuenta"
limpiar

gratis() {
  touch "$S/iphone"
  empaquetar "$copia"
  es "sale bien" 0 "$codigo"
  es "sale el DMG, con el enlace a Aplicaciones" "Aplicaciones SaveTheMoney.app desarrollo" "$(tr '\n' ' ' <"$salida/Save the Money 0.3.0 (1).dmg" 2>/dev/null | sed 's/ $//')"
  es "no sale el IPA" no "$(hay "$salida/Save the Money 0.3.0 (1).ipa")"
  es "y dice por qué" sí "$(tiene "$S/salida" 'NO sale el IPA: con la cuenta gratuita de Apple, Xcode no deja exportar un IPA')"
  es "se instala en el iPhone conectado" sí "$(tiene "$S/instalado" 'install app --device AAAA-CORE .*iphone.xcarchive/Products/Applications/SaveTheMoney.app')"
  es "lo dice en la última línea" sí "$(ultima | grep -q 'instalada en el iPhone' && echo sí || echo no)"
  es "da de alta el iPhone si hace falta" sí "$(tiene "$S/ejecutado" 'id=00008110-INVENTADO .*-allowProvisioningDeviceRegistration')"
  es "firma con su equipo gratuito" sí "$(tiene "$S/ejecutado" 'DEVELOPMENT_TEAM=GRATIS1234 CODE_SIGN_STYLE=Automatic')"
  es "dice cuánto dura" sí "$(tiene "$S/salida" 'dura 7 días')"
  es "abre la carpeta" "$salida" "$(cat "$S/abierto")"
  es "en Sequoia dice «Abrir igualmente»" sí "$(tiene "$S/salida" 'Abrir igualmente')"
  es "identificador propio, no el de ejemplo" sí "$(tiene "$S/identificadores" 'STM_BUNDLE_ID = com.savethemoney.u[a-z0-9]\{8\}$')"
  es "lee la URL de su copia" sí "$(tiene "$S/salida" "Nube: $URL_NUBE (Config/Secrets.xcconfig de tu copia)")"
  sin_claves "gratis"
  id=$(sort -u "$S/identificadores")
  limpiar; MACOS=14.6 empaquetar "$copia"
  es "la segunda vez: el mismo identificador" "$id" "$(sort -u "$S/identificadores")"
  es "y un número más" "2 2" "$(tr '\n' ' ' <"$S/numeros" | sed 's/ $//')"
  es "las dos versiones quedan" "sí sí" "$(hay "$salida/Save the Money 0.3.0 (1).dmg") $(hay "$salida/Save the Money 0.3.0 (2).dmg")"
  es "en Sonoma dice «Control»" sí "$(tiene "$S/salida" 'tecla Control')"
  secretos "$URL_NUBE" "$CLAVE_PUBLICABLE" com.inventada.stm
  limpiar; empaquetar "$copia"
  es "si tiene identificador, se respeta" "STM_BUNDLE_ID = com.inventada.stm" "$(sort -u "$S/identificadores")"
  es "y avisa de que cambia" sí "$(tiene "$S/salida" 'el identificador ha cambiado')"
  sin_claves "clave publicable nueva"
}

gratis-exporta() {
  touch "$S/iphone" "$S/gratis-exporta"
  empaquetar "$copia"
  es "sale el IPA y el DMG" "0 sí sí" "$codigo $(hay "$salida/Save the Money 0.3.0 (1).ipa") $(hay "$salida/Save the Money 0.3.0 (1).dmg")"
  es "exporta para desarrollo" sí "$(tiene "$S/ejecutado" 'exportArchive.*iphone-debugging.plist')"
  es "y además lo instala en el iPhone" sí "$(hay "$S/instalado")"
  es "última línea" sí "$(ultima | grep -q 'sale el DMG (sin notarizar) y sale el IPA\.$' && echo sí || echo no)"
}

gratis-sin-iphone() {
  touch "$S/iphone-desconocido"
  empaquetar "$copia"
  es "sin iPhone conectado: el DMG sale igual" "0 sí" "$codigo $(hay "$salida/Save the Money 0.3.0 (1).dmg")"
  es "y dice qué hacer con el iPhone" sí "$(ultima | grep -q 'NO sale el IPA: tu equipo de Apple aún no conoce tu iPhone. Conéctalo' && echo sí || echo no)"
  es "no intenta instalar" no "$(hay "$S/instalado")"
  es "explica los pasos del iPhone" sí "$(tiene "$S/salida" 'Modo de desarrollador')"
}

pago() {
  echo pago >"$S/cuenta"; touch "$S/notario" "$S/iphone"
  empaquetar "$copia"
  es "cuenta de pago: los dos archivos" "0 sí sí" "$codigo $(hay "$salida/Save the Money 0.3.0 (1).dmg") $(hay "$salida/Save the Money 0.3.0 (1).ipa")"
  es "elige el equipo de pago" sí "$(tiene "$S/salida" 'de pago, equipo PAGO123456')"
  es "IPA para sus dispositivos" sí "$(tiene "$S/ejecutado" 'iphone-release-testing.plist')"
  es "DMG con Developer ID y notarizado" "sí sí" "$(tiene "$salida/Save the Money 0.3.0 (1).dmg" developer-id) $(tiene "$S/salida" 'notarizada. Se abre sin avisos')"
  es "graba la notarización" sí "$(tiene "$S/ejecutado" 'stapler staple')"
  es "con IPA no instala por cable" no "$(hay "$S/instalado")"
  secretos "$URL_NUBE" "$CLAVE_ANON" com.inventada.stm GRATIS1234
  limpiar; empaquetar "$copia"
  es "si su Secrets dice el equipo, se usa ese" sí "$(tiene "$S/ejecutado" 'DEVELOPMENT_TEAM=GRATIS1234')"
}

pago-sin-notario() {
  echo pago >"$S/cuenta"; touch "$S/sin-developer-id"
  empaquetar "$copia"
  es "sin Developer ID: DMG con la firma de desarrollo" "0 sí" "$codigo $(tiene "$salida/Save the Money 0.3.0 (1).dmg" desarrollo)"
  es "y dice que no está notarizada" sí "$(tiene "$S/salida" 'sin notarizar')"
  rm "$S/sin-developer-id"; limpiar; empaquetar "$copia"
  es "con Developer ID sin perfil del notario: dice cómo hacerlo" sí "$(tiene "$S/salida" 'notarytool store-credentials SaveTheMoney')"
  es "no intenta notarizar" no "$(tiene "$S/ejecutado" 'notarytool submit')"
}

sin-cuenta() {
  echo ninguna >"$S/cuenta"; touch "$S/iphone"
  empaquetar "$copia"
  es "sin cuenta: sale el DMG" "0 sí" "$codigo $(tiene "$salida/Save the Money 0.3.0 (1).dmg" sin-identidad)"
  es "firma sin identidad" sí "$(tiene "$S/ejecutado" 'CODE_SIGN_IDENTITY=- CODE_SIGN_STYLE=Manual DEVELOPMENT_TEAM=')"
  es "no compila para iPhone" no "$(tiene "$S/ejecutado" 'generic/platform=iOS\|platform=iOS,')"
  es "dice los pasos" sí "$(tiene "$S/salida" 'Xcode > Ajustes > Cuentas. Si no está tu Apple ID, pulsa +')"
  es "última línea" sí "$(ultima | grep -q 'NO sale el IPA: no encuentro ninguna cuenta de Apple en Xcode' && echo sí || echo no)"
}

preguntas() {
  # Sin copia de trabajo: pregunta la carpeta, la URL y la clave, y lo guarda para la próxima vez.
  printf '\n%s\n%s\n' "$URL_NUBE/" "$CLAVE_PUBLICABLE" | { codigo=0; "$bash_prueba" "$aqui/empaquetar.sh" >"$S/salida" 2>&1 || codigo=$?; echo "$codigo" >"$S/codigo"; }
  es "contesta: sale" "0 sí" "$(cat "$S/codigo") $(hay "$salida/Save the Money 0.3.0 (1).dmg")"
  es "pregunta la clave publicable" sí "$(tiene "$S/salida" 'Clave publicable')"
  es "lo guarda sólo para su usuario" "-rw-------" "$(ls -l "$trabajo/Secrets.xcconfig" | cut -c 1-10)"
  sin_claves "preguntas"
  limpiar; empaquetar </dev/null
  es "la segunda vez no pregunta" "0 no" "$codigo $(tiene "$S/salida" 'Clave publicable')"
  printf '\n%s\n%s\n' "http://127.0.0.1:54321" "$CLAVE_PUBLICABLE" >"$tmp/respuestas"
  rm "$trabajo/Secrets.xcconfig"; limpiar; empaquetar <"$tmp/respuestas"
  nada_hecho "contesta una URL local"
  rm -f "$trabajo/Secrets.xcconfig"; limpiar; empaquetar </dev/null
  nada_hecho "no contesta nada"
  es "y dice que está vacía" sí "$(tiene "$S/salida" 'la URL de Supabase está vacía')"
}

nube() {
  # Con la clave secreta, para siempre.
  probar_mal() { # nombre clave
    secretos "$URL_NUBE" "$2"; limpiar; empaquetar "$copia" </dev/null
    nada_hecho "$1"
    es "$1: dice por qué" sí "$(tiene "$S/salida" 'es la secreta (service_role)')"
    sin_claves "$1"
  }
  probar_mal "clave service_role" "$CLAVE_SERVICIO"
  probar_mal "clave secreta nueva" "$CLAVE_SECRETA"

  # La de desarrollo no sirve para instalar: pregunta, guarda y conserva lo demás de su archivo.
  probar_local() { # nombre url clave motivo
    rm -f "$trabajo/Secrets.xcconfig"
    secretos "$2" "$3" com.inventada.dev TU_TEAM_ID pk_inventado
    printf '%s\n%s\n' "$URL_NUBE" "$CLAVE_PUBLICABLE" >"$tmp/respuestas"
    limpiar; empaquetar "$copia" <"$tmp/respuestas"
    es "$1: sale con lo que contesta" "0 sí" "$codigo $(tiene "$S/salida" 'sale el DMG')"
    es "$1: dice que esa no sirve para instalar, y por qué" "sí sí" \
      "$(tiene "$S/salida" 'vale para desarrollar, pero no para instalar') $(tiene "$S/salida" "$4")"
    es "$1: pregunta" sí "$(tiene "$S/salida" 'Clave publicable')"
    es "$1: la app va con lo contestado" "sí sí" \
      "$(tiene "$trabajo/repo/Config/Secrets.xcconfig" "inventado.supabase.co") $(tiene "$trabajo/repo/Config/Secrets.xcconfig" "$CLAVE_PUBLICABLE")"
    es "$1: conserva su identificador y su logo" "STM_BUNDLE_ID = com.inventada.dev sí" \
      "$(sort -u "$S/identificadores") $(tiene "$trabajo/repo/Config/Secrets.xcconfig" 'LOGO_DEV_TOKEN = pk_inventado')"
    es "$1: lo guarda en su carpeta" sí "$(hay "$trabajo/Secrets.xcconfig")"
    sin_claves "$1"
    limpiar; empaquetar "$copia" </dev/null
    es "$1: la vez siguiente usa lo guardado, sin preguntar" "0 no sí" \
      "$codigo $(tiene "$S/salida" 'Clave publicable') $(tiene "$S/salida" 'lo que contestaste la otra vez')"
  }
  probar_local "URL local" 'http://127.0.0.1:54321' "$CLAVE_ANON" 'no empieza por https'
  probar_local "URL de la red de casa" 'https://192.168.1.20:54321' "$CLAVE_ANON" 'de tu red'
  probar_local "URL localhost" 'https://localhost' "$CLAVE_ANON" 'de tu red'
  probar_local "URL vacía" '' "$CLAVE_ANON" 'está vacía'
  probar_local "URL de ejemplo" 'https://TU-PROYECTO.supabase.co' "$CLAVE_ANON" 'está vacía'
  probar_local "sin clave" "$URL_NUBE" 'pega-aqui-la-clave-anon' 'modo demostración'
  probar_local "clave rara" "$URL_NUBE" 'otra-cosa' 'no parece la publicable'
}

# Cómo guarda Xcode el tipo de cuenta, y lo que pasa cuando no se sabe.
tipos() {
  touch "$S/iphone"
  tipo() { # cómo-lo-guarda texto
    echo "$1" >"$S/cuenta"; limpiar; empaquetar "$copia"
    es "$1: $2" sí "$(tiene "$S/salida" "$2")"
  }
  tipo gratis-entero 'Cuenta de Apple: gratuita'
  es "gratis-entero: dice la caducidad de la firma" sí "$(tiene "$S/salida" 'dura 7 días desde que se firma. Esta firma caduca el 01/01/2027')"
  tipo pago-entero 'Cuenta de Apple: de pago'
  es "pago-entero: la caducidad del IPA" sí "$(tiene "$S/salida" 'durante un año. Esta firma caduca el 20/12/2027')"
  tipo gratis-nombre 'Cuenta de Apple: gratuita'
  tipo empresa 'Cuenta de Apple: de pago'

  # No se sabe: prueba los dos métodos, instala por cable y no afirma ni 7 días ni un año.
  echo gratis >"$S/real"
  tipo desconocida 'no sé si es la gratuita o la de pago'
  es "no se sabe: prueba los dos métodos" "sí sí" "$(tiene "$S/ejecutado" 'iphone-release-testing.plist') $(tiene "$S/ejecutado" 'iphone-debugging.plist')"
  es "no se sabe: instala por cable" sí "$(hay "$S/instalado")"
  es "no se sabe: dice la fecha del perfil" sí "$(tiene "$S/salida" 'La firma caduca el 01/01/2027')"
  es "no se sabe: no afirma cuánto dura" "no no" "$(tiene "$S/salida" '7 días desde') $(tiene "$S/salida" 'durante un año')"
  echo pago >"$S/real"; limpiar; empaquetar "$copia"
  es "no se sabe, y es de pago: sale el IPA, lo instala y dice su fecha" "sí sí sí" \
    "$(ultima | grep -q 'sale el IPA\.$' && echo sí || echo no) $(hay "$S/instalado") $(tiene "$S/salida" 'La firma caduca el 20/12/2027')"
  rm "$S/iphone"; touch "$S/iphone-desconocido"; echo gratis >"$S/real"; limpiar; empaquetar "$copia"
  es "no se sabe y no hay firma que leer: lo dice sin inventar" sí "$(tiene "$S/salida" 'No he podido leer cuándo caduca')"
}

# Hay cuenta en Xcode, pero el programa no la encuentra en sus preferencias.
sin-preferencias() {
  touch "$S/sin-preferencias" "$S/iphone"
  secretos "$URL_NUBE" "$CLAVE_ANON" '' GRATIS1234
  limpiar; empaquetar "$copia"
  es "usa el equipo de su Secrets.xcconfig" "sí sí" "$(tiene "$S/ejecutado" 'DEVELOPMENT_TEAM=GRATIS1234') $(tiene "$S/salida" 'equipo GRATIS1234, de tu Config/Secrets.xcconfig')"
  es "y no dice que no haya cuenta" no "$(tiene "$S/salida" 'no encuentro ninguna')"
  es "y se instala en el iPhone" sí "$(hay "$S/instalado")"
  secretos "$URL_NUBE" "$CLAVE_ANON"; touch "$S/certificado"
  limpiar; empaquetar "$copia"
  es "sin equipo en su archivo: el del certificado del llavero" "sí sí" "$(tiene "$S/ejecutado" 'DEVELOPMENT_TEAM=LLAVERO123') $(tiene "$S/salida" 'certificado «Apple Development»')"
  rm "$S/certificado"; limpiar; empaquetar "$copia"
  es "sin ninguno de los tres: «no la encuentro» y los pasos" "sí sí no" \
    "$(tiene "$S/salida" 'no encuentro ninguna en Xcode') $(tiene "$S/salida" 'Si no está tu Apple ID, pulsa +') $(tiene "$S/salida" 'no tiene ninguna')"
}

espacio() {
  touch "$S/lleno"; empaquetar "$copia"
  nada_hecho "sin espacio"
  es "dice cuánto falta" sí "$(tiene "$S/salida" 'Faltan 10 GB libres en el disco y hay 4')"
}

# Corta a mitad un paso, comprueba que no queda nada a medias y que la vez siguiente sale.
cortar_en() { # paso [señal]
  local p senal=${2:-TERM}
  rm -f "$S/empezado" "$S/pid-lento"
  touch "$S/lento-$1"; limpiar
  "$bash_prueba" "$aqui/empaquetar.sh" "$copia" >"$S/salida" 2>&1 & p=$!
  for _ in $(seq 100); do [ -e "$S/empezado" ] && break; sleep 0.2; done
  es "$1: se llega al paso" sí "$(hay "$S/empezado")"
  kill "-$senal" "$p"; codigo=0; wait "$p" 2>/dev/null || codigo=$?
  rm "$S/lento-$1"
  if [ "$senal" = TERM ]; then
    es "$1: corte, lo dice" "130 sí" "$codigo $(tiene "$S/salida" 'Cortado a mitad')"
    es "$1: no queda el paso suelto" no "$(kill -0 "$(cat "$S/pid-lento")" 2>/dev/null && echo sí || echo no)"
    es "$1: suelta su candado y el de las pruebas" "no no" "$(hay "$trabajo/en-marcha") $(hay "$pruebas/turno")"
  else
    kill "$(cat "$S/pid-lento")" 2>/dev/null
  fi
  es "$1: nada a medias en Descargas" "" "$(ls -A "$salida" | grep -v -e '^notas.txt$' -e '^Save the Money .*(.*)\.\(dmg\|ipa\)$')"
  limpiar; empaquetar "$copia"
  es "$1: la vez siguiente sale" "0 sí" "$codigo $(tiene "$S/salida" 'sale el DMG')"
}

cortes() {
  touch "$S/iphone"
  for p in bajar preparar archivo-mac dmg archivo-iphone exportar instalar; do cortar_en "$p"; done
}

cortes-pago() {
  echo pago >"$S/cuenta"; touch "$S/notario"
  cortar_en notarizar
  es "con el corte no queda un DMG sin notarizar" "" "$(ls "$salida" | grep -v 'notas.txt' | grep -v '(2)')"
}

corte-en-seco() {
  cortar_en archivo-mac KILL
  es "después de un corte en seco, empieza de cero lo compilado" sí "$(tiene "$S/salida" 'sale el DMG')"
}

candado() {
  # probar.sh está compilando: se espera.
  mkdir "$pruebas/turno"
  bash -c 'exec -a "/bin/bash probar.sh ronda" sleep 4' & p=$!
  echo "$p" >"$pruebas/turno/pid"
  ( sleep 2; [ -e "$S/ejecutado" ] && grep -c '^xcodebuild archive' "$S/ejecutado" >"$S/durante-espera" ) &
  empaquetar "$copia"
  es "espera a probar.sh y lo dice" sí "$(tiene "$S/salida" 'Se espera a que acabe')"
  es "mientras espera no compila" 0 "$(cat "$S/durante-espera")"
  es "después, sale" "0 sí" "$codigo $(tiene "$S/salida" 'sale el DMG')"
  rm -rf "$pruebas/turno"

  # Un candado abandonado de probar.sh se usa y se deja igual, para que probar.sh haga su limpieza.
  mkdir "$pruebas/turno"; echo 999999 >"$pruebas/turno/pid"
  limpiar; empaquetar "$copia"
  es "candado abandonado: sale y lo deja como estaba" "0 999999" "$codigo $(cat "$pruebas/turno/pid")"
  rm -rf "$pruebas/turno"

  # Mientras empaqueta, probar.sh no compila ni le quita el candado.
  cp "$aqui/probar.sh" "$pruebas/probar.sh"
  rm -f "$S/empezado"; touch "$S/lento-archivo-mac"
  "$bash_prueba" "$aqui/empaquetar.sh" "$copia" >"$S/salida" 2>&1 & p=$!
  for _ in $(seq 100); do [ -e "$S/empezado" ] && break; sleep 0.2; done
  "$bash_prueba" "$pruebas/probar.sh" ronda
  es "probar.sh respeta el candado" "$p" "$(cat "$pruebas/turno/pid" 2>/dev/null)"
  "$bash_prueba" "$aqui/empaquetar.sh" "$copia" >"$S/otra" 2>&1
  es "otra ventana a la vez: no empieza" sí "$(tiene "$S/otra" 'Ya se está empaquetando')"
  rm "$S/lento-archivo-mac"; kill "$(cat "$S/pid-lento")"; wait "$p"
  es "y la primera acaba bien" sí "$(tiene "$S/salida" 'sale el DMG')"
  echo instalado >"$pruebas/probar.sh"; rm -rf "$pruebas/registros" "$pruebas/programa.log"
}

# La carpeta personal es un repositorio, y se ejecuta desde ella.
casa() {
  git init -q "$HOME"
  mkdir -p "$HOME/Documentos"; echo importante >"$HOME/Documentos/tesis.txt"
  git -C "$HOME" add Documentos/tesis.txt && git -C "$HOME" commit -qm 'mis cosas'
  antes=$(git -C "$HOME" rev-parse HEAD)
  huella >"$tmp/antes"
  (cd "$HOME" && "$bash_prueba" "$aqui/empaquetar.sh" "$copia" >"$S/salida" 2>&1); codigo=$?
  es "desde la carpeta personal: sale" "0 sí" "$codigo $(tiene "$S/salida" 'sale el DMG')"
  estropear() {
    case $1 in
      archivo) rm -rf "$trabajo/repo/.git"; echo "gitdir: $HOME/.git" >"$trabajo/repo/.git" ;;
      enlace) rm -rf "$trabajo/repo"; ln -s "$HOME" "$trabajo/repo" ;;
      enlace-git) rm -rf "$trabajo/repo/.git"; ln -s "$HOME/.git" "$trabajo/repo/.git" ;;
    esac
  }
  for como in archivo enlace enlace-git; do
    estropear "$como"
    (cd "$HOME/Documentos" && "$bash_prueba" "$aqui/empaquetar.sh" "$copia" >"$S/salida" 2>&1); codigo=$?
    es "copia estropeada ($como): sale" "0 sí" "$codigo $(tiene "$S/salida" 'sale el DMG')"
    es "copia estropeada ($como): su repositorio sigue igual" "$antes " "$(git -C "$HOME" rev-parse HEAD) $(git -C "$HOME" status --porcelain -uno)"
    es "copia estropeada ($como): sus archivos siguen" importante "$(cat "$HOME/Documentos/tesis.txt")"
  done
  (cd "$copia" && git init -q . && git add -A >/dev/null && git commit -qm copia)
  huella >"$tmp/antes"
  # Desde su copia de trabajo, sin decir la carpeta: la encuentra.
  (cd "$copia/Config" && "$bash_prueba" "$aqui/empaquetar.sh" </dev/null >"$S/salida" 2>&1); codigo=$?
  es "desde su copia: la encuentra" "0 sí" "$codigo $(tiene "$S/salida" 'de tu copia')"
  es "y no la toca" "" "$(git -C "$copia" status --porcelain)"
}

# Un corte de luz a mitad de la bajada deja .git/index.lock: la vez siguiente se baja de cero.
bajar() {
  empaquetar "$copia"
  touch "$trabajo/repo/.git/index.lock"
  limpiar; empaquetar "$copia"
  es "copia con index.lock: se baja de cero y sale" "0 sí sí" \
    "$codigo $(tiene "$S/salida" 'se baja de cero') $(tiene "$S/salida" 'sale el DMG')"
  # Si falla otra vez, para con lo que dice git, sin suponer que no hay internet.
  mv "$tmp/github" "$tmp/otro"
  limpiar; empaquetar "$copia"
  es "no se puede bajar: lo intenta de cero una vez y para" "1 sí" "$codigo $(tiene "$S/salida" 'se baja de cero')"
  es "y dice lo que dice git, no «¿Hay internet?»" "sí no" \
    "$(tiene "$S/salida" 'Git dice: fatal:') $(tiene "$S/salida" 'Hay internet')"
  rm -rf "$trabajo/repo"; limpiar; empaquetar "$copia"
  es "sin copia anterior: no repite, y dice lo de git" "1 no sí" \
    "$codigo $(tiene "$S/salida" 'se baja de cero') $(tiene "$S/salida" 'Git dice: fatal:')"
  mv "$tmp/otro" "$tmp/github"
}

# Un iPhone bloqueado deja a Xcode esperando: el DMG ya está en Descargas y los pasos del iPhone tienen tope.
iphone-bloqueado() {
  touch "$S/iphone" "$S/lento-archivo-iphone-id" "$S/lento-instalar"
  export STM_EMPAQUETAR_TOPE_COMPILAR=2 STM_EMPAQUETAR_TOPE_INSTALAR=2 STM_EMPAQUETAR_TOPE_LISTA=2
  empaquetar "$copia"
  es "el DMG está en Descargas antes de tocar el iPhone" sí "$(tiene "$S/salida-al-iphone" '(1).dmg')"
  es "avisa de tener el iPhone desbloqueado" sí "$(tiene "$S/salida" 'tenlo conectado por cable y desbloqueado')"
  es "se pasa del tope: compila sin el iPhone" sí "$(tiene "$S/ejecutado" 'archive.*generic/platform=iOS')"
  es "no queda Xcode esperando" no "$(kill -0 "$(cat "$S/pid-lento")" 2>/dev/null && echo sí || echo no)"
  es "la instalación también tiene tope, y dice que lo desbloquee" "sí sí" \
    "$(tiene "$S/salida" 'no ha respondido en 2 segundos. Desbloquéalo, déjalo') $(tiene "$S/salida" 'Desbloquéalo')"
  es "sale bien, con el DMG" "0 sí" "$codigo $(hay "$salida/Save the Money 0.3.0 (1).dmg")"
  rm "$S/lento-archivo-iphone-id" "$S/lento-instalar"
  # Con el destino del iPhone falla: una vez más con el genérico.
  touch "$S/destino-falla"; limpiar; empaquetar "$copia"
  es "falla con el destino del iPhone: prueba con el genérico" "0 sí" "$codigo $(tiene "$S/ejecutado" 'archive.*generic/platform=iOS')"
  rm "$S/destino-falla"
  # devicectl no responde.
  touch "$S/lento-lista"; limpiar; empaquetar "$copia"
  es "buscar el iPhone tiene tope y lo dice" "0 sí sí" \
    "$codigo $(tiene "$S/salida" 'iPhone no ha respondido en 2 segundos') $(hay "$salida/Save the Money 0.3.0 (3).dmg")"
  rm "$S/lento-lista"
}

# No se puede copiar a Descargas: dice el motivo de verdad y dónde ha quedado.
descargas() {
  chmod 555 "$salida"
  empaquetar "$copia"
  chmod 755 "$salida"
  es "sin permiso: lo dice" sí "$(ultima | grep -q 'NO está el DMG: no hay permiso para escribir' && echo sí || echo no)"
  es "y dónde ha quedado" sí "$(ultima | grep -q "ha quedado en $trabajo/archivos/Save the Money 0.3.0 (1).dmg" && echo sí || echo no)"
  es "y no habla de Developer ID" no "$(ultima | grep -q 'Developer ID' && echo sí || echo no)"
  es "y el archivo está ahí" sí "$(hay "$trabajo/archivos/Save the Money 0.3.0 (1).dmg")"
  touch "$S/lleno-descargas"; limpiar; empaquetar "$copia"; rm "$S/lleno-descargas"
  es "sin espacio en Descargas: lo dice" sí "$(ultima | grep -q 'NO está el DMG: no queda espacio' && echo sí || echo no)"
}

# El número no vuelve atrás aunque se borre la carpeta de trabajo, y nunca se pisa un archivo.
numero() {
  empaquetar "$copia"
  cp "$salida/Save the Money 0.3.0 (1).dmg" "$tmp/primero"
  rm -rf "$trabajo"
  limpiar; empaquetar "$copia"
  es "sin la carpeta de trabajo, sigue desde el más alto de Descargas" "2 2" "$(tr '\n' ' ' <"$S/numeros" | sed 's/ $//')"
  es "el anterior sigue igual" "$(cksum <"$tmp/primero")" "$(cksum <"$salida/Save the Money 0.3.0 (1).dmg")"
  # Alguien deja un archivo con el mismo nombre mientras se hace: no se sustituye.
  printf '#!/bin/sh\necho ajeno >"$HOME/Downloads/Save the Money/Save the Money 0.3.0 (3).dmg"\n' >"$S/bin/ajeno"; chmod +x "$S/bin/ajeno"
  mv "$S/bin/hdiutil" "$S/bin/hdiutil-real"
  printf '#!/bin/sh\najeno\nexec hdiutil-real "$@"\n' >"$S/bin/hdiutil"; chmod +x "$S/bin/hdiutil"
  limpiar; empaquetar "$copia"
  es "un archivo con el mismo nombre no se sustituye" "ajeno sí" \
    "$(cat "$salida/Save the Money 0.3.0 (3).dmg") $(ultima | grep -q 'ya hay un archivo' && echo sí || echo no)"
  mv "$S/bin/hdiutil-real" "$S/bin/hdiutil"
}

case $1 in
  *) "$1" ;;
esac

# En todos: lo que había fuera de su carpeta sigue ahí, igual.
huella >"$tmp/despues"
es "no borra ni cambia nada fuera de su carpeta" "" "$(LC_ALL=C comm -23 "$tmp/antes" "$tmp/despues")"
es "nunca toca su Config/Secrets.xcconfig" "" "$(cat "$S/tocado" 2>/dev/null)"
[ -z "${VER:-}" ] || cat "$S/salida"
if [ "$fallos" = 0 ]; then echo "Todo bien."; else echo "Fallos: $fallos"; echo '--- última salida:'; cat "$S/salida"; exit 1; fi
