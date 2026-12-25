#!/bin/bash
# Hace en este Mac los instalables de Save the Money a partir de `main`: un DMG para el Mac y un IPA para el iPhone.
# Uso: empaquetar.sh [carpeta de tu copia del proyecto, para leer su Config/Secrets.xcconfig]
# Guía: docs/instalables-en-mac.md. Tiene que funcionar con el bash 3.2 y las herramientas BSD de macOS.
#
# Trabaja en ~/Library/SaveTheMoney-instalables y deja los archivos en ~/Downloads/Save the Money.
# Sólo borra dentro de su carpeta de trabajo. De tu copia del proyecto sólo lee Config/Secrets.xcconfig.
set -u

REPO=juanmigueldrt/save-the-money
TRABAJO="${HOME:?}/Library/SaveTheMoney-instalables"
COPIA="$TRABAJO/repo"
DERIVADOS="$TRABAJO/DerivedData"
ARCHIVOS="$TRABAJO/archivos"
REGISTROS="$TRABAJO/registros"
GUARDADO="$TRABAJO/Secrets.xcconfig" # lo que contestaste la última vez; sólo URL y clave publicable
EN_MARCHA="$TRABAJO/en-marcha"
SALIDA=${STM_EMPAQUETAR_SALIDA:-$HOME/Downloads/Save the Money}
# El candado de probar.sh: mientras uno compila, el otro espera.
TURNO="$HOME/Library/SaveTheMoney-pruebas/turno"
XCODE=${STM_EMPAQUETAR_XCODE:-/Applications/Xcode.app}
NOTARIO=${STM_NOTARIO_PERFIL:-SaveTheMoney} # perfil de `xcrun notarytool store-credentials`
MINIMO_GB=10                                # estimación, sin medir en un Mac
LATIDO=${STM_EMPAQUETAR_LATIDO:-5}
# Topes, en segundos, de los pasos con el iPhone: bloqueado o sin responder, Xcode puede esperar sin fin.
TOPE_LISTA=${STM_EMPAQUETAR_TOPE_LISTA:-60}
TOPE_COMPILAR=${STM_EMPAQUETAR_TOPE_COMPILAR:-1800}
TOPE_INSTALAR=${STM_EMPAQUETAR_TOPE_INSTALAR:-600}

export PATH="${STM_EMPAQUETAR_PATH:-/usr/bin:/bin:/usr/sbin:/sbin}:/opt/homebrew/bin:/usr/local/bin:$PATH"
export GIT_TERMINAL_PROMPT=0 GIT_CEILING_DIRECTORIES="$TRABAJO"
unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE GIT_OBJECT_DIRECTORY GIT_COMMON_DIR DEVELOPER_DIR

CLAVE='' HIJO='' TURNO_ANTES='' TURNO_MIO='' PROPIO='' TOPE=''
DMG_EN_SALIDA='' IPA_EN_SALIDA='' DMG_FALLO='' IPA_FALLO='' IPHONE_AVISO=''
LOGO='' IDENTIFICADOR_SUYO='' EQUIPO_SUYO='' IPA='' DMG='' INSTALADA='' INSTALADA_NOTA='' IPHONE_NOTA='' MAC_NOTA=''

decir() { echo "$*"; }
parar() { # motivo…: no sale nada
  echo
  echo "NO HA SALIDO NADA. $*"
  exit 1
}

# --- Al acabar o al cortar ----------------------------------------------

soltar() {
  # El candado de probar.sh se deja como estaba: si estaba abandonado, probar.sh hará su limpieza.
  # Sólo si sigue siendo suyo: una versión vieja de probar.sh no lo respeta y se lo puede haber quitado.
  if [ -n "$TURNO_MIO" ] && [ "$(cat "$TURNO/pid" 2>/dev/null)" = $$ ]; then
    if [ -n "$TURNO_ANTES" ]; then echo "$TURNO_ANTES" >"$TURNO/pid"; rm -f "$TURNO/empaquetar"; else rm -rf "$TURNO"; fi
  fi
  TURNO_MIO=''
  if [ -n "$PROPIO" ]; then rm -rf "$EN_MARCHA"; PROPIO=''; fi
  rm -f "$SALIDA/.parcial-$$-"* 2>/dev/null
}

cortar() {
  trap '' TERM INT HUP
  if [ -n "$HIJO" ]; then
    kill -TERM -- "-$HIJO" 2>/dev/null
    sleep 1
    kill -KILL -- "-$HIJO" 2>/dev/null
  fi
  soltar
  echo
  echo "Cortado a mitad. No ha salido nada nuevo; vuelve a ejecutarlo cuando quieras."
  exit 130
}

# --- Comprobaciones del Mac ---------------------------------------------

usar_xcode() {
  xcodebuild -version >/dev/null 2>&1 && return
  if [ -d "$XCODE/Contents/Developer" ]; then export DEVELOPER_DIR="$XCODE/Contents/Developer"; fi
}

gigas_libres() {
  df -Pk "$HOME" 2>/dev/null |
    awk 'NR == 2 { for (i = 2; i <= NF; i++) if ($i ~ /%$/) n = int($(i - 1) / 1048576) } END { print n + 0 }'
}

comprobar_mac() {
  local version libre
  [ "$(uname -s)" = Darwin ] || parar "Esto sólo funciona en un Mac."
  usar_xcode
  version=$(xcodebuild -version 2>/dev/null | awk 'NR == 1 { print int($2) }')
  [ "${version:-0}" -ge 16 ] || parar "Falta Xcode 16 o posterior. Instálalo desde la App Store y ábrelo una vez."
  if ! xcodebuild -license check >/dev/null 2>&1 || ! xcodebuild -checkFirstLaunchStatus >/dev/null 2>&1; then
    parar "Falta terminar de preparar Xcode. Ábrelo, acepta la licencia y deja que instale lo que pida."
  fi
  command -v xcodegen >/dev/null 2>&1 || parar "Falta XcodeGen. Instálalo con: brew install xcodegen"
  libre=$(gigas_libres)
  [ "$libre" -ge "$MINIMO_GB" ] ||
    parar "Faltan $MINIMO_GB GB libres en el disco y hay $libre. Vacía la papelera o borra lo que no uses."
  # Una carpeta de trabajo que sea un enlace podría llevar a cualquier sitio.
  [ ! -L "$TRABAJO" ] || parar "$TRABAJO es un enlace; bórralo tú y vuelve a ejecutarlo."
}

