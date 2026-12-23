#!/usr/bin/env bash
# Prueba probar.sh y el instalador sin un Mac: gh, swift, xcodebuild y el resto de Apple son simulados; git es de verdad.
# Uso: tools/mac/probar-simulado.sh [grupo]
# Sin grupo, los ejecuta todos a la vez. Necesita jq; con BASH_PRUEBA=<ruta> se usa otro bash, p. ej. el 3.2.
set -u
grupos='seleccion fallos ramas cortes limites espera iphone
  casa-nada casa-vacio casa-head casa-archivo casa-enlace atasco-vacio atasco-head atasco-index atasco-shallow
  instala instala-variable instala-llavero instala-bloqueado instala-parado'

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
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
export S="$tmp/simulado" HOME="$tmp/Users/usuaria-inventada"
base="$HOME/Library/SaveTheMoney-pruebas"
mkdir -p "$S/bin" "$S/estados" "$base"
cp "$aqui/probar.sh" "$base/"
export PATH="$S/bin:$PATH" STM_PRUEBAS_PATH="$S/bin:/usr/bin:/bin" STM_PRUEBAS_LATIDO=1 STM_PRUEBAS_XCODE="$tmp/Xcode.app"
unset GH_TOKEN GITHUB_TOKEN
fallos=0

# --- Programas simulados ---
cat >"$S/bin/gh" <<'GH'
#!/usr/bin/env bash
# Guarda estados y comentarios en archivos y aplica con jq los mismos filtros que recibiría gh.
shift
# Sin sesión: sólo vale la clave de la terminal, o el llavero no se deja leer desde launchd.
if { [ -e "$S/solo-variable" ] && [ -z "${GH_TOKEN:-}" ]; } || { [ -e "$S/llavero" ] && [ -n "${LAUNCHD:-}" ]; }; then
  echo 'To get started with GitHub CLI, please run:  gh auth login' >&2
  exit 4
fi
if [ -e "$S/ventana" ] && [ -n "${LAUNCHD:-}" ]; then sleep 20; fi
metodo=GET filtro=. ruta='' estado='' contexto='' descripcion='' cuerpo=''
while [ $# -gt 0 ]; do
  case $1 in
    --paginate) ;;
    --jq) filtro=$2; shift ;;
    --method) metodo=$2; shift ;;
    -f) case $2 in state=*) estado=${2#*=} ;; context=*) contexto=${2#*=} ;; description=*) descripcion=${2#*=} ;; esac; shift ;;
    -F) cuerpo=${2#body=@}; shift ;;
    *) ruta=${1%%\?*} ;;
  esac
  shift
done
ruta=${ruta#repos/juanmigueldrt/save-the-money}
[ -e "$S/sin-red" ] && exit 1
case "$metodo $ruta" in
  'GET ') echo '{"permissions":{"admin":true}}' ;;
  'GET /pulls') cat "$S/pulls.json" ;;
  'GET /branches/main') jq -n --arg s "$(cat "$S/main")" '{commit:{sha:$s}}' ;;
  'GET /commits/'*)
    c=${ruta#/commits/}; c=${c%/status}
    jq -n --arg s "$(cat "$S/estados/$c" 2>/dev/null)" --arg d "$(cat "$S/estados/$c.texto" 2>/dev/null)" \
      '{statuses: [{context:"otro",state:"success"}, (select($s != "") | {context:"MacBook (iOS y macOS)",state:$s,description:$d})]}' ;;
  'POST /statuses/'*)
    [ "$contexto" = 'MacBook (iOS y macOS)' ] || exit 1
    [ "${#descripcion}" -le 140 ] || exit 1
    echo "$estado" >"$S/estados/${ruta##*/}"; echo "$descripcion" >"$S/estados/${ruta##*/}.texto"
    echo "$estado ${ruta##*/}" >>"$S/publicados"; echo '{}' ;;
  'GET /issues/'*)
    n=${ruta#/issues/}; n=${n%/comments}
    if [ -e "$S/comentario-$n" ]; then
      jq -Rs --argjson n "$n" '[{id:1,user:{login:"otra"},body:"hola"},{id:$n,user:{login:"juanmigueldrt"},body:.}]' "$S/comentario-$n"
    else echo '[]'; fi ;;
  'POST /issues/'*) n=${ruta#/issues/}; n=${n%/comments}; cp "$cuerpo" "$S/comentario-$n"; echo "nuevo $n" >>"$S/comentarios"; echo '{}' ;;
  'PATCH /issues/comments/'*) cp "$cuerpo" "$S/comentario-${ruta##*/}"; echo "cambio ${ruta##*/}" >>"$S/comentarios"; echo '{}' ;;
  *) echo "gh simulado: $metodo $ruta" >&2; exit 1 ;;
