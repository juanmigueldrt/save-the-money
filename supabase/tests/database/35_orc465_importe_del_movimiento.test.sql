-- ORC-465: un cargo pagado lleva el importe de su movimiento; al volver a «por pagar», el previsto. Datos inventados.
begin;
create extension if not exists pgtap with schema extensions;

select plan(22);

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-00000000465a', 'ana465@savethemoney.invalid', '{"username":"ana465"}'),
  ('00000000-0000-0000-0000-00000000465b', 'bruno465@savethemoney.invalid', '{"username":"bruno465"}');

create function pg_temp.login(user_id uuid) returns void language sql as $$
  select set_config('role', 'authenticated', true),
         set_config('request.jwt.claims', json_build_object('sub', user_id, 'role', 'authenticated')::text, true);
$$;

create function pg_temp.logout() returns void language sql as $$
  select set_config('role', 'postgres', true),
         set_config('request.jwt.claims', '', true);
$$;

create temp table ids (name text primary key, id uuid) on commit drop;
grant select, insert on ids to authenticated;

-- «estado importe previsto» del cargo de ese día. Sin sesión: no pasa por el RLS.
create function pg_temp.cargo(dia date) returns text language sql as $$
  select format('%s %s %s', status, amount_minor, expected_minor) from public.recurring_charges where due_on = dia;
$$;
create function pg_temp.id(nombre text) returns uuid language sql as $$ select id from ids where name = nombre $$;
grant execute on function pg_temp.id(text) to authenticated;

-- Bruno tiene un movimiento en su propio hogar.
select pg_temp.login('00000000-0000-0000-0000-00000000465b');
insert into ids select 'hogar de bruno', id from public.create_household('Casa de Bruno 465');
with a as (insert into public.accounts (household_id, name) values (pg_temp.id('hogar de bruno'), 'Cuenta de Bruno') returning id)
insert into ids select 'cuenta de bruno', id from a;
with t as (insert into public.transactions (household_id, account_id, booked_on, amount_minor, description)
           values (pg_temp.id('hogar de bruno'), pg_temp.id('cuenta de bruno'), '2026-12-05', -4600, 'SEGURO HOGAR') returning id)
insert into ids select 'movimiento de bruno', id from t;

-- Ana: una cuenta, un seguro de 45 € y sus cargos de cada mes.
select pg_temp.login('00000000-0000-0000-0000-00000000465a');
insert into ids select 'hogar', id from public.create_household('Casa de Ana 465');
with a as (insert into public.accounts (household_id, name) values (pg_temp.id('hogar'), 'Cuenta de Ana') returning id)
insert into ids select 'cuenta', id from a;
with s as (insert into public.recurring_series (household_id, name, kind, amount_minor, account_id, starts_on)
           values (pg_temp.id('hogar'), 'Seguro del hogar', 'essential', 4500, pg_temp.id('cuenta'), '2026-09-05') returning id)
insert into ids select 'serie', id from s;
insert into public.recurring_charges (household_id, series_id, due_on, amount_minor)
select pg_temp.id('hogar'), pg_temp.id('serie'), d, -4500
from unnest(array['2026-09-05', '2026-10-05', '2026-11-05', '2026-12-05']::date[]) d;

select pg_temp.logout();
select is(pg_temp.cargo('2026-09-05'), 'pending -4500 -4500', 'al crear un cargo, su importe es el previsto');

-- Pagado a mano por otro importe ------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000465a');
select lives_ok(
  $$ select public.confirm_recurring_charge(
       (select id from public.recurring_charges where due_on = '2026-09-05'), pg_temp.id('cuenta'), '2026-09-05', -4650, null, 'Seguro') $$,
  'Ana lo paga a mano por 46,50 €');
select pg_temp.logout();
select is(pg_temp.cargo('2026-09-05'), 'confirmed -4650 -4500', 'pagado a mano: el importe pagado, y el previsto guardado');

