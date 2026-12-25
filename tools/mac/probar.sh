#!/bin/bash
# Prueba en este Mac los cambios de Save the Money y publica el resultado en GitHub.
# Lo instala tools/mac/instalar.sh; la guía es docs/pruebas-en-mac.md.
# Uso: probar.sh ronda | estado | ahora | pausar | seguir | repetir <número de PR | main> | comprobar
#
# Sólo prueba `main` y los PR abiertos por el dueño desde una rama de este repositorio: nunca un fork ni Dependabot.
# Tiene que funcionar con el bash 3.2 y las herramientas BSD de macOS.
set -u

REPO=juanmigueldrt/save-the-money
CONTEXTO='MacBook (iOS y macOS)'
MARCA='<!-- macbook-ios-macos -->'
SIMULADOR='Save the Money (pruebas)'
SERVICIO=savethemoney.pruebas
PROBANDO='Probando en el MacBook'
NO_PUEDE='El MacBook no puede probar'

BASE="${HOME:?}/Library/SaveTheMoney-pruebas"
COPIA="$BASE/repo"
DERIVADOS="$BASE/DerivedData"
REGISTROS="$BASE/registros"
PAUSA="$BASE/pausa"
TURNO="$BASE/turno"

LIMITE=${STM_PRUEBAS_LIMITE:-5400}   # segundos para probar un commit entero
XCODE=${STM_PRUEBAS_XCODE:-/Applications/Xcode.app}
MINIMO_GB=15                         # espacio libre para empezar; estimación, sin medir en un Mac
LATIDO=${STM_PRUEBAS_LATIDO:-2}      # cada cuánto se mira si ha terminado un paso

# El mismo entorno desde la terminal que desde launchd, que no lee el perfil de la terminal. Así, lo que se comprueba
# al instalar vale después. «ruta» la escribe el instalador: las carpetas donde encontró gh y XcodeGen.
RUTA=${STM_PRUEBAS_RUTA:-$(cat "$BASE/ruta" 2>/dev/null)}
export PATH="${STM_PRUEBAS_PATH:-/usr/bin:/bin:/usr/sbin:/sbin}:/opt/homebrew/bin:/usr/local/bin${RUTA:+:$RUTA}"
CLAVE_EN_TERMINAL=${GH_TOKEN:-${GITHUB_TOKEN:-}}
CLAVE_EN_TERMINAL=${CLAVE_EN_TERMINAL:+sí} # sólo si la hay; la clave no se usa ni se guarda
unset GH_TOKEN GITHUB_TOKEN GH_HOST GH_REPO GH_DEBUG GH_CONFIG_DIR XDG_CONFIG_HOME DEVELOPER_DIR
export GH_PROMPT_DISABLED=1 GH_NO_UPDATE_NOTIFIER=1 GIT_TERMINAL_PROMPT=0
# Si el dueño tiene git puesto para usar SSH con GitHub, que falle en vez de quedarse preguntando.
export GIT_SSH_COMMAND='ssh -o BatchMode=yes -o ConnectTimeout=20'
# Ningún git de aquí, tampoco los que lancen swift o xcodebuild, busca un repositorio por encima de esta carpeta:
# la carpeta personal puede ser uno.
export GIT_CEILING_DIRECTORIES="$BASE"
unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE GIT_OBJECT_DIRECTORY GIT_COMMON_DIR

anotar() { echo "$(date '+%d/%m/%Y %H:%M:%S') $*"; }

# --- El Mac -------------------------------------------------------------

# Si las herramientas activas no son las de Xcode, se usa Xcode sin tocar el ajuste del Mac (pediría sudo).
usar_xcode() {
  xcodebuild -version >/dev/null 2>&1 && return
  if [ -d "$XCODE/Contents/Developer" ]; then
    export DEVELOPER_DIR="$XCODE/Contents/Developer"
  fi
}

gigas_libres() {
  local carpeta=$BASE
  [ -d "$carpeta" ] || carpeta=$HOME # antes de instalar
  df -Pk "$carpeta" 2>/dev/null |
    awk 'NR == 2 { for (i = 2; i <= NF; i++) if ($i ~ /%$/) n = int($(i - 1) / 1048576) } END { print n + 0 }'
}