esac | jq -r "$filtro"
GH
cat >"$S/bin/swift" <<'SWIFT'
#!/usr/bin/env bash
echo "swift $(git rev-parse HEAD) $*" >>"$S/ejecutado"
[ -e "$S/lento" ] && { touch "$S/empezado"; sleep 60; }
[ -x "$S/durante" ] && "$S/durante"
exit 0
SWIFT
cat >"$S/bin/xcodebuild" <<'XCODE'
#!/usr/bin/env bash
[ -e "$S/sin-elegir-xcode" ] && [ -z "${DEVELOPER_DIR:-}" ] && exit 1
case $1 in
  -version) echo "Xcode ${XCODE_SIMULADO:-16.4}"; exit 0 ;;
  -license) [ ! -e "$S/sin-licencia" ]; exit ;;
  -checkFirstLaunchStatus) exit 0 ;;
esac
echo "xcodebuild $(git rev-parse HEAD) $*" >>"$S/ejecutado"
grep STM_BUNDLE_ID Config/Secrets.xcconfig | tail -n 1 >>"$S/identificadores"
if [ -e "$S/sin-destino" ] && [[ $* == *Simulator* ]]; then
  echo 'xcodebuild: error: Unable to find a destination matching the provided destination specifier:'
  echo '		{ platform:iOS, id:x, name:Any iOS Device, error:iOS 27.3 is not installed. }'
  exit 70
fi
if [ -e falla ] && [ "$1" = test ]; then
  echo "Command line invocation: $PWD"
  echo "{ platform:macOS, arch:arm64, id:00006000-001A2B3C4D5E6F70, name:MacBook de Inventada } error: destino"
  echo "$PWD/App/Tests/AlgoTests.swift:12: error: -[SaveTheMoneyTests.AlgoTests testAlgo] : XCTAssertEqual failed: (\"1\") is not equal to (\"2\")"
  echo "/Users/usuaria-inventada/otra/cosa.swift:3: error: 192.168.1.20 fe80::1c2b:3a4d ana@example.com $(id -un) ghp_abcdefghijklmnop1234 /Users/otra-persona/x"
  echo "Failing tests:"
  echo "	AlgoTests.testAlgo()"
  echo "** TEST FAILED **"
  exit 65
fi
XCODE
cat >"$S/bin/xcrun" <<'XCRUN'
#!/usr/bin/env bash
echo "xcrun $*" >>"$S/ejecutado"
case "$*" in
  'simctl list devices available')
    [ -e "$S/sin-simulador" ] && exit 0
    echo '-- iOS 18.5 --'
    echo '    iPhone SE (3rd generation) (11111111-2222-3333-4444-555555555555) (Shutdown) '
    echo '    iPad mini (11111111-2222-3333-4444-666666666666) (Shutdown) '
    [ -e "$S/creado" ] && echo '    Save the Money (pruebas) (AAAAAAAA-2222-3333-4444-555555555555) (Shutdown) ' ;;
  'simctl create '*) [ ! -e "$S/no-crea" ] && [ "$4" = 'iPhone SE (3rd generation)' ] && touch "$S/creado" && echo AAAAAAAA-2222-3333-4444-555555555555 ;;
  'simctl bootstatus '*) [ ! -e "$S/no-arranca" ] || exit 1 ;;