# --- Candados ------------------------------------------------------------

vivo() { # pid patrón → ¿ese proceso sigue y es el que dice?
  [ -n "$1" ] && ps -p "$1" -o command= 2>/dev/null | grep -qE "$2"
}

coger_candados() {
  local pid avisado=''
  mkdir -p "$TRABAJO"
  if ! mkdir "$EN_MARCHA" 2>/dev/null; then
    pid=$(cat "$EN_MARCHA/pid" 2>/dev/null)
    vivo "$pid" 'empaquetar\.sh' && parar "Ya se está empaquetando en otra ventana. Espera a que acabe."
    # La vez anterior se cortó: lo compilado puede estar a medias.
    rm -rf "$EN_MARCHA" "$DERIVADOS"
    mkdir "$EN_MARCHA" || parar "No se puede escribir en $TRABAJO."
  fi
  echo $$ >"$EN_MARCHA/pid"
  PROPIO=1
  [ -d "${TURNO%/*}" ] || return 0 # las pruebas del MacBook no están instaladas
  while :; do
    if mkdir "$TURNO" 2>/dev/null; then
      echo $$ >"$TURNO/pid"
      touch "$TURNO/empaquetar" # por si se corta en seco: así se sabe que era suyo
      TURNO_MIO=1
      return 0
    fi
    pid=$(cat "$TURNO/pid" 2>/dev/null)
    [ -n "$pid" ] || { sleep 1; pid=$(cat "$TURNO/pid" 2>/dev/null); } # recién cogido, aún sin pid
    if vivo "$pid" 'probar\.sh ronda|empaquetar\.sh'; then
      if [ -z "$avisado" ]; then
        decir "El Mac está pasando las pruebas de un cambio. Se espera a que acabe para no compilar dos cosas a la vez;"
        decir "puede tardar hasta hora y media. Si tienes prisa: ~/Library/SaveTheMoney-pruebas/probar.sh pausar"
        avisado=1
      fi
      sleep "$LATIDO"
      continue
    fi
    # Abandonado: se usa y al acabar se deja igual. Si era de un empaquetar.sh cortado, se quita al acabar.
    [ -e "$TURNO/empaquetar" ] || TURNO_ANTES=${pid:-0}
    echo $$ >"$TURNO/pid"
    TURNO_MIO=1
    return 0
  done
}

# --- La configuración de la nube ----------------------------------------

valor() { # archivo clave → el último valor, con la URL escrita normal
  sed -n "s|^[[:space:]]*$2[[:space:]]*=[[:space:]]*||p" "$1" 2>/dev/null | tail -n 1 |
    sed -e 's|[[:space:]]*//.*$||' -e 's|/\$()/|//|g' -e 's|[[:space:]]*$||'
}

es_relleno() { case $1 in '' | *TU-PROYECTO* | pega-aqui* | TU_TEAM_ID | com.example.* | com.tu-nombre.*) return 0 ;; esac; return 1; }

# Qué es la clave, sin enseñarla nunca: publicable, secreta o desconocida.
tipo_de_clave() {
  case $1 in
    sb_publishable_*) echo publicable; return ;;
    sb_secret_*) echo secreta; return ;;
  esac
  CLAVE_A_MIRAR=$1 perl -MMIME::Base64 -e '
    my @p = split /\./, $ENV{CLAVE_A_MIRAR};
    exit print "desconocida\n" unless @p == 3;
    (my $b = $p[1]) =~ tr/-_/+\//;
    my $j = decode_base64($b . "=" x ((4 - length($b) % 4) % 4));
    print $j =~ /"role"\s*:\s*"anon"/ ? "publicable\n" : $j =~ /"role"\s*:\s*"service_role"/ ? "secreta\n" : "desconocida\n";'
}

# Qué impide usar esta URL y esta clave en la app instalada; nada si valen. Devuelve 2 si la clave es la secreta.
problema_nube() { # url clave
  local url=$1 host
  case $(tipo_de_clave "$2") in
    secreta) echo "la clave es la secreta (service_role), y esa nunca va en una app"; return 2 ;;
  esac
  case $url in
    '') echo "la URL de Supabase está vacía"; return 1 ;;
    https://*) ;;
    *) echo "la URL de Supabase ($url) no empieza por https://"; return 1 ;;
  esac
  host=${url#https://}
  host=${host%%[/:]*}
  case $host in
    localhost | *.local | 127.* | 0.0.0.0 | 10.* | 192.168.* | 172.1[6-9].* | 172.2[0-9].* | 172.3[01].* | \[* | '')
      echo "la URL de Supabase ($url) es la de un servidor de este ordenador o de tu red, no la de la nube"; return 1 ;;
  esac
  [ -n "$2" ] || { echo "falta la clave publicable de Supabase, y sin ella la app arrancaría en modo demostración"; return 1; }
  [ "$(tipo_de_clave "$2")" = publicable ] || { echo "la clave no parece la publicable de Supabase"; return 1; }
}

