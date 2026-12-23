-- ORC-422: dinero prestado. Cada préstamo es un apunte privado de quien lo crea. Nombres e importes inventados.
begin;
create extension if not exists pgtap with schema extensions;

select plan(30);

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-00000000422a', 'ana422@savethemoney.invalid', '{"username":"ana422"}'),
  ('00000000-0000-0000-0000-00000000422b', 'bruno422@savethemoney.invalid', '{"username":"bruno422"}'),
  ('00000000-0000-0000-0000-00000000422c', 'carla422@savethemoney.invalid', '{"username":"carla422"}');

create function pg_temp.login(user_id uuid) returns void language sql as $$
  select set_config('role', 'authenticated', true),
         set_config('request.jwt.claims', json_build_object('sub', user_id, 'role', 'authenticated')::text, true);
$$;

create function pg_temp.logout() returns void language sql as $$
  select set_config('role', 'postgres', true),
         set_config('request.jwt.claims', '', true);
$$;

-- Ana y Bruno comparten hogar; Carla tiene el suyo.
select pg_temp.login('00000000-0000-0000-0000-00000000422a');
create temp table hogar on commit drop as select * from public.create_household('Casa de prueba 422');
create temp table invitacion on commit drop as select * from public.create_invite((select id from hogar));
grant select on hogar, invitacion to authenticated;
select pg_temp.login('00000000-0000-0000-0000-00000000422c');
create temp table hogar_carla on commit drop as select * from public.create_household('Piso de prueba 422');
grant select on hogar_carla to authenticated;
select pg_temp.login('00000000-0000-0000-0000-00000000422b');
select public.accept_invite((select code from invitacion));

-- Permisos ------------------------------------------------------------------------------------------------------
select pg_temp.logout();
select ok((select relrowsecurity from pg_class where oid = 'public.loans'::regclass), 'préstamos con RLS');
select table_privs_are('public', 'loans', 'anon', array[]::text[], 'anon no tiene permisos sobre los préstamos');
select is(
  (select coalesce(string_agg(p.proname, ' ' order by p.proname), '') from pg_proc p
   where p.pronamespace = 'public'::regnamespace and p.proname in ('create_loan', 'update_loan')
     and (has_function_privilege('anon', p.oid, 'execute') or p.prosecdef
          or not has_function_privilege('authenticated', p.oid, 'execute'))),
  '', 'las dos funciones: solo con sesión y con los permisos de quien llama');

-- Alta ----------------------------------------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000422a');
select is(
  (select person from public.create_loan('42200000-0000-0000-0000-000000000001', (select id from hogar), 'owed_to_me',
     'Marta', 8000, '2026-11-12', '2026-12-31', true, null)),
  'Marta', 'Ana apunta que Marta le debe 80 €');
select lives_ok(
  $$ select public.create_loan('42200000-0000-0000-0000-000000000001', (select id from hogar), 'owed_to_me',
       'Marta', 8000, '2026-11-12', '2026-12-31', true, null) $$,
  'repetir el alta no falla');
select is((select count(*)::int from public.loans), 1, 'ni crea otro préstamo');
select throws_ok(
  $$ select public.create_loan('42200000-0000-0000-0000-000000000001', (select id from hogar), 'owed_to_me',
       'Marta', 9000, '2026-11-12', '2026-12-31', true, null) $$,
  'STM01', null, 'repetir el identificador con otro importe falla con STM01');
select lives_ok(
  $$ select public.create_loan('42200000-0000-0000-0000-000000000002', (select id from hogar), 'i_owe',
       'Lucía', 4500, '2026-11-28', '2026-12-20', false, 'Entradas del concierto') $$,
  'Ana apunta que debe 45 € a Lucía');
select throws_ok(
  $$ select public.create_loan('42200000-0000-0000-0000-000000000003', (select id from hogar_carla), 'i_owe',
       'Intruso', 100, '2026-11-28', null, false, null) $$,
  '42501', null, 'no se puede apuntar en un hogar ajeno');
select throws_ok(
  $$ select public.create_loan('42200000-0000-0000-0000-000000000004', (select id from hogar), 'i_owe',
       'Lucía', 0, '2026-11-28', null, false, null) $$,
  '23514', null, 'el importe es mayor que cero');
select throws_ok(
  $$ select public.create_loan('42200000-0000-0000-0000-000000000005', (select id from hogar), 'a_medias',
       'Lucía', 100, '2026-11-28', null, false, null) $$,
  '23514', null, 'solo hay «Me deben» y «Debo»');
select throws_ok(
  $$ select public.create_loan('42200000-0000-0000-0000-000000000006', (select id from hogar), 'i_owe',
       'Lucía', 100, '2026-11-28', '2026-11-01', false, null) $$,
  '23514', null, 'la fecha acordada no es anterior al préstamo');
select throws_ok(
  $$ select public.create_loan('42200000-0000-0000-0000-000000000007', (select id from hogar), 'i_owe',
       'Lucía', 100, '2026-11-28', null, true, null) $$,
  '23514', null, 'sin fecha acordada no se puede pedir el aviso');
select throws_ok(
  $$ select public.create_loan('42200000-0000-0000-0000-000000000008', (select id from hogar), 'i_owe',
       '   ', 100, '2026-11-28', null, false, null) $$,
  '23514', null, 'hace falta un nombre');

