-- ORC-550: la IA al importar con la clave de Anthropic del dueño, desde la función ia-importar de Supabase.
--
-- La clave no está aquí: es un secreto de las Edge Functions. Aquí están las cuentas que pueden usarla, los límites y el
-- registro de uso (quién, cuándo, tokens, coste y estado; nunca las filas ni la petición). Decisión y contrato:
-- docs/decisiones/ia-al-importar.md y docs/ia-en-el-servidor.md.
--
-- * Las tablas van en el esquema private, que PostgREST no publica, con RLS y sin permisos para nadie: sólo las tocan
--   las funciones de abajo.
-- * Dinero en nanodólares (1 $ = 10^9), en bigint. Los precios, en nanodólares por token: 0,10 $ por millón de tokens
--   son 100. Nada pasa por coma flotante.
-- * La reserva y el ajuste los hace la función ia-importar con el rol service_role (ia_reservar, ia_cerrar). Las apps
--   sólo leen su estado (ia_estado) y, la cuenta del dueño, el panel y sus cambios (ia_panel y las cuatro siguientes).
-- * Quién es el dueño se fija una vez desde el editor SQL del panel de Supabase con private.ia_fijar_dueno('usuario'):
--   su usuario no se escribe en el repositorio.
-- * Nace apagada (activa = false) y sin nadie autorizado: no cambia nada de lo que hoy funciona.

-- Tablas -----------------------------------------------------------------------------------------------------------

create table private.ia_ajustes (
  id smallint primary key default 1 check (id = 1),
  -- El interruptor general. Apagada, nadie puede usarla, tampoco el dueño.
  activa boolean not null default false,
  dueno uuid references auth.users (id) on delete set null,
  -- 100 $ al mes entre todos. Sólo se cambia desde el editor SQL (private.ia_fijar_tope_total).
  tope_total_mes_nd bigint not null default 100000000000 check (tope_total_mes_nd >= 0),
  -- El de una cuenta nueva si no se dice otro: 20 $.
  tope_persona_por_defecto_nd bigint not null default 20000000000 check (tope_persona_por_defecto_nd >= 0),
  peticiones_por_minuto integer not null default 10 check (peticiones_por_minuto between 1 and 600),
  -- Cuándo dijo Anthropic por última vez que la clave no vale (401 o 403), o que falta. Se borra con la siguiente que va bien.
  clave_rechazada_en timestamptz
);
insert into private.ia_ajustes default values;

-- Precio de cada modelo. Sin fila, la función no llama: precio desconocido.
create table private.ia_precios (
  modelo text primary key,
  entrada_nd integer not null check (entrada_nd > 0),
  salida_nd integer not null check (salida_nd > 0),
  -- Con más tokens de entrada que esto, vale el precio largo para toda la llamada.
  umbral_largo integer not null check (umbral_largo > 0),
  entrada_largo_nd integer not null check (entrada_largo_nd > 0),
  salida_largo_nd integer not null check (salida_largo_nd > 0),
  leido_en date not null,
  fuente text not null
);
-- https://platform.claude.com/docs/en/about-claude/pricing, leída el 2026-12-31: Claude Haiku 5.5, 0,10 $ y 0,50 $ por
-- millón de tokens de entrada y de salida hasta 100 000 tokens de entrada, y 0,50 $ y 2,50 $ por encima.
insert into private.ia_precios values
  ('claude-haiku-5-5', 100, 500, 100000, 500, 2500, '2026-12-31', 'https://platform.claude.com/docs/en/about-claude/pricing');

create table private.ia_autorizadas (
  user_id uuid primary key references auth.users (id) on delete cascade,
  -- Nulo: sin límite propio (sólo cuenta el de todos).
  tope_mes_nd bigint check (tope_mes_nd >= 0),
  autorizada_en timestamptz not null default now()
);