# Deja en URL, CLAVE, LOGO, IDENTIFICADOR_SUYO y EQUIPO_SUYO lo que diga su copia de trabajo, lo guardado o lo que conteste.
leer_nube() {
  local copia=${1:-} archivo='' url clave problema codigo
  if [ -z "$copia" ]; then
    # Si lo ejecuta desde su copia del proyecto. La carpeta personal puede ser un repositorio: se mira que sea este.
    copia=$(git rev-parse --show-toplevel 2>/dev/null)
    grep -qs '^name: SaveTheMoney' "$copia/project.yml" || copia=''
  fi
  if [ -z "$copia" ] && [ ! -e "$GUARDADO" ]; then
    printf '¿En qué carpeta está tu copia del proyecto? Arrástrala aquí y pulsa Intro (si no tienes, sólo Intro): '
    read -r copia || copia=''
    copia=$(echo "$copia" | sed -e "s/^[[:space:]'\"]*//" -e "s/[[:space:]'\"]*$//" -e 's/\\ / /g')
    echo
  fi
  if [ -n "$copia" ]; then
    [ -d "$copia" ] || parar "No encuentro la carpeta «$copia»."
    [ -e "$copia/Config/Secrets.xcconfig" ] && archivo="$copia/Config/Secrets.xcconfig"
  fi

  # De su archivo se conservan siempre el identificador, el equipo y el logo. Nunca se cambia.
  if [ -n "$archivo" ]; then
    LOGO=$(valor "$archivo" LOGO_DEV_TOKEN)
    IDENTIFICADOR_SUYO=$(valor "$archivo" STM_BUNDLE_ID)
    EQUIPO_SUYO=$(valor "$archivo" DEVELOPMENT_TEAM)
    url=$(valor "$archivo" SUPABASE_URL) clave=$(valor "$archivo" SUPABASE_ANON_KEY)
    es_relleno "$url" && url=''
    es_relleno "$clave" && clave=''
    codigo=0
    problema=$(problema_nube "${url%/}" "$clave") || codigo=$?
    [ "$codigo" != 2 ] || parar "En tu Config/Secrets.xcconfig, $problema: quítala de ahí y usa la publicable
(Supabase > Project Settings > API Keys, la «publishable» o la «anon»)."
    if [ "$codigo" = 0 ]; then
      usar_nube "$url" "$clave" "Config/Secrets.xcconfig de tu copia"
      return
    fi
    decir "Tu Config/Secrets.xcconfig vale para desarrollar, pero no para instalar: $problema. No se toca."
  fi
  if [ -e "$GUARDADO" ]; then
    url=$(valor "$GUARDADO" SUPABASE_URL) clave=$(valor "$GUARDADO" SUPABASE_ANON_KEY)
    if problema=$(problema_nube "$url" "$clave"); then
      usar_nube "$url" "$clave" "lo que contestaste la otra vez"
      return
    fi
    decir "Lo que contestaste la otra vez ya no vale: $problema."
  fi

  decir "Hacen falta dos datos de tu proyecto de Supabase en la nube (Project Settings > API Keys). Nunca la clave secreta (service_role)."
  printf 'URL del proyecto (https://….supabase.co): '
  read -r url || url=''
  printf 'Clave publicable («publishable» o «anon»; no se ve al pegarla): '
  read -rs clave || clave=''
  echo
  url=$(echo "$url" | tr -d '[:space:]') clave=$(echo "$clave" | tr -d '[:space:]')
  url=${url%/}
  if ! problema=$(problema_nube "$url" "$clave"); then
    parar "Con lo que has contestado, $problema. Sin la URL y la clave publicable de tu proyecto en la nube, la app no se conecta a tu cuenta, y no se hace a escondidas una app de demostración."
  fi
  (umask 077 && printf 'SUPABASE_URL = %s\nSUPABASE_ANON_KEY = %s\n' "$(echo "$url" | sed 's|//|/$()/|')" "$clave" >"$GUARDADO")
  usar_nube "$url" "$clave" "lo que has contestado, guardado para la próxima vez"
}

usar_nube() { # url clave de-dónde
  URL=${1%/} CLAVE=$2
  case ${LOGO:-} in pk_*) ;; *) LOGO='' ;; esac
  decir "Nube: $URL ($3)."
}

# --- Equipo de Apple e identificador --------------------------------------