esac
exit 0
XCRUN
cat >"$S/bin/df" <<'DF'
#!/bin/sh
# Con «lleno», el disco no tiene sitio; con «lleno-aqui», lo ocupa lo compilado por las pruebas.
libre=50000000
[ -e "$S/lleno" ] && libre=9000000
[ -e "$S/lleno-aqui" ] && [ -d "$HOME/Library/SaveTheMoney-pruebas/DerivedData" ] && libre=9000000
echo 'Filesystem 1024-blocks Used Available Capacity Mounted on'
echo "/dev/disk3s5 482797652 400000000 $libre 90% /System/Volumes/Data"
DF
printf '#!/bin/sh\nmkdir -p SaveTheMoney.xcodeproj\n' >"$S/bin/xcodegen"
printf '#!/bin/sh\nexit 0\n' | tee "$S/bin/caffeinate" "$S/bin/scutil" >/dev/null
# shellcheck disable=SC2016 # la variable es para el programa que se crea
printf '#!/bin/sh\n[ "${1:-}" = -m ] && echo arm64 || echo Darwin\n' >"$S/bin/uname"
cat >"$S/bin/launchctl" <<'LAUNCHCTL'
#!/usr/bin/env bash
# Como launchd: arranca la orden del plist sin nada del entorno de la terminal.
case $1 in
  bootstrap)
    [ -e "$S/rechaza" ] && { echo 'Bootstrap failed: 125: Domain does not support specified action' >&2; exit 125; }
    touch "$S/cargado"
    [ -e "$S/bloqueado" ] && exit 0
    orden=$(sed -n 's/.*<string>\(exec .*\)<\/string>/\1/p' "$3" | sed "s|/bin/bash|$BASH_PRUEBA|")
    env -i HOME="$HOME" S="$S" LAUNCHD=1 PATH=/usr/bin:/bin GIT_CONFIG_GLOBAL="$GIT_CONFIG_GLOBAL" \
      STM_PRUEBAS_PATH="$STM_PRUEBAS_PATH" STM_PRUEBAS_LATIDO=1 STM_PRUEBAS_XCODE="$STM_PRUEBAS_XCODE" \
      /bin/sh -c "$orden" >/dev/null 2>&1 & ;;
  bootout) rm -f "$S/cargado" ;;
  print) [ -e "$S/cargado" ] ;;
esac
LAUNCHCTL
chmod +x "$S/bin/"*

# --- Repositorio de mentira, en el lugar del de GitHub ---
export GIT_CONFIG_GLOBAL="$tmp/gitconfig"
git config --global user.name Prueba
git config --global user.email prueba@example.com
git config --global init.defaultBranch main
git config --global "url.$tmp/github.insteadOf" https://github.com/juanmigueldrt/save-the-money.git
git init -q "$tmp/github"
mkdir "$tmp/github/Config"
echo 'STM_BUNDLE_ID = com.tu-nombre.savethemoney' >"$tmp/github/Config/Secrets.example.xcconfig"
confirmar() { # rama archivo → commit
  git -C "$tmp/github" checkout -q -B "$1"
  echo "$RANDOM$RANDOM" >"$tmp/github/$2"
  git -C "$tmp/github" add -A
  git -C "$tmp/github" commit -qm "$1"
  git -C "$tmp/github" rev-parse HEAD
}
pr() { # número commit autor tipo repositorio rama
  jq -n --argjson n "$1" --arg c "$2" --arg a "$3" --arg t "$4" --arg r "$5" --arg b "$6" \
    '{number:$n, user:{login:$a,type:$t}, head:{sha:$c,ref:$b,repo:(if $r=="" then null else {full_name:$r} end)},
      base:{repo:{full_name:"juanmigueldrt/save-the-money",owner:{login:"juanmigueldrt"}}}}'
}
prs() { jq -s . >"$S/pulls.json"; }
mio() { pr "$1" "$2" juanmigueldrt User juanmigueldrt/save-the-money "rama-$1"; }

# --- Comprobaciones ---
ronda() { "$bash_prueba" "$base/probar.sh" ronda; }
limpiar() { rm -f "$S/ejecutado" "$S/publicados" "$S/comentarios" "$S/identificadores"; touch "$S/ejecutado" "$S/publicados" "$S/comentarios"; }
es() { # nombre esperado real
  if [ "$2" = "$3" ]; then echo "bien  $1"; else
    echo "MAL   $1"; echo "        esperado: $2"; echo "        real:     $3"; fallos=$((fallos + 1)); fi
}
texto() { cat "$S/estados/$1.texto" 2>/dev/null; }
estado() { cat "$S/estados/$1" 2>/dev/null || echo ninguno; }
tiene() { if grep -q -- "$2" "$1" 2>/dev/null; then echo sí; else echo no; fi; }

