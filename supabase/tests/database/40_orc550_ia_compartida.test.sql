-- ORC-550: la IA con la clave del dueño. Permisos, reserva, ajuste, límites, ritmo, mes, quitar el acceso, borrar la
-- cuenta y el panel del dueño. La concurrencia de verdad (varias sesiones a la vez) está en
-- supabase/tests/api/ia_compartida.py. Usuarios e importes inventados.
begin;
create extension if not exists pgtap with schema extensions;

select plan(88);

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-0000000550a1', 'marta550@savethemoney.invalid', '{"username":"marta550","display_name":"Marta"}'),
  ('00000000-0000-0000-0000-0000000550b2', 'ivan550@savethemoney.invalid', '{"username":"ivan550","display_name":"Iván"}'),
  ('00000000-0000-0000-0000-0000000550c3', 'nora550@savethemoney.invalid', '{"username":"nora550","display_name":"   "}'),
  ('00000000-0000-0000-0000-0000000550d4', 'lucia550@savethemoney.invalid', '{"username":"lucia550"}');

create function pg_temp.login(user_id uuid) returns void language sql as $$
  select set_config('role', 'authenticated', true),
         set_config('request.jwt.claims', json_build_object('sub', user_id, 'role', 'authenticated')::text, true);
$$;

create function pg_temp.logout() returns void language sql as $$
  select set_config('role', 'postgres', true),
         set_config('request.jwt.claims', '', true);
$$;

-- Reserva como la función ia-importar: 1000 tokens de entrada y 1000 de salida, 0,0006 $ (600 000 nanodólares).
create function pg_temp.reserva(u uuid, entrada integer default 1000, salida integer default 1000) returns jsonb
language sql as $$ select public.ia_reservar(u, 'claude-haiku-5-5', entrada, salida); $$;

create function pg_temp.uso(r jsonb) returns private.ia_uso language sql as $$
  select * from private.ia_uso where id = (r ->> 'id')::uuid;
$$;

create temp table este_mes on commit drop as select private.ia_mes(now()) as mes;
grant select on este_mes to authenticated;

-- Permisos ------------------------------------------------------------------------------------------------------
select ok((select bool_and(relrowsecurity) from pg_class
           where oid in ('private.ia_ajustes'::regclass, 'private.ia_precios'::regclass,
                         'private.ia_autorizadas'::regclass, 'private.ia_uso'::regclass)),
  'las cuatro tablas con RLS');
select is(
  (select count(*)::int from (values ('anon'), ('authenticated'), ('service_role')) r(rol),
     (values ('private.ia_ajustes'), ('private.ia_precios'), ('private.ia_autorizadas'), ('private.ia_uso')) t(tabla),
     (values ('select'), ('insert'), ('update'), ('delete')) p(priv)
   where has_table_privilege(r.rol, t.tabla, p.priv)),
  0, 'ni anon, ni las cuentas, ni service_role leen o tocan las tablas');
select is(
  (select count(*)::int from pg_proc p
   where p.oid in ('public.ia_reservar(uuid, text, integer, integer)'::regprocedure,
                   'public.ia_cerrar(uuid, text, integer, integer, integer, boolean)'::regprocedure)
     and (has_function_privilege('anon', p.oid, 'execute') or has_function_privilege('authenticated', p.oid, 'execute')
          or not has_function_privilege('service_role', p.oid, 'execute'))),
  0, 'reservar y cerrar: sólo service_role, la de la función');
select is(
  (select count(*)::int from pg_proc p
   where p.oid in ('public.ia_estado()'::regprocedure, 'public.ia_panel()'::regprocedure,
                   'public.ia_dar_acceso(text, integer)'::regprocedure,
                   'public.ia_cambiar_limite(uuid, integer)'::regprocedure,
                   'public.ia_quitar_acceso(uuid)'::regprocedure, 'public.ia_interruptor(boolean)'::regprocedure)
     and (has_function_privilege('anon', p.oid, 'execute') or not has_function_privilege('authenticated', p.oid, 'execute'))),
  0, 'estado y panel: con sesión, nunca anon');
select is(
  (select count(*)::int from pg_proc p
   where p.pronamespace = 'private'::regnamespace and p.proname like 'ia\_%'
     and (has_function_privilege('anon', p.oid, 'execute') or has_function_privilege('authenticated', p.oid, 'execute')
          or has_function_privilege('service_role', p.oid, 'execute'))),
  0, 'las de private (dueño, tope total y ayudas): sólo desde el editor SQL');