# Las cuentas que Xcode tiene puestas: «equipo gratis|pago|? nombre» por línea. «?»: no se sabe de qué tipo es.
# No está comprobado dónde las guarda Xcode 16; si no las encuentra, elegir_equipo busca el equipo por otros sitios.
equipos() {
  defaults export com.apple.dt.Xcode - 2>/dev/null | perl -0777 -ne '
    my %visto;
    while (/<dict>((?:(?!<\/?dict>).)*?<key>teamID<\/key>(?:(?!<\/?dict>).)*)<\/dict>/sg) {
      my $d = $1;
      my ($id) = $d =~ /<key>teamID<\/key>\s*<string>([^<]+)</ or next;
      my ($nombre) = $d =~ /<key>teamName<\/key>\s*<string>([^<]*)</;
      my ($tipo_equipo) = $d =~ /<key>teamType<\/key>\s*<string>([^<]*)</;
      my $tipo = $d =~ /<key>isFreeProvisioningTeam<\/key>\s*(?:<true\/>|<integer>\s*1\s*<\/integer>)/ ? "gratis"
        : $d =~ /<key>isFreeProvisioningTeam<\/key>\s*(?:<false\/>|<integer>\s*0\s*<\/integer>)/ ? "pago"
        : ($nombre // "") =~ /\(Personal Team\)/ ? "gratis"
        : ($tipo_equipo // "") =~ /Company|Organi[sz]ation|In-House|Enterprise/i ? "pago"
        : "?";
      print "$id $tipo ", ($nombre // ""), "\n" unless $visto{$id}++;
    }'
}

# El equipo (OU) del primer certificado «Apple Development» del llavero.
equipo_del_llavero() {
  security find-certificate -a -c 'Apple Development' -p 2>/dev/null | openssl x509 -noout -subject 2>/dev/null |
    sed -n 's/.*OU *= *\([A-Z0-9]\{10\}\).*/\1/p' | head -n 1
}

# Por orden: la lista de Xcode, el DEVELOPMENT_TEAM de su Secrets.xcconfig y el certificado del llavero.
# CUENTA: gratis, pago, desconocida (hay equipo, pero no se sabe de qué tipo) o ninguna.
elegir_equipo() {
  local lista linea
  lista=$(equipos)
  EQUIPO='' CUENTA=ninguna NOMBRE_EQUIPO='' DE_DONDE=''
  if [ -n "$lista" ]; then
    if ! es_relleno "${EQUIPO_SUYO:-}" && linea=$(echo "$lista" | grep "^$EQUIPO_SUYO "); then
      :
    elif ! linea=$(echo "$lista" | grep -m 1 ' pago '); then
      linea=$(echo "$lista" | head -n 1)
    fi
    EQUIPO=$(echo "$linea" | cut -d ' ' -f 1)
    CUENTA=$(echo "$linea" | cut -d ' ' -f 2)
    NOMBRE_EQUIPO=$(echo "$linea" | cut -d ' ' -f 3-)
    DE_DONDE='las cuentas de Xcode'
    [ "$CUENTA" != '?' ] || CUENTA=desconocida
  elif ! es_relleno "${EQUIPO_SUYO:-}"; then
    EQUIPO=$EQUIPO_SUYO CUENTA=desconocida DE_DONDE='tu Config/Secrets.xcconfig'
  elif EQUIPO=$(equipo_del_llavero) && [ -n "$EQUIPO" ]; then
    CUENTA=desconocida DE_DONDE='tu certificado «Apple Development» del llavero'
  fi
  case $EQUIPO in *[!A-Za-z0-9]*) parar "El equipo de Apple «$EQUIPO» no vale: son 10 letras y números." ;; esac
}

# Siempre el mismo identificador, para que cada versión se instale encima de la anterior.
elegir_identificador() {
  local anterior
  anterior=$(cat "$TRABAJO/identificador" 2>/dev/null)
  if [ -n "${IDENTIFICADOR_SUYO:-}" ] && ! es_relleno "$IDENTIFICADOR_SUYO"; then
    IDENTIFICADOR=$IDENTIFICADOR_SUYO
  elif [ -n "$anterior" ]; then
    IDENTIFICADOR=$anterior
  else
    IDENTIFICADOR="com.savethemoney.u$(LC_ALL=C tr -dc 'a-z0-9' </dev/urandom | head -c 8)"
  fi
  case $IDENTIFICADOR in *[!A-Za-z0-9.-]* | .* | *.) parar "El identificador «$IDENTIFICADOR» no vale: sólo letras, números, puntos y guiones." ;; esac
  if [ -n "$anterior" ] && [ "$anterior" != "$IDENTIFICADOR" ]; then
    decir "Aviso: el identificador ha cambiado ($anterior → $IDENTIFICADOR). Se instalará como otra app, sin los datos de la anterior."
  fi
  echo "$IDENTIFICADOR" >"$TRABAJO/identificador"
}

# --- Pasos ---------------------------------------------------------------

ocultar() { # quita la clave de lo que se enseña
  CLAVE_A_OCULTAR=$CLAVE perl -pe 'BEGIN { $c = $ENV{CLAVE_A_OCULTAR} } s/\Q$c\E/[clave]/g if length $c'
}

# Cada paso en su propio grupo de procesos, para poder pararlo entero si se corta.
paso() { # nombre orden…
  local nombre=$1 salida=0 donde=$COPIA
  shift
  [ -d "$donde" ] || donde=$TRABAJO
  decir "· $nombre…"
  set -m
  (cd "$donde" && "$@") </dev/null >"$REGISTROS/$nombre.log" 2>&1 &
  HIJO=$!
  set +m
  # Con TOPE puesto, se para entero si se pasa. macOS no trae `timeout`: se cuentan segundos.
  if [ -n "$TOPE" ]; then
    local pasados=0
    while kill -0 "$HIJO" 2>/dev/null; do
      if [ "$pasados" -ge "$TOPE" ]; then
        kill -TERM -- "-$HIJO" 2>/dev/null
        sleep 1
        kill -KILL -- "-$HIJO" 2>/dev/null
        wait "$HIJO" 2>/dev/null
        HIJO=''
        echo "Se ha pasado del tope de $TOPE segundos." >>"$REGISTROS/$nombre.log"
        return 124
      fi
      sleep 1
      pasados=$((pasados + 1))
    done
  fi
  wait "$HIJO" || salida=$?
  HIJO=''
  return "$salida"
}

# Una línea que dice por qué ha fallado un paso: la primera de error, o la última del registro.
causa() { # nombre
  local linea
  linea=$(grep -E 'error:|fatal:|failed|FAILED|tope de' "$REGISTROS/$1.log" 2>/dev/null | head -n 1)
  [ -n "$linea" ] || linea=$(grep . "$REGISTROS/$1.log" 2>/dev/null | tail -n 1)
  echo "${linea:-no ha dejado nada en el registro}" | ocultar | sed 's/^[[:space:]]*//'
}

explicar() { # nombre → las líneas del error
  grep -E 'error:|fatal:|failed|FAILED|No profiles|No Accounts|[Nn]o devices' "$REGISTROS/$1.log" 2>/dev/null |
    head -n 6 | ocultar | sed 's/^/    /'
  decir "    Registro completo: $REGISTROS/$1.log"
}

git_copia() {
  git --git-dir="$COPIA/.git" --work-tree="$COPIA" -C "$COPIA" -c core.hooksPath=/dev/null "$@"
}

bajar_main() {
  if [ -L "$COPIA" ] || [ -L "$COPIA/.git" ] || [ ! -d "$COPIA/.git" ]; then
    rm -rf "$COPIA"
    git init -q "$COPIA" || return 1
  fi
  git_copia -c credential.helper= fetch -q --depth 1 "https://github.com/$REPO.git" main &&
    git_copia checkout -q --force --detach FETCH_HEAD &&
    git_copia clean -ffdxq
}

# Un corte a mitad puede dejar la copia inservible (p. ej. con .git/index.lock): se borra y se baja de cero, una vez.
bajar_con_reintento() {
  local paso_final='Bajar main' existia=''
  { [ -e "$COPIA" ] || [ -L "$COPIA" ]; } && existia=1
  if ! paso 'Bajar main' bajar_main; then
    if [ -n "$existia" ]; then
      decir "  La copia anterior no sirve: se borra y se baja de cero."
      rm -rf "$COPIA"
      paso_final='Bajar main de cero'
      paso "$paso_final" bajar_main && return 0
    fi
    explicar "$paso_final"
    parar "No se ha podido bajar main de GitHub. Git dice: $(causa "$paso_final")"
  fi
}

preparar_proyecto() {
  {
    echo "SUPABASE_URL = $(echo "$URL" | sed 's|//|/$()/|')"
    echo "SUPABASE_ANON_KEY = $CLAVE"
    echo "LOGO_DEV_TOKEN = $LOGO"
    echo "STM_BUNDLE_ID = $IDENTIFICADOR"
    echo "DEVELOPMENT_TEAM = $EQUIPO"
  } >"$COPIA/Config/Secrets.xcconfig" &&
    paso 'Preparar el proyecto' xcodegen generate
}

firma_de() { # app → developer-id | desarrollo | sin-identidad
  local datos
  datos=$(codesign -dvv "$1" 2>&1)
  case $datos in
    *'Authority=Developer ID Application'*) echo developer-id ;;
    *'Authority=Apple Development'*) echo desarrollo ;;
    *) echo sin-identidad ;;
  esac
}