create table private.ia_uso (
  id uuid primary key default gen_random_uuid(),
  -- Al borrar la cuenta queda en nulo: la fila sigue y su gasto sigue contando en el total del mes.
  user_id uuid references auth.users (id) on delete set null,
  -- Primer día del mes, en UTC (private.ia_mes).
  mes date not null,
  creada_en timestamptz not null default now(),
  cerrada_en timestamptz,
  modelo text not null,
  estado text not null default 'reservada' check (estado in ('reservada', 'hecha', 'sin_uso', 'sin_coste')),
  reservado_nd bigint not null check (reservado_nd >= 0),
  -- Lo que cuenta: nulo mientras está reservada (cuenta lo reservado).
  coste_nd bigint check (coste_nd >= 0),
  tokens_entrada integer check (tokens_entrada >= 0),
  tokens_salida integer check (tokens_salida >= 0),
  tokens_cache integer check (tokens_cache >= 0),
  -- El precio con el que se reservó: el ajuste usa el mismo aunque cambie la tabla de precios entretanto.
  entrada_nd integer not null,
  salida_nd integer not null,
  umbral_largo integer not null,
  entrada_largo_nd integer not null,
  salida_largo_nd integer not null
);
create index ia_uso_mes on private.ia_uso (mes);
create index ia_uso_usuario on private.ia_uso (user_id, creada_en);

alter table private.ia_ajustes enable row level security;
alter table private.ia_precios enable row level security;
alter table private.ia_autorizadas enable row level security;
alter table private.ia_uso enable row level security;
revoke all on private.ia_ajustes, private.ia_precios, private.ia_autorizadas, private.ia_uso
  from public, anon, authenticated, service_role;

-- Ayudas ----------------------------------------------------------------------------------------------------------

-- El mes de un instante: se cuenta en UTC, como la facturación de Anthropic. El 1 de enero a las 00:30 de Madrid es
-- todavía diciembre.
create function private.ia_mes(t timestamptz)
returns date
language sql
immutable
set search_path = ''
as $$
  select (date_trunc('month', t at time zone 'UTC'))::date;
$$;

-- Lo que cuenta de una fila de uso.
create function private.ia_cuenta(u private.ia_uso)
returns bigint
language sql
immutable
set search_path = ''
as $$
  select coalesce(u.coste_nd, u.reservado_nd);
$$;

create function private.ia_gastado(p_mes date, p_usuario uuid)
returns bigint
language sql
stable
set search_path = ''
as $$
  select coalesce(sum(private.ia_cuenta(u)), 0)::bigint from private.ia_uso u
  where u.mes = p_mes and (p_usuario is null or u.user_id = p_usuario);
$$;

-- Nanodólares a céntimos de dólar: lo gastado hacia arriba y lo que queda hacia abajo. Ante la duda, se ha gastado más.
-- Nulo (sin límite propio) sigue nulo.
create function private.ia_centimos_arriba(nd bigint)
returns bigint language sql immutable strict set search_path = '' as $$ select (greatest(nd, 0) + 9999999) / 10000000; $$;
create function private.ia_centimos_abajo(nd bigint)
returns bigint language sql immutable strict set search_path = '' as $$ select greatest(nd, 0) / 10000000; $$;

-- El mes y el instante en que se renueva, para las respuestas: el día 1 del mes siguiente a las 00:00 UTC, en ISO 8601
-- («2027-01-01T00:00:00Z»), para que la app lo enseñe en la hora local.
create function private.ia_periodo(p_mes date)
returns jsonb language sql immutable set search_path = '' as $$
  select jsonb_build_object('mes', to_char(p_mes, 'YYYY-MM'),
                            'renueva', to_char((p_mes + interval '1 month')::date, 'YYYY-MM-DD') || 'T00:00:00Z');
$$;

create function private.ia_es_dueno()
returns boolean language sql stable security definer set search_path = '' as $$
  select auth.uid() is not null and exists (select 1 from private.ia_ajustes a where a.dueno = auth.uid());
$$;

revoke all on function private.ia_mes(timestamptz), private.ia_cuenta(private.ia_uso), private.ia_gastado(date, uuid),
  private.ia_centimos_arriba(bigint), private.ia_centimos_abajo(bigint), private.ia_periodo(date), private.ia_es_dueno()
  from public, anon, authenticated, service_role;

-- Reserva y ajuste (sólo la función ia-importar) ------------------------------------------------------------------

-- Reserva lo más que puede costar una llamada antes de hacerla. Todo pasa con la fila de ajustes bloqueada, así que dos
-- reservas no se cruzan: la segunda ve la primera. Devuelve {"id": ...} o {"error": código, ...}.
--
-- Una cuenta sin autorizar recibe sin_autorizar antes de mirar nada más: no sabe si está apagada, ni cuánto se ha
-- gastado, ni quién más la usa.
create function public.ia_reservar(p_usuario uuid, p_modelo text, p_entrada integer, p_salida integer)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  a private.ia_ajustes;
  p private.ia_precios;
  v_tope bigint;
  v_mes date := private.ia_mes(now());
  v_coste bigint;
  v_total bigint;
  v_persona bigint;
  v_recientes integer;
  v_primera timestamptz;
  v_id uuid;
