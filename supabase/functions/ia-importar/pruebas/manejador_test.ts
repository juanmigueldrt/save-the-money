// El manejador con una base de datos, una sesión y un Anthropic falsos. Cada regla del contrato
// (docs/ia-en-el-servidor.md) tiene aquí una prueba que falla sin ella. Datos inventados.
import { assert, assertEquals } from "@std/assert";
import type { Ia, Resultado } from "../ia.ts";
import { type Base, creaManejador, type Reserva, type Uso } from "../manejador.ts";
import { ESQUEMA, MAX_CUERPO, MAX_FILAS, MAX_TOKENS, MODELO, SISTEMA } from "../peticion.ts";

const TOKEN = "token-de-ana";
const ANA = "00000000-0000-0000-0000-0000000550a1";
const CONCEPTO_SECRETO = "RECIBO GIMNASIO ZETA-PRUEBA";
const PETICION_SECRETA = "Marca el gimnasio ZETA-PRUEBA como suscripción";

interface Cierre {
  id: string;
  resultado: string;
  uso: Uso | null;
  claveRechazada: boolean;
}

function prepara(opciones: {
  reserva?: Reserva | (() => Promise<Reserva>);
  ia?: Resultado | null | (() => Promise<Resultado>);
  sesion?: () => Promise<string | null>;
  cierreFalla?: boolean;
  /** Registra con el de verdad (console.warn) en vez de apuntarlo aquí. */
  consola?: boolean;
} = {}) {
  const reservas: { usuario: string; modelo: string; entrada: number; salida: number }[] = [];
  const cierres: Cierre[] = [];
  const llamadas: Parameters<Ia>[0][] = [];
  const registros: string[] = [];
  const base: Base = {
    reserva(usuario, modelo, entrada, salida) {
      reservas.push({ usuario, modelo, entrada, salida });
      const r = opciones.reserva ?? { id: "reserva-1" };
      return typeof r === "function" ? r() : Promise.resolve(r);
    },
    cierra(id, resultado, uso, claveRechazada) {
      cierres.push({ id, resultado, uso, claveRechazada });
      if (opciones.cierreFalla) return Promise.reject(new Error(CONCEPTO_SECRETO));
      return Promise.resolve(1234);
    },
  };
  const resultadoIa = opciones.ia === undefined ? mensaje(correcta) : opciones.ia;
  const ia: Ia | null = resultadoIa === null ? null : (params) => {
    llamadas.push(params);
    return typeof resultadoIa === "function" ? resultadoIa() : Promise.resolve(resultadoIa);
  };
  const manejador = creaManejador({
    sesion: opciones.sesion ?? ((t) => Promise.resolve(t === TOKEN ? ANA : null)),
    base,
    ia,
    ...(opciones.consola ? {} : { registra: (c: string) => registros.push(c) }),
  });
  return { manejador, reservas, cierres, llamadas, registros };
}

const filas = [
  { fila: 1, fecha: "2026-10-17", concepto: CONCEPTO_SECRETO, importe: -3999 },
  { fila: 2, fecha: "2026-10-18", concepto: "Nómina Ejemplo SL", importe: 215000 },
  { fila: 3, fecha: "2026-11-17", concepto: "TRF ES91 2100 0418 4502 0005 1332", importe: -3999 },
];
const correcta = JSON.stringify({
  entendida: true,
  filas: [
    { fila: 1, tipo: "suscripcion", seguridad: "alta" },
    { fila: 2, tipo: "recurrente", seguridad: "alta" }, // un ingreso: se tira
    { fila: 99, tipo: "suscripcion", seguridad: "alta" }, // no se envió: se tira
  ],
});

/** Un mensaje terminado. Con [usage] "falta", sin el campo. */
function mensaje(texto: string, usage: unknown = { input_tokens: 900, output_tokens: 60 }): Resultado {
  const m: Record<string, unknown> = {
    type: "message",
    stop_reason: "end_turn",
    content: [{ type: "text", text: texto }],
  };
  if (usage !== "falta") m.usage = usage;
  return { tipo: "mensaje", mensaje: m };
}

function peticion(
  cuerpo: unknown = { peticion: PETICION_SECRETA, moneda: "EUR", filas },
  token: string | null = TOKEN,
) {
  const headers: Record<string, string> = { "content-type": "application/json" };
  if (token) headers.authorization = `Bearer ${token}`;
  return new Request("http://localhost/ia-importar", {
    method: "POST",
    headers,
    body: typeof cuerpo === "string" ? cuerpo : JSON.stringify(cuerpo),
  });
}