opciones_de_exportar() { # método archivo
  cat >"$2" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>method</key><string>$1</string>
  <key>teamID</key><string>$EQUIPO</string>
  <key>signingStyle</key><string>automatic</string>
  <key>thinning</key><string>&lt;none&gt;</string>
</dict>
</plist>
PLIST
}

archivar() { # plataforma destino nombre-del-paso extra…
  local plataforma=$1 destino=$2 nombre=$3
  shift 3
  paso "$nombre" xcodebuild archive -project "$COPIA/SaveTheMoney.xcodeproj" -scheme SaveTheMoney \
    -configuration Release -destination "$destino" -derivedDataPath "$DERIVADOS" \
    -archivePath "$ARCHIVOS/$plataforma.xcarchive" CURRENT_PROJECT_VERSION="$NUMERO" "$@"
}

app_de() { ls -d "$ARCHIVOS/$1.xcarchive/Products/Applications/"*.app 2>/dev/null | head -n 1; }

# --- El Mac --------------------------------------------------------------

hacer_mac() {
  local app='' exportada
  MAC_FIRMA='' MAC_NOTA='' DMG=''
  if [ -n "$EQUIPO" ] && archivar mac 'generic/platform=macOS' 'Compilar para Mac' \
    -allowProvisioningUpdates DEVELOPMENT_TEAM="$EQUIPO" CODE_SIGN_STYLE=Automatic; then
    app=$(app_de mac)
  elif {
    [ -z "$EQUIPO" ] || decir "  Con tu equipo de Apple no ha salido; se prueba sin firma de Apple."
    archivar mac 'generic/platform=macOS' 'Compilar para Mac sin firma de Apple' \
      CODE_SIGN_IDENTITY=- CODE_SIGN_STYLE=Manual DEVELOPMENT_TEAM=
  }; then
    app=$(app_de mac)
  else
    explicar 'Compilar para Mac sin firma de Apple'
    MAC_NOTA="no se ha podido compilar la app de Mac"
    return 1
  fi
  [ -n "$app" ] || { MAC_NOTA="Xcode no ha dejado la app en el archivo"; return 1; }

  # Con Developer ID (sólo cuenta de pago), se exporta firmada para fuera de la App Store.
  if [ "$CUENTA" = pago ] || [ "$CUENTA" = desconocida ]; then
    opciones_de_exportar developer-id "$ARCHIVOS/mac-opciones.plist"
    if paso 'Firmar con Developer ID' xcodebuild -exportArchive -archivePath "$ARCHIVOS/mac.xcarchive" \
      -exportPath "$ARCHIVOS/mac-exportada" -exportOptionsPlist "$ARCHIVOS/mac-opciones.plist" -allowProvisioningUpdates; then
      exportada=$(ls -d "$ARCHIVOS/mac-exportada/"*.app 2>/dev/null | head -n 1)
      [ -z "$exportada" ] || app=$exportada
    else
      decir "  Sin Developer ID: la app va con la firma de desarrollo."
    fi
  fi
  MAC_FIRMA=$(firma_de "$app")
  [ "$MAC_FIRMA" = developer-id ] || MAC_NOTA="sin notarizar: hace falta Developer ID, que sólo da la cuenta de pago de Apple"

  mkdir -p "$ARCHIVOS/dmg"
  ditto "$app" "$ARCHIVOS/dmg/$(basename "$app")" && ln -s /Applications "$ARCHIVOS/dmg/Aplicaciones" || return 1
  DMG="$ARCHIVOS/$NOMBRE.dmg"
  if ! paso 'Hacer el DMG' hdiutil create -volname 'Save the Money' -srcfolder "$ARCHIVOS/dmg" -ov -format UDZO "$DMG"; then
    explicar 'Hacer el DMG'
    MAC_NOTA="hdiutil no ha podido hacer el DMG" DMG=''
    return 1
  fi
  [ "$MAC_FIRMA" = developer-id ] || return 0

  local identidad
  identidad=$(codesign -dvv "$app" 2>&1 | sed -n 's/^Authority=\(Developer ID Application.*\)/\1/p' | head -n 1)
  paso 'Firmar el DMG' codesign --sign "$identidad" --timestamp "$DMG" || { MAC_NOTA="sin notarizar: no se ha podido firmar el DMG"; return 0; }
  if ! xcrun notarytool history --keychain-profile "$NOTARIO" >/dev/null 2>&1; then
    MAC_NOTA="sin notarizar: falta guardar tu acceso al servicio de Apple. Una vez, en Terminal:
    xcrun notarytool store-credentials $NOTARIO --apple-id <tu Apple ID> --team-id $EQUIPO
  (pide una contraseña de app de account.apple.com). Después vuelve a ejecutar esto."
    return 0
  fi
  if paso 'Notarizar' xcrun notarytool submit "$DMG" --keychain-profile "$NOTARIO" --wait &&
    grep -q 'status: Accepted' "$REGISTROS/Notarizar.log" &&
    paso 'Grapar la notarización' xcrun stapler staple "$DMG"; then
    MAC_FIRMA=notarizada
  else
    explicar 'Notarizar'
    MAC_NOTA="sin notarizar: Apple no la ha aceptado"
  fi
}

# --- El iPhone -----------------------------------------------------------