select is(
  (select coalesce(string_agg(p.proname, ' ' order by p.proname), '') from pg_proc p
   where p.proname like 'ia\_%' and p.pronamespace in ('public'::regnamespace, 'private'::regnamespace)
     and not coalesce(p.proconfig @> array['search_path=""'], false)),
  '', 'todas con search_path vacío');

-- Antes de nada: apagada, sin dueño y sin nadie --------------------------------------------------------------------
update private.ia_ajustes set peticiones_por_minuto = 600;
select is(pg_temp.reserva('00000000-0000-0000-0000-0000000550a1'), '{"error": "sin_autorizar"}', 'nace sin nadie autorizado');
select private.ia_fijar_dueno(' Marta550 ');
select is((select dueno from private.ia_ajustes), '00000000-0000-0000-0000-0000000550a1'::uuid, 'el dueño se fija por su usuario');
select is((select tope_mes_nd from private.ia_autorizadas where user_id = '00000000-0000-0000-0000-0000000550a1'), null,
  'y tiene acceso sin límite propio');
select is(pg_temp.reserva('00000000-0000-0000-0000-0000000550a1'), '{"error": "ia_desactivada"}', 'nace apagada');
select is(pg_temp.reserva('00000000-0000-0000-0000-0000000550b2'), '{"error": "sin_autorizar"}',
  'apagada, quien no está autorizado sólo sabe que no lo está');
select throws_ok($$ select private.ia_fijar_dueno('nadie550') $$, 'P0002', null, 'un dueño que no existe no se fija');

-- El panel: sólo el dueño ---------------------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-0000000550b2');
select throws_ok($$ select public.ia_panel() $$, '42501', null, 'otra cuenta no ve el panel');
select throws_ok($$ select public.ia_dar_acceso('ivan550', 2000) $$, '42501', null, 'ni se da acceso');
select throws_ok($$ select public.ia_interruptor(true) $$, '42501', null, 'ni la enciende');
select throws_ok($$ select public.ia_cambiar_limite('00000000-0000-0000-0000-0000000550b2', 10000) $$, '42501', null,
  'ni se sube el límite');
select throws_ok($$ select public.ia_quitar_acceso('00000000-0000-0000-0000-0000000550c3') $$, '42501', null,
  'ni se quita el acceso a otra');
select throws_ok($$ select public.ia_reservar('00000000-0000-0000-0000-0000000550b2', 'claude-haiku-5-5', 1, 1) $$, '42501',
  null, 'ni reserva por su cuenta');
select throws_ok($$ delete from private.ia_uso $$, '42501', null, 'ni borra el uso');
select throws_ok($$ select * from private.ia_autorizadas $$, '42501', null, 'ni lee quién está autorizado');
select is(public.ia_estado(), '{"autorizada": false}', 'su estado sólo dice que no está autorizada');

select pg_temp.login('00000000-0000-0000-0000-0000000550a1');
select is(public.ia_interruptor(true), '{"activa": true}', 'el dueño la enciende');
select is(public.ia_dar_acceso('ivan550', 99), '{"error": "cantidad_no_valida"}', 'menos de 1 $ no vale');
select is(public.ia_dar_acceso('ivan550', 10001), '{"error": "cantidad_no_valida"}', 'ni más de 100 $');
select is(public.ia_dar_acceso('iva', 2000), '{"error": "no_existe"}', 'sin búsqueda parcial');
select is(public.ia_dar_acceso('nadie550', 2000), '{"error": "no_existe"}', 'un usuario que no existe');
select is(public.ia_dar_acceso(' IVAN550 ', 2000),
  '{"id": "00000000-0000-0000-0000-0000000550b2", "usuario": "ivan550", "nombre": "Iván"}',
  'da acceso a Iván con 20 $, y enseña su nombre para confirmar que es él');
select is(public.ia_dar_acceso('ivan550', 2000), '{"error": "ya_tiene_acceso"}', 'dos veces no');
select is(public.ia_dar_acceso('nora550', null) ->> 'id', '00000000-0000-0000-0000-0000000550c3', 'Nora, con el de por defecto');
select is(public.ia_quitar_acceso('00000000-0000-0000-0000-0000000550a1'), '{"error": "es_dueno"}',
  'al dueño no se le quita desde el panel');
select is(public.ia_cambiar_limite('00000000-0000-0000-0000-0000000550a1', 2000), '{"error": "es_dueno"}',
  'ni se le pone límite propio');
select pg_temp.logout();
select is((select tope_mes_nd from private.ia_autorizadas where user_id = '00000000-0000-0000-0000-0000000550c3'),
  20000000000::bigint, 'el de por defecto es 20 $');

