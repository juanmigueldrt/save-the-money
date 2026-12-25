-- ORC-494: una cuenta o un activo a nombre de quien sale o es quitado del hogar se puede seguir cambiando.
-- Usuarios y hogares inventados; nunca datos reales.
begin;
create extension if not exists pgtap with schema extensions;

select plan(22);

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-00000000494a', 'ana494@savethemoney.invalid', '{"username":"ana494"}'),
  ('00000000-0000-0000-0000-00000000494b', 'bruno494@savethemoney.invalid', '{"username":"bruno494"}'),
  ('00000000-0000-0000-0000-00000000494c', 'carla494@savethemoney.invalid', '{"username":"carla494"}'),
  ('00000000-0000-0000-0000-00000000494d', 'dana494@savethemoney.invalid', '{"username":"dana494"}');

create function pg_temp.login(user_id uuid) returns void language sql as $$
  select set_config('role', 'authenticated', true),
         set_config('request.jwt.claims', json_build_object('sub', user_id, 'role', 'authenticated')::text, true);
$$;

create function pg_temp.logout() returns void language sql as $$
  select set_config('role', 'postgres', true),
         set_config('request.jwt.claims', '', true);
$$;

-- Ana crea el hogar; entran Bruno y Carla.
select pg_temp.login('00000000-0000-0000-0000-00000000494a');
create temp table hogar on commit drop as select * from public.create_household('Casa de prueba 494');
create temp table invitaciones (para text primary key, code text) on commit drop;
grant select on hogar to authenticated;
grant select, insert on invitaciones to authenticated;
insert into invitaciones select 'bruno', code from public.create_invite((select id from hogar));
insert into invitaciones select 'carla', code from public.create_invite((select id from hogar));

select pg_temp.login('00000000-0000-0000-0000-00000000494b');
select public.accept_invite((select code from invitaciones where para = 'bruno'));
select pg_temp.login('00000000-0000-0000-0000-00000000494c');
select public.accept_invite((select code from invitaciones where para = 'carla'));
-- Carla apunta un activo suyo, a su nombre.
insert into public.holdings (id, household_id, name, owner_id) values
  ('00000000-0000-0000-0000-0000000494c1', (select id from hogar), 'Fondo de Carla', '00000000-0000-0000-0000-00000000494c');

-- Ana apunta cuentas y activos a nombre de Bruno, de Carla y de ella misma.
select pg_temp.login('00000000-0000-0000-0000-00000000494a');
insert into public.accounts (id, household_id, name, owner_id) values
  ('00000000-0000-0000-0000-0000000494a1', (select id from hogar), 'Cuenta a nombre de Bruno', '00000000-0000-0000-0000-00000000494b'),
  ('00000000-0000-0000-0000-0000000494a2', (select id from hogar), 'Cuenta a nombre de Carla', '00000000-0000-0000-0000-00000000494c'),
  ('00000000-0000-0000-0000-0000000494a3', (select id from hogar), 'Cuenta a nombre de Ana', '00000000-0000-0000-0000-00000000494a');
insert into public.holdings (id, household_id, name, owner_id) values
  ('00000000-0000-0000-0000-0000000494b1', (select id from hogar), 'Activo a nombre de Bruno', '00000000-0000-0000-0000-00000000494b'),
  ('00000000-0000-0000-0000-0000000494b2', (select id from hogar), 'Activo a nombre de Carla', '00000000-0000-0000-0000-00000000494c'),
  ('00000000-0000-0000-0000-0000000494b3', (select id from hogar), 'Activo a nombre de Ana', '00000000-0000-0000-0000-00000000494a');

-- Bruno sale por su cuenta ------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000494b');
delete from public.household_members where user_id = '00000000-0000-0000-0000-00000000494b';

select pg_temp.logout();
select is((select owner_id from public.holdings where id = '00000000-0000-0000-0000-0000000494b1'), null,
  'al salir Bruno, el activo de Ana a su nombre se queda sin dueño');
select is((select owner_id from public.accounts where id = '00000000-0000-0000-0000-0000000494a1'), null,
  'y la cuenta también');
select is((select owner_id from public.holdings where id = '00000000-0000-0000-0000-0000000494b2'), '00000000-0000-0000-0000-00000000494c'::uuid,
  'lo que está a nombre de Carla, que sigue, no cambia');

select pg_temp.login('00000000-0000-0000-0000-00000000494a');
select lives_ok(
  $$ update public.holdings set name = 'Activo renombrado' where id = '00000000-0000-0000-0000-0000000494b1' $$,
  'Ana puede editar el activo que estaba a nombre de Bruno'
);
select lives_ok(
  $$ update public.holdings set price = 12.5, price_on = '2026-12-24' where id = '00000000-0000-0000-0000-0000000494b1' $$,
  'ponerle precio'
);
select lives_ok(
  $$ update public.holdings set archived_at = now() where id = '00000000-0000-0000-0000-0000000494b1' $$,
  'y archivarlo'
);
select lives_ok(
  $$ update public.accounts set name = 'Cuenta renombrada', archived_at = now() where id = '00000000-0000-0000-0000-0000000494a1' $$,
  'y editar y archivar la cuenta'
);
select is(
  (select name || ' ' || (price = 12.5)::text || ' ' || (archived_at is not null)::text from public.holdings where id = '00000000-0000-0000-0000-0000000494b1'),
  'Activo renombrado true true', 'los cambios del activo están guardados'
);
select is(
  (select name || ' ' || (archived_at is not null)::text from public.accounts where id = '00000000-0000-0000-0000-0000000494a1'),
  'Cuenta renombrada true', 'y los de la cuenta'
);