# Deja en $ARCHIVOS/iphone el primer iPhone conectado y emparejado: «udid identificador nombre». Vacío si no hay.
iphone_conectado() {
  local json="$ARCHIVOS/dispositivos.json" salida=0
  TOPE=$TOPE_LISTA
  : >"$ARCHIVOS/iphone"
  paso 'Buscar el iPhone' xcrun devicectl list devices --json-output "$json" || salida=$?
  TOPE=''
  if [ "$salida" = 124 ]; then
    IPHONE_AVISO="el iPhone no ha respondido en $TOPE_LISTA segundos. Desbloquéalo y vuelve a ejecutar esto"
    return 0
  fi
  [ "$salida" = 0 ] || return 0
  perl -MJSON::PP -0777 -ne '
    my $d = eval { decode_json($_) } or exit;
    for my $x (@{ $d->{result}{devices} || [] }) {
      my $h = $x->{hardwareProperties} || {}; my $c = $x->{connectionProperties} || {};
      next unless ($h->{platform} // "") eq "iOS" && ($c->{pairingState} // "") eq "paired";
      next unless ($c->{transportType} // "") eq "wired" || ($c->{tunnelState} // "") eq "connected";
      print join(" ", $h->{udid} // "", $x->{identifier} // "", $x->{deviceProperties}{name} // "iPhone"), "\n";
      last;
    }' "$json" >"$ARCHIVOS/iphone"
}

hacer_iphone() {
  local destino='generic/platform=iOS' registro='' metodos metodo ipa
  IPA='' IPHONE_NOTA='' INSTALADA=''
  if [ -z "$EQUIPO" ]; then
    IPHONE_NOTA="no encuentro ninguna cuenta de Apple en Xcode, y sin ella no se puede firmar una app de iPhone"
    return 1
  fi
  decir "Ahora el iPhone: tenlo conectado por cable y desbloqueado hasta que acabe."
  iphone_conectado
  IPHONE=$(cat "$ARCHIVOS/iphone")
  if [ -n "$IPHONE" ]; then
    # Con el iPhone conectado, Xcode lo da de alta en tu equipo si hace falta.
    destino="platform=iOS,id=$(echo "$IPHONE" | cut -d ' ' -f 1)"
    registro=-allowProvisioningDeviceRegistration
    decir "  iPhone conectado: $(echo "$IPHONE" | cut -d ' ' -f 3-)."
  fi
  local compilado=0 nombre='Compilar para iPhone'
  [ -z "$IPHONE" ] || TOPE=$TOPE_COMPILAR
  # shellcheck disable=SC2086 # $registro puede estar vacío
  archivar iphone "$destino" "$nombre" -allowProvisioningUpdates $registro \
    DEVELOPMENT_TEAM="$EQUIPO" CODE_SIGN_STYLE=Automatic || compilado=$?
  TOPE=''
  # Con el destino del iPhone puede fallar o quedarse esperando a que se desbloquee: una vez más, sin él.
  if [ "$compilado" != 0 ] && [ -n "$IPHONE" ]; then
    if [ "$compilado" = 124 ]; then
      IPHONE_AVISO="el iPhone no ha respondido mientras se compilaba. Desbloquéalo y vuelve a ejecutar esto"
      decir "  El iPhone no responde: se compila sin él."
    else
      decir "  Con el iPhone como destino no ha salido: se compila sin él."
    fi
    rm -rf "$ARCHIVOS/iphone.xcarchive"
    nombre='Compilar para iPhone sin el iPhone'
    compilado=0
    archivar iphone 'generic/platform=iOS' "$nombre" -allowProvisioningUpdates \
      DEVELOPMENT_TEAM="$EQUIPO" CODE_SIGN_STYLE=Automatic || compilado=$?
  fi
  if [ "$compilado" != 0 ]; then
    if grep -qE '[Nn]o devices|has no devices|[Rr]egister a device|no devices registered' "$REGISTROS/$nombre.log"; then
      IPHONE_NOTA="tu equipo de Apple aún no conoce tu iPhone. Conéctalo por cable, desbloquéalo y vuelve a ejecutar esto"
    else
      explicar "$nombre"
      IPHONE_NOTA="no se ha podido compilar ni firmar la app de iPhone"
    fi
    return 1
  fi

  case $CUENTA in
    gratis) metodos=debugging ;;
    *) metodos='release-testing debugging' ;;
  esac
  for metodo in $metodos; do
    opciones_de_exportar "$metodo" "$ARCHIVOS/iphone-$metodo.plist"
    if paso "Exportar el IPA ($metodo)" xcodebuild -exportArchive -archivePath "$ARCHIVOS/iphone.xcarchive" \
      -exportPath "$ARCHIVOS/ipa-$metodo" -exportOptionsPlist "$ARCHIVOS/iphone-$metodo.plist" -allowProvisioningUpdates; then
      ipa=$(ls "$ARCHIVOS/ipa-$metodo/"*.ipa 2>/dev/null | head -n 1)
      if [ -n "$ipa" ]; then IPA=$ipa; break; fi
    fi
  done
  if [ -z "$IPA" ]; then
    explicar "Exportar el IPA ($metodo)"
    if [ "$CUENTA" = gratis ]; then
      IPHONE_NOTA="con la cuenta gratuita de Apple, Xcode no deja exportar un IPA"
    else
      IPHONE_NOTA="Xcode no ha podido exportar el IPA con tu cuenta"
    fi
  fi

  # Con la cuenta gratuita, o si no se sabe cuál es, o si no hay IPA, se instala directamente en el iPhone conectado.
  if [ -n "$IPHONE" ] && { [ "$CUENTA" != pago ] || [ -z "$IPA" ]; }; then
    local instalado=0
    TOPE=$TOPE_INSTALAR
    paso 'Instalar en el iPhone' xcrun devicectl device install app --device "$(echo "$IPHONE" | cut -d ' ' -f 2)" "$(app_de iphone)" ||
      instalado=$?
    TOPE=''
    if [ "$instalado" = 0 ]; then
      INSTALADA=$(echo "$IPHONE" | cut -d ' ' -f 3-)
    elif [ "$instalado" = 124 ]; then
      INSTALADA_NOTA="el iPhone no ha respondido en $TOPE_INSTALAR segundos. Desbloquéalo, déjalo con la pantalla encendida y vuelve a ejecutar esto"
    else
      explicar 'Instalar en el iPhone'
      INSTALADA_NOTA="no se ha podido instalar en el iPhone. Mira en el iPhone los pasos de abajo y vuelve a ejecutarlo"
    fi
  fi
  [ -n "$IPA" ]
}

# Cuándo caduca la firma, leído del perfil que va dentro: «DD/MM/AAAA». Vacío si no se puede leer.
caducidad() { # app | ipa
  local perfil="$ARCHIVOS/perfil.mobileprovision"
  rm -f "$perfil"
  case $1 in
    *.ipa) unzip -p "$1" 'Payload/*.app/embedded.mobileprovision' >"$perfil" 2>/dev/null ;;
    *) cp "$1/embedded.mobileprovision" "$perfil" 2>/dev/null ;;
  esac
  [ -s "$perfil" ] || return 0
  security cms -D -i "$perfil" 2>/dev/null | tr -d '\n\t' |
    sed -n 's|.*<key>ExpirationDate</key> *<date>\([0-9]\{4\}\)-\([0-9]\{2\}\)-\([0-9]\{2\}\)T.*|\3/\2/\1|p'
}

