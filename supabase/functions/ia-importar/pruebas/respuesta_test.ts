// deno-lint-ignore-file no-explicit-any
import { assertEquals } from "@std/assert";
import { compruebaRespuesta, textoDe } from "../respuesta.ts";
import { vector } from "./vectores.ts";

const v = await vector("ai_response");
const enviadas = Object.entries(v.sent as Record<string, number>).map(([fila, importe]) => ({
  fila: Number(fila),
  fecha: "2026-10-17",
  concepto: "x",
  importe,
}));
const TIPO: Record<string, string> = { subscription: "suscripcion", recurring: "recurrente", tax: "impuesto" };

for (const m of v.messages) {
  Deno.test(`respuesta: mensaje, ${m.name}`, () => {
    // Un cuerpo que no es JSON no llega aquí (el SDK falla antes y cuenta como sin respuesta); se prueba como nulo.
    let cuerpo: unknown = null;
    try {
      cuerpo = JSON.parse(m.body);
    } catch { /* sigue nulo */ }
    const r = textoDe(cuerpo);
    if (m.expected.text !== undefined) assertEquals(r, m.expected.text);
    else assertEquals(r, m.expected.failure === "refused" ? "rechazada" : "ilegible");
  });
}

for (const a of v.answers) {
  Deno.test(`respuesta: comprobación, ${a.name}`, () => {
    const r = compruebaRespuesta(a.text, enviadas);
    if (a.expected.failure) return assertEquals(r, "ilegible");
    assertEquals(r, {
      entendida: a.expected.understood,
      filas: a.expected.picks.map((p: any) => ({
        fila: p.line,
        tipo: TIPO[p.kind],
        seguridad: p.sure ? "alta" : "baja",
      })),
      descartadas: a.expected.discarded,
    });
  });
}