# Dice en claro qué falta. Devuelve 1 si no se puede probar.
# Lo que va entre FALTA y el primer punto se publica en GitHub: corto y sin nada de este Mac.
comprobar() {
  local falta=0 version libre permiso
  usar_xcode
  version=$(xcodebuild -version 2>/dev/null | awk 'NR == 1 { print int($2) }')
  if [ "${version:-0}" -lt 16 ]; then
    echo "FALTA  Xcode 16 o posterior. Instálalo desde la App Store y ábrelo una vez."
    falta=1
  elif ! xcodebuild -license check >/dev/null 2>&1 || ! xcodebuild -checkFirstLaunchStatus >/dev/null 2>&1; then
    echo "FALTA  terminar de preparar Xcode. Ábrelo, acepta la licencia y deja que instale lo que pida."
    falta=1
  else
    echo "BIEN   Xcode $version"
    if xcrun simctl list devices available 2>/dev/null | grep -q -e '^ *iPhone' -e "^ *$SIMULADOR ("; then
      echo "BIEN   Simulador de iPhone"
    else
      echo "FALTA  un simulador de iPhone. Descárgalo con: xcodebuild -downloadPlatform iOS (ocupa varios gigas)"
      falta=1
    fi
  fi
  if command -v xcodegen >/dev/null 2>&1; then
    echo "BIEN   XcodeGen"
  else
    echo "FALTA  XcodeGen. Instálalo con: brew install xcodegen"
    falta=1
  fi
  if ! command -v gh >/dev/null 2>&1; then
    echo "FALTA  gh, el programa de GitHub. Instálalo con: brew install gh"
    falta=1
  elif ! permiso=$(gh api "repos/$REPO" --jq .permissions.admin 2>&1); then
    if [ -n "$CLAVE_EN_TERMINAL" ]; then
      echo "FALTA  entrar en GitHub. Esta terminal usa una clave de GH_TOKEN o GITHUB_TOKEN, que no existe cuando el programa trabaja solo. Hazlo con: env -u GH_TOKEN -u GITHUB_TOKEN gh auth login"
    else
      echo "FALTA  entrar en GitHub (o no hay internet). Hazlo con: gh auth login"
    fi
    echo "       gh dice: $(echo "$permiso" | sed 's/^{.*}//' | grep . | head -n 1)"
    falta=1
  elif [ "$permiso" != true ]; then
    echo "FALTA  que gh use la cuenta del dueño. Es la de $REPO; entra con ella: gh auth login"
    falta=1
  else
    echo "BIEN   Sesión de GitHub"
  fi
  libre=$(gigas_libres)
  if [ "$libre" -lt "$MINIMO_GB" ]; then
    echo "FALTA  $MINIMO_GB GB libres en el disco. Hay $libre. Vacía la papelera o borra lo que no uses."
    falta=1
  else
    echo "BIEN   Espacio en el disco: $libre GB libres"
  fi
  return "$falta"
}

# --- GitHub -------------------------------------------------------------

# Una línea «número:commit» por cada rama que se puede probar; `main` va al final.
candidatos() {
  gh api --paginate "repos/$REPO/pulls?state=open&sort=updated&direction=desc&per_page=100" --jq '
    .[]
    | select(.head.repo.full_name == .base.repo.full_name)
    | select(.user.login == .base.repo.owner.login and .user.type == "User")
    | select(.head.ref | startswith("dependabot/") | not)
    | "\(.number):\(.head.sha)"' || return 1
  gh api "repos/$REPO/branches/main" --jq '"main:\(.commit.sha)"'
}

estado_de() { # commit → «estado descripción»
  gh api "repos/$REPO/commits/$1/status?per_page=100" \
    --jq "[.statuses[] | select(.context == \"$CONTEXTO\")][0] // {state: \"ninguno\"}
      | \"\(.state) \(.description // \"\")\""
}

