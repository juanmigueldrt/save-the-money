// La sesión con supabase-js y un servidor de auth falso.
import { assertEquals, assertRejects } from "@std/assert";
import { sesionConSupabase } from "../base.ts";

const auth = (estado: number, cuerpo: unknown) =>
  (() =>
    Promise.resolve(
      new Response(JSON.stringify(cuerpo), { status: estado, headers: { "content-type": "application/json" } }),
    )) as typeof fetch;

Deno.test("sesión: el id sale de lo que dice el servidor de auth", async () => {
  const s = sesionConSupabase(
    "http://127.0.0.1:1",
    "clave-publica",
    auth(200, { id: "00000000-0000-0000-0000-0000000550a1", aud: "authenticated" }),
  );
  assertEquals(await s("token"), "00000000-0000-0000-0000-0000000550a1");
});

Deno.test("sesión: un 401 o un 403 es que el token no vale", async () => {
  for (const estado of [401, 403]) {
    const s = sesionConSupabase("http://127.0.0.1:1", "clave-publica", auth(estado, { code: estado, msg: "x" }));
    assertEquals(await s("token"), null);
  }
});

Deno.test("sesión: un 429 o un 5xx del servidor de auth es que no se ha podido comprobar", async () => {
  for (const estado of [429, 500, 503]) {
    const s = sesionConSupabase("http://127.0.0.1:1", "clave-publica", auth(estado, { code: estado, msg: "x" }));
    await assertRejects(() => s("token"));
  }
});