-- Vuelta a «por pagar» ----------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000465a');
update public.recurring_charges set status = 'pending', transaction_id = null where due_on = '2026-09-05';
delete from public.transactions where description = 'Seguro';
select pg_temp.logout();
select is(pg_temp.cargo('2026-09-05'), 'pending -4500 -4500', 'al deshacerlo, vuelve el previsto');

-- Emparejado por otro importe ---------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000465a');
with t as (insert into public.transactions (household_id, account_id, booked_on, amount_minor, description)
           values (pg_temp.id('hogar'), pg_temp.id('cuenta'), '2026-10-06', -4600, 'SEGURO HOGAR') returning id)
insert into ids select 'recibo de octubre', id from t;
select lives_ok(
  $$ select public.update_recurring_charge(c.id, c.updated_at, 'confirmed', pg_temp.id('recibo de octubre'))
     from public.recurring_charges c where c.due_on = '2026-10-05' $$,
  'Ana lo empareja con un recibo de 46 €');
select pg_temp.logout();
select is(pg_temp.cargo('2026-10-05'), 'confirmed -4600 -4500', 'emparejado: el importe del recibo');
-- El recibo queda bloqueado hasta el final de la transacción: un cambio de su importe a la vez espera y no se pierde. La clave
-- foránea solo lo bloquearía «For Key Share», que no impide cambiar el importe.
create extension if not exists pgrowlocks with schema extensions;
select is(
  (select l.modes::text from extensions.pgrowlocks('public.transactions') l
   join public.transactions t on t.ctid = l.locked_row
   where t.id = pg_temp.id('recibo de octubre')),
  '{"For Share"}', 'emparejarlo bloquea el recibo para que su importe no cambie a la vez');

-- Cambio posterior del movimiento -----------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000465a');
update public.transactions set amount_minor = -4800 where id = pg_temp.id('recibo de octubre');
select pg_temp.logout();
select is(pg_temp.cargo('2026-10-05'), 'confirmed -4800 -4500', 'si cambia el importe del recibo, el del cargo cambia con él');
select is(
  (select sum(amount_minor)::int from public.recurring_charges where status = 'confirmed'),
  (select sum(amount_minor)::int from public.transactions where account_id = pg_temp.id('cuenta')),
  '«Pagado» suma lo que salió de la cuenta');

select pg_temp.login('00000000-0000-0000-0000-00000000465a');
update public.transactions set amount_minor = 4800 where id = pg_temp.id('recibo de octubre');
select pg_temp.logout();
select is(pg_temp.cargo('2026-10-05'), 'confirmed -4500 -4500', 'con un movimiento de otro signo, el previsto');

-- Movimiento borrado ------------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000465a');
update public.transactions set amount_minor = -4800 where id = pg_temp.id('recibo de octubre');
delete from public.transactions where id = pg_temp.id('recibo de octubre');
select pg_temp.logout();
select is(pg_temp.cargo('2026-10-05'), 'pending -4500 -4500', 'si se borra el movimiento, el cargo vuelve a «por pagar» con el previsto (ORC-490)');
select is((select transaction_id from public.recurring_charges where due_on = '2026-10-05'), null, 'ya sin movimiento');

-- Un cargo por pagar que cambia de importe --------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000465a');
update public.recurring_charges set amount_minor = -5000 where due_on = '2026-11-05';
select pg_temp.logout();
select is(pg_temp.cargo('2026-11-05'), 'pending -5000 -5000', 'por pagar, su nuevo importe es el previsto');

select pg_temp.login('00000000-0000-0000-0000-00000000465a');
update public.recurring_charges set status = 'skipped' where due_on = '2026-11-05';
update public.recurring_charges set status = 'pending' where due_on = '2026-11-05';
select pg_temp.logout();
select is(pg_temp.cargo('2026-11-05'), 'pending -5000 -5000', 'saltarlo y volver a «por pagar» lo deja igual');

