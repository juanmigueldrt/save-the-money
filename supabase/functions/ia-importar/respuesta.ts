// Lo que vuelve de Anthropic (ORC-550): la misma regla que AiResponse (AiImport.kt) y AIResponse (AIImport.swift), con el
// mismo vector, testdata/vectors/ai_response.json. El servidor sólo devuelve a la app lo que ha pasado esta comprobación.

import type { Fila } from "./peticion.ts";

export type FalloDeRespuesta = "rechazada" | "ilegible";

export interface Eleccion {
  fila: number;
  tipo: "suscripcion" | "recurrente" | "impuesto";
  seguridad: "alta" | "baja";
}

export interface Respuesta {
  entendida: boolean;
  filas: Eleccion[];
  /** Elementos que no se han podido comprobar y se han tirado. */
  descartadas: number;
}

/** El texto JSON de un mensaje terminado, o por qué no vale. Vale el último bloque de texto. */
export function textoDe(mensaje: unknown): string | FalloDeRespuesta {
  if (typeof mensaje !== "object" || mensaje === null) return "ilegible";
  const m = mensaje as { stop_reason?: unknown; content?: unknown };
  if (m.stop_reason === "refusal") return "rechazada";
  if (m.stop_reason !== "end_turn") return "ilegible";
  const textos = (Array.isArray(m.content) ? m.content : [])
    .filter((b) => typeof b === "object" && b !== null && b.type === "text" && typeof b.text === "string")
    .map((b) => b.text as string);
  return textos.length > 0 ? textos[textos.length - 1] : "ilegible";
}

/**
 * Comprueba el JSON contra las filas enviadas. Se tira, y se cuenta, todo elemento con una fila que no se envió o
 * repetida, un tipo o una seguridad desconocidos, o un ingreso. Sin «entendida» o «filas», la respuesta entera no vale.
 */
export function compruebaRespuesta(texto: string, enviadas: Fila[]): Respuesta | FalloDeRespuesta {
  let raiz: unknown;
  try {
    raiz = JSON.parse(texto);
  } catch {
    return "ilegible";
  }
  if (typeof raiz !== "object" || raiz === null || Array.isArray(raiz)) return "ilegible";
  const { entendida, filas } = raiz as Record<string, unknown>;
  if (typeof entendida !== "boolean" || !Array.isArray(filas)) return "ilegible";
  const importes = new Map(enviadas.map((f) => [f.fila, f.importe]));
  const vistas = new Set<number>();
  const elegidas: Eleccion[] = [];
  let descartadas = 0;
  for (const e of filas) {
    const o = typeof e === "object" && e !== null && !Array.isArray(e) ? e as Record<string, unknown> : {};
    const fila = typeof o.fila === "number" && Number.isSafeInteger(o.fila) ? o.fila : null;
    const tipo = o.tipo === "suscripcion" || o.tipo === "recurrente" || o.tipo === "impuesto" ? o.tipo : null;
    const seguridad = o.seguridad === "alta" || o.seguridad === "baja" ? o.seguridad : null;
    const importe = fila === null ? undefined : importes.get(fila);
    if (
      !entendida || fila === null || tipo === null || seguridad === null || importe === undefined || importe >= 0 ||
      vistas.has(fila)
    ) {
      descartadas++;
      continue;
    }
    vistas.add(fila);
    elegidas.push({ fila, tipo, seguridad });
  }
  return { entendida, filas: elegidas, descartadas };
}