publicar() { # commit estado descripción
  local intento
  for intento in 1 2 3 4 5; do
    gh api --method POST "repos/$REPO/statuses/$1" -f state="$2" -f context="$CONTEXTO" \
      -f description="$3" >/dev/null && return 0
    [ "$intento" = 5 ] || sleep $((LATIDO * 5))
  done
  return 1
}

# Que en GitHub se vea por qué no se prueba. Sólo si no lo dice ya: la ronda se repite cada dos minutos.
explicar_espera() { # commit descripción-actual motivo
  [ "$2" != "$3" ] || return 0
  anotar "$1: $3"
  publicar "$1" pending "$3"
}

# Un solo comentario por PR, que se actualiza. Si todo va bien y no había ninguno, no se crea.
comentar() { # número archivo estado
  local id
  id=$(gh api --paginate "repos/$REPO/issues/$1/comments?per_page=100" --jq "
    .[] | select(.user.login == \"${REPO%%/*}\") | select(.body | startswith(\"$MARCA\")) | .id") || return 1
  id=$(echo "$id" | head -n 1)
  if [ -n "$id" ]; then
    gh api --method PATCH "repos/$REPO/issues/comments/$id" -F body=@"$2" >/dev/null
  elif [ "$3" = failure ]; then
    gh api --method POST "repos/$REPO/issues/$1/comments" -F body=@"$2" >/dev/null
  fi
}

# Las líneas de un registro que explican el fallo, sin nada que identifique al Mac ni a su dueño.
resumir() { # registro
  OCULTAR=$({ id -un; id -F; basename "$HOME"; hostname; hostname -s
    scutil --get ComputerName; scutil --get LocalHostName; } 2>/dev/null)
  export OCULTAR BASE
  LC_ALL=C perl -e '
    my @ocultar = sort { length $b <=> length $a } grep { length > 2 } split /\n/, $ENV{OCULTAR};
    my (@todas, @utiles, %vista, $lista);
    while (my $l = <>) {
      chomp $l;
      $l =~ s/\e\[[0-9;]*[A-Za-z]//g;
      $l =~ s/[\x00-\x08\x0b-\x1f]//g;
      $l =~ s/(?:\/private)?\Q$ENV{BASE}\E\/repo\///g;
      $l =~ s/\Q$ENV{BASE}\E/[pruebas]/g;
      $l =~ s/\Q$ENV{HOME}\E/~/g;
      $l =~ s/\/(Users|Volumes)\/[^\/\s:"]+/\/$1\/[oculto]/g;
      $l =~ s/\/var\/folders\/[^\/\s]+\/[^\/\s]+/[temporal]/g;
      $l =~ s/\b(gh[a-z]_|github_pat_|sb_|sbp_|eyJ)[A-Za-z0-9_.-]{10,}/[oculto]/g;
      $l =~ s/\b(id|name):[^,}]+/$1:[oculto]/g if $l =~ /platform:/;
      $l =~ s/\b[0-9A-Fa-f]{8}-(?:[0-9A-Fa-f]{4,}-?){1,4}\b/[id]/g;
      $l =~ s/[\w.+-]+\@[\w-]+\.[\w.-]+/[correo]/g;
      $l =~ s/\b\d{1,3}(?:\.\d{1,3}){3}\b/[ip]/g;
      $l =~ s/\b(?:[0-9a-f]{1,4}:){4,7}[0-9a-f]{1,4}\b/[ip]/gi;
      $l =~ s/\b[0-9a-f]{1,4}(?::[0-9a-f]{1,4})*::[0-9a-f:]*[0-9a-f]\b/[ip]/gi;
      $l =~ s/(?<![A-Za-z0-9])\Q$_\E(?![A-Za-z0-9])/[oculto]/gi for @ocultar;
      $l =~ s/```/'"'''"'/g;
      $l = substr($l, 0, 300);
      next unless $l =~ /\S/;
      push @todas, $l;
      $lista = 0 if $l !~ /^\s/;
      $lista = 1 if $l =~ /^Failing tests:/;
      push @utiles, $l if !$vista{$l}++ && ($lista || $l =~
        /error:|fatal|\bfailed\b|\*\* .* FAILED|is not installed|Restarting after|Se ha pasado del tiempo/i);
    }
    my @salida = @utiles ? @utiles : @todas;
    # Lo primero suele ser la causa y lo último, el recuento.
    @salida = (@salida[0 .. 29], "[...]", @salida[-10 .. -1]) if @utiles && @salida > 40;
    @salida = @salida[-40 .. -1] if @salida > 41;
    print "$_\n" for @salida;
  ' "$1"
}

# --- Un paso, con límite de tiempo --------------------------------------

HIJO=
RESTANTE=0
FALLOS=
CORTADO=

# Para el paso en curso y lo que haya quedado suelto. Sólo toca procesos que trabajan en la carpeta de las pruebas.
parar_todo() {
  if [ -n "$HIJO" ]; then
    kill -TERM -- "-$HIJO" 2>/dev/null
    sleep "$LATIDO"
    kill -KILL -- "-$HIJO" 2>/dev/null
    HIJO=
  fi
  pkill -KILL -f "$DERIVADOS/" 2>/dev/null
}

# Cuenta latidos, no la hora: el rato que el Mac pasa cerrado no gasta tiempo.
con_limite() { # orden…
  set -m # grupo de procesos propio, para poder pararlo entero
  (cd "$COPIA" && exec "$@") </dev/null &
  HIJO=$!
  set +m
  while kill -0 "$HIJO" 2>/dev/null; do
    if [ "$RESTANTE" -le 0 ]; then
      parar_todo
      echo "Se ha pasado del tiempo máximo ($((LIMITE / 60)) minutos para todas las pruebas)."
      CORTADO=1
      return 1
    fi
    sleep "$LATIDO"
    RESTANTE=$((RESTANTE - LATIDO))
  done
  local salida=0
  wait "$HIJO" || salida=$?
  HIJO=
  return "$salida"
}

paso() { # nombre orden…
  local nombre=$1 registro
  shift
  [ -z "$CORTADO" ] || return 1
  registro="$CARPETA/$nombre.log"
  con_limite "$@" >"$registro" 2>&1 && return 0
  anotar "Ha fallado: $nombre"
  FALLOS="${FALLOS:+$FALLOS, }$nombre"
  {
    printf '\n**%s**\n\n```text\n' "$nombre"
    resumir "$registro"
    printf '```\n'
  } >>"$CARPETA/detalle.md"
  return 1
}

# --- Las pruebas ---------------------------------------------------------

preparar_proyecto() {
  # Identificador propio y distinto en cada prueba. Así nunca coincide con el de la app instalada, y macOS no
  # pregunta si es la misma app de antes: va firmada sin identidad y a sus ojos cada compilación es otra.
  cp Config/Secrets.example.xcconfig Config/Secrets.xcconfig &&
    printf '\nSTM_BUNDLE_ID = %s\n' "$1" >>Config/Secrets.xcconfig &&
    xcodegen generate
}

# Un simulador propio, para no tocar los del dueño. Vacío si no se puede crear.
simulador() {
  local lista modelo
  lista=$(xcrun simctl list devices available 2>/dev/null) || return 0
  if ! echo "$lista" | grep -qF "$SIMULADOR ("; then
    modelo=$(echo "$lista" | sed -n 's/^ *\(iPhone.*\) ([0-9A-F-]\{36\}) .*/\1/p' | tail -n 1)
    [ -n "$modelo" ] || return 0
    xcrun simctl create "$SIMULADOR" "$modelo" | tail -n 1
    return 0
  fi
  echo "$lista" | grep -F "$SIMULADOR (" | sed -n 's/.*(\([0-9A-F-]\{36\}\)).*/\1/p' | tail -n 1
}

# Siempre con la carpeta puesta a mano, para que git no elija otro repositorio. Sin los hooks que tenga el dueño.
git_copia() {
  git --git-dir="$COPIA/.git" --work-tree="$COPIA" -C "$COPIA" -c core.hooksPath=/dev/null "$@"
}

# Copia propia y sin credenciales: el repositorio es público.
bajar() { # commit
  # Un enlace, o un .git que sea un archivo, puede llevar a otro repositorio.
  if [ -L "$COPIA" ] || [ -L "$COPIA/.git" ] || [ ! -d "$COPIA/.git" ]; then
    rm -rf "$COPIA"
    git init -q "$COPIA" || return 1
  fi
  git_copia -c credential.helper= fetch -q --depth 1 "https://github.com/$REPO.git" "$1" &&
    git_copia checkout -q --force --detach "$1" &&
    git_copia clean -ffdxq
}

probar() { # número|main commit descripción-actual
  local ref=$1 commit=$2 actual=$3 id sim estado texto detalle motivo
  case $commit in *[!0-9a-f]* | '') return 1 ;; esac

  usar_xcode # aquí, porque lo que cambie «$(comprobar)» se pierde
  # Si falta espacio, lo primero que sobra es lo compilado antes aquí.
  if [ -d "$DERIVADOS" ] && [ "$(gigas_libres)" -lt "$MINIMO_GB" ]; then rm -rf "$DERIVADOS"; fi
  if ! detalle=$(comprobar); then
    # Sin gh, sin sesión o sin internet no se puede publicar; si ha sido un corte breve, no es el motivo.
    motivo=$(echo "$detalle" | sed -n '/^FALTA  gh,/d; /entrar en GitHub/d; s/^FALTA  \([^.]*\)\..*/\1/p' | awk '{ printf "%s%s", (NR > 1 ? "; " : ""), $0 }')
    if [ -n "$motivo" ]; then
      explicar_espera "$commit" "$actual" "$NO_PUEDE. Falta: $motivo"
    else
      anotar "No se puede probar: $(echo "$detalle" | grep -v '^BIEN')"
    fi
    return 1
  fi

  # Un corte puede dejar la copia inservible. No se busca la avería: se hace otra, que es pequeña.
  if ! bajar "$commit"; then
    anotar "La copia del proyecto no sirve o ha fallado la descarga: se hace otra."
    rm -rf "$COPIA"
    if ! bajar "$commit"; then
      explicar_espera "$commit" "$actual" "El MacBook no ha podido bajar este commit; lo sigue intentando"
      return 1
    fi
  fi

  # El simulador se enciende antes de probar nada: si no se puede, es cosa del Mac.
  sim=$(simulador)
  if [ -z "$sim" ]; then
    explicar_espera "$commit" "$actual" "$NO_PUEDE: no consigue crear su simulador de iPhone"
    return 1
  fi
  RESTANTE=$((LIMITE < 600 ? LIMITE : 600))
  if ! con_limite xcrun simctl bootstatus "$sim" -b >"$BASE/simulador.log" 2>&1; then
    xcrun simctl shutdown "$sim" >/dev/null 2>&1
    explicar_espera "$commit" "$actual" "$NO_PUEDE: su simulador de iPhone no arranca"
    return 1
  fi

  anotar "Probando $ref ($commit)"
  # Si ya dice que no puede, no se cambia hasta ver que Xcode sí usa el simulador: si no, cambiaría en cada ronda.
  case $actual in
    "$NO_PUEDE"*) ;;
    *)
      if ! publicar "$commit" pending "$PROBANDO"; then
        xcrun simctl shutdown "$sim" >/dev/null 2>&1
        anotar "GitHub no deja publicar el estado; no se prueba. El motivo está en la línea de gh de arriba."
        return 1
      fi
      ;;
  esac

  # Mientras dure este programa, el Mac no se duerme solo. Cerrar la tapa sí lo duerme.
  caffeinate -i -w $$ &

  CARPETA="$REGISTROS/$commit"
  rm -rf "$CARPETA" "$DERIVADOS/app/Logs"
  mkdir -p "$CARPETA" "$DERIVADOS"
  # Sólo se guardan los registros de los diez últimos commits.
  # shellcheck disable=SC2012 # los nombres son commits
  (cd "$REGISTROS" && ls -t | tail -n +11 | while read -r viejo; do rm -rf "./$viejo"; done)
  RESTANTE=$LIMITE FALLOS='' CORTADO=''

  # El iPhone, lo primero: el simulador ya está encendido y así se apaga cuanto antes.
  id="com.example.savethemoney.pruebas.r$(date +%s)"
  if paso 'Preparar proyecto' /bin/bash "$BASE/probar.sh" preparar-proyecto "$id"; then
    paso 'Pruebas en iPhone' xcodebuild test \
      -project SaveTheMoney.xcodeproj -scheme SaveTheMoney -derivedDataPath "$DERIVADOS/app" \
      -destination "platform=iOS Simulator,id=$sim" -parallel-testing-enabled NO \
      CODE_SIGNING_ALLOWED=NO
    xcrun simctl uninstall "$sim" "$id" >/dev/null 2>&1
  fi
  xcrun simctl shutdown "$sim" >/dev/null 2>&1
  # Esto lo dice Xcode cuando el problema es del Mac, no del código.
  if grep -qE 'Unable to find a (destination|device) matching|iOS [0-9.]+ is not installed|Unable to boot' \
    "$CARPETA/Pruebas en iPhone.log" 2>/dev/null && [ -n "$FALLOS" ]; then
    explicar_espera "$commit" "$actual" "$NO_PUEDE: Xcode no puede usar su simulador de iPhone"
    return 1
  fi
  case $actual in "$NO_PUEDE"*) publicar "$commit" pending "$PROBANDO" ;; esac

  if [ -e "$COPIA/SaveTheMoney.xcodeproj" ]; then
    # Los mismos argumentos que usaba el trabajo «App (iOS y macOS)» de ci.yml, más la carpeta propia.
    paso 'Pruebas en Mac' xcodebuild test \
      -project SaveTheMoney.xcodeproj -scheme SaveTheMoney -derivedDataPath "$DERIVADOS/app" \
      -destination "platform=macOS,arch=$(uname -m)" \
      CODE_SIGN_IDENTITY=- CODE_SIGN_STYLE=Manual DEVELOPMENT_TEAM=
    # Que los enlaces savethemoney:// no abran la app de prueba.
    /System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister \
      -u "$DERIVADOS/app/Build/Products/Debug/SaveTheMoney.app" >/dev/null 2>&1
  fi

  paso 'Pruebas de STMCore' swift test --package-path Packages/STMCore --scratch-path "$DERIVADOS/STMCore"
  paso 'Pruebas de STMData' swift test --package-path Packages/STMData --scratch-path "$DERIVADOS/STMData"
  paso 'Pruebas de STMUI' swift test --package-path Packages/STMUI --scratch-path "$DERIVADOS/STMUI"

  if [ -z "$FALLOS" ]; then
    estado=success texto="Todo bien"
    printf '%s\n**MacBook (iOS y macOS): todo bien**\n\nCommit %s.\n' "$MARCA" "$commit" >"$CARPETA/comentario.md"
  else
    estado=failure texto="Ha fallado: $FALLOS"
    {
      printf '%s\n**MacBook (iOS y macOS): ha fallado**\n\nCommit %s. Ha fallado: %s.\n' "$MARCA" "$commit" "$FALLOS"
      cat "$CARPETA/detalle.md"
    } >"$CARPETA/comentario.md"
    # La siguiente prueba empieza de cero, por si el fallo viene de restos de compilación.
    rm -rf "$DERIVADOS"
  fi

  if [ "$ref" != main ]; then
    comentar "$ref" "$CARPETA/comentario.md" "$estado" || anotar "No se ha podido dejar el comentario en el PR $ref."
  fi
  if publicar "$commit" "$estado" "$texto"; then
    anotar "$ref: $texto"
  else
    anotar "$ref: $texto, pero no se ha podido publicar; se repetirá."
    return 1
  fi
}