-- Un pago de una vez pagado por otro importe que cambia de día ------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000465a');
with s as (insert into public.recurring_series (household_id, name, kind, amount_minor, account_id, starts_on, ends_on)
           values (pg_temp.id('hogar'), 'Revisión del coche', 'essential', 4500, pg_temp.id('cuenta'), '2026-12-10', '2026-12-10')
           returning id)
insert into ids select 'una vez', id from s;
insert into public.recurring_charges (household_id, series_id, due_on, amount_minor)
values (pg_temp.id('hogar'), pg_temp.id('una vez'), '2026-12-10', -4500);
insert into ids select 'pago de una vez', public.confirm_recurring_charge(
  (select id from public.recurring_charges where due_on = '2026-12-10'), pg_temp.id('cuenta'), '2026-12-10', -4600, null, 'Revisión');
update public.recurring_series set starts_on = '2026-12-12', ends_on = '2026-12-12' where id = pg_temp.id('una vez');
select pg_temp.logout();
select is(pg_temp.cargo('2026-12-12'), 'confirmed -4600 -4500', 'en su día nuevo sigue pagado por 46 €, con el previsto del viejo');

select pg_temp.login('00000000-0000-0000-0000-00000000465a');
select public.undo_recurring_charge(pg_temp.id('pago de una vez'),
  (select updated_at from public.transactions where id = pg_temp.id('pago de una vez')));
select pg_temp.logout();
select is(pg_temp.cargo('2026-12-12'), 'pending -4500 -4500', 'y al volver a «por pagar», el previsto');

-- Permisos ----------------------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000465a');
select throws_ok(
  $$ select public.update_recurring_charge(c.id, c.updated_at, 'confirmed', pg_temp.id('movimiento de bruno'))
     from public.recurring_charges c where c.due_on = '2026-12-05' $$,
  '42501', null, 'no se acepta un movimiento de otro hogar');
select throws_ok(
  $$ update public.recurring_charges set expected_minor = -1 where due_on = '2026-12-05' $$,
  '42501', null, 'el previsto no se cambia a mano');
select pg_temp.logout();
select is(pg_temp.cargo('2026-12-05'), 'pending -4500 -4500', 'y el cargo de diciembre sigue igual');
select ok(
  not has_function_privilege('authenticated', 'private.charge_amount()', 'execute')
    and not has_function_privilege('authenticated', 'private.charge_follows_movement()', 'execute'),
  'nadie puede llamar a las funciones de los disparadores'
);

-- Los cargos que ya había -------------------------------------------------------------------------
-- Como antes de la migración: un cargo emparejado con el importe previsto, no el de su recibo.
alter table public.recurring_charges disable trigger recurring_charges_amount;
insert into public.transactions (household_id, account_id, booked_on, amount_minor, description, created_by)
values (pg_temp.id('hogar'), pg_temp.id('cuenta'), '2026-12-06', -4700, 'SEGURO HOGAR DIC', '00000000-0000-0000-0000-00000000465a');
update public.recurring_charges set status = 'confirmed', transaction_id = (
  select id from public.transactions where description = 'SEGURO HOGAR DIC')
where due_on = '2026-12-05';
alter table public.recurring_charges enable trigger recurring_charges_amount;
-- La misma corrección que la migración.
update public.recurring_charges c set amount_minor = t.amount_minor
from public.transactions t
where t.id = c.transaction_id and c.status = 'confirmed'
  and c.amount_minor <> t.amount_minor and sign(c.amount_minor) = sign(t.amount_minor);
select is(pg_temp.cargo('2026-12-05'), 'confirmed -4700 -4500', 'lo ya emparejado pasa al importe de su recibo, con el previsto guardado');
select is(
  (select count(*)::int from public.recurring_charges where expected_minor is null),
  0, 'ningún cargo se queda sin previsto');

select * from finish();
rollback;
