-- ORC-447: deshacer un pago, cambiar de día uno de una vez y crear el primer panel, cada cosa en una transacción.
-- Usuarios, hogares y nombres inventados; nunca datos reales.
begin;
create extension if not exists pgtap with schema extensions;

select plan(38);

-- ORC-497: el cambio de día mira «hoy» en el servidor. Se fija aquí, solo dentro de esta transacción,
-- para que los casos no cambien con la fecha en que se pasa la prueba.
create or replace function private.utc_today() returns date language sql stable set search_path = '' as $$ select '2026-12-25'::date $$;

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-00000000447a', 'ana447@savethemoney.invalid', '{"username":"ana447"}'),
  ('00000000-0000-0000-0000-00000000447b', 'bruno447@savethemoney.invalid', '{"username":"bruno447"}');

create function pg_temp.login(user_id uuid) returns void language sql as $$
  select set_config('role', 'authenticated', true),
         set_config('request.jwt.claims', json_build_object('sub', user_id, 'role', 'authenticated')::text, true);
$$;

create function pg_temp.logout() returns void language sql as $$
  select set_config('role', 'postgres', true),
         set_config('request.jwt.claims', '', true);
$$;

-- Ana y Bruno comparten hogar.
select pg_temp.login('00000000-0000-0000-0000-00000000447a');
create temp table hogar on commit drop as select * from public.create_household('Casa de prueba 447');
create temp table invitacion on commit drop as select * from public.create_invite((select id from hogar));
create temp table ids (name text primary key, id uuid) on commit drop;
grant select on hogar, invitacion to authenticated;
grant select, insert, update on ids to authenticated;
select pg_temp.login('00000000-0000-0000-0000-00000000447b');
select public.accept_invite((select code from invitacion));

create function pg_temp.id(which text) returns uuid language sql as $$ select id from ids where name = which $$;

-- «Deshacer» con la versión del movimiento que se ve, como las apps desde ORC-490.
create function pg_temp.deshacer(mov uuid) returns setof public.recurring_charges language sql as $$
  select * from public.undo_recurring_charge(mov, (select t.updated_at from public.transactions t where t.id = mov))
$$;

-- Los cargos de un pago, por día: «día estado importe con/sin movimiento».
create function pg_temp.cargos(which text) returns text language sql as $$
  select string_agg(format('%s %s %s %s', to_char(due_on, 'MM-DD'), status, amount_minor,
                           case when transaction_id is null then 'sin' else 'con' end), ', ' order by due_on)
  from public.recurring_charges where series_id = pg_temp.id(which)
$$;

-- Un pago de una vez, y su cargo ese día si `estado` no es nulo.
create function pg_temp.pago(which text, dia date, importe bigint, estado text) returns void language plpgsql as $$
begin
  insert into ids values (which, gen_random_uuid());
  insert into public.recurring_series (id, household_id, name, kind, amount_minor, account_id, starts_on, ends_on)
  values (pg_temp.id(which), (select id from hogar), which, 'essential', importe, pg_temp.id('cuenta'), dia, dia);
  if estado is not null then
    insert into public.recurring_charges (household_id, series_id, due_on, amount_minor)
    values ((select id from hogar), pg_temp.id(which), dia, -importe);
  end if;
  if estado = 'confirmed' then
    insert into ids select 'mov ' || which, public.confirm_recurring_charge(c.id, pg_temp.id('cuenta'), dia, -importe, null, which)
    from public.recurring_charges c where c.series_id = pg_temp.id(which);
  end if;
end;
$$;

-- Cambia de día (y de importe) como las apps: con la versión leída.
create function pg_temp.mover(which text, dia date, importe bigint) returns void language sql as $$
  select public.update_recurring_series(s.id, s.updated_at, s.name, s.kind, importe, s.account_id, null, 1, 'month', dia, dia,
                                        1, null, null, null, true, null)
  from public.recurring_series s where s.id = pg_temp.id(which)
$$;

select pg_temp.login('00000000-0000-0000-0000-00000000447a');
with a as (insert into public.accounts (household_id, name) select id, 'Cuenta de prueba' from hogar returning id)
insert into ids select 'cuenta', id from a;

-- Permisos ------------------------------------------------------------------------------------------------------
select pg_temp.logout();
select is(
  (select string_agg(p.proname, ' ' order by p.proname) from pg_proc p
   where p.pronamespace = 'public'::regnamespace and p.proname in ('undo_recurring_charge', 'create_first_dashboard')
     and not p.prosecdef and has_function_privilege('authenticated', p.oid, 'execute')
     and not has_function_privilege('anon', p.oid, 'execute')),
  'create_first_dashboard undo_recurring_charge', 'las dos funciones: solo con sesión y con los permisos de quien llama');
select ok(
  not (select prosecdef from pg_proc where oid = 'private.move_one_off_charge()'::regprocedure)
    and not has_function_privilege('authenticated', 'private.move_one_off_charge()', 'execute'),
  'el trigger corre con los permisos de quien llama y nadie lo llama por su cuenta');

