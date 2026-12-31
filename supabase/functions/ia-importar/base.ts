// La base de datos y la sesión de verdad, con supabase-js (ORC-550).
//
// * La sesión se comprueba con el servidor de auth (`getUser`): vale con las claves de firma nuevas y con las antiguas,
//   y una cuenta borrada deja de valer aunque su token no haya caducado.
// * La reserva y el cierre van con la clave de servicio, porque sólo service_role puede llamar a ia_reservar e
//   ia_cerrar. Esa clave la pone Supabase en la función; nunca sale de aquí.

import { createClient, type SupabaseClient } from "@supabase/supabase-js";
import type { Base, Reserva, Sesion, Uso } from "./manejador.ts";

const opciones = { auth: { persistSession: false, autoRefreshToken: false, detectSessionInUrl: false } };

export function sesionConSupabase(url: string, clavePublica: string, fetchDePrueba?: typeof fetch): Sesion {
  const cliente = createClient(url, clavePublica, {
    ...opciones,
    ...(fetchDePrueba ? { global: { fetch: fetchDePrueba } } : {}),
  });
  return async (token) => {
    const { data, error } = await cliente.auth.getUser(token);
    if (error) {
      // 4xx: el token no vale. Un 429 (el límite del propio auth), otro estado o ninguno: no se ha podido comprobar.
      const estado = (error as { status?: number }).status ?? 0;
      if (estado >= 400 && estado < 500 && estado !== 429) return null;
      throw new Error("sesion");
    }
    return data.user?.id ?? null;
  };
}

export function baseConSupabase(url: string, claveDeServicio: string): Base {
  const cliente: SupabaseClient = createClient(url, claveDeServicio, opciones);
  return {
    async reserva(usuario, modelo, entrada, salida) {
      const { data, error } = await cliente.rpc("ia_reservar", {
        p_usuario: usuario,
        p_modelo: modelo,
        p_entrada: entrada,
        p_salida: salida,
      });
      if (error || typeof data !== "object" || data === null) throw new Error("reserva");
      return data as Reserva;
    },
    async cierra(id, resultado, uso: Uso | null, claveRechazada) {
      const { data, error } = await cliente.rpc("ia_cerrar", {
        p_id: id,
        p_resultado: resultado,
        p_entrada: uso?.entrada ?? null,
        p_salida: uso?.salida ?? null,
        p_cache: uso?.cache ?? null,
        p_clave_rechazada: claveRechazada,
      });
      if (error) throw new Error("cierre");
      const queda = (data as { queda_centimos?: unknown } | null)?.queda_centimos;
      return typeof queda === "number" ? queda : null;
    },
  };
}

/** La clave de servicio: la antigua (SUPABASE_SERVICE_ROLE_KEY) o la primera de las nuevas (SUPABASE_SECRET_KEYS). */
export function claveDeServicio(env: (k: string) => string | undefined): string | undefined {
  return env("SUPABASE_SERVICE_ROLE_KEY") || primeraDe(env("SUPABASE_SECRET_KEYS"));
}

/** La clave pública: la antigua (SUPABASE_ANON_KEY) o la primera de las nuevas (SUPABASE_PUBLISHABLE_KEYS). */
export function clavePublica(env: (k: string) => string | undefined): string | undefined {
  return env("SUPABASE_ANON_KEY") || primeraDe(env("SUPABASE_PUBLISHABLE_KEYS"));
}

function primeraDe(json: string | undefined): string | undefined {
  if (!json) return undefined;
  try {
    const v = JSON.parse(json);
    const primera = Array.isArray(v) ? v[0] : typeof v === "object" && v !== null ? Object.values(v)[0] : undefined;
    return typeof primera === "string" ? primera : undefined;
  } catch {
    return undefined;
  }
}
