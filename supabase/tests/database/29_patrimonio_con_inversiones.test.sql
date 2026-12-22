-- Patrimonio con inversiones: qué incluye el saldo de una cuenta de tipo «Inversión». Datos inventados.
begin;
create extension if not exists pgtap with schema extensions;

select plan(17);

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-0000000029aa', 'ana29@savethemoney.invalid', '{"username":"ana29"}'),
  ('00000000-0000-0000-0000-0000000029bb', 'bruno29@savethemoney.invalid', '{"username":"bruno29"}'),
  ('00000000-0000-0000-0000-0000000029cc', 'carla29@savethemoney.invalid', '{"username":"carla29"}');

create function pg_temp.login(user_id uuid) returns void language sql as $$
  select set_config('role', 'authenticated', true),
         set_config('request.jwt.claims', json_build_object('sub', user_id, 'role', 'authenticated')::text, true);
$$;

-- Ana y Bruno comparten hogar; Carla tiene el suyo.
select pg_temp.login('00000000-0000-0000-0000-0000000029aa');
create temp table hogar on commit drop as select * from public.create_household('Casa de prueba 29');
create temp table invitacion on commit drop as select * from public.create_invite((select id from hogar));
grant select on hogar, invitacion to authenticated;
select pg_temp.login('00000000-0000-0000-0000-0000000029cc');
select public.create_household('Piso de prueba 29');
select pg_temp.login('00000000-0000-0000-0000-0000000029bb');
select public.accept_invite((select code from invitacion));

select pg_temp.login('00000000-0000-0000-0000-0000000029aa');
select public.create_account('29000000-0000-0000-0000-000000000001', (select id from hogar), 'Bróker', 'investment', 315000);
select public.create_account('29000000-0000-0000-0000-000000000002', (select id from hogar), 'Nómina', 'checking', 100000);

create temp table version (seen timestamptz) on commit drop;
grant select, insert, update, delete on version to authenticated;
insert into version select updated_at from public.accounts where id = '29000000-0000-0000-0000-000000000001';

select ok(
  not has_function_privilege('anon', 'public.set_account_balance_includes(uuid, timestamptz, text)', 'execute')
    and has_function_privilege('authenticated', 'public.set_account_balance_includes(uuid, timestamptz, text)', 'execute')
    and not (select prosecdef from pg_proc
             where oid = 'public.set_account_balance_includes(uuid, timestamptz, text)'::regprocedure),
  'solo con sesión y con los permisos de quien llama');
select is((select balance_includes from public.accounts where id = '29000000-0000-0000-0000-000000000001'), null,
  'una cuenta nueva empieza sin contestar');

-- Otro miembro y otro hogar no pueden contestar por Ana.
select pg_temp.login('00000000-0000-0000-0000-0000000029bb');
select throws_ok(
  $$ select public.set_account_balance_includes('29000000-0000-0000-0000-000000000001', (select seen from version), 'cash') $$,
  'STM05', null, 'Bruno, del mismo hogar, no puede cambiar la cuenta de Ana');
select pg_temp.login('00000000-0000-0000-0000-0000000029cc');
select throws_ok(
  $$ select public.set_account_balance_includes('29000000-0000-0000-0000-000000000001', (select seen from version), 'cash') $$,
  'STM05', null, 'ni Carla, de otro hogar');
select is((select count(*)::int from public.accounts where balance_includes is not null), 0, 'Carla no ve nada contestado');

-- Ana contesta.
select pg_temp.login('00000000-0000-0000-0000-0000000029aa');
select is((select balance_includes from public.accounts where id = '29000000-0000-0000-0000-000000000001'), null,
  'los intentos de otros no han cambiado nada');
select is(
  (select balance_includes from public.set_account_balance_includes('29000000-0000-0000-0000-000000000001',
     (select seen from version), 'everything')),
  'everything', 'Ana contesta «Sí, todo»');
delete from version;
insert into version select updated_at from public.accounts where id = '29000000-0000-0000-0000-000000000001';
select is(
  (select balance_includes from public.set_account_balance_includes('29000000-0000-0000-0000-000000000001',
     (select seen from version), null)),
  null, '«Deshacer» la deja otra vez sin contestar');
select is(
  (select balance_includes from public.set_account_balance_includes('29000000-0000-0000-0000-000000000001',
     (select seen from version), 'cash')),
  'cash', 'y puede cambiarla a «solo efectivo»');

-- Dentro de una transacción now() no avanza: otro dispositivo se simula con una versión anterior.
update version set seen = seen - interval '1 second';
select throws_ok(
  $$ select public.set_account_balance_includes('29000000-0000-0000-0000-000000000001', (select seen from version), 'everything') $$,
  'STM05', null, 'sobre una versión antigua no se cambia');
update version set seen = (select updated_at from public.accounts where id = '29000000-0000-0000-0000-000000000001');
select throws_ok(
  $$ select public.set_account_balance_includes('29000000-0000-0000-0000-000000000001', (select seen from version), 'mitad') $$,
  '23514', null, 'solo hay dos respuestas');
select throws_ok(
  $$ select public.set_account_balance_includes('29000000-0000-0000-0000-000000000002',
       (select updated_at from public.accounts where id = '29000000-0000-0000-0000-000000000002'), 'cash') $$,
  '23514', null, 'una cuenta que no es de inversión no lo guarda');

-- Cambiar la cuenta desde el formulario no borra la respuesta.
select lives_ok(
  $$ select public.update_account('29000000-0000-0000-0000-000000000001', (select seen from version), 'Bróker nuevo',
       'investment', 315000, null, null, false, true) $$,
  'Ana renombra la cuenta');
select is((select balance_includes from public.accounts where id = '29000000-0000-0000-0000-000000000001'), 'cash',
  'y la respuesta sigue');

-- Ni un cambio directo ni cambiar el tipo dejan una respuesta en una cuenta que no es de inversión.
update public.accounts set balance_includes = 'cash' where id = '29000000-0000-0000-0000-000000000002';
select is((select balance_includes from public.accounts where id = '29000000-0000-0000-0000-000000000002'), null,
  'un cambio directo no guarda la respuesta en una cuenta corriente');
select lives_ok(
  $$ select public.update_account('29000000-0000-0000-0000-000000000001',
       (select updated_at from public.accounts where id = '29000000-0000-0000-0000-000000000001'), 'Bróker nuevo',
       'savings', 315000, null, null, false, true) $$,
  'Ana cambia el bróker a cuenta de ahorro');
select is((select balance_includes from public.accounts where id = '29000000-0000-0000-0000-000000000001'), null,
  'y la respuesta se borra');

select * from finish();
rollback;