-- Deshacer un pago ------------------------------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000447a');
select pg_temp.pago('luz', '2026-12-05', 6000, 'confirmed');
select is(pg_temp.cargos('luz'), '12-05 confirmed -6000 con', 'la luz está pagada');

select pg_temp.login('00000000-0000-0000-0000-00000000447b');
select is((select count(*)::int from pg_temp.deshacer(pg_temp.id('mov luz'))), 0, 'Bruno no puede deshacer un pago de Ana');
select pg_temp.login('00000000-0000-0000-0000-00000000447a');
select is(pg_temp.cargos('luz'), '12-05 confirmed -6000 con', 'que sigue pagado');

select is((select format('%s %s', status, transaction_id is null) from pg_temp.deshacer(pg_temp.id('mov luz'))),
  'pending t', 'Ana lo deshace y recibe el cargo, otra vez por pagar');
select is((select count(*)::int from public.transactions), 0, 'su movimiento ya no existe');
select is((select sum(balance_minor)::int from public.account_balances), 0, 'ni cuenta en el saldo');
select is((select count(*)::int from pg_temp.deshacer(pg_temp.id('mov luz'))), 0, 'repetirlo no falla ni hace nada');
select is(pg_temp.cargos('luz'), '12-05 pending -6000 sin', 'el cargo sigue por pagar');

-- Se vuelve a pagar: deshacer el pago de antes no toca el de ahora.
update ids set id = public.confirm_recurring_charge((select id from public.recurring_charges where series_id = pg_temp.id('luz')),
                                                    pg_temp.id('cuenta'), '2026-12-05', -6100, null, 'luz')
where name = 'mov luz';
select is((select count(*)::int from pg_temp.deshacer(gen_random_uuid())), 0, 'deshacer un movimiento que no existe no hace nada');
select is(pg_temp.cargos('luz'), '12-05 confirmed -6100 con', 'y el pago nuevo se queda');

insert into ids select 'suelto', gen_random_uuid();
insert into public.transactions (id, household_id, account_id, booked_on, amount_minor, description)
select pg_temp.id('suelto'), id, pg_temp.id('cuenta'), '2026-12-05', -500, 'Café de prueba' from hogar;
select throws_ok($$ select pg_temp.deshacer(pg_temp.id('suelto')) $$, 'STM05', null,
  'un movimiento que no es de ningún pago no se borra');
select is((select count(*)::int from public.transactions where id = pg_temp.id('suelto')), 1, 'y sigue ahí');

-- Cambiar de día: pagado ---------------------------------------------------------------------------------------------
select pg_temp.pago('seguro', '2026-12-22', 10000, 'confirmed');
select lives_ok($$ select pg_temp.mover('seguro', '2026-12-28', 10000) $$, 'un pago de una vez ya pagado cambia de día');
select is(pg_temp.cargos('seguro'), '12-22 skipped -10000 sin, 12-28 confirmed -10000 con', 'y sigue pagado en el día nuevo');
select is((select transaction_id from public.recurring_charges where series_id = pg_temp.id('seguro') and status = 'confirmed'),
  pg_temp.id('mov seguro'), 'con su mismo movimiento');
select lives_ok($$ select pg_temp.mover('seguro', '2026-12-22', 10000) $$, 'vuelve al primer día');
select is(pg_temp.cargos('seguro'), '12-22 confirmed -10000 con, 12-28 skipped -10000 sin', 'pagado allí, una sola vez');
select is((select status from pg_temp.deshacer(pg_temp.id('mov seguro'))), 'pending',
  'y se deshace con el mismo movimiento aunque haya cambiado de día');
select is(pg_temp.cargos('seguro'), '12-22 pending -10000 sin, 12-28 skipped -10000 sin', 'el día anterior sigue saltado');

-- Cambiar de día: esperando --------------------------------------------------------------------------------------------
-- El caso de la revisión: 100 € esperando el 22, pasa al 28 y a 150 €, se paga, y vuelve al 22.
select pg_temp.pago('taller', '2026-12-22', 10000, 'pending');
select pg_temp.mover('taller', '2026-12-28', 15000);
select is(pg_temp.cargos('taller'), '12-22 skipped -10000 sin', 'un cargo que esperaba se salta; el nuevo lo crea la app');
select lives_ok(
  $$ insert into public.recurring_charges (household_id, series_id, due_on, amount_minor)
     select id, pg_temp.id('taller'), '2026-12-28', -15000 from hogar $$, 'que lo apunta con el importe de ahora');
select lives_ok(
  $$ select public.confirm_recurring_charge(c.id, pg_temp.id('cuenta'), '2026-12-28', -15000, null, 'taller')
     from public.recurring_charges c where c.series_id = pg_temp.id('taller') and c.status = 'pending' $$, 'y se paga');