principal=$(confirmar main a); echo "$principal" >"$S/main"
: | prs; limpiar
# Fuera de «seleccion», main ya está probado.
[ "$1" = seleccion ] || echo success >"$S/estados/$principal"

seleccion() {
  ronda
  es "commit nuevo en main: correcto" success "$(estado "$principal")"
  es "primero pendiente y luego correcto" "pending $principal success $principal" "$(tr '\n' ' ' <"$S/publicados" | sed 's/ $//')"
  es "los pasos: tres de swift y dos de xcodebuild" "3 2" "$(grep -c ^swift "$S/ejecutado") $(grep -c ^xcodebuild "$S/ejecutado")"
  es "identificador propio, no el de ejemplo" sí "$(tiene "$S/identificadores" 'com.example.savethemoney.pruebas.r[0-9]')"
  es "usa su propio simulador" sí "$(tiene "$S/ejecutado" 'id=AAAAAAAA-2222')"
  limpiar; ronda
  es "commit ya probado: no se repite" "" "$(cat "$S/ejecutado" "$S/publicados")"

  fork=$(confirmar fork b) bot=$(confirmar bot c) otra=$(confirmar otra d) borrado=$(confirmar borrado e) disfraz=$(confirmar disfraz f)
  {
    pr 1 "$fork" juanmigueldrt User ajeno/save-the-money main
    pr 2 "$bot" 'dependabot[bot]' Bot juanmigueldrt/save-the-money dependabot/swift/x
    pr 3 "$otra" ajeno User juanmigueldrt/save-the-money rama
    pr 4 "$borrado" juanmigueldrt User '' rama
    pr 5 "$disfraz" juanmigueldrt User juanmigueldrt/save-the-money dependabot/swift/y
  } | prs
  limpiar; ronda
  es "fork, Dependabot y otros autores: ni se ejecutan ni se publican" "" "$(cat "$S/ejecutado" "$S/publicados")"
}

fallos() {
  malo=$(confirmar malo falla); mio 6 "$malo" | prs
  limpiar; ronda
  c="$S/comentario-6"
  es "un fallo: estado fallido" failure "$(estado "$malo")"
  es "el comentario dice la prueba, con ruta del repositorio" sí "$(tiene "$c" '^App/Tests/AlgoTests.swift:12: error')"
  es "el comentario lista los pasos" sí "$(tiene "$c" 'Ha fallado: Pruebas en iPhone, Pruebas en Mac')"
  for secreto in usuaria-inventada otra-persona 192.168 fe80 ana@ ghp_ Inventada 001A2B3C "$tmp" "$(id -un)"; do
    es "el comentario no enseña «${secreto%%"$tmp"*}»" no "$(tiene "$c" "$secreto")"
  done
  git -C "$tmp/github" rm -qf falla
  bueno=$(confirmar malo g); mio 6 "$bueno" | prs
  ronda
  es "arreglado: correcto" success "$(estado "$bueno")"
  es "un solo comentario, que se actualiza" "nuevo 6 cambio 6" "$(tr '\n' ' ' <"$S/comentarios" | sed 's/ $//')"
  es "el comentario queda en verde" sí "$(tiene "$c" 'todo bien')"
}

ramas() {
  uno=$(confirmar uno h) dos=$(confirmar dos i)
  { mio 7 "$uno"; mio 8 "$dos"; } | prs
  limpiar; ronda
  es "dos ramas pendientes: una detrás de otra" "pending $uno success $uno pending $dos success $dos" "$(tr '\n' ' ' <"$S/publicados" | sed 's/ $//')"
  es "sin fallo no hay comentario" "" "$(cat "$S/comentarios")"

  viejo=$(confirmar tres j) medio=$(confirmar tres k) ultimo=$(confirmar tres l)
  { mio 7 "$viejo"; mio 8 "$medio"; } | prs
  { mio 7 "$viejo"; mio 8 "$ultimo"; } | jq -s . >"$S/despues.json"
  # shellcheck disable=SC2016 # las variables son para el programa que se crea
  printf '#!/bin/sh\ncp "$S/despues.json" "$S/pulls.json"\n' >"$S/durante"; chmod +x "$S/durante"
  ronda; rm "$S/durante"
  es "commit superado mientras esperaba: no se prueba" "ninguno success" "$(estado "$medio") $(estado "$ultimo")"
}