begin
  if p_usuario is null or p_modelo is null or p_entrada is null or p_salida is null or p_entrada < 0 or p_salida < 0 then
    raise exception 'ia_reservar: argumentos no válidos' using errcode = '22023';
  end if;

  -- Antes del cerrojo: una cuenta sin autorizar no espera detrás de las reservas de otras, así que tampoco puede saber
  -- por el tiempo que hay alguien usándola.
  perform 1 from private.ia_autorizadas z where z.user_id = p_usuario;
  if not found then
    return jsonb_build_object('error', 'sin_autorizar');
  end if;

  select * into a from private.ia_ajustes where id = 1 for update;

  -- Otra vez con el cerrojo: si le acaban de quitar el acceso, ya no pasa.
  select z.tope_mes_nd into v_tope from private.ia_autorizadas z where z.user_id = p_usuario;
  if not found then
    return jsonb_build_object('error', 'sin_autorizar');
  end if;

  if not a.activa then
    return jsonb_build_object('error', 'ia_desactivada');
  end if;

  select * into p from private.ia_precios where modelo = p_modelo;
  if not found then
    return jsonb_build_object('error', 'ia_no_disponible');
  end if;

  select count(*), min(u.creada_en) into v_recientes, v_primera from private.ia_uso u
  where u.user_id = p_usuario and u.creada_en > now() - interval '1 minute';
  if v_recientes >= a.peticiones_por_minuto then
    return jsonb_build_object('error', 'demasiadas_seguidas',
      'reintentar_en', greatest(1, ceil(extract(epoch from (v_primera + interval '1 minute' - now()))))::integer);
  end if;

  if p_entrada > p.umbral_largo then
    v_coste := p_entrada::bigint * p.entrada_largo_nd + p_salida::bigint * p.salida_largo_nd;
  else
    v_coste := p_entrada::bigint * p.entrada_nd + p_salida::bigint * p.salida_nd;
  end if;

  v_persona := private.ia_gastado(v_mes, p_usuario);
  if v_tope is not null and v_persona + v_coste > v_tope then
    return jsonb_build_object('error', 'limite_persona',
      'tope_centimos', private.ia_centimos_abajo(v_tope),
      'queda_centimos', private.ia_centimos_abajo(v_tope - v_persona),
      'coste_maximo_centimos', private.ia_centimos_arriba(v_coste)) || private.ia_periodo(v_mes);
  end if;

  v_total := private.ia_gastado(v_mes, null);
  if v_total + v_coste > a.tope_total_mes_nd then
    return jsonb_build_object('error', 'limite_total',
      'queda_centimos', private.ia_centimos_abajo(a.tope_total_mes_nd - v_total),
      'coste_maximo_centimos', private.ia_centimos_arriba(v_coste)) || private.ia_periodo(v_mes);
  end if;

  insert into private.ia_uso (user_id, mes, modelo, reservado_nd, entrada_nd, salida_nd, umbral_largo, entrada_largo_nd,
                              salida_largo_nd)
  values (p_usuario, v_mes, p_modelo, v_coste, p.entrada_nd, p.salida_nd, p.umbral_largo, p.entrada_largo_nd,
          p.salida_largo_nd)
  returning id into v_id;
  return jsonb_build_object('id', v_id);
end;
$$;

-- Ajusta una reserva con lo que ha pasado. Sólo una vez: una reserva cerrada no cambia.
--   hecha:     Anthropic ha dicho el uso. Cuenta el uso real, aunque pase de lo reservado. Los tokens de caché, que
--              esta función no pide, se cobran al precio de salida: ante la duda, el más caro.
--   sin_coste: Anthropic ha contestado con un error que no se cobra (4xx o 529). Cuenta 0.
--   sin_uso:   no se sabe qué ha pasado (sin respuesta, cortada, sin uso o un 5xx). Cuenta lo reservado.
-- Una reserva que nunca se cierra (la función muere a mitad) cuenta lo reservado para siempre.
-- [p_clave_rechazada] apunta que la clave no vale, para el panel del dueño.
create function public.ia_cerrar(p_id uuid, p_resultado text, p_entrada integer, p_salida integer, p_cache integer,
                                 p_clave_rechazada boolean)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  u private.ia_uso;
  v_coste bigint;
  v_en bigint;
  v_tope bigint;
  v_queda bigint;
  a private.ia_ajustes;
