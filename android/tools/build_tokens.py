#!/usr/bin/env python3
"""Genera el código Kotlin de la base visual: los colores y los iconos a mano alzada.

Uso: python3 -I android/tools/build_tokens.py <carpeta del diseño> <carpeta java del paquete ui>
Lee la tabla «Color» de TOKENS.md y los SVG de exportar/iconos/{16,24,48}. La carpeta del diseño no está
en el repositorio. Lo generado no se edita a mano: se vuelve a generar.
"""
import re
import sys
from pathlib import Path

HEADER = "// Generado por android/tools/build_tokens.py desde el diseño. No editar a mano.\n"
LIMA = "#B4F03C"
# ICONOS.md: los avisos no llevan mancha aunque sean grandes, y así están en el maestro; sus SVG de 48 sí la traen.
SIN_MANCHA = {"circle-alert", "triangle-alert", "wifi-off"}
# Desvío máximo al quitar puntos, en unidades de cada rejilla: menos de 0,2 píxeles en la pantalla más densa.
TOLERANCIA = {16: 0.015, 24: 0.02, 48: 0.03}


def camel(name):
    first, *rest = name.split("-")
    return first + "".join(p[:1].upper() + p[1:] for p in rest)


def argb(h):
    h = h.lstrip("#")
    return f"0x{(h[6:] or 'FF')}{h[:6]}"


def palette(design, out_dir):
    section = (design / "TOKENS.md").read_text().split("\n## Color\n")[1].split("\n## ")[0]
    rows = re.findall(r"^\| `(\w+)` \| `(#\w+)` \| `(#\w+)` \| (.+?) \|$", section, re.M)
    props = "\n".join(f"    /** {uso}. */\n    val {n}: Color," for n, _, _, uso in rows)

    def scheme(i):
        return "\n".join(f"        {r[0]} = Color({argb(r[i])})," for r in rows)

    (out_dir / "theme" / "Palette.kt").write_text(
        HEADER + "package com.savethemoney.android.ui.theme\n\nimport androidx.compose.ui.graphics.Color\n\n"
        f"/** Colores del diseño (TOKENS.md), con sus nombres. */\ndata class StmTokens(\n{props}\n)\n\n"
        "/** Los dos modos del diseño. */\nobject Palettes {\n"
        f"    val claro = StmTokens(\n{scheme(1)}\n    )\n\n    val oscuro = StmTokens(\n{scheme(2)}\n    )\n}}\n")
    return len(rows)


def simplify(pts, tol):
    """Ramer-Douglas-Peucker sin recursión."""
    keep, stack = {0, len(pts) - 1}, [(0, len(pts) - 1)]
    while stack:
        a, b = stack.pop()
        (ax, ay), (bx, by) = pts[a], pts[b]
        dx, dy = bx - ax, by - ay
        length2 = dx * dx + dy * dy
        far, idx = 0, None
        for i in range(a + 1, b):
            x, y = pts[i]
            t = max(0, min(1, ((x - ax) * dx + (y - ay) * dy) / length2)) if length2 else 0
            d = ((x - ax - t * dx) ** 2 + (y - ay - t * dy) ** 2) ** 0.5
            if d > far:
                far, idx = d, i
        if far > tol:
            keep.add(idx)
            stack += [(a, idx), (idx, b)]
    return [pts[i] for i in sorted(keep)]


def num(v):
    return f"{v:.2f}".rstrip("0").rstrip(".") if round(v, 2) else "0"


def path(d, tx, ty, tol):
    tokens = re.findall(r"[A-Za-z]|-?\d+(?:\.\d+)?", d)
    out, run, i = [], [], 0

    def flush():
        if run:
            s = simplify(run, tol)
            out.append("M" + "L".join(f"{num(x)} {num(y)}" for x, y in s) if new else "L" + "L".join(f"{num(x)} {num(y)}" for x, y in s[1:]))
            run[:] = [run[-1]]

    new = True
    cmd = None
    while i < len(tokens):
        if tokens[i].isalpha():
            cmd = tokens[i]
            i += 1
        if cmd == "Z":
            if len(run) > 1 or new:
                flush()
            out.append("Z")
            run, new = [], True
            continue
        size = {"M": 2, "L": 2, "C": 6}[cmd]  # el diseño no usa otras órdenes; si las usa, falla
        v = [float(t) for t in tokens[i:i + size]]
        i += size
        p = [(v[k] + tx, v[k + 1] + ty) for k in range(0, size, 2)]
        if cmd == "M":
            run, new = [p[0]], True
        elif cmd == "L":
            run.append(p[0])
        else:
            if new or len(run) > 1:
                flush()
            new = False
            out.append("C" + " ".join(f"{num(x)} {num(y)}" for x, y in p))
            run = [p[-1]]
    return "".join(out)


def svg(file, side):
    found = re.findall(r'<path transform="translate\((\S+) (\S+)\)" fill="(#\w+)" d="([^"]+)"/>', file.read_text())
    assert len(found) == file.read_text().count("<path"), file
    return [(fill, path(d, float(x), float(y), TOLERANCIA[side])) for x, y, fill, d in found]


def icons(design, out_dir):
    base, entries = design / "exportar" / "iconos", []
    for file in sorted((base / "24").glob("*.svg")):
        name = file.stem
        (_, p16), = svg(base / "16" / file.name, 16)
        (_, p24), = svg(file, 24)
        big = svg(base / "48" / file.name, 48)
        args = [p16, p24, big[-1][1]]
        if len(big) == 2 and name not in SIN_MANCHA:
            assert big[0][0] == LIMA, name
            args += [big[0][1], svg(base / "48" / f"{name}-oscuro.svg", 48)[1][1]]
        quoted = ",\n".join(f'            "{a}"' for a in args)
        entries.append(f'    val {camel(name)} by lazy {{\n        Icono(\n            "{name}",\n{quoted},\n        )\n    }}')
    (out_dir / "icons" / "Iconos.kt").write_text(
        HEADER + "package com.savethemoney.android.ui.icons\n\n"
        "/** Iconos a mano alzada del diseño, con sus nombres: dibujos de 16, 24 y 48 y, si llevan, mancha y reserva. */\n"
        "object Iconos {\n" + "\n".join(entries) + "\n}\n")
    return len(entries)


if __name__ == "__main__":
    src, out = Path(sys.argv[1]), Path(sys.argv[2])
    print(f"{palette(src, out)} colores × 2 modos, {icons(src, out)} iconos -> {out}")