cortes() {
  corte=$(confirmar corte m); mio 9 "$corte" | prs
  touch "$S/lento"; limpiar
  "$bash_prueba" "$base/probar.sh" ronda & p=$!
  until [ -e "$S/empezado" ]; do sleep 0.2; done
  es "mientras prueba, pendiente" pending "$(estado "$corte")"
  antes=$(wc -l <"$S/ejecutado"); ronda
  es "una segunda ronda a la vez no hace nada" "$antes" "$(wc -l <"$S/ejecutado")"
  kill -TERM "$p"; wait "$p"
  es "corte: sigue pendiente" pending "$(estado "$corte")"
  es "corte: no queda la prueba suelta" "" "$(pgrep -f "$base/DerivedData/")"
  es "corte: suelta el turno" no "$([ -d "$base/turno" ] && echo sí || echo no)"
  rm "$S/empezado"
  "$bash_prueba" "$base/probar.sh" ronda & p=$!
  until [ -e "$S/empezado" ]; do sleep 0.2; done
  kill -KILL "$p"; wait "$p" 2>/dev/null
  rm "$S/lento"; ronda
  es "corte en seco: la ronda siguiente lo repite" success "$(estado "$corte")"
}

limites() {
  lento=$(confirmar lento n); mio 10 "$lento" | prs; touch "$S/lento"
  STM_PRUEBAS_LIMITE=2 ronda; rm "$S/lento"
  es "se pasa del tiempo: fallido" failure "$(estado "$lento")"
  es "y lo explica" sí "$(tiene "$S/comentario-10" 'pasado del tiempo')"

  "$bash_prueba" "$base/probar.sh" repetir 10 >/dev/null
  es "repetir: vuelve a pendiente" pending "$(estado "$lento")"
  "$bash_prueba" "$base/probar.sh" pausar >/dev/null; ronda
  es "en pausa no prueba" pending "$(estado "$lento")"
  "$bash_prueba" "$base/probar.sh" seguir >/dev/null; ronda
  es "al seguir, sí" success "$(estado "$lento")"
  es "repetir un PR que no toca: no" "no" "$("$bash_prueba" "$base/probar.sh" repetir 2 >/dev/null && echo sí || echo no)"

  red=$(confirmar red o); mio 11 "$red" | prs; touch "$S/sin-red"; limpiar; ronda
  es "sin red no prueba" "" "$(cat "$S/ejecutado")"
  rm "$S/sin-red"
  XCODE_SIMULADO=15.4 ronda
  es "Xcode viejo: ni prueba ni marca en rojo" "pending" "$(estado "$red")"
  mkdir -p "$STM_PRUEBAS_XCODE/Contents/Developer"
  touch "$S/sin-elegir-xcode"; ronda
  es "Xcode no está elegido en el Mac: se prueba igual" success "$(estado "$red")"
}