-- Ana quita a Carla -------------------------------------------------------------------------------
delete from public.household_members where user_id = '00000000-0000-0000-0000-00000000494c';

select pg_temp.logout();
select is((select owner_id from public.holdings where id = '00000000-0000-0000-0000-0000000494b2'), null,
  'al quitar a Carla, el activo de Ana a su nombre se queda sin dueño');
select is((select owner_id from public.accounts where id = '00000000-0000-0000-0000-0000000494a2'), null,
  'y la cuenta también');
select is((select owner_id from public.holdings where id = '00000000-0000-0000-0000-0000000494c1'), '00000000-0000-0000-0000-00000000494c'::uuid,
  'lo de Carla, que guarda el plazo de 30 días, no se toca');
select is((select owner_id from public.holdings where id = '00000000-0000-0000-0000-0000000494b3'), '00000000-0000-0000-0000-00000000494a'::uuid,
  'lo que está a nombre de Ana, que sigue, no cambia');
select is((select owner_id from public.accounts where id = '00000000-0000-0000-0000-0000000494a3'), '00000000-0000-0000-0000-00000000494a'::uuid,
  'tampoco su cuenta');

select pg_temp.login('00000000-0000-0000-0000-00000000494a');
select lives_ok(
  $$ update public.holdings set name = 'Otro nombre', price = 7, archived_at = now() where id = '00000000-0000-0000-0000-0000000494b2' $$,
  'Ana puede editar, poner precio y archivar el activo que estaba a nombre de Carla'
);
select lives_ok(
  $$ update public.accounts set name = 'Otra cuenta' where id = '00000000-0000-0000-0000-0000000494a2' $$,
  'y editar la cuenta'
);

-- Las filas que ya estaban así --------------------------------------------------------------------
-- Entra Dana y Ana apunta una cuenta y un activo a su nombre.
insert into invitaciones select 'dana', code from public.create_invite((select id from hogar));
select pg_temp.login('00000000-0000-0000-0000-00000000494d');
select public.accept_invite((select code from invitaciones where para = 'dana'));
select pg_temp.login('00000000-0000-0000-0000-00000000494a');
insert into public.accounts (id, household_id, name, owner_id) values
  ('00000000-0000-0000-0000-0000000494a4', (select id from hogar), 'Cuenta a nombre de Dana', '00000000-0000-0000-0000-00000000494d');
insert into public.holdings (id, household_id, name, owner_id) values
  ('00000000-0000-0000-0000-0000000494b4', (select id from hogar), 'Activo a nombre de Dana', '00000000-0000-0000-0000-00000000494d');

-- Como antes de la migración: Dana sale y lo suyo se queda a su nombre.
select pg_temp.logout();
alter table public.household_members disable trigger household_members_deleted;
delete from public.household_members where user_id = '00000000-0000-0000-0000-00000000494d';
alter table public.household_members enable trigger household_members_deleted;
select is((select owner_id from public.accounts where id = '00000000-0000-0000-0000-0000000494a4'), '00000000-0000-0000-0000-00000000494d'::uuid,
  'antes de la pasada, la cuenta sigue a nombre de Dana, que ya no está');

-- La misma pasada que la migración.
update public.accounts a set owner_id = null
where a.owner_id is not null
  and a.created_by is distinct from a.owner_id
  and not exists (select 1 from public.household_members m where m.household_id = a.household_id and m.user_id = a.owner_id);
update public.holdings h set owner_id = null
where h.owner_id is not null
  and h.created_by is distinct from h.owner_id
  and not exists (select 1 from public.household_members m where m.household_id = h.household_id and m.user_id = h.owner_id);

select is((select owner_id from public.accounts where id = '00000000-0000-0000-0000-0000000494a4'), null,
  'la pasada deja sin dueño la cuenta de Ana a nombre de Dana');
select is((select owner_id from public.holdings where id = '00000000-0000-0000-0000-0000000494b4'), null,
  'y el activo');
select is((select owner_id from public.holdings where id = '00000000-0000-0000-0000-0000000494c1'), '00000000-0000-0000-0000-00000000494c'::uuid,
  'lo que Carla creó a su nombre no lo toca, aunque ya no esté');
select is((select owner_id from public.accounts where id = '00000000-0000-0000-0000-0000000494a3'), '00000000-0000-0000-0000-00000000494a'::uuid,
  'ni lo que está a nombre de Ana, que sigue');

select pg_temp.logout();
select ok(
  not has_function_privilege('authenticated', 'private.on_member_deleted()', 'execute'),
  'nadie puede llamar a la función del disparador'
);

select * from finish();
rollback;