-- Reserva y ajuste ----------------------------------------------------------------------------------------------
select is(public.ia_reservar('00000000-0000-0000-0000-0000000550b2', 'otro-modelo', 1, 1), '{"error": "ia_no_disponible"}',
  'precio desconocido: no se llama');
create temp table r1 on commit drop as select pg_temp.reserva('00000000-0000-0000-0000-0000000550b2') as j;
select ok((select j ? 'id' from r1), 'Iván reserva');
select is((select (pg_temp.uso(j)).reservado_nd from r1), 600000::bigint, '1000 × 100 + 1000 × 500 nanodólares');
select is((select (pg_temp.uso(j)).mes from r1), (select mes from este_mes), 'en el mes de ahora');
select is((select public.ia_cerrar((j ->> 'id')::uuid, 'hecha', 800, 50, 0, false) ->> 'cerrada' from r1), 'true', 'se cierra');
select is((select (pg_temp.uso(j)).coste_nd from r1), 105000::bigint, 'con el uso real: 800 × 100 + 50 × 500');
select is((select public.ia_cerrar((j ->> 'id')::uuid, 'sin_uso', null, null, null, false) from r1), '{"cerrada": false}',
  'una reserva cerrada no se vuelve a cerrar');
select is((select (pg_temp.uso(j)).coste_nd from r1), 105000::bigint, 'y no cambia');

create temp table r2 on commit drop as select pg_temp.reserva('00000000-0000-0000-0000-0000000550b2') as j;
select public.ia_cerrar((select (j ->> 'id')::uuid from r2), 'sin_coste', null, null, null, false);
select is((select (pg_temp.uso(j)).coste_nd from r2), 0::bigint, 'un error que Anthropic no cobra cuenta 0');
create temp table r3 on commit drop as select pg_temp.reserva('00000000-0000-0000-0000-0000000550b2') as j;
select public.ia_cerrar((select (j ->> 'id')::uuid from r3), 'sin_uso', null, null, null, false);
select is((select (pg_temp.uso(j)).coste_nd from r3), 600000::bigint, 'sin saber qué ha pasado cuenta lo reservado');
create temp table r4 on commit drop as select pg_temp.reserva('00000000-0000-0000-0000-0000000550b2') as j;
select is(private.ia_gastado((select mes from este_mes), '00000000-0000-0000-0000-0000000550b2'), 1305000::bigint,
  'una reserva sin cerrar (la función murió) cuenta entera');
select public.ia_cerrar((select (j ->> 'id')::uuid from r4), 'hecha', 1000, 10, 300, false);
select is((select (pg_temp.uso(j)).coste_nd from r4), 255000::bigint, 'los tokens de caché, al precio de salida');
create temp table r5 on commit drop as select pg_temp.reserva('00000000-0000-0000-0000-0000000550b2') as j;
select public.ia_cerrar((select (j ->> 'id')::uuid from r5), 'hecha', 100001, 10, 0, false);
select is((select (pg_temp.uso(j)).coste_nd from r5), 50025500::bigint, 'más de 100 000 de entrada: precio largo');
select is((select (pg_temp.uso(j)).coste_nd > (pg_temp.uso(j)).reservado_nd from r5), true,
  'si el uso real pasa de lo reservado, cuenta el real');
select throws_ok($$ select public.ia_cerrar(gen_random_uuid(), 'hecha', null, 1, 0, false) $$, '22023', null,
  'hecha sin uso no vale');
select throws_ok($$ select public.ia_cerrar(gen_random_uuid(), 'gratis', 1, 1, 0, false) $$, '22023', null,
  'un resultado desconocido no vale');

-- Límite de la persona ------------------------------------------------------------------------------------------
-- Iván lleva 50 985 500 nanodólares (0,05 $ y un poco). Con un límite de 1 $, una reserva de 1,001 $ no cabe.
select pg_temp.login('00000000-0000-0000-0000-0000000550a1');
select public.ia_cambiar_limite('00000000-0000-0000-0000-0000000550b2', 100);
select pg_temp.logout();
create temp table lp on commit drop as
  select pg_temp.reserva('00000000-0000-0000-0000-0000000550b2', 10000, 2000000) as j;
select is((select j - 'mes' - 'renueva' from lp),
  '{"error": "limite_persona", "tope_centimos": 100, "queda_centimos": 94, "coste_maximo_centimos": 101}',
  'no cabe: dice el límite, lo que queda y lo que costaría');
select is((select j ->> 'mes' from lp), to_char((select mes from este_mes), 'YYYY-MM'), 'con el mes');
select is((select j ->> 'renueva' from lp), to_char(((select mes from este_mes) + interval '1 month')::date, 'YYYY-MM-DD') || 'T00:00:00Z',
  'y el instante en que se renueva, en UTC');