# --- Una ronda: prueba lo pendiente, de uno en uno ------------------------

terminar() {
  trap '' TERM INT HUP
  exec >>"$BASE/programa.log" 2>&1 # el corte puede llegar con la salida puesta en el registro de un paso
  anotar "Prueba interrumpida; se repetirá."
  parar_todo
  xcrun simctl shutdown "$SIMULADOR" >/dev/null 2>&1
  exit 143 # suelta el turno en el trap de EXIT
}

coger_turno() {
  if ! mkdir "$TURNO" 2>/dev/null; then
    # El turno de un proceso que ya no existe (corte de luz, reinicio) no cuenta. empaquetar.sh también lo usa.
    if ps -p "$(cat "$TURNO/pid" 2>/dev/null || echo 0)" -o command= 2>/dev/null | grep -qE 'probar\.sh ronda|empaquetar\.sh'; then
      return 1
    fi
    # Lo que se estaba compilando puede haber quedado a medias.
    parar_todo
    rm -rf "$TURNO" "$DERIVADOS"
    mkdir "$TURNO" 2>/dev/null || return 1
  fi
  echo $$ >"$TURNO/pid"
  trap 'rm -rf "$TURNO"' EXIT
  trap terminar TERM INT HUP
}

ronda() {
  local lista candidato commit resultado vistos=' '
  mkdir -p "$REGISTROS"
  if [ "$(cat "$BASE/programa.log" 2>/dev/null | wc -c)" -gt 1000000 ]; then : >"$BASE/programa.log"; fi
  exec >>"$BASE/programa.log" 2>&1
  coger_turno || return 0

  # La primera ronda después de instalar le cuenta al instalador si desde launchd funciona todo.
  if [ -e "$BASE/recien-instalado" ]; then
    rm -f "$BASE/recien-instalado"
    { comprobar && candidatos >/dev/null && echo FUNCIONA; } >"$BASE/diagnostico.nuevo" 2>&1
    mv "$BASE/diagnostico.nuevo" "$BASE/diagnostico"
  fi

  while :; do
    # La lista se pide otra vez después de cada prueba: de cada rama sólo cuenta el último commit.
    if ! lista=$(candidatos); then
      anotar "GitHub no responde; se intenta en la próxima ronda."
      return 0
    fi
    date '+%d/%m/%Y %H:%M:%S' >"$BASE/ultima-ronda"
    [ ! -e "$PAUSA" ] || return 0
    for candidato in $lista; do
      commit=${candidato#*:}
      case $vistos in *" $commit "*) continue ;; esac
      vistos="$vistos$commit "
      # Sin respuesta de GitHub no se sabe si está probado: se deja para la próxima ronda.
      resultado=$(estado_de "$commit") || continue
      case $resultado in
        'success '* | 'failure '* | 'error '*) ;;
        # «Pendiente» es una prueba cortada, que no se podía hacer o que se ha pedido repetir.
        *) probar "${candidato%%:*}" "$commit" "${resultado#* }"; continue 2 ;;
      esac
    done
    break
  done
}