async function codigo(r: Response) {
  return (await r.json()).error?.codigo;
}

// Sesión ------------------------------------------------------------------------------------------------------------

Deno.test("sesión: sin token, o con uno que no vale, no se reserva ni se llama", async () => {
  for (const token of [null, "otro-token"]) {
    const p = prepara();
    const r = await p.manejador(peticion(undefined, token));
    assertEquals(r.status, 401);
    assertEquals(await codigo(r), "sin_sesion");
    assertEquals(p.reservas.length + p.llamadas.length, 0);
  }
});

Deno.test("sesión: si no se puede comprobar, IA no disponible y no se llama", async () => {
  const p = prepara({ sesion: () => Promise.reject(new Error("auth caído")) });
  const r = await p.manejador(peticion());
  assertEquals([r.status, await codigo(r)], [503, "ia_no_disponible"]);
  assertEquals(p.reservas.length + p.llamadas.length, 0);
});

Deno.test("sesión: el usuario sale del token; el cuerpo no puede decir quién es", async () => {
  const p = prepara();
  const r = await p.manejador(
    peticion({ peticion: "x", moneda: "EUR", filas, usuario: "00000000-0000-0000-0000-0000000550b2" }),
  );
  assertEquals(await codigo(r), "peticion_no_valida");
  const q = prepara();
  await q.manejador(peticion());
  assertEquals(q.reservas[0].usuario, ANA);
});

// Lo que se manda a Anthropic ---------------------------------------------------------------------------------------

Deno.test("petición: el modelo, las instrucciones, el esquema y la salida máxima los pone el servidor", async () => {
  const p = prepara();
  await p.manejador(peticion());
  const params = p.llamadas[0];
  assertEquals(params.model, MODELO);
  assertEquals(params.system, SISTEMA);
  assertEquals(params.max_tokens, MAX_TOKENS);
  assertEquals(params.output_config.format.schema, ESQUEMA);
  assertEquals(Object.keys(params).sort(), ["max_tokens", "messages", "model", "output_config", "system"]);
  assertEquals(p.reservas[0].modelo, MODELO);
  assertEquals(p.reservas[0].salida, MAX_TOKENS);
});

Deno.test("petición: los números de cuenta y de tarjeta se tapan otra vez en el servidor", async () => {
  const p = prepara();
  await p.manejador(peticion());
  const texto = p.llamadas[0].messages[0].content;
  assert(!texto.includes("2100 0418"), texto);
  assert(texto.includes("TRF [cuenta]"), texto);
});

Deno.test("tamaño: más filas, un cuerpo enorme o un JSON roto no reservan ni llaman", async () => {
  const muchas = Array.from({ length: MAX_FILAS + 1 }, (_, i) => ({ ...filas[0], fila: i + 1 }));
  const casos: [unknown, number, string][] = [
    [{ peticion: "x", moneda: "EUR", filas: muchas }, 413, "demasiado_grande"],
    ["x".repeat(MAX_CUERPO + 1), 413, "demasiado_grande"],
    ["{no es json", 400, "peticion_no_valida"],
  ];
  for (const [cuerpo, estado, cod] of casos) {
    const p = prepara();
    const r = await p.manejador(peticion(cuerpo));
    assertEquals([r.status, await codigo(r)], [estado, cod]);
    assertEquals(p.reservas.length + p.llamadas.length, 0);
  }
});

Deno.test("tamaño: un cuerpo que se pasa aunque no diga su longitud se corta al leerlo", async () => {
  const p = prepara();
  const trozo = new TextEncoder().encode("x".repeat(64 * 1024));
  let enviados = 0;
  const cuerpo = new ReadableStream<Uint8Array>({
    pull(c) {
      enviados++;
      if (enviados > 100) c.close();
      else c.enqueue(trozo);
    },
  });
  const r = await p.manejador(
    new Request("http://localhost/", { method: "POST", headers: { authorization: `Bearer ${TOKEN}` }, body: cuerpo }),
  );
  assertEquals(await codigo(r), "demasiado_grande");
  assert(enviados < 10, `leyó ${enviados} trozos`);
});

// Reserva -----------------------------------------------------------------------------------------------------------

Deno.test("reserva: si la base de datos falla, no se llama", async () => {
  const p = prepara({ reserva: () => Promise.reject(new Error("sin base de datos")) });
  const r = await p.manejador(peticion());
  assertEquals([r.status, await codigo(r)], [503, "ia_no_disponible"]);
  assertEquals(p.llamadas.length, 0);
});

