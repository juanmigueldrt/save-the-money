#!/usr/bin/env python3
"""Copia testdata/vectors/day_change.json en la prueba de la base del cambio de día (ORC-497).

La prueba corre dentro de Postgres y no puede leer el archivo, así que lleva una copia entre `$vector$` y `$vector$::jsonb`.
Sin opciones, la pone al día. Con --check, falla si no es igual al vector. Si el vector aún no está en el repositorio (llega con
ORC-491), no hay nada que comprobar.
"""
import pathlib
import sys

RAIZ = pathlib.Path(__file__).resolve().parent.parent
VECTOR = RAIZ / "testdata/vectors/day_change.json"
PRUEBA = RAIZ / "supabase/tests/database/36_orc497_cambio_de_dia.test.sql"
INICIO = "$vector$"
FIN = "$vector$::jsonb"


def main() -> int:
    if not VECTOR.exists():
        print(f"No está {VECTOR.relative_to(RAIZ)}: no hay nada que comprobar.")
        return 0
    vector = VECTOR.read_text(encoding="utf-8").rstrip("\n")
    prueba = PRUEBA.read_text(encoding="utf-8")
    i = prueba.index(INICIO) + len(INICIO)
    j = prueba.index(FIN, i)
    nueva = prueba[:i] + vector + prueba[j:]
    if "--check" in sys.argv[1:]:
        if nueva != prueba:
            print(f"La copia del vector en {PRUEBA.relative_to(RAIZ)} no está al día: ejecuta tools/vector_cambio_de_dia.py.")
            return 1
        print("La copia del vector está al día.")
        return 0
    PRUEBA.write_text(nueva, encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