select ok(pg_temp.reserva('00000000-0000-0000-0000-0000000550b2') ? 'id', 'una pequeña sí cabe');

-- Límite de todos -----------------------------------------------------------------------------------------------
select private.ia_fijar_tope_total(1);
select is(pg_temp.reserva('00000000-0000-0000-0000-0000000550a1', 100000, 2000000) ->> 'error', 'limite_total',
  'el dueño, sin límite propio, para en el de todos');
select is(pg_temp.reserva('00000000-0000-0000-0000-0000000550c3', 100000, 2000000) ->> 'error', 'limite_total',
  'y Nora también');
select is(pg_temp.reserva('00000000-0000-0000-0000-0000000550d4', 100000, 2000000), '{"error": "sin_autorizar"}',
  'quien no está autorizada no sabe que se ha llegado al de todos');
select ok(pg_temp.reserva('00000000-0000-0000-0000-0000000550a1') ? 'id', 'lo que cabe, cabe');
select private.ia_fijar_tope_total(100);

-- Ritmo ---------------------------------------------------------------------------------------------------------
update private.ia_ajustes set peticiones_por_minuto = 2;
select ok(pg_temp.reserva('00000000-0000-0000-0000-0000000550c3') ? 'id', 'Nora pide una');
select ok(pg_temp.reserva('00000000-0000-0000-0000-0000000550c3') ? 'id', 'y otra');
select is(pg_temp.reserva('00000000-0000-0000-0000-0000000550c3') ->> 'error', 'demasiadas_seguidas', 'la tercera en el minuto, no');
select ok((pg_temp.reserva('00000000-0000-0000-0000-0000000550c3') ->> 'reintentar_en')::int between 1 and 60,
  'y dice cuándo reintentar');
select ok((select count(*) from private.ia_uso where user_id = '00000000-0000-0000-0000-0000000550c3') = 2,
  'las que no pasan no se apuntan');
update private.ia_ajustes set peticiones_por_minuto = 600;

-- Mes -----------------------------------------------------------------------------------------------------------
select is(private.ia_periodo('2026-12-01'), '{"mes": "2026-12", "renueva": "2027-01-01T00:00:00Z"}',
  'diciembre se renueva el 1 de enero a las 00:00 UTC, que la app enseña en su hora');
select is(private.ia_mes('2026-12-31 23:59:59+00'), '2026-12-01'::date, 'el 31 a las 23:59 UTC es diciembre');
select is(private.ia_mes('2027-01-01 00:00:00+00'), '2027-01-01'::date, 'el 1 a las 00:00 UTC ya es enero');
select is(private.ia_mes('2027-01-01 00:30:00+01'), '2026-12-01'::date, 'el 1 a las 00:30 de Madrid aún es diciembre');
insert into private.ia_uso (user_id, mes, creada_en, modelo, estado, reservado_nd, coste_nd, entrada_nd, salida_nd,
                            umbral_largo, entrada_largo_nd, salida_largo_nd)
values ('00000000-0000-0000-0000-0000000550c3', ((select mes from este_mes) - interval '1 month')::date, now() - interval '40 days',
        'claude-haiku-5-5', 'hecha', 20000000000, 20000000000, 100, 500, 100000, 500, 2500);
select ok(pg_temp.reserva('00000000-0000-0000-0000-0000000550c3') ? 'id', 'lo del mes pasado no cuenta en este');

-- Lo que ve cada cuenta -----------------------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-0000000550b2');
create temp table e_ivan on commit drop as select public.ia_estado() as j;
select is((select j - 'mes' - 'renueva' from e_ivan),
  '{"activa": true, "limita": "persona", "es_dueno": false, "autorizada": true, "tope_centimos": 100, "queda_centimos": 94, "gastado_centimos": 6}',
  'Iván ve lo suyo: límite, gastado (hacia arriba) y lo que queda (hacia abajo)');
select is((select j ->> 'renueva' from e_ivan), to_char(((select mes from este_mes) + interval '1 month')::date, 'YYYY-MM-DD') || 'T00:00:00Z',
  'y cuándo se renueva');
select pg_temp.login('00000000-0000-0000-0000-0000000550a1');
select is(public.ia_estado() ->> 'es_dueno', 'true', 'la dueña sabe que lo es');
select is(public.ia_estado() ->> 'tope_centimos', null, 'sin límite propio');
create temp table panel on commit drop as select public.ia_panel() as j;
select is((select jsonb_agg(p ->> 'usuario') from panel, jsonb_array_elements(j -> 'personas') p),
  '["marta550", "ivan550", "nora550"]', 'el panel: la dueña primero y luego por usuario');