select pg_temp.mover('taller', '2026-12-22', 15000);
select is(pg_temp.cargos('taller'), '12-22 confirmed -15000 con, 12-28 skipped -15000 sin',
  'al volver al primer día, el cargo lleva el importe de su movimiento y no el antiguo');

-- Sin pagar, volver a un día saltado no deja el pago escondido.
select pg_temp.pago('dentista', '2026-12-22', 4000, 'pending');
select pg_temp.mover('dentista', '2026-12-28', 4000);
select pg_temp.mover('dentista', '2026-12-22', 4000);
select is(pg_temp.cargos('dentista'), null, 'sin cargo saltado en su día, la app puede volver a apuntarlo');

-- Cambiar otra cosa no toca los cargos.
select pg_temp.pago('gas', '2026-12-10', 3000, 'confirmed');
select pg_temp.mover('gas', '2026-12-10', 3500);
select is(pg_temp.cargos('gas'), '12-10 confirmed -3000 con', 'sin cambiar de día, lo pagado se queda como estaba');

-- Un pago que se repite no arrastra lo pagado al cambiar su primer día.
select pg_temp.pago('cuota', '2026-12-10', 2000, 'confirmed');
update public.recurring_series set ends_on = null where id = pg_temp.id('cuota');
update public.recurring_series set starts_on = '2026-12-15' where id = pg_temp.id('cuota');
-- Desde ORC-497, el día nuevo de ese mes queda saltado: ese mes ya se pagó y no vuelve a pedirse.
select is(pg_temp.cargos('cuota'), '12-10 confirmed -2000 con, 12-15 skipped -2000 sin',
  'en uno que se repite, lo pagado se queda en su día y ese mes no se pide otra vez');

-- El día nuevo ya se pagó cuando se repetía: son dos pagos y se quedan los dos.
update public.recurring_series set starts_on = '2027-01-10', ends_on = '2027-01-10' where id = pg_temp.id('cuota');
insert into public.recurring_charges (household_id, series_id, due_on, amount_minor)
select id, pg_temp.id('cuota'), '2027-01-10', -2000 from hogar;
select public.confirm_recurring_charge(c.id, pg_temp.id('cuenta'), '2027-01-10', -2000, null, 'cuota')
from public.recurring_charges c where c.series_id = pg_temp.id('cuota') and c.status = 'pending';
select pg_temp.mover('cuota', '2026-12-10', 2000);
select is(pg_temp.cargos('cuota'), '12-10 confirmed -2000 con, 12-15 skipped -2000 sin, 01-10 confirmed -2000 con',
  'dos pagos de verdad no se juntan en uno');

-- El primer panel ----------------------------------------------------------------------------------------------------
select is(
  (select id from public.create_first_dashboard('44700000-0000-0000-0000-000000000001', (select id from hogar), 'Diario',
     '[{"id":"44710000-0000-0000-0000-000000000001","kind":"total_balance","size":"2x1"}]'::jsonb)),
  '44700000-0000-0000-0000-000000000001'::uuid, 'Ana no tiene paneles: se crea el primero');
select is((select count(*)::int from public.dashboard_widgets), 1, 'con sus módulos');
select is(
  (select id from public.create_first_dashboard('44700000-0000-0000-0000-000000000002', (select id from hogar), 'Diario',
     '[{"id":"44710000-0000-0000-0000-000000000002","kind":"loans","size":"1x1"}]'::jsonb)),
  '44700000-0000-0000-0000-000000000001'::uuid, 'desde otro dispositivo recibe el que ya hay');
select is((select count(*)::int from public.dashboards), 1, 'y no se crea otro');
select is((select string_agg(kind, ' ') from public.dashboard_widgets), 'total_balance', 'ni cambian sus módulos');

select pg_temp.login('00000000-0000-0000-0000-00000000447b');
select throws_ok(
  $$ select public.create_first_dashboard('44700000-0000-0000-0000-000000000001', (select id from hogar), 'Diario') $$,
  '23505', null, 'Bruno no puede usar el identificador del panel de Ana');
select is(
  (select id from public.create_first_dashboard('44700000-0000-0000-0000-000000000003', (select id from hogar), 'Diario')),
  '44700000-0000-0000-0000-000000000003'::uuid, 'el panel de Ana no cuenta para Bruno, que crea el suyo');
create temp table otro_hogar on commit drop as select * from public.create_household('Piso de prueba 447');
select is(
  (select id from public.create_first_dashboard('44700000-0000-0000-0000-000000000004', (select id from otro_hogar), 'Diario')),
  '44700000-0000-0000-0000-000000000004'::uuid, 'y en otro hogar tiene su propio primer panel');
select pg_temp.login('00000000-0000-0000-0000-00000000447a');
select throws_ok(
  $$ select public.create_first_dashboard('44700000-0000-0000-0000-000000000005', '44700000-0000-0000-0000-00000000dead', 'Diario') $$,
  '42501', null, 'en un hogar ajeno no se crea nada');

select * from finish();
rollback;