-- Otro miembro y otro hogar no ven nada -------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000422b');
select is((select count(*)::int from public.loans), 0, 'Bruno, del mismo hogar, no ve los préstamos de Ana');
select throws_ok(
  $$ select public.create_loan('42200000-0000-0000-0000-000000000001', (select id from hogar), 'owed_to_me',
       'Marta', 8000, '2026-11-12', '2026-12-31', true, null) $$,
  '23505', null, 'ni puede usar su identificador');
select throws_ok(
  $$ select public.update_loan('42200000-0000-0000-0000-000000000001', now(), 'owed_to_me', 'Marta', 1, '2026-11-12',
       null, false, null, null) $$,
  'STM05', null, 'ni cambiarlo');
delete from public.loans;
select lives_ok(
  $$ select public.create_loan('42200000-0000-0000-0000-000000000009', (select id from hogar), 'owed_to_me',
       'Iván', 4000, '2026-12-02', '2027-01-15', false, null) $$,
  'Bruno apunta lo suyo');
select pg_temp.login('00000000-0000-0000-0000-00000000422c');
select is((select count(*)::int from public.loans), 0, 'Carla, de otro hogar, no ve ninguno');
select pg_temp.logout();
select is((select count(*)::int from public.loans where created_by = '00000000-0000-0000-0000-00000000422a'), 2,
  'el borrado de Bruno no ha tocado los préstamos de Ana');

-- «Ya lo devolví» -----------------------------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000422a');
create temp table version (seen timestamptz) on commit drop;
grant select, insert, update, delete on version to authenticated;
insert into version select updated_at from public.loans where id = '42200000-0000-0000-0000-000000000002';
select is(
  (select settled_on from public.update_loan('42200000-0000-0000-0000-000000000002', (select seen from version),
     'i_owe', 'Lucía', 4500, '2026-11-28', '2026-12-20', false, '2026-12-21', 'Entradas del concierto')),
  '2026-12-21'::date, 'Ana marca que ya lo devolvió');
update version set seen = seen - interval '1 second';
select throws_ok(
  $$ select public.update_loan('42200000-0000-0000-0000-000000000002', (select seen from version), 'i_owe', 'Lucía',
       4500, '2026-11-28', '2027-01-10', false, null, null) $$,
  'STM05', null, 'cambiar sobre una versión antigua falla con STM05');
select throws_ok(
  $$ select public.update_loan('42200000-0000-0000-0000-000000000002',
       (select updated_at from public.loans where id = '42200000-0000-0000-0000-000000000002'), 'i_owe', 'Lucía',
       4500, '2026-11-28', '2026-12-20', false, '2026-11-01', null) $$,
  '23514', null, 'no se devuelve antes de prestarlo');

-- Empezar de cero y salir del hogar ---------------------------------------------------------------------------------
select public.reset_household((select id from hogar));
select is((select count(*)::int from public.loans), 0, 'empezar de cero borra los préstamos de Ana');
select pg_temp.logout();
select is((select count(*)::int from public.loans where created_by = '00000000-0000-0000-0000-00000000422b'), 1,
  'y no los de Bruno');

-- Ana quita a Bruno: en los 30 días puede exportar sus préstamos; nadie más.
select pg_temp.login('00000000-0000-0000-0000-00000000422a');
delete from public.household_members where user_id = '00000000-0000-0000-0000-00000000422b';
select pg_temp.login('00000000-0000-0000-0000-00000000422b');
select is(
  (select jsonb_array_length(public.removed_household_export((select id from hogar)) -> 'loans')), 1,
  'Bruno, quitado, puede exportar sus préstamos en el plazo');
select is(
  (select public.removed_household_export((select id from hogar)) -> 'loans' -> 0 ->> 'person'), 'Iván',
  'con sus datos');
select pg_temp.logout();
select is((select count(*)::int from public.loans where created_by = '00000000-0000-0000-0000-00000000422b'), 1,
  'sus préstamos se guardan mientras dura el plazo');
update private.removed_members set removed_at = now() - interval '31 days'
where user_id = '00000000-0000-0000-0000-00000000422b';
select private.purge_removed_members();
select pg_temp.logout();
select is((select count(*)::int from public.loans where created_by = '00000000-0000-0000-0000-00000000422b'), 0,
  'al acabar el plazo se borran sus préstamos');

-- El bucle de «Empezar de cero» corre con los permisos de quien lo pide: cada tabla que recoge necesita el permiso
-- de borrar para authenticated, o «Empezar de cero» fallaría para todos.
select is(
  (select coalesce(string_agg(c.relname, ' ' order by c.relname), '') from pg_class c
   where c.relnamespace = 'public'::regnamespace and c.relkind = 'r'
     and exists (select 1 from pg_attribute a where a.attrelid = c.oid and a.attname = 'household_id' and not a.attisdropped)
     and exists (select 1 from pg_attribute a where a.attrelid = c.oid and a.attname = 'created_by' and not a.attisdropped)
     and not has_table_privilege('authenticated', c.oid, 'delete')),
  '', 'toda tabla con household_id y created_by deja borrar a authenticated');

select * from finish();
rollback;
