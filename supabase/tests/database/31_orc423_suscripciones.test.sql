-- ORC-423: el icono de cada suscripción (pago fijo). Datos inventados.
begin;
create extension if not exists pgtap with schema extensions;

select plan(9);

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-00000000423a', 'ana423@savethemoney.invalid', '{"username":"ana423"}'),
  ('00000000-0000-0000-0000-00000000423b', 'bruno423@savethemoney.invalid', '{"username":"bruno423"}'),
  ('00000000-0000-0000-0000-00000000423c', 'carla423@savethemoney.invalid', '{"username":"carla423"}');

create function pg_temp.login(user_id uuid) returns void language sql as $$
  select set_config('role', 'authenticated', true),
         set_config('request.jwt.claims', json_build_object('sub', user_id, 'role', 'authenticated')::text, true);
$$;

select pg_temp.login('00000000-0000-0000-0000-00000000423a');
create temp table hogar on commit drop as select * from public.create_household('Casa de prueba 423');
create temp table invitacion on commit drop as select * from public.create_invite((select id from hogar));
grant select on hogar, invitacion to authenticated;
select pg_temp.login('00000000-0000-0000-0000-00000000423c');
select public.create_household('Piso de prueba 423');
select pg_temp.login('00000000-0000-0000-0000-00000000423b');
select public.accept_invite((select code from invitacion));

select pg_temp.login('00000000-0000-0000-0000-00000000423a');
select public.create_recurring_series('42300000-0000-0000-0000-000000000001', (select id from hogar), 'Gimnasio',
  'subscription', 2499, null, null, 1, 'month', '2026-11-30', null, 1, null, null, null, true, null);

create temp table version (seen timestamptz) on commit drop;
grant select, insert, update, delete on version to authenticated;
insert into version select updated_at from public.recurring_series where id = '42300000-0000-0000-0000-000000000001';

select ok(
  not has_function_privilege('anon', 'public.set_recurring_series_icon(uuid, timestamptz, text)', 'execute')
    and has_function_privilege('authenticated', 'public.set_recurring_series_icon(uuid, timestamptz, text)', 'execute')
    and not (select prosecdef from pg_proc
             where oid = 'public.set_recurring_series_icon(uuid, timestamptz, text)'::regprocedure),
  'solo con sesión y con los permisos de quien llama');
select is((select icon from public.recurring_series where id = '42300000-0000-0000-0000-000000000001'), null,
  'un pago fijo empieza sin icono');

select pg_temp.login('00000000-0000-0000-0000-00000000423b');
select throws_ok(
  $$ select public.set_recurring_series_icon('42300000-0000-0000-0000-000000000001', (select seen from version), 'tv') $$,
  'STM05', null, 'Bruno, del mismo hogar, no puede cambiar el icono de Ana');
select pg_temp.login('00000000-0000-0000-0000-00000000423c');
select throws_ok(
  $$ select public.set_recurring_series_icon('42300000-0000-0000-0000-000000000001', (select seen from version), 'tv') $$,
  'STM05', null, 'ni Carla, de otro hogar');

select pg_temp.login('00000000-0000-0000-0000-00000000423a');
select is(
  (select icon from public.set_recurring_series_icon('42300000-0000-0000-0000-000000000001', (select seen from version),
     'dumbbell')),
  'dumbbell', 'Ana le pone un icono');
update version set seen = seen - interval '1 second';
select throws_ok(
  $$ select public.set_recurring_series_icon('42300000-0000-0000-0000-000000000001', (select seen from version), 'tv') $$,
  'STM05', null, 'sobre una versión antigua no se cambia');
update version set seen = (select updated_at from public.recurring_series where id = '42300000-0000-0000-0000-000000000001');
select throws_ok(
  $$ select public.set_recurring_series_icon('42300000-0000-0000-0000-000000000001', (select seen from version),
       repeat('x', 41)) $$,
  '23514', null, 'el nombre del icono tiene como mucho 40 letras');

-- Cambiar el pago fijo desde el formulario no le quita el icono.
select lives_ok(
  $$ select public.update_recurring_series('42300000-0000-0000-0000-000000000001', (select seen from version),
       'Gimnasio', 'subscription', 2999, null, null, 1, 'month', '2026-11-30', null, 1, null, null, null, true, null) $$,
  'Ana sube el precio del gimnasio');
select is((select icon from public.recurring_series where id = '42300000-0000-0000-0000-000000000001'), 'dumbbell',
  'y el icono sigue');

select * from finish();
rollback;