espera() {
  c=$(confirmar espera r); mio 13 "$c" | prs; limpiar
  touch "$S/lleno"; ronda; ronda; ronda
  es "sin espacio: no se prueba" no "$(tiene "$S/ejecutado" '^swift\|^xcodebuild')"
  es "sin espacio: pendiente, publicado una sola vez" "pending $c" "$(cat "$S/publicados")"
  es "sin espacio: dice el motivo" "El MacBook no puede probar. Falta: 15 GB libres en el disco" "$(texto "$c")"
  touch "$S/sin-licencia"; ronda; ronda
  es "otro motivo: se publica una vez más" 2 "$(wc -l <"$S/publicados" | tr -d ' ')"
  es "y dice los dos" "El MacBook no puede probar. Falta: terminar de preparar Xcode; 15 GB libres en el disco" "$(texto "$c")"
  otro=$(confirmar espera s); mio 13 "$otro" | prs; ronda
  es "commit nuevo: también lo dice" "$(texto "$c")" "$(texto "$otro")"
  rm "$S/lleno" "$S/sin-licencia"; ronda
  es "arreglado: se prueba solo" "success Todo bien" "$(estado "$otro") $(texto "$otro")"

  c=$(confirmar espera t); mio 13 "$c" | prs; touch "$S/lleno-aqui"; ronda; rm "$S/lleno-aqui"
  es "el espacio lo ocupan las pruebas: se libera y se prueba" success "$(estado "$c")"

  mv "$tmp/github" "$tmp/otro"
  c=$(printf '%040d' 7); mio 13 "$c" | prs; limpiar; ronda; ronda
  es "no se puede bajar: pendiente, una sola vez" "pending $c" "$(cat "$S/publicados")"
  mv "$tmp/otro" "$tmp/github"
}

iphone() {
  c=$(confirmar iphone u); mio 14 "$c" | prs
  probar_sin() { # avería motivo
    limpiar; touch "$S/$1"; ronda; ronda; ronda; rm "$S/$1"
    es "$1: pendiente con el motivo" "pending El MacBook no puede probar$2" "$(estado "$c") $(texto "$c")"
    es "$1: publicado sin repetir en cada ronda" "$3" "$(grep -c . "$S/publicados")"
    es "$1: no se prueba lo demás" no "$(tiene "$S/ejecutado" ^swift)"
  }
  probar_sin sin-simulador '. Falta: un simulador de iPhone' 1
  probar_sin no-crea ': no consigue crear su simulador de iPhone' 1
  probar_sin no-arranca ': su simulador de iPhone no arranca' 1
  probar_sin sin-destino ': Xcode no puede usar su simulador de iPhone' 1
  limpiar; ronda
  es "arreglado: se prueba solo" "success Todo bien" "$(estado "$c") $(texto "$c")"
  es "y antes dice que está probando" "pending success" "$(cut -d ' ' -f 1 "$S/publicados" | tr '\n' ' ' | sed 's/ $//')"

  # Con un commit que aún no dice nada: primero «Probando» y luego el motivo.
  c=$(confirmar iphone v); mio 14 "$c" | prs
  probar_sin sin-destino ': Xcode no puede usar su simulador de iPhone' 2
  es "sin comentario en el PR: no es fallo del código" "" "$(cat "$S/comentarios")"
}

# La carpeta personal es un repositorio, como hace quien guarda ahí sus ajustes.
casa_repo() {
  git init -q "$HOME"
  mkdir -p "$HOME/Documentos"
  echo importante >"$HOME/Documentos/tesis.txt"
  echo x >"$HOME/.zshrc"
  git -C "$HOME" add Documentos/tesis.txt .zshrc
  git -C "$HOME" commit -qm 'mis cosas'
  antes=$(git -C "$HOME" rev-parse HEAD)
}

estropear() { # cómo queda la copia
  case $1 in
    vacio) rm -rf "$base/repo"; mkdir -p "$base/repo/.git" ;;
    head) : >"$base/repo/.git/HEAD" ;;
    index) : >"$base/repo/.git/index.lock" ;;
    shallow) : >"$base/repo/.git/shallow.lock" ;;
    archivo) rm -rf "$base/repo/.git"; echo "gitdir: $HOME/.git" >"$base/repo/.git" ;;
    enlace) rm -rf "$base/repo"; ln -s "$HOME" "$base/repo" ;;
    nada) ;;
  esac
}

dano() { # qué se estropea, y «casa» si la carpeta personal es un repositorio
  c=$(confirmar primera p); mio 12 "$c" | prs; limpiar; ronda
  es "antes del corte se prueba" success "$(estado "$c")"
  [ "$2" = casa ] && casa_repo
  estropear "$1"
  c=$(confirmar segunda q); mio 12 "$c" | prs; limpiar; ronda
  if [ "$2" = casa ]; then
    es "los archivos personales siguen ahí" "importante x" "$(cat "$HOME/Documentos/tesis.txt" "$HOME/.zshrc" | tr '\n' ' ' | sed 's/ $//')"
    es "el repositorio personal sigue en su commit" "$antes" "$(git -C "$HOME" rev-parse HEAD)"
    es "y sin cambios" "" "$(git -C "$HOME" status --porcelain -uno)"
  fi
  es "después del corte se vuelve a probar a la primera" success "$(estado "$c")"
}