# --- Lo que usa el dueño --------------------------------------------------

estado() {
  if launchctl print "gui/$(id -u)/$SERVICIO" >/dev/null 2>&1; then echo "Instalado: sí"; else echo "Instalado: no"; fi
  if [ -e "$PAUSA" ]; then echo "En pausa: sí"; else echo "En pausa: no"; fi
  if [ -d "$TURNO" ]; then echo "Trabajando ahora: sí"; else echo "Trabajando ahora: no"; fi
  echo "Última vez que miró GitHub: $(cat "$BASE/ultima-ronda" 2>/dev/null || echo nunca)"
  echo "Lo último que ha hecho:"
  tail -n 10 "$BASE/programa.log" 2>/dev/null
}

ahora() { launchctl kickstart "gui/$(id -u)/$SERVICIO"; }

repetir() { # número|main
  local commit
  commit=$(candidatos | sed -n "s/^$1://p")
  if [ -z "$commit" ]; then
    echo "«$1» no es main ni un pull request que se pruebe aquí."
    return 1
  fi
  publicar "$commit" pending "En cola para repetir en el MacBook" && ahora && echo "Se va a repetir."
}

case ${1:-} in
  ronda) ronda ;;
  preparar-proyecto) preparar_proyecto "$2" ;;
  comprobar) comprobar ;;
  estado) estado ;;
  ahora) ahora ;;
  pausar) touch "$PAUSA" && echo "En pausa. Si hay una prueba en marcha, termina y no empieza otra." ;;
  seguir) rm -f "$PAUSA" && ahora && echo "En marcha otra vez." ;;
  repetir) repetir "${2:-}" ;;
  *) sed -n '2,4s/^# //p' "$0"; exit 1 ;;
esac