Deno.test("reserva: cada motivo de la base de datos llega a la app con su código y sus datos, y no se llama", async () => {
  const casos: [Reserva, number, Record<string, unknown>][] = [
    [{ error: "sin_autorizar" }, 403, { codigo: "sin_autorizar" }],
    [{ error: "ia_desactivada" }, 403, { codigo: "ia_desactivada" }],
    [{ error: "ia_no_disponible" }, 503, { codigo: "ia_no_disponible" }],
    [{ error: "demasiadas_seguidas", reintentar_en: 17 }, 429, { codigo: "demasiadas_seguidas", reintentar_en: 17 }],
    [
      {
        error: "limite_persona",
        tope_centimos: 2000,
        queda_centimos: 3,
        coste_maximo_centimos: 2,
        mes: "2026-12",
        renueva: "2027-01-01T00:00:00Z",
        otro: "x",
      },
      402,
      {
        codigo: "limite_persona",
        tope_centimos: 2000,
        queda_centimos: 3,
        coste_maximo_centimos: 2,
        mes: "2026-12",
        renueva: "2027-01-01T00:00:00Z",
      },
    ],
    [
      {
        error: "limite_total",
        queda_centimos: 0,
        coste_maximo_centimos: 2,
        mes: "2026-12",
        renueva: "2027-01-01T00:00:00Z",
      },
      402,
      {
        codigo: "limite_total",
        queda_centimos: 0,
        coste_maximo_centimos: 2,
        mes: "2026-12",
        renueva: "2027-01-01T00:00:00Z",
      },
    ],
    // Algo que la app no conoce: no disponible.
    [{ error: "otra_cosa" as never }, 503, { codigo: "ia_no_disponible" }],
  ];
  for (const [reserva, estado, cuerpo] of casos) {
    const p = prepara({ reserva });
    const r = await p.manejador(peticion());
    assertEquals(r.status, estado);
    assertEquals((await r.json()).error, cuerpo);
    assertEquals(p.llamadas.length, 0);
    if (estado === 429) assertEquals(r.headers.get("retry-after"), "17");
  }
});

// Lo que pasa con Anthropic y qué se cuenta como gastado ------------------------------------------------------------

Deno.test("anthropic: con uso, se cierra con el uso real y se devuelven sólo las filas que se pueden comprobar", async () => {
  const p = prepara({ ia: mensaje(correcta, { input_tokens: 900, output_tokens: 60, cache_read_input_tokens: 5 }) });
  const r = await p.manejador(peticion());
  assertEquals(r.status, 200);
  assertEquals(await r.json(), {
    entendida: true,
    filas: [{ fila: 1, tipo: "suscripcion", seguridad: "alta" }],
    descartadas: 2,
    queda_centimos: 1234,
  });
  assertEquals(p.cierres, [{
    id: "reserva-1",
    resultado: "hecha",
    uso: { entrada: 900, salida: 60, cache: 5 },
    claveRechazada: false,
  }]);
});

Deno.test("anthropic: sin uso legible, cuenta lo reservado", async () => {
  for (
    const usage of ["falta", null, { input_tokens: "900", output_tokens: 60 }, { input_tokens: 9, output_tokens: -1 }]
  ) {
    const p = prepara({ ia: mensaje(correcta, usage) });
    const r = await p.manejador(peticion());
    assertEquals(r.status, 200);
    assertEquals(p.cierres[0].resultado, "sin_uso", JSON.stringify(usage));
  }
});

Deno.test("anthropic: sin respuesta o cortada a mitad, cuenta lo reservado", async () => {
  const p = prepara({ ia: { tipo: "sin_respuesta" } });
  const r = await p.manejador(peticion());
  assertEquals([r.status, await codigo(r)], [503, "ia_no_disponible"]);
  assertEquals(p.cierres[0].resultado, "sin_uso");
});

Deno.test("anthropic: un 4xx o un 529 no cuenta; otro 5xx cuenta lo reservado; 401 y 403 avisan al dueño", async () => {
  const casos: [number, string, boolean][] = [
    [400, "sin_coste", false],
    [401, "sin_coste", true],
    [403, "sin_coste", true],
    [429, "sin_coste", false],
    [529, "sin_coste", false],
    [500, "sin_uso", false],
    [504, "sin_uso", false],
  ];
  for (const [estado, resultado, clave] of casos) {
    const p = prepara({ ia: { tipo: "error_http", estado } });
    const r = await p.manejador(peticion());
    assertEquals([r.status, await codigo(r)], [503, "ia_no_disponible"], String(estado));
    assertEquals([p.cierres[0].resultado, p.cierres[0].claveRechazada], [resultado, clave], String(estado));
  }
});