select is((select jsonb_agg(p -> 'nombre') from panel, jsonb_array_elements(j -> 'personas') p),
  '["Marta", "Iván", null]', 'con el nombre visible de cada una; sólo espacios sale nulo');
select is((select j ->> 'tope_total_centimos' from panel), '10000', 'de 100 $');
select is((select j ->> 'clave_rechazada' from panel), 'false', 'la clave no ha fallado');

-- La clave falla ------------------------------------------------------------------------------------------------
select pg_temp.logout();
create temp table rk on commit drop as select pg_temp.reserva('00000000-0000-0000-0000-0000000550c3') as j;
select public.ia_cerrar((select (j ->> 'id')::uuid from rk), 'sin_coste', null, null, null, true);
select pg_temp.login('00000000-0000-0000-0000-0000000550a1');
select is(public.ia_panel() ->> 'clave_rechazada', 'true', 'si Anthropic rechaza la clave, el dueño lo ve');
select pg_temp.logout();
create temp table rk2 on commit drop as select pg_temp.reserva('00000000-0000-0000-0000-0000000550c3') as j;
select public.ia_cerrar((select (j ->> 'id')::uuid from rk2), 'hecha', 10, 10, 0, false);
select pg_temp.login('00000000-0000-0000-0000-0000000550a1');
select is(public.ia_panel() ->> 'clave_rechazada', 'false', 'y deja de verlo con la siguiente que va bien');

-- Interruptor ---------------------------------------------------------------------------------------------------
select public.ia_interruptor(false);
select pg_temp.logout();
select is(pg_temp.reserva('00000000-0000-0000-0000-0000000550a1'), '{"error": "ia_desactivada"}',
  'apagada, ni la dueña la usa');
select is((select count(*)::int from private.ia_autorizadas), 3, 'los accesos se quedan');
create temp table antes on commit drop as select private.ia_gastado((select mes from este_mes), null) as nd;
select pg_temp.login('00000000-0000-0000-0000-0000000550a1');
select public.ia_interruptor(true);

-- Quitar el acceso ----------------------------------------------------------------------------------------------
-- Iván tiene una petición en marcha cuando la dueña le quita el acceso.
select pg_temp.logout();
create temp table rq on commit drop as select pg_temp.reserva('00000000-0000-0000-0000-0000000550b2') as j;
select ok((select j ? 'id' from rq), 'Iván tiene una petición en marcha');
select pg_temp.login('00000000-0000-0000-0000-0000000550a1');
select is(public.ia_quitar_acceso('00000000-0000-0000-0000-0000000550b2') ->> 'id', '00000000-0000-0000-0000-0000000550b2',
  'la dueña quita el acceso a Iván');
select pg_temp.logout();
select is((select public.ia_cerrar((j ->> 'id')::uuid, 'sin_coste', null, null, null, false) from rq),
  '{"cerrada": true, "queda_centimos": null}', 'esa petición se cierra sin decirle cuánto queda entre todos');
select is(pg_temp.reserva('00000000-0000-0000-0000-0000000550b2'), '{"error": "sin_autorizar"}', 'desde la petición siguiente');
select is(private.ia_gastado((select mes from este_mes), null), (select nd from antes), 'lo que gastó sigue contando');

-- Borrar la cuenta ----------------------------------------------------------------------------------------------
create temp table antes2 on commit drop as select private.ia_gastado((select mes from este_mes), null) as nd;
delete from auth.users where id = '00000000-0000-0000-0000-0000000550c3';
select is((select count(*)::int from private.ia_autorizadas where user_id = '00000000-0000-0000-0000-0000000550c3'), 0,
  'al borrar la cuenta se va su acceso');
select is((select count(*)::int from private.ia_uso where user_id = '00000000-0000-0000-0000-0000000550c3'), 0,
  'y su uso deja de ser suyo');
select is(private.ia_gastado((select mes from este_mes), null), (select nd from antes2),
  'pero no devuelve presupuesto al total del mes');

-- Cambiar de dueño ---------------------------------------------------------------------------------------------
select private.ia_fijar_dueno('lucia550');
select is((select count(*)::int from private.ia_autorizadas where user_id = '00000000-0000-0000-0000-0000000550a1'), 0,
  'al cambiar de dueño, el anterior pierde el acceso');
select is((select tope_mes_nd is null from private.ia_autorizadas where user_id = '00000000-0000-0000-0000-0000000550d4'), true,
  'y el nuevo lo tiene sin límite propio');

select * from finish();
rollback;
