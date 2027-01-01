// La función ia-importar (ORC-550). Aquí sólo se juntan las piezas; lo que hace está en manejador.ts y el contrato con
// las apps en docs/ia-en-el-servidor.md.
//
// Secretos: IA_ANTHROPIC_CLAVE (la clave de Anthropic, sólo para esto) la pone el dueño en el panel de Supabase.
// SUPABASE_URL y las claves de Supabase las pone Supabase.

import { baseConSupabase, claveDeServicio, clavePublica, sesionConSupabase } from "./base.ts";
import { iaConSdk } from "./ia.ts";
import { creaManejador } from "./manejador.ts";

const env = (k: string) => Deno.env.get(k);
const url = env("SUPABASE_URL") ?? "";
const clave = env("IA_ANTHROPIC_CLAVE");

Deno.serve(creaManejador({
  sesion: sesionConSupabase(url, clavePublica(env) ?? ""),
  base: baseConSupabase(url, claveDeServicio(env) ?? ""),
  ia: clave ? iaConSdk(clave) : null,
}));
