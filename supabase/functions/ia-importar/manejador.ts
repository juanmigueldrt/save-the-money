// La función ia-importar (ORC-550): recibe una tanda de filas de la app, reserva el gasto, llama a Anthropic con la clave
// del servidor, apunta el gasto real y devuelve lo que la app necesita. Contrato: docs/ia-en-el-servidor.md.
//
// Nada de lo que entra o sale se registra. Los únicos registros son un código fijo por fallo (`registra`), sin mensaje,
// sin cuerpo, sin ids y sin el error original.

import type { Ia } from "./ia.ts";
import {
  type CuerpoNoValido,
  leePedido,
  MAX_CUERPO,
  MAX_TOKENS,
  MAX_TOKENS_ENTRADA,
  MODELO,
  parametros,
  tokensDeEntradaMaximos,
} from "./peticion.ts";
import { compruebaRespuesta, textoDe } from "./respuesta.ts";

export type Codigo =
  | "sin_sesion"
  | "sin_autorizar"
  | "ia_desactivada"
  | "limite_persona"
  | "limite_total"
  | "demasiado_grande"
  | "demasiadas_seguidas"
  | "ia_no_disponible"
  | "peticion_no_valida"
  | "ia_rechaza"
  | "respuesta_ilegible";

const ESTADO_HTTP: Record<Codigo, number> = {
  sin_sesion: 401,
  sin_autorizar: 403,
  ia_desactivada: 403,
  limite_persona: 402,
  limite_total: 402,
  demasiado_grande: 413,
  demasiadas_seguidas: 429,
  ia_no_disponible: 503,
  peticion_no_valida: 400,
  ia_rechaza: 422,
  respuesta_ilegible: 502,
};

/** Lo que contesta `ia_reservar`: el id de la reserva o el motivo, con los datos que acompañan al límite. */
export type Reserva = { id: string } | { error: Codigo; [dato: string]: unknown };

export interface Uso {
  entrada: number;
  salida: number;
  cache: number;
}

export interface Base {
  /** Lanza una excepción si no se ha podido hablar con la base de datos. */
  reserva(usuario: string, modelo: string, entrada: number, salida: number): Promise<Reserva>;
  /** Devuelve lo que le queda a la persona, en céntimos, o nulo si no se sabe. */
  cierra(
    id: string,
    resultado: "hecha" | "sin_uso" | "sin_coste",
    uso: Uso | null,
    claveRechazada: boolean,
  ): Promise<number | null>;
}

/** El id de quien tiene la sesión, nulo si el token no vale. Lanza una excepción si no se ha podido comprobar. */
export type Sesion = (token: string) => Promise<string | null>;

export interface Dependencias {
  sesion: Sesion;
  base: Base;
  /** Nula si falta el secreto con la clave de Anthropic. */
  ia: Ia | null;
  registra?: (codigo: string) => void;
}

const json = (estado: number, cuerpo: unknown, cabeceras: Record<string, string> = {}) =>
  new Response(JSON.stringify(cuerpo), {
    status: estado,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...cabeceras },
  });

function error(codigo: Codigo, datos: Record<string, unknown> = {}): Response {
  const cabeceras: Record<string, string> = {};
  if (typeof datos.reintentar_en === "number") cabeceras["retry-after"] = String(datos.reintentar_en);
  return json(ESTADO_HTTP[codigo], { error: { codigo, ...datos } }, cabeceras);
}

/** Los datos del límite que se pasan a la app tal cual; el resto de lo que diga la base de datos no sale. */
const DATOS_DE_RESERVA = [
  "reintentar_en",
  "tope_centimos",
  "queda_centimos",
  "coste_maximo_centimos",
  "mes",
  "renueva",
];

/** Lee el cuerpo sin pasar de [MAX_CUERPO] bytes, aunque la cabecera diga otra cosa. */
async function leeCuerpo(req: Request): Promise<string | CuerpoNoValido> {
  const declarado = Number(req.headers.get("content-length") ?? "0");
  if (declarado > MAX_CUERPO) return "demasiado_grande";
  if (!req.body) return "peticion_no_valida";
  const lector = req.body.getReader();
  const trozos: Uint8Array[] = [];
  let total = 0;
  while (true) {
    const { done, value } = await lector.read();
    if (done) break;
    total += value.length;
    if (total > MAX_CUERPO) {
      await lector.cancel();
      return "demasiado_grande";
    }
    trozos.push(value);
  }
  const todo = new Uint8Array(total);
  let i = 0;
  for (const t of trozos) {
    todo.set(t, i);
    i += t.length;
  }
  try {
    return new TextDecoder("utf-8", { fatal: true }).decode(todo);
  } catch {
    return "peticion_no_valida";
  }
}

function usoDe(mensaje: unknown): Uso | null {
  const u = (mensaje as { usage?: Record<string, unknown> } | null)?.usage;
  if (typeof u !== "object" || u === null) return null;
  const entero = (v: unknown) => typeof v === "number" && Number.isSafeInteger(v) && v >= 0 && v <= 1_000_000_000;
  const opcional = (v: unknown) => v === undefined || v === null || entero(v);
  if (!entero(u.input_tokens) || !entero(u.output_tokens)) return null;
  if (!opcional(u.cache_creation_input_tokens) || !opcional(u.cache_read_input_tokens)) return null;
  const cache = Number(u.cache_creation_input_tokens ?? 0) + Number(u.cache_read_input_tokens ?? 0);
  return { entrada: u.input_tokens as number, salida: u.output_tokens as number, cache };
}

