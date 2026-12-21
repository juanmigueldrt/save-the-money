-- ORC-424: juntas. Cada junta es un apunte privado de quien la crea, sin invitaciones ni datos ajenos.
-- Usuarios, nombres e importes inventados.
begin;
create extension if not exists pgtap with schema extensions;

select plan(37);

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-00000000424a', 'ana424@savethemoney.invalid', '{"username":"ana424"}'),
  ('00000000-0000-0000-0000-00000000424b', 'bruno424@savethemoney.invalid', '{"username":"bruno424"}'),
  ('00000000-0000-0000-0000-00000000424c', 'carla424@savethemoney.invalid', '{"username":"carla424"}');

create function pg_temp.login(user_id uuid) returns void language sql as $$
  select set_config('role', 'authenticated', true),
         set_config('request.jwt.claims', json_build_object('sub', user_id, 'role', 'authenticated')::text, true);
$$;

create function pg_temp.logout() returns void language sql as $$
  select set_config('role', 'postgres', true),
         set_config('request.jwt.claims', '', true);
$$;

-- Ana y Bruno comparten hogar; Carla tiene el suyo.
select pg_temp.login('00000000-0000-0000-0000-00000000424a');
create temp table hogar on commit drop as select * from public.create_household('Casa de prueba 424');
create temp table invitacion on commit drop as select * from public.create_invite((select id from hogar));
grant select on hogar, invitacion to authenticated;
select pg_temp.login('00000000-0000-0000-0000-00000000424c');
create temp table hogar_carla on commit drop as select * from public.create_household('Piso de prueba 424');
grant select on hogar_carla to authenticated;
select pg_temp.login('00000000-0000-0000-0000-00000000424b');
select public.accept_invite((select code from invitacion));

-- Permisos ------------------------------------------------------------------------------------------------------
select pg_temp.logout();
select ok((select relrowsecurity from pg_class where oid = 'public.savings_circles'::regclass), 'juntas con RLS');
select ok((select relrowsecurity from pg_class where oid = 'public.savings_circle_contributions'::regclass), 'aportes con RLS');
select table_privs_are('public', 'savings_circles', 'anon', array[]::text[], 'anon no tiene permisos sobre las juntas');
select table_privs_are('public', 'savings_circle_contributions', 'anon', array[]::text[], 'ni sobre los aportes');
select is(
  (select coalesce(string_agg(p.proname, ' ' order by p.proname), '') from pg_proc p
   where p.pronamespace = 'public'::regnamespace
     and p.proname in ('create_savings_circle', 'update_savings_circle', 'create_savings_circle_contribution')
     and (has_function_privilege('anon', p.oid, 'execute') or p.prosecdef
          or not has_function_privilege('authenticated', p.oid, 'execute'))),
  '', 'las tres funciones: solo con sesión y con los permisos de quien llama');

-- Alta ----------------------------------------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000424a');
select is(
  (select kind from public.create_savings_circle('42400000-0000-0000-0000-000000000001', (select id from hogar),
     'Viaje de marzo', 'pot', 'month', '2026-10-01', 20000, 4::smallint, null, null, null,
     'Con Nora, Iván y Sara. Salimos el 13 de marzo.')),
  'pot', 'Ana crea un bote común con su parte');
select is(
  (select my_turn::int from public.create_savings_circle('42400000-0000-0000-0000-000000000002', (select id from hogar),
     'Junta de la oficina', 'rotating', 'month', '2026-10-01', null, null, 5000,
     array['Iván', 'Sara', 'Nora', 'Tú', 'Pablo'], 4::smallint, null)),
  4, 'y una por turnos en la que cobra la cuarta');
select lives_ok(
  $$ select public.create_savings_circle('42400000-0000-0000-0000-000000000001', (select id from hogar),
       'Viaje de marzo', 'pot', 'month', '2026-10-01', 20000, 4::smallint, null, null, null, null) $$,
  'repetir el alta no falla');