begin
  if p_id is null or p_resultado is null or p_resultado not in ('hecha', 'sin_uso', 'sin_coste') then
    raise exception 'ia_cerrar: argumentos no válidos' using errcode = '22023';
  end if;
  if p_resultado = 'hecha' and (p_entrada is null or p_salida is null or p_entrada < 0 or p_salida < 0
                                or coalesce(p_cache, 0) < 0) then
    raise exception 'ia_cerrar: uso no válido' using errcode = '22023';
  end if;

  select * into u from private.ia_uso where id = p_id for update;
  if not found or u.estado <> 'reservada' then
    return jsonb_build_object('cerrada', false);
  end if;

  if p_resultado = 'hecha' then
    v_en := p_entrada::bigint + coalesce(p_cache, 0);
    if v_en > u.umbral_largo then
      v_coste := p_entrada::bigint * u.entrada_largo_nd + (p_salida::bigint + coalesce(p_cache, 0)) * u.salida_largo_nd;
    else
      v_coste := p_entrada::bigint * u.entrada_nd + (p_salida::bigint + coalesce(p_cache, 0)) * u.salida_nd;
    end if;
  elsif p_resultado = 'sin_coste' then
    v_coste := 0;
  else
    v_coste := u.reservado_nd;
  end if;

  update private.ia_uso set estado = p_resultado, coste_nd = v_coste, cerrada_en = now(),
    tokens_entrada = case when p_resultado = 'hecha' then p_entrada end,
    tokens_salida = case when p_resultado = 'hecha' then p_salida end,
    tokens_cache = case when p_resultado = 'hecha' then coalesce(p_cache, 0) end
  where id = p_id;

  if p_clave_rechazada then
    update private.ia_ajustes set clave_rechazada_en = now() where id = 1;
  elsif p_resultado = 'hecha' then
    update private.ia_ajustes set clave_rechazada_en = null where id = 1 and clave_rechazada_en is not null;
  end if;

  -- Lo que le queda a quien ha pedido, para la respuesta. Si le han quitado el acceso mientras tanto, nulo: sin
  -- autorizar no sabe cuánto queda entre todos.
  select * into a from private.ia_ajustes where id = 1;
  select z.tope_mes_nd into v_tope from private.ia_autorizadas z where z.user_id = u.user_id;
  if not found then
    return jsonb_build_object('cerrada', true, 'queda_centimos', null);
  end if;
  v_queda := a.tope_total_mes_nd - private.ia_gastado(u.mes, null);
  if v_tope is not null then
    v_queda := least(v_queda, v_tope - private.ia_gastado(u.mes, u.user_id));
  end if;
  return jsonb_build_object('cerrada', true, 'queda_centimos', private.ia_centimos_abajo(v_queda));
end;
$$;

revoke all on function public.ia_reservar(uuid, text, integer, integer) from public, anon, authenticated;
revoke all on function public.ia_cerrar(uuid, text, integer, integer, integer, boolean) from public, anon, authenticated;
grant execute on function public.ia_reservar(uuid, text, integer, integer) to service_role;
grant execute on function public.ia_cerrar(uuid, text, integer, integer, integer, boolean) to service_role;

-- Lo que ve cada cuenta -------------------------------------------------------------------------------------------

-- El estado de quien llama. Sin autorizar, sólo {"autorizada": false}: nada del interruptor, del gasto ni de otros.
create function public.ia_estado()
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  uid uuid := auth.uid();
  a private.ia_ajustes;
  v_tope bigint;
  v_mes date := private.ia_mes(now());
  v_persona bigint;
  v_queda_total bigint;
  v_queda bigint;
begin
  if uid is null then
    raise exception 'not authenticated' using errcode = '28000';
  end if;
  select z.tope_mes_nd into v_tope from private.ia_autorizadas z where z.user_id = uid;
  if not found then
    return jsonb_build_object('autorizada', false);
  end if;
  select * into a from private.ia_ajustes where id = 1;
  v_persona := private.ia_gastado(v_mes, uid);
  v_queda_total := a.tope_total_mes_nd - private.ia_gastado(v_mes, null);
  v_queda := case when v_tope is null then v_queda_total else least(v_queda_total, v_tope - v_persona) end;
  return jsonb_build_object(
    'autorizada', true,
    'activa', a.activa,
    'es_dueno', coalesce(a.dueno = uid, false),
    'tope_centimos', private.ia_centimos_abajo(v_tope),
    'gastado_centimos', private.ia_centimos_arriba(v_persona),
    'queda_centimos', private.ia_centimos_abajo(v_queda),
    'limita', case when v_tope is not null and v_tope - v_persona <= v_queda_total then 'persona' else 'total' end
  ) || private.ia_periodo(v_mes);