# --- El instalador. Lo que arranca launchd no hereda nada de la terminal ---
instalar() { # → salida en $S/salida y código en $codigo
  export BASH_PRUEBA="$bash_prueba" STM_PRUEBAS_ESPERA=${1:-20}
  codigo=0
  "$bash_prueba" "$aqui/instalar.sh" >"$S/salida" 2>&1 || codigo=$?
}

instala() {
  rm -rf "$base"
  # gh y XcodeGen en una carpeta que sólo conoce la terminal.
  mkdir "$tmp/herramientas"
  mv "$S/bin/gh" "$S/bin/xcodegen" "$tmp/herramientas/"
  PATH="$tmp/herramientas:$PATH"
  instalar
  es "dice que funciona" "0 sí" "$codigo $(tiene "$S/salida" '^Funciona: ha hablado con GitHub')"
  for _ in $(seq 20); do [ "$(estado "$principal")" = success ] && break; sleep 1; done
  es "launchd encuentra gh y XcodeGen, y prueba" success "$(estado "$principal")"
  "$bash_prueba" "$base/probar.sh" pausar >/dev/null
  instalar
  es "reinstalar en pausa: funciona y lo dice" "0 sí" "$codigo $(tiene "$S/salida" 'Está en pausa')"
  rm -rf "$base"; touch "$S/sin-simulador"; instalar; rm "$S/sin-simulador"
  es "falta el simulador: no instala nada y dice cómo" "1 no sí" "$codigo $([ -e "$base" ] && echo sí || echo no) $(tiene "$S/salida" 'downloadPlatform iOS')"
  rm "$tmp/herramientas/xcodegen"
  instalar
  es "falta XcodeGen: no instala nada" "1 no" "$codigo $([ -e "$base" ] && echo sí || echo no)"
}

instala-variable() {
  rm -rf "$base"; touch "$S/solo-variable"
  export GH_TOKEN=clave-inventada
  instalar
  es "sesión sólo en una variable: no instala" "1 no" "$codigo $([ -e "$base" ] && echo sí || echo no)"
  es "dice por qué" sí "$(tiene "$S/salida" 'clave de GH_TOKEN o GITHUB_TOKEN')"
  es "y no enseña la clave" no "$(tiene "$S/salida" "$GH_TOKEN")"
}

instala-llavero() {
  touch "$S/llavero"; instalar
  es "launchd no lee el llavero: no dice que funciona" "1 no" "$codigo $(tiene "$S/salida" '^Funciona')"
  es "dice por qué y qué hacer" "sí sí" "$(tiene "$S/salida" 'el programa no puede usarla') $(tiene "$S/salida" 'llavero')"
  es "y lo que dice gh" sí "$(tiene "$S/salida" 'gh dice: To get started')"
}

instala-bloqueado() {
  touch "$S/bloqueado"; instalar 2
  es "macOS no lo arranca: lo dice" "1 sí" "$codigo $(tiene "$S/salida" 'macOS no ha arrancado el programa')"
  touch "$S/rechaza"; instalar 2
  es "macOS no lo acepta: lo dice" "1 sí" "$codigo $(tiene "$S/salida" 'macOS no ha aceptado el programa: Bootstrap failed')"
}

instala-parado() {
  touch "$S/ventana"; instalar 3
  es "se queda esperando una ventana: lo dice" "1 sí" "$codigo $(tiene "$S/salida" 'se ha quedado esperando')"
  pkill -f "$base/probar.sh"
}

case $1 in
  casa-*) dano "${1#casa-}" casa ;;
  atasco-*) dano "${1#atasco-}" no ;;
  *) "$1" ;;
esac
if [ "$fallos" = 0 ]; then echo "Todo bien."; else echo "Fallos: $fallos"; tail -n 20 "$base/programa.log"; exit 1; fi
