#!/usr/bin/env bash
# Pruebas de STMCore en Linux, sin Docker y sin sudo.
# Uso: tools/test-stmcore-linux.sh [opciones de swift test, p. ej. --filter MoneyTests]
# Instalación de Swift y cómo deshacerla: docs/setup.md
#   STM_SWIFT_HOME  carpeta de Swift (por defecto ~/.local/opt/swift-6.0.3)
#   STM_JOBS        tareas de compilación a la vez (por defecto, según la memoria libre)
set -euo pipefail

repo=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
swift_home=${STM_SWIFT_HOME:-$HOME/.local/opt/swift-6.0.3}

if [[ ! -x $swift_home/usr/bin/swift ]]; then
  echo "No hay Swift en $swift_home. Instálalo como dice docs/setup.md o define STM_SWIFT_HOME." >&2
  exit 1
fi
export PATH="$swift_home/usr/bin:$PATH"
# Bibliotecas de Ubuntu 22.04 que faltan en versiones más nuevas; sólo para este proceso.
if [[ -d $swift_home/compat ]]; then
  export LD_LIBRARY_PATH="$swift_home/compat${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
fi

# Todos los núcleos si hay al menos 4 GB libres; si no, dos tareas.
jobs=${STM_JOBS:-}
if [[ -z $jobs ]]; then
  libre_kb=$(awk '/^MemAvailable:/ { print $2 }' /proc/meminfo)
  jobs=2
  if (( libre_kb >= 4 * 1024 * 1024 )); then jobs=$(nproc); fi
fi

swift --version 2>&1 | head -n 1
# Prioridad baja: la máquina puede estar compartida con Gradle.
exec nice -n 10 swift test --package-path "$repo/Packages/STMCore" \
  --jobs "$jobs" "$@"