export function creaManejador(dep: Dependencias): (req: Request) => Promise<Response> {
  const registra = dep.registra ?? ((codigo: string) => console.warn(`ia-importar: ${codigo}`));
  return async (req) => {
    try {
      return await atiende(req, dep, registra);
    } catch {
      // Nunca se deja escapar una excepción: el entorno la registraría con su mensaje.
      registra("fallo_inesperado");
      return error("ia_no_disponible");
    }
  };
}

async function atiende(req: Request, dep: Dependencias, registra: (c: string) => void): Promise<Response> {
  if (req.method !== "POST") return error("peticion_no_valida");

  // 1. Sesión: el usuario sale del token, nunca del cuerpo.
  const cabecera = req.headers.get("authorization") ?? "";
  const token = /^Bearer ([^\s]+)$/i.exec(cabecera)?.[1];
  if (!token) return error("sin_sesion");
  let usuario: string | null;
  try {
    usuario = await dep.sesion(token);
  } catch {
    registra("sesion_no_comprobada");
    return error("ia_no_disponible");
  }
  if (!usuario) return error("sin_sesion");

  // 2. El cuerpo, con sus límites. No depende de la cuenta: no dice nada de quién está autorizado.
  const texto = await leeCuerpo(req);
  if (texto === "demasiado_grande" || texto === "peticion_no_valida") return error(texto);
  let valor: unknown;
  try {
    valor = JSON.parse(texto);
  } catch {
    return error("peticion_no_valida");
  }
  const pedido = leePedido(valor);
  if (typeof pedido === "string") return error(pedido);
  const params = parametros(pedido);
  const entrada = tokensDeEntradaMaximos(params);
  if (entrada > MAX_TOKENS_ENTRADA) return error("demasiado_grande");

  // 3. Reserva. Si la base de datos falla, no se llama.
  let reserva: Reserva;
  try {
    reserva = await dep.base.reserva(usuario, MODELO, entrada, MAX_TOKENS);
  } catch {
    registra("reserva_fallida");
    return error("ia_no_disponible");
  }
  if (!("id" in reserva) || typeof reserva.id !== "string") {
    const codigo = "error" in reserva && Object.hasOwn(ESTADO_HTTP, reserva.error) ? reserva.error : "ia_no_disponible";
    const datos: Record<string, unknown> = {};
    for (const k of DATOS_DE_RESERVA) if (k in reserva) datos[k] = (reserva as Record<string, unknown>)[k];
    return error(codigo, datos);
  }
  const id = reserva.id;

  // 4. Sin clave en el servidor: la reserva se cierra sin coste y el dueño lo ve en su panel.
  if (!dep.ia) {
    registra("falta_la_clave");
    await cierra(dep, registra, id, "sin_coste", null, true);
    return error("ia_no_disponible");
  }

  // 5. La llamada.
  const r = await dep.ia(params);
  if (r.tipo === "sin_respuesta") {
    // No se sabe si Anthropic la ha cobrado: cuenta lo reservado.
    registra("anthropic_sin_respuesta");
    await cierra(dep, registra, id, "sin_uso", null, false);
    return error("ia_no_disponible");
  }
  if (r.tipo === "error_http") {
    // Un 4xx o un 529 no se cobra; cualquier otro 5xx, ante la duda, sí.
    const sinCoste = (r.estado >= 400 && r.estado < 500) || r.estado === 529;
    const claveRechazada = r.estado === 401 || r.estado === 403;
    registra(`anthropic_${r.estado}`);
    await cierra(dep, registra, id, sinCoste ? "sin_coste" : "sin_uso", null, claveRechazada);
    return error("ia_no_disponible");
  }

  const uso = usoDe(r.mensaje);
  const queda = uso
    ? await cierra(dep, registra, id, "hecha", uso, false)
    : await cierra(dep, registra, id, "sin_uso", null, false);
  if (!uso) registra("anthropic_sin_uso");

  const textoIa = textoDe(r.mensaje);
  if (textoIa === "rechazada") return error("ia_rechaza");
  if (textoIa === "ilegible") return error("respuesta_ilegible");
  const respuesta = compruebaRespuesta(textoIa, pedido.filas);
  if (respuesta === "rechazada" || respuesta === "ilegible") return error("respuesta_ilegible");
  return json(200, { ...respuesta, queda_centimos: queda });
}

async function cierra(
  dep: Dependencias,
  registra: (c: string) => void,
  id: string,
  resultado: "hecha" | "sin_uso" | "sin_coste",
  uso: Uso | null,
  claveRechazada: boolean,
): Promise<number | null> {
  try {
    return await dep.base.cierra(id, resultado, uso, claveRechazada);
  } catch {
    // La reserva se queda abierta y cuenta entera: ante la duda, gastado.
    registra("cierre_fallido");
    return null;
  }
}