Deno.test("anthropic: rechazada o ilegible, se cobra lo usado y se dice a la app", async () => {
  const rechazo: Resultado = {
    tipo: "mensaje",
    mensaje: { stop_reason: "refusal", content: [], usage: { input_tokens: 9, output_tokens: 1 } },
  };
  const cortada: Resultado = {
    tipo: "mensaje",
    mensaje: { stop_reason: "max_tokens", content: [], usage: { input_tokens: 9, output_tokens: 16000 } },
  };
  for (
    const [ia, estado, cod] of [[rechazo, 422, "ia_rechaza"], [cortada, 502, "respuesta_ilegible"], [
      mensaje("no es json"),
      502,
      "respuesta_ilegible",
    ]] as const
  ) {
    const p = prepara({ ia });
    const r = await p.manejador(peticion());
    assertEquals([r.status, await codigo(r)], [estado, cod]);
    assertEquals(p.cierres[0].resultado, "hecha");
  }
});

Deno.test("clave: sin el secreto no se llama, la reserva no cuenta y el dueño lo ve", async () => {
  const p = prepara({ ia: null });
  const r = await p.manejador(peticion());
  assertEquals([r.status, await codigo(r)], [503, "ia_no_disponible"]);
  assertEquals(p.cierres, [{ id: "reserva-1", resultado: "sin_coste", uso: null, claveRechazada: true }]);
});

Deno.test("clave: sin el secreto, una cuenta sin autorizar sólo sabe que no lo está", async () => {
  const p = prepara({ ia: null, reserva: { error: "sin_autorizar" } });
  const r = await p.manejador(peticion());
  assertEquals((await r.json()).error, { codigo: "sin_autorizar" });
});

Deno.test("cierre: si falla, la respuesta llega igual y la reserva se queda entera", async () => {
  const p = prepara({ cierreFalla: true });
  const r = await p.manejador(peticion());
  assertEquals(r.status, 200);
  assertEquals((await r.json()).queda_centimos, null);
  assertEquals(p.registros, ["cierre_fallido"]);
});

Deno.test("fallo inesperado: no escapa ninguna excepción", async () => {
  const p = prepara({ ia: () => Promise.reject(new Error(CONCEPTO_SECRETO)) });
  const r = await p.manejador(peticion());
  assertEquals([r.status, await codigo(r)], [503, "ia_no_disponible"]);
  assertEquals(p.registros, ["fallo_inesperado"]);
});

// Registros ---------------------------------------------------------------------------------------------------------

Deno.test("registros: ni filas, ni petición, ni clave, ni ids, ni mensajes de error; sólo códigos fijos", async () => {
  const escrito: string[] = [];
  const originales = {
    log: console.log,
    warn: console.warn,
    error: console.error,
    info: console.info,
    debug: console.debug,
  };
  for (const k of Object.keys(originales) as (keyof typeof originales)[]) {
    console[k] = (...a: unknown[]) => escrito.push(a.map(String).join(" "));
  }
  const escenarios: Parameters<typeof prepara>[0][] = [
    {},
    { ia: null },
    { ia: { tipo: "sin_respuesta" } },
    { ia: { tipo: "error_http", estado: 401 } },
    { ia: mensaje(correcta, null) },
    { cierreFalla: true },
    { reserva: () => Promise.reject(new Error(PETICION_SECRETA)) },
    { sesion: () => Promise.reject(new Error(TOKEN)) },
    { ia: () => Promise.reject(new Error(CONCEPTO_SECRETO)) },
  ];
  try {
    for (const e of escenarios) {
      const p = prepara({ ...e, consola: true });
      await (await p.manejador(peticion())).text();
    }
  } finally {
    Object.assign(console, originales);
  }
  assert(escrito.length > 0);
  for (const linea of escrito) {
    assert(/^ia-importar: [a-z0-9_]+$/.test(linea), linea);
    for (const secreto of [CONCEPTO_SECRETO, PETICION_SECRETA, TOKEN, ANA, "reserva-1", "2100"]) {
      assert(!linea.includes(secreto), linea);
    }
  }
});

Deno.test("método: sólo POST", async () => {
  const p = prepara();
  const r = await p.manejador(
    new Request("http://localhost/", { method: "GET", headers: { authorization: `Bearer ${TOKEN}` } }),
  );
  assertEquals(await codigo(r), "peticion_no_valida");
  assertEquals(p.reservas.length, 0);
});