end;
$$;

revoke all on function public.ia_estado() from public, anon;
grant execute on function public.ia_estado() to authenticated;

-- El panel del dueño ----------------------------------------------------------------------------------------------
-- Sólo la cuenta que está en ia_ajustes.dueno. A cualquier otra, permiso denegado (42501), sin más detalle.

create function private.ia_solo_dueno()
returns void language plpgsql stable security definer set search_path = '' as $$
begin
  if not private.ia_es_dueno() then
    raise exception 'sin permiso' using errcode = '42501';
  end if;
end;
$$;
revoke all on function private.ia_solo_dueno() from public, anon, authenticated, service_role;

-- Gasto del mes, de todos y de cada persona autorizada, el interruptor y si Anthropic ha rechazado la clave. Lo gastado
-- por cuentas a las que se quitó el acceso o que se borraron cuenta en el total, aunque ya no salgan en la lista.
create function public.ia_panel()
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  a private.ia_ajustes;
  v_mes date := private.ia_mes(now());
  v_total bigint;
begin
  perform private.ia_solo_dueno();
  select * into a from private.ia_ajustes where id = 1;
  v_total := private.ia_gastado(v_mes, null);
  return jsonb_build_object(
    'activa', a.activa,
    'clave_rechazada', a.clave_rechazada_en is not null,
    'tope_total_centimos', private.ia_centimos_abajo(a.tope_total_mes_nd),
    'gastado_total_centimos', private.ia_centimos_arriba(v_total),
    'queda_total_centimos', private.ia_centimos_abajo(a.tope_total_mes_nd - v_total),
    'personas', coalesce((
      select jsonb_agg(jsonb_build_object(
          'id', z.user_id,
          'usuario', pr.username,
          'nombre', nullif(btrim(pr.display_name), ''),
          'es_dueno', z.user_id = a.dueno,
          'tope_centimos', private.ia_centimos_abajo(z.tope_mes_nd),
          'gastado_centimos', private.ia_centimos_arriba(g.nd),
          'en_su_limite', z.tope_mes_nd is not null and g.nd >= z.tope_mes_nd)
        order by z.user_id = a.dueno desc, pr.username)
      from private.ia_autorizadas z
      join public.profiles pr on pr.id = z.user_id
      cross join lateral (select private.ia_gastado(v_mes, z.user_id) as nd) g), '[]'::jsonb)
  ) || private.ia_periodo(v_mes);
end;
$$;

-- Da acceso a una cuenta por su usuario exacto (sin búsqueda parcial: no sirve para listar cuentas). Límite de 1 a 100 $,
-- en céntimos; nulo, el de por defecto. Devuelve {"id", "usuario", "nombre"} o {"error": "no_existe" |
-- "ya_tiene_acceso" | "cantidad_no_valida"}. El usuario es del primero que lo coge al registrarse y el nombre visible
-- lo escribe cada uno, así que ninguno de los dos confirma nada: el dueño escribe el usuario que la persona le ha dicho.
create function public.ia_dar_acceso(p_usuario text, p_tope_centimos integer)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_id uuid;
  v_usuario text;
  v_nombre text;
  v_tope bigint;
begin
  perform private.ia_solo_dueno();
  if p_tope_centimos is not null and p_tope_centimos not between 100 and 10000 then
    return jsonb_build_object('error', 'cantidad_no_valida');
  end if;
  select pr.id, pr.username, nullif(btrim(pr.display_name), '') into v_id, v_usuario, v_nombre
  from public.profiles pr where pr.username = lower(btrim(coalesce(p_usuario, '')));
  if not found then
    return jsonb_build_object('error', 'no_existe');
  end if;
  if p_tope_centimos is null then
    select a.tope_persona_por_defecto_nd into v_tope from private.ia_ajustes a where a.id = 1;
  else
    v_tope := p_tope_centimos::bigint * 10000000;
  end if;
  insert into private.ia_autorizadas (user_id, tope_mes_nd) values (v_id, v_tope) on conflict (user_id) do nothing;
  if not found then
    return jsonb_build_object('error', 'ya_tiene_acceso');
  end if;
  return jsonb_build_object('id', v_id, 'usuario', v_usuario, 'nombre', v_nombre);
