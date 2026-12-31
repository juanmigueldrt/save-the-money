// La llamada a Anthropic (ORC-550), con el SDK oficial. La versión 1.x del SDK manda la clave en `Authorization: Bearer`
// y la versión de la API 2026-10-21 (https://platform.claude.com/docs/en/api/migration-2026-10-21); el cuerpo es el
// mismo que mandan las apps con su propia clave. Sin reintentos: cada llamada lleva su reserva, y un reintento
// sería gasto sin reservar. Lo que pasa se reduce a tres casos, que deciden qué se apunta como gastado
// (docs/ia-en-el-servidor.md, «Qué se cuenta como gastado»).

import Anthropic from "@anthropic-ai/sdk";
import type { parametros } from "./peticion.ts";

export type Resultado =
  /** Ha contestado con un mensaje. */
  | { tipo: "mensaje"; mensaje: unknown }
  /** Ha contestado con un error HTTP. */
  | { tipo: "error_http"; estado: number }
  /** No se sabe qué ha pasado: sin red, tiempo agotado, la respuesta cortada a mitad o un cuerpo que no se lee. */
  | { tipo: "sin_respuesta" };

export type Ia = (params: ReturnType<typeof parametros>) => Promise<Resultado>;

/**
 * Lo que se espera a Anthropic. El tiempo máximo de una función en el plan gratuito de Supabase es de 150 s; se deja
 * margen para apuntar el gasto después.
 */
export const TIEMPO_IA_MS = 100_000;

export function iaConSdk(clave: string, fetchDePrueba?: typeof fetch): Ia {
  const cliente = new Anthropic({
    apiKey: clave,
    authToken: null,
    // Fija: ninguna variable de entorno puede mandar la clave a otro sitio.
    baseURL: "https://api.anthropic.com",
    maxRetries: 0,
    timeout: TIEMPO_IA_MS,
    // El SDK no escribe nada en los registros de la función: ni avisos ni errores.
    logLevel: "off",
    ...(fetchDePrueba ? { fetch: fetchDePrueba } : {}),
  });
  return async (params) => {
    try {
      // deno-lint-ignore no-explicit-any
      const mensaje: unknown = await cliente.messages.create(params as any);
      // Un 200 que no es un objeto JSON (un proxy por medio, por ejemplo): no se sabe si se ha cobrado.
      if (typeof mensaje !== "object" || mensaje === null) return { tipo: "sin_respuesta" };
      return { tipo: "mensaje", mensaje };
    } catch (e) {
      // Ni el mensaje ni la causa del error salen de aquí: podrían llevar la cabecera o el cuerpo.
      if (e instanceof Anthropic.APIError && typeof e.status === "number") {
        return { tipo: "error_http", estado: e.status };
      }
      return { tipo: "sin_respuesta" };
    }
  };
}