select is((select count(*)::int from public.savings_circles), 2, 'ni crea otra junta');
select throws_ok(
  $$ select public.create_savings_circle('42400000-0000-0000-0000-000000000001', (select id from hogar),
       'Otro viaje', 'pot', 'month', '2026-10-01', 20000, 4::smallint, null, null, null, null) $$,
  'STM01', null, 'repetir el identificador con otro nombre falla con STM01');
select throws_ok(
  $$ select public.create_savings_circle('42400000-0000-0000-0000-000000000003', (select id from hogar_carla),
       'Intrusa', 'pot', 'month', '2026-10-01', 100, null, null, null, null, null) $$,
  '42501', null, 'no se puede crear una junta en un hogar ajeno');

-- Datos que no encajan con el tipo.
select throws_ok(
  $$ select public.create_savings_circle('42400000-0000-0000-0000-000000000004', (select id from hogar),
       'Sin parte', 'pot', 'month', '2026-10-01', null, null, null, null, null, null) $$,
  '23514', null, 'un bote común necesita la parte de quien la crea');
select throws_ok(
  $$ select public.create_savings_circle('42400000-0000-0000-0000-000000000005', (select id from hogar),
       'Turno fuera', 'rotating', 'month', '2026-10-01', null, null, 5000, array['Iván', 'Tú'], 3::smallint, null) $$,
  '23514', null, 'el turno propio está dentro de la lista');
select throws_ok(
  $$ select public.create_savings_circle('42400000-0000-0000-0000-000000000006', (select id from hogar),
       'Nombre vacío', 'rotating', 'month', '2026-10-01', null, null, 5000, array['Iván', '  '], 2::smallint, null) $$,
  '23514', null, 'cada turno lleva un nombre');
select throws_ok(
  $$ select public.create_savings_circle('42400000-0000-0000-0000-000000000007', (select id from hogar),
       'Mezcla', 'pot', 'month', '2026-10-01', 20000, null, null, array['Iván', 'Tú'], 2::smallint, null) $$,
  '23514', null, 'un bote común no tiene turnos');
select throws_ok(
  $$ select public.create_savings_circle('42400000-0000-0000-0000-000000000008', (select id from hogar),
       'Otra cosa', 'raffle', 'month', '2026-10-01', 20000, null, null, null, null, null) $$,
  '23514', null, 'solo hay bote común y por turnos');
select throws_ok(
  $$ select public.create_savings_circle('42400000-0000-0000-0000-000000000009', (select id from hogar),
       'Cada día', 'pot', 'day', '2026-10-01', 20000, null, null, null, null, null) $$,
  '23514', null, 'se aporta cada semana, cada 15 días o cada mes');

-- Aportes -------------------------------------------------------------------------------------------------------
select lives_ok(
  $$ select public.create_savings_circle_contribution('42410000-0000-0000-0000-000000000001', (select id from hogar),
       '42400000-0000-0000-0000-000000000001', 2500, '2026-12-01') $$,
  'Ana apunta un aporte');
select lives_ok(
  $$ select public.create_savings_circle_contribution('42410000-0000-0000-0000-000000000001', (select id from hogar),
       '42400000-0000-0000-0000-000000000001', 2500, '2026-12-01') $$,
  'repetirlo no falla');
select is((select count(*)::int from public.savings_circle_contributions), 1, 'ni lo duplica');
select throws_ok(
  $$ select public.create_savings_circle_contribution('42410000-0000-0000-0000-000000000001', (select id from hogar),
       '42400000-0000-0000-0000-000000000001', 9900, '2026-12-01') $$,
  'STM01', null, 'repetir el identificador con otro importe falla con STM01');

-- Otro miembro y otro hogar no ven nada -------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000424b');
select is((select count(*)::int from public.savings_circles), 0, 'Bruno, del mismo hogar, no ve las juntas de Ana');
select is((select count(*)::int from public.savings_circle_contributions), 0, 'ni sus aportes');
select throws_ok(
  $$ select public.create_savings_circle_contribution('42410000-0000-0000-0000-000000000002', (select id from hogar),
       '42400000-0000-0000-0000-000000000001', 100, '2026-12-02') $$,
  '42501', null, 'ni puede apuntar en una junta de Ana');