# --- Entregar -------------------------------------------------------------

# El número más alto usado: el guardado o el de los archivos de la carpeta de salida, aunque se borre la de trabajo.
numero_mas_alto() {
  { cat "$TRABAJO/numero" 2>/dev/null
    ls "$SALIDA" 2>/dev/null | sed -n -E 's/^Save the Money .* \(([0-9]+)\)\.(dmg|ipa)$/\1/p'
    echo 0
  } | grep -E '^[0-9]+$' | sort -n | tail -n 1
}

# Copia a Descargas sin sustituir nunca un archivo que ya esté. Si no puede, deja el motivo en ENTREGA_FALLO.
entregar() { # archivo nombre-final
  local parcial="$SALIDA/.parcial-$$-$2" libre tamano error
  ENTREGA_FALLO=''
  if ! mkdir -p "$SALIDA" 2>/dev/null || [ ! -d "$SALIDA" ]; then
    ENTREGA_FALLO="no se puede crear la carpeta $SALIDA"
  elif [ ! -w "$SALIDA" ]; then
    ENTREGA_FALLO="no hay permiso para escribir en $SALIDA"
  elif [ -e "$SALIDA/$2" ]; then
    ENTREGA_FALLO="ya hay un archivo «$2» en $SALIDA, y no se sustituye"
  else
    libre=$(df -Pk "$SALIDA" 2>/dev/null | awk 'NR == 2 { for (i = 2; i <= NF; i++) if ($i ~ /%$/) n = $(i - 1) } END { print n + 0 }')
    tamano=$(du -sk "$1" 2>/dev/null | awk '{ print $1 + 0 }')
    if [ "${libre:-0}" -lt "${tamano:-0}" ]; then
      ENTREGA_FALLO="no queda espacio en el disco de Descargas (hacen falta $tamano KB y hay $libre)"
    elif ! error=$(cp -R "$1" "$parcial" 2>&1); then
      rm -rf "$parcial"
      ENTREGA_FALLO="no se ha podido copiar ($(echo "$error" | head -n 1))"
    elif ! mv -n "$parcial" "$SALIDA/$2" 2>/dev/null || [ -e "$parcial" ]; then
      rm -rf "$parcial"
      ENTREGA_FALLO="ya hay un archivo «$2» en $SALIDA, y no se sustituye"
    fi
  fi
  [ -z "$ENTREGA_FALLO" ] || ENTREGA_FALLO="$ENTREGA_FALLO. El archivo ha quedado en $1; cópialo antes de volver a ejecutar esto"
  [ -z "$ENTREGA_FALLO" ]
}

version_de_macos() { sw_vers -productVersion 2>/dev/null | cut -d . -f 1; }

contar_mac() {
  case $MAC_FIRMA in
    notarizada) decir "Mac: firmada con Developer ID y notarizada. Se abre sin avisos." ;;
    *)
      decir "Mac: $([ "$MAC_FIRMA" = developer-id ] && echo 'firmada con Developer ID, ')sin notarizar${MAC_NOTA:+ (${MAC_NOTA#sin notarizar: })}."
      decir "  En este Mac lo normal es que se abra sin aviso, porque el DMG no viene de internet. Si la copias a otro Mac,"
      decir "  o macOS dice «Apple no ha podido verificar que «Save the Money» no contenga software malicioso»:"
      if [ "$(version_de_macos)" -ge 15 ] 2>/dev/null; then
        decir "  pulsa «Aceptar», abre Ajustes del Sistema > Privacidad y seguridad, baja hasta Seguridad, pulsa"
        decir "  «Abrir igualmente» junto a Save the Money y confirma con tu contraseña. Sólo hace falta la primera vez."
      else
        decir "  en Aplicaciones, haz clic con la tecla Control pulsada sobre Save the Money, elige «Abrir» y confirma."
        decir "  Sólo hace falta la primera vez."
      fi
      [ "$MAC_FIRMA" != sin-identidad ] ||
        decir "  Va sin firma de Apple: si al entrar no recuerda la sesión, pon tu Apple ID en Xcode (Ajustes > Cuentas) y repítelo."
      ;;
  esac
}

