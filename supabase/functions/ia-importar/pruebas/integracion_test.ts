// La función entera contra el Supabase local (auth, PostgREST y la base de datos de verdad) y un Anthropic falso.
// Sólo corre con IA_PRUEBA_INTEGRACION=1 y el Supabase local arrancado; en CI va en el trabajo de Supabase.
// Comprueba lo que las otras pruebas simulan: que la sesión se valida con el servidor de auth, que la reserva y el
// cierre llegan a la base de datos con el coste exacto, y que una cuenta borrada deja de valer aunque su token no
// haya caducado. Datos inventados.
import { assert, assertEquals } from "@std/assert";
import { baseConSupabase, sesionConSupabase } from "../base.ts";
import { iaConSdk } from "../ia.ts";
import { creaManejador } from "../manejador.ts";

const activa = Deno.env.get("IA_PRUEBA_INTEGRACION") === "1";

async function ejecuta(programa: string, args: string[]): Promise<string> {
  const r = await new Deno.Command(programa, { args, stdout: "piped", stderr: "piped" }).output();
  if (!r.success) throw new Error(`${programa} ha fallado: ${new TextDecoder().decode(r.stderr)}`);
  return new TextDecoder().decode(r.stdout).trim();
}

Deno.test({
  name: "integración: sesión, reserva, llamada y cierre con el Supabase local",
  ignore: !activa,
  sanitizeResources: false,
  sanitizeOps: false,
  async fn() {
    const salida = await ejecuta("supabase", ["status", "-o", "json"]);
    const estado = JSON.parse(salida.slice(salida.indexOf("{")));
    const url: string = estado.API_URL;
    const anon: string = estado.ANON_KEY ?? estado.PUBLISHABLE_KEY;
    const servicio: string = estado.SERVICE_ROLE_KEY ?? estado.SECRET_KEY;
    const db: string = estado.DB_URL;
    const sql = (q: string) => ejecuta("psql", [db, "-v", "ON_ERROR_STOP=1", "-At", "-c", q]);

    async function alta() {
      const nombre = "iaint" + crypto.randomUUID().slice(0, 8);
      const r = await fetch(`${url}/auth/v1/signup`, {
        method: "POST",
        headers: { apikey: anon, "content-type": "application/json" },
        body: JSON.stringify({
          email: `${nombre}@savethemoney.invalid`,
          password: crypto.randomUUID(),
          data: { username: nombre },
        }),
      });
      const b = await r.json();
      assertEquals(r.status, 200);
      return { id: b.user.id as string, token: b.access_token as string };
    }

    const ana = await alta();
    const bruno = await alta();
    const antes = await sql("select row_to_json(a) from private.ia_ajustes a");
    await sql(`update private.ia_ajustes set activa = true, peticiones_por_minuto = 600;
               insert into private.ia_autorizadas (user_id, tope_mes_nd) values ('${ana.id}', 1000000000);`);

    // Cada llamada, una respuesta nueva (una copia con clone() la lee el SDK como texto, no como JSON).
    let respuestaIa = () =>
      new Response(
        JSON.stringify({
          id: "msg_prueba",
          type: "message",
          role: "assistant",
          model: "claude-haiku-5-5",
          stop_reason: "end_turn",
          content: [{
            type: "text",
            text: '{"entendida":true,"filas":[{"fila":1,"tipo":"suscripcion","seguridad":"alta"}]}',
          }],
          usage: { input_tokens: 812, output_tokens: 40 },
        }),
        { status: 200, headers: { "content-type": "application/json" } },
      );
    let llamadas = 0;
    const codigos: string[] = [];
    const fetchFalso = (() => {
      llamadas++;
      return Promise.resolve(respuestaIa());
    }) as typeof fetch;
    const manejador = creaManejador({
      sesion: sesionConSupabase(url, anon),
      base: baseConSupabase(url, servicio),
      ia: iaConSdk("sk-ant-prueba-inventada", fetchFalso),
      registra: (c) => codigos.push(c),
    });
    const pide = (token: string) =>
      manejador(
        new Request("http://localhost/ia-importar", {
          method: "POST",
          headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
          body: JSON.stringify({
            peticion: "Marca mis suscripciones",
            moneda: "EUR",
            filas: [{ fila: 1, fecha: "2026-10-17", concepto: "NETFLIX.COM", importe: -1299 }],
          }),
        }),
      );

    try {
      // Ana, autorizada.
      const r = await pide(ana.token);
      assertEquals(r.status, 200, `códigos registrados: ${codigos.join(", ")}`);
      const cuerpo = await r.json();
      assertEquals(cuerpo.filas, [{ fila: 1, tipo: "suscripcion", seguridad: "alta" }]);
      assertEquals(llamadas, 1);
      assertEquals(
        await sql(
          `select estado || ' ' || coste_nd || ' ' || tokens_entrada from private.ia_uso where user_id = '${ana.id}'`,
        ),
        `hecha ${812 * 100 + 40 * 500} 812`,
      );
      assert(typeof cuerpo.queda_centimos === "number" && cuerpo.queda_centimos <= 10000);

      // Bruno, sin autorizar: ni se llama ni sabe nada más.
      const rb = await pide(bruno.token);
      assertEquals([rb.status, await rb.json()], [403, { error: { codigo: "sin_autorizar" } }]);
      assertEquals(llamadas, 1);

      // Un token inventado no vale.
      const rf = await pide("no-es-un-token");
      assertEquals((await rf.json()).error.codigo, "sin_sesion");

      // Anthropic rechaza la clave: no cuenta y el dueño lo ve.
      respuestaIa = () =>
        new Response(JSON.stringify({ type: "error", error: { type: "authentication_error", message: "x" } }), {
          status: 401,
          headers: { "content-type": "application/json" },
        });
      const rk = await pide(ana.token);
      assertEquals((await rk.json()).error.codigo, "ia_no_disponible");
      assertEquals(await sql("select clave_rechazada_en is not null from private.ia_ajustes"), "t");
      assertEquals(
        await sql(
          `select string_agg(estado || ' ' || coste_nd, ',' order by creada_en) from private.ia_uso where user_id = '${ana.id}'`,
        ),
        `hecha ${812 * 100 + 40 * 500},sin_coste 0`,
      );

      // Al quitarle el acceso, la siguiente no pasa.
      await sql(`delete from private.ia_autorizadas where user_id = '${ana.id}'`);
      assertEquals((await (await pide(ana.token)).json()).error.codigo, "sin_autorizar");

      // Una cuenta borrada deja de valer aunque su token siga firmado y sin caducar.
      await sql(`insert into private.ia_autorizadas (user_id, tope_mes_nd) values ('${ana.id}', 1000000000);
                 delete from auth.users where id = '${ana.id}';`);
      assertEquals((await (await pide(ana.token)).json()).error.codigo, "sin_sesion");
    } finally {
      const a = JSON.parse(antes);
      await sql(`update private.ia_ajustes set activa = ${a.activa}, peticiones_por_minuto = ${a.peticiones_por_minuto},
                   clave_rechazada_en = ${a.clave_rechazada_en === null ? "null" : `'${a.clave_rechazada_en}'`};
                 delete from auth.users where id in ('${ana.id}', '${bruno.id}');`);
    }
  },
});