select throws_ok(
  $$ select public.create_savings_circle('42400000-0000-0000-0000-000000000001', (select id from hogar),
       'Viaje de marzo', 'pot', 'month', '2026-10-01', 20000, 4::smallint, null, null, null, null) $$,
  '23505', null, 'ni usar su identificador');
select throws_ok(
  $$ select public.update_savings_circle('42400000-0000-0000-0000-000000000002', now(), 'Mía', 'month', '2026-10-01',
       null, null, 5000, array['Bruno', 'Tú'], 1::smallint, null, null, null) $$,
  'STM05', null, 'ni cambiarla');
delete from public.savings_circles;
delete from public.savings_circle_contributions;
select lives_ok(
  $$ select public.create_savings_circle('42400000-0000-0000-0000-000000000010', (select id from hogar),
       'Bote de Bruno', 'pot', 'week', '2026-12-01', 5000, null, null, null, null, null) $$,
  'Bruno crea la suya');
select pg_temp.login('00000000-0000-0000-0000-00000000424c');
select is((select count(*)::int from public.savings_circles), 0, 'Carla, de otro hogar, no ve ninguna');
select pg_temp.logout();
select is((select count(*)::int from public.savings_circles where created_by = '00000000-0000-0000-0000-00000000424a'), 2,
  'los borrados de Bruno no han tocado las juntas de Ana');

-- Cambiar el orden y «Ya lo he recibido» ---------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000424a');
create temp table version (seen timestamptz) on commit drop;
grant select, insert, update, delete on version to authenticated;
insert into version select updated_at from public.savings_circles where id = '42400000-0000-0000-0000-000000000002';
select is(
  (select turns from public.update_savings_circle('42400000-0000-0000-0000-000000000002', (select seen from version),
     'Junta de la oficina', 'month', '2026-10-01', null, null, 5000, array['Iván', 'Sara', 'Tú', 'Nora', 'Pablo'],
     3::smallint, '2026-12-21', 'Pablo recoge el dinero en la oficina.', null)),
  array['Iván', 'Sara', 'Tú', 'Nora', 'Pablo'], 'Ana cambia el orden y apunta que ya lo ha recibido');
update version set seen = seen - interval '1 second';
select throws_ok(
  $$ select public.update_savings_circle('42400000-0000-0000-0000-000000000002', (select seen from version),
       'Junta de la oficina', 'month', '2026-10-01', null, null, 5000, array['Iván', 'Tú'], 2::smallint, null, null, null) $$,
  'STM05', null, 'cambiar sobre una versión antigua falla con STM05');

-- Empezar de cero y salir del hogar ---------------------------------------------------------------------------------
select public.reset_household((select id from hogar));
select is((select count(*)::int from public.savings_circles), 0, 'empezar de cero borra las juntas de Ana');
select is((select count(*)::int from public.savings_circle_contributions), 0, 'y sus aportes');
select pg_temp.logout();
select is((select count(*)::int from public.savings_circles where created_by = '00000000-0000-0000-0000-00000000424b'), 1,
  'y no las de Bruno');

-- Ana quita a Bruno: en los 30 días puede exportar sus juntas; al acabar el plazo se borran.
select pg_temp.login('00000000-0000-0000-0000-00000000424a');
delete from public.household_members where user_id = '00000000-0000-0000-0000-00000000424b';
select pg_temp.login('00000000-0000-0000-0000-00000000424b');
select is(
  (select public.removed_household_export((select id from hogar)) -> 'savings_circles' -> 0 ->> 'name'), 'Bote de Bruno',
  'Bruno, quitado, puede exportar sus juntas en el plazo');
select pg_temp.logout();
update private.removed_members set removed_at = now() - interval '31 days'
where user_id = '00000000-0000-0000-0000-00000000424b';
select private.purge_removed_members();
-- La restricción de los nombres vale también para otro rol que no sea authenticated.
select ok(has_function_privilege('service_role', 'private.valid_names(text[])', 'execute'),
  'service_role puede comprobar los nombres de los turnos');
select is((select count(*)::int from public.savings_circles where created_by = '00000000-0000-0000-0000-00000000424b'), 0,
  'al acabar el plazo se borran sus juntas');

select * from finish();
rollback;