contar_iphone() {
  local fecha='' caduca=''
  [ -z "$IPA" ] || fecha=$(caducidad "$IPA")
  [ -n "$fecha" ] || [ -z "$INSTALADA" ] || fecha=$(caducidad "$(app_de iphone)")
  [ -z "$fecha" ] || caduca=" Esta firma caduca el $fecha."
  case $CUENTA in
    gratis)
      decir "iPhone (cuenta gratuita de Apple): la app dura 7 días desde que se firma.$caduca Después no abre; los datos siguen"
      decir "  en la nube y en el iPhone. Para renovarla, conecta el iPhone por cable y vuelve a ejecutar esto: se instala encima."
      decir "  La cuenta gratuita deja 3 apps tuyas por iPhone. La app no usa nada que esa cuenta no permita."
      ;;
    pago) decir "iPhone (cuenta de pago): el IPA se instala en los dispositivos dados de alta en tu equipo, durante un año.$caduca" ;;
    desconocida)
      decir "iPhone (equipo $EQUIPO, de $DE_DONDE): no sé si tu cuenta de Apple es la gratuita o la de pago."
      if [ -n "$fecha" ]; then
        decir "  La firma caduca el $fecha: ese día la app deja de abrir. Para renovarla, conecta el iPhone y vuelve a ejecutar esto."
      else
        decir "  No he podido leer cuándo caduca la firma: con la cuenta gratuita, a los 7 días; con la de pago, al año."
      fi
      ;;
    ninguna)
      decir "iPhone: no hay IPA porque no encuentro ninguna cuenta de Apple en Xcode. Para tenerlo, una vez:"
      decir "  1. Abre Xcode > Ajustes > Cuentas. Si no está tu Apple ID, pulsa + y entra con él (vale la gratuita)."
      decir "  2. Conecta el iPhone por cable, desbloquéalo y, si pregunta, pulsa «Confiar» en este ordenador."
      decir "  3. Vuelve a ejecutar esto con el iPhone conectado."
      return
      ;;
  esac
  if [ -n "$IPA" ]; then
    decir "  Para instalar el IPA: conecta el iPhone, ábrelo en el Finder (barra lateral) y arrastra el IPA a su ventana."
  fi
  if [ -z "$INSTALADA" ]; then
    decir "  En el iPhone, la primera vez: conéctalo por cable, desbloquéalo y pulsa «Confiar»; activa Ajustes > Privacidad"
    decir "  y seguridad > Modo de desarrollador (sale tras conectarlo a este Mac; pide reiniciar)."
  fi
  decir "  Al abrirla la primera vez, si dice «Desarrollador no fiable»: Ajustes > General > VPN y gestión de dispositivos >"
  decir "  tu Apple ID > Confiar."
}

# --- Todo ----------------------------------------------------------------

main() {
  local version
  trap cortar TERM INT HUP
  trap soltar EXIT
  comprobar_mac
  coger_candados
  rm -rf "$ARCHIVOS" "$REGISTROS"
  mkdir -p "$ARCHIVOS" "$REGISTROS"
  caffeinate -i -w $$ >/dev/null 2>&1 &

  leer_nube "${1:-}"
  elegir_equipo
  elegir_identificador
  case $CUENTA in
    gratis) decir "Cuenta de Apple: gratuita, equipo $EQUIPO${NOMBRE_EQUIPO:+ ($NOMBRE_EQUIPO)}." ;;
    pago) decir "Cuenta de Apple: de pago, equipo $EQUIPO${NOMBRE_EQUIPO:+ ($NOMBRE_EQUIPO)}." ;;
    desconocida) decir "Cuenta de Apple: equipo $EQUIPO, de $DE_DONDE; no sé si es la gratuita o la de pago." ;;
    ninguna) decir "Cuenta de Apple: no encuentro ninguna en Xcode." ;;
  esac
  decir "Identificador de la app: $IDENTIFICADOR."

  bajar_con_reintento
  version=$(sed -n 's/^ *MARKETING_VERSION: *"\{0,1\}\([0-9.]*\)"\{0,1\} *$/\1/p' "$COPIA/project.yml" | head -n 1)
  NUMERO=$(($(numero_mas_alto) + 1))
  echo "$NUMERO" >"$TRABAJO/numero"
  NOMBRE="Save the Money ${version:-0} ($NUMERO)"
  decir "Versión: ${version:-0} ($NUMERO), de main en $(git_copia rev-parse --short HEAD)."
  preparar_proyecto || { explicar 'Preparar el proyecto'; parar "XcodeGen no ha podido generar el proyecto."; }

  hacer_mac
  # El DMG va a Descargas en cuanto está hecho: nada de lo que pase con el iPhone lo deja sin él.
  if [ -n "$DMG" ]; then
    if entregar "$DMG" "$NOMBRE.dmg"; then DMG_EN_SALIDA=1; else DMG_FALLO=$ENTREGA_FALLO; fi
  fi
  hacer_iphone
  if [ -n "$IPA" ]; then
    if entregar "$IPA" "$NOMBRE.ipa"; then IPA_EN_SALIDA=1; else IPA_FALLO=$ENTREGA_FALLO; fi
  fi
  [ -n "$DMG$IPA$INSTALADA" ] || parar "${MAC_NOTA:-}${IPHONE_NOTA:+. iPhone: $IPHONE_NOTA}."
  [ -z "$DMG_EN_SALIDA$IPA_EN_SALIDA" ] || open "$SALIDA" 2>/dev/null

  echo
  [ -z "$DMG" ] || contar_mac
  contar_iphone
  [ -z "$INSTALADA" ] || decir "Instalada en el iPhone «$INSTALADA»."
  [ -z "${INSTALADA_NOTA:-}" ] || decir "iPhone: $INSTALADA_NOTA."
  [ -z "$IPHONE_AVISO" ] || decir "iPhone: $IPHONE_AVISO."
  echo
  local fin="En $SALIDA:"
  if [ -n "$DMG_EN_SALIDA" ]; then
    fin="$fin sale el DMG"
    [ "$MAC_FIRMA" = notarizada ] || fin="$fin (sin notarizar)"
  elif [ -n "$DMG_FALLO" ]; then fin="$fin NO está el DMG: $DMG_FALLO"
  else fin="$fin NO sale el DMG (${MAC_NOTA:-error})"; fi
  if [ -n "$IPA_EN_SALIDA" ]; then fin="$fin y sale el IPA."
  elif [ -n "$IPA_FALLO" ]; then fin="$fin; NO está el IPA: $IPA_FALLO."
  else fin="$fin; NO sale el IPA: ${IPHONE_NOTA:-error}."; fi
  [ -z "$INSTALADA" ] || [ -n "$IPA" ] || fin="$fin En su lugar, la app está instalada en el iPhone."
  decir "$fin"
}

main "$@"
