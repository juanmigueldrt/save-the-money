// deno-lint-ignore-file no-explicit-any
// La llamada con el SDK de verdad y un Anthropic falso: ninguna sale a la red ni gasta nada.
import { assert, assertEquals } from "@std/assert";
import { iaConSdk } from "../ia.ts";
import { parametros, type Pedido } from "../peticion.ts";

const CLAVE = "sk-ant-prueba-inventada-0000";
const pedido: Pedido = {
  peticion: "Marca mis suscripciones",
  moneda: "EUR",
  filas: [{ fila: 1, fecha: "2026-10-17", concepto: "NETFLIX.COM", importe: -1299 }],
};
const mensaje = {
  id: "msg_prueba",
  type: "message",
  role: "assistant",
  model: "claude-haiku-5-5",
  stop_reason: "end_turn",
  content: [{ type: "text", text: '{"entendida":true,"filas":[]}' }],
  usage: { input_tokens: 812, output_tokens: 40 },
};

/** Un Anthropic falso que apunta lo que recibe. */
function falso(responde: (n: number) => Response | Promise<Response>) {
  const llamadas: { url: string; cabeceras: Headers; cuerpo: any }[] = [];
  const f = (async (entrada: RequestInfo | URL, init?: RequestInit) => {
    const req = new Request(entrada, init);
    llamadas.push({ url: req.url, cabeceras: req.headers, cuerpo: await req.json() });
    return responde(llamadas.length);
  }) as typeof fetch;
  return { f, llamadas };
}

const jsonResp = (estado: number, cuerpo: unknown) =>
  new Response(JSON.stringify(cuerpo), { status: estado, headers: { "content-type": "application/json" } });

Deno.test("ia: manda los parámetros del servidor a api.anthropic.com con la clave en la cabecera", async () => {
  const { f, llamadas } = falso(() => jsonResp(200, mensaje));
  const r = await iaConSdk(CLAVE, f)(parametros(pedido));
  assertEquals(r.tipo, "mensaje");
  assertEquals(llamadas.length, 1);
  assertEquals(llamadas[0].url, "https://api.anthropic.com/v1/messages");
  assertEquals(llamadas[0].cabeceras.get("authorization"), `Bearer ${CLAVE}`);
  assertEquals(llamadas[0].cuerpo, JSON.parse(JSON.stringify(parametros(pedido))));
});

for (const estado of [400, 401, 403, 429, 500, 529]) {
  Deno.test(`ia: un ${estado} vuelve como error HTTP y no se reintenta`, async () => {
    const { f, llamadas } = falso(() => jsonResp(estado, { type: "error", error: { type: "x", message: "x" } }));
    const r = await iaConSdk(CLAVE, f)(parametros(pedido));
    assertEquals(r, { tipo: "error_http", estado });
    assertEquals(llamadas.length, 1);
  });
}

Deno.test("ia: sin red es sin respuesta", async () => {
  const f = (() => Promise.reject(new TypeError("sin red"))) as typeof fetch;
  assertEquals(await iaConSdk(CLAVE, f)(parametros(pedido)), { tipo: "sin_respuesta" });
});

Deno.test("ia: una respuesta cortada a mitad es sin respuesta", async () => {
  const f = (() => {
    const cuerpo = new ReadableStream({
      start(c) {
        c.enqueue(new TextEncoder().encode('{"id":"msg_x","type":"message","content":[{"type":"te'));
        c.error(new Error("conexión cortada"));
      },
    });
    return Promise.resolve(new Response(cuerpo, { status: 200, headers: { "content-type": "application/json" } }));
  }) as typeof fetch;
  assertEquals(await iaConSdk(CLAVE, f)(parametros(pedido)), { tipo: "sin_respuesta" });
});

Deno.test("ia: un 200 que no es JSON es sin respuesta", async () => {
  const f = (() => Promise.resolve(new Response("Bad gateway", { status: 200 }))) as typeof fetch;
  assertEquals(await iaConSdk(CLAVE, f)(parametros(pedido)), { tipo: "sin_respuesta" });
});

Deno.test("ia: el SDK no escribe nada en los registros, ni con errores", async () => {
  const escrito: unknown[] = [];
  const originales = {
    log: console.log,
    warn: console.warn,
    error: console.error,
    info: console.info,
    debug: console.debug,
  };
  for (const k of Object.keys(originales) as (keyof typeof originales)[]) {
    console[k] = (...a: unknown[]) => escrito.push(a);
  }
  try {
    for (const estado of [200, 400, 401, 429, 500, 529]) {
      const { f } = falso(() =>
        jsonResp(estado, estado === 200 ? mensaje : { type: "error", error: { type: "x", message: CLAVE } })
      );
      await iaConSdk(CLAVE, f)(parametros(pedido));
    }
    await iaConSdk(CLAVE, (() => Promise.reject(new TypeError(CLAVE))) as typeof fetch)(parametros(pedido));
  } finally {
    Object.assign(console, originales);
  }
  assertEquals(escrito, []);
  assert(true);
});