end;
$$;

-- Cambia el límite de una cuenta autorizada (1 a 100 $, en céntimos). Si es menos de lo gastado, no pide más hasta el
-- mes que viene.
create function public.ia_cambiar_limite(p_id uuid, p_tope_centimos integer)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
begin
  perform private.ia_solo_dueno();
  if p_tope_centimos is null or p_tope_centimos not between 100 and 10000 then
    return jsonb_build_object('error', 'cantidad_no_valida');
  end if;
  -- El dueño no tiene límite propio: sólo cuenta el de todos.
  if p_id = (select a.dueno from private.ia_ajustes a where a.id = 1) then
    return jsonb_build_object('error', 'es_dueno');
  end if;
  update private.ia_autorizadas set tope_mes_nd = p_tope_centimos::bigint * 10000000 where user_id = p_id;
  if not found then
    return jsonb_build_object('error', 'no_existe');
  end if;
  return jsonb_build_object('id', p_id);
end;
$$;

-- Quita el acceso desde la petición siguiente. Lo que ha gastado sigue contando en el mes. Al dueño no se le quita
-- desde aquí: para que no use la IA está el interruptor.
create function public.ia_quitar_acceso(p_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
begin
  perform private.ia_solo_dueno();
  if p_id = (select a.dueno from private.ia_ajustes a where a.id = 1) then
    return jsonb_build_object('error', 'es_dueno');
  end if;
  delete from private.ia_autorizadas where user_id = p_id;
  if not found then
    return jsonb_build_object('error', 'no_existe');
  end if;
  return jsonb_build_object('id', p_id);
end;
$$;

-- El interruptor general: apagada, nadie la usa desde la petición siguiente. Los accesos y los límites se quedan.
create function public.ia_interruptor(p_activa boolean)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
begin
  perform private.ia_solo_dueno();
  if p_activa is null then
    raise exception 'ia_interruptor: argumento no válido' using errcode = '22023';
  end if;
  update private.ia_ajustes set activa = p_activa where id = 1;
  return jsonb_build_object('activa', p_activa);
end;
$$;

revoke all on function public.ia_panel(), public.ia_dar_acceso(text, integer), public.ia_cambiar_limite(uuid, integer),
  public.ia_quitar_acceso(uuid), public.ia_interruptor(boolean) from public, anon;
grant execute on function public.ia_panel(), public.ia_dar_acceso(text, integer), public.ia_cambiar_limite(uuid, integer),
  public.ia_quitar_acceso(uuid), public.ia_interruptor(boolean) to authenticated;

-- Sólo desde el editor SQL del panel de Supabase ------------------------------------------------------------------

-- Fija quién es el dueño, por su usuario de la app, y le da acceso sin límite propio. Se ejecuta una vez a mano. Si
-- había otro dueño, pierde el acceso (lo gastado sigue contando); si debe seguir, se le da desde el panel.
create function private.ia_fijar_dueno(p_usuario text)
returns void
language plpgsql
set search_path = ''
as $$
declare
  v_id uuid;
begin
  select pr.id into v_id from public.profiles pr where pr.username = lower(btrim(p_usuario));
  if not found then
    raise exception 'No hay ninguna cuenta con ese usuario' using errcode = 'P0002';
  end if;
  delete from private.ia_autorizadas z
  where z.user_id = (select a.dueno from private.ia_ajustes a where a.id = 1) and z.user_id <> v_id;
  update private.ia_ajustes set dueno = v_id where id = 1;
  insert into private.ia_autorizadas (user_id, tope_mes_nd) values (v_id, null)
  on conflict (user_id) do update set tope_mes_nd = null;
end;
$$;

-- Cambia el tope de todos, en dólares enteros.
create function private.ia_fijar_tope_total(p_dolares integer)
returns void
language plpgsql
set search_path = ''
as $$
begin
  if p_dolares is null or p_dolares < 0 then
    raise exception 'Pon una cantidad de 0 o más' using errcode = '22023';
  end if;
  update private.ia_ajustes set tope_total_mes_nd = p_dolares::bigint * 1000000000 where id = 1;
end;
$$;

revoke all on function private.ia_fijar_dueno(text), private.ia_fijar_tope_total(integer)
  from public, anon, authenticated, service_role;
