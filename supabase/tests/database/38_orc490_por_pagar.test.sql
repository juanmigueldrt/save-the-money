-- ORC-490: devolver a «por pagar» un pago que no está pagado, y su «Deshacer». Una prueba por regla de
-- docs/decisiones/pagos.md («Devolver a «por pagar» (ORC-490)»), la propiedad de ida y vuelta con todas las combinaciones y
-- el aislamiento entre personas del mismo hogar y de otro. Las peticiones a la vez de dos móviles van en
-- supabase/tests/api/escrituras_idempotentes.py: una sola sesión no puede verlas. Datos inventados.
begin;
create extension if not exists pgtap with schema extensions;

select plan(115);

-- «Hoy» fijo, para que los días nuevos que ya han llegado no dependan de cuándo se ejecute.
create or replace function private.utc_today() returns date language sql stable set search_path = '' as $$ select '2026-12-25'::date $$;

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-00000000490a', 'ana490@savethemoney.invalid', '{"username":"ana490"}'),
  ('00000000-0000-0000-0000-00000000490b', 'bruno490@savethemoney.invalid', '{"username":"bruno490"}'),
  ('00000000-0000-0000-0000-00000000490c', 'carla490@savethemoney.invalid', '{"username":"carla490"}'),
  ('00000000-0000-0000-0000-00000000490d', 'dani490@savethemoney.invalid', '{"username":"dani490"}');

create function pg_temp.login(user_id uuid) returns void language sql as $$
  select set_config('role', 'authenticated', true),
         set_config('request.jwt.claims', json_build_object('sub', user_id, 'role', 'authenticated')::text, true);
$$;
create function pg_temp.ana() returns void language sql as $$ select pg_temp.login('00000000-0000-0000-0000-00000000490a') $$;
create function pg_temp.bruno() returns void language sql as $$ select pg_temp.login('00000000-0000-0000-0000-00000000490b') $$;
create function pg_temp.carla() returns void language sql as $$ select pg_temp.login('00000000-0000-0000-0000-00000000490c') $$;
create function pg_temp.dani() returns void language sql as $$ select pg_temp.login('00000000-0000-0000-0000-00000000490d') $$;
create function pg_temp.logout() returns void language sql as $$
  select set_config('role', 'postgres', true),
         set_config('request.jwt.claims', '', true);
$$;

create temp table ids (name text primary key, id uuid) on commit drop;
grant select, insert, update on ids to authenticated;
create function pg_temp.id(nombre text) returns uuid language sql as $$ select id from ids where name = nombre $$;

-- Ana y Bruno comparten hogar; Carla tiene el suyo.
select pg_temp.ana();
insert into ids select 'hogar', id from public.create_household('Casa de prueba 490');
create temp table invitacion on commit drop as select * from public.create_invite(pg_temp.id('hogar'));
grant select on invitacion to authenticated;
with a as (insert into public.accounts (household_id, name) values (pg_temp.id('hogar'), 'Cuenta de Ana') returning id)
insert into ids select 'cuenta', id from a;
select pg_temp.bruno();
select public.accept_invite((select code from invitacion));
with a as (insert into public.accounts (household_id, name) values (pg_temp.id('hogar'), 'Cuenta de Bruno') returning id)
insert into ids select 'cuenta de bruno', id from a;
with t as (insert into public.transactions (household_id, account_id, booked_on, amount_minor, description)
           values (pg_temp.id('hogar'), pg_temp.id('cuenta de bruno'), '2026-12-05', -80000, 'Alquiler de Bruno') returning id)
insert into ids select 'mov de bruno', id from t;
select pg_temp.ana();
create temp table invitacion_de_dani on commit drop as select * from public.create_invite(pg_temp.id('hogar'));
grant select on invitacion_de_dani to authenticated;
select pg_temp.dani();
select public.accept_invite((select code from invitacion_de_dani));
select pg_temp.carla();
insert into ids select 'hogar de carla', id from public.create_household('Casa de Carla 490');

-- Ayudas, todas con la sesión de quien las llama -------------------------------------------------------------------

-- Un pago de Ana que se repite y sus cargos por pagar, por días.
create function pg_temp.pago(nombre text, inicio date, importe bigint, dias date[], cada integer default 1,
                             unidad public.recurrence_unit default 'month', fin date default null) returns void language sql as $$
  with s as (insert into public.recurring_series (household_id, name, kind, amount_minor, account_id, every, unit, starts_on, ends_on)
             values (pg_temp.id('hogar'), nombre, 'essential', importe, pg_temp.id('cuenta'), cada, unidad, inicio, fin) returning id)
  insert into ids select nombre, id from s;
  insert into public.recurring_charges (household_id, series_id, due_on, amount_minor)
  select pg_temp.id('hogar'), pg_temp.id(nombre), d, -importe from unnest(dias) d;
$$;

-- Un movimiento de Ana, con el nombre que se le da. Con `hash`, importado del banco.
create function pg_temp.mov(nombre text, dia date, importe bigint, hash text default null) returns uuid language sql as $$
  with t as (insert into public.transactions (household_id, account_id, booked_on, amount_minor, description, import_hash)
             values (pg_temp.id('hogar'), pg_temp.id('cuenta'), dia, importe, nombre, hash) returning id)
  insert into ids select nombre, id from t on conflict (name) do update set id = excluded.id returning id;
$$;

create function pg_temp.cargo_id(pago text, dia date) returns uuid language sql as $$
  select id from public.recurring_charges where series_id = pg_temp.id(pago) and due_on = dia
$$;

-- «estado importe previsto origen con/sin» del cargo de ese día.
create function pg_temp.cargo(pago text, dia date) returns text language sql as $$
  select coalesce((select format('%s %s %s %s %s', status, amount_minor, expected_minor, coalesce(movement_origin, '-'),
                                 case when transaction_id is null then 'sin' else 'con' end)
                   from public.recurring_charges where series_id = pg_temp.id(pago) and due_on = dia), 'no hay')
$$;

-- Los cargos de un pago desde un día: «MM-DD estado, …».
create function pg_temp.cargos(pago text, desde date) returns text language sql as $$
  select string_agg(format('%s %s', to_char(due_on, 'MM-DD'), status), ', ' order by due_on)
  from public.recurring_charges where series_id = pg_temp.id(pago) and due_on >= desde
$$;

create function pg_temp.version(movimiento text) returns timestamptz language sql as $$
  select updated_at from public.transactions where id = pg_temp.id(movimiento)
$$;

create function pg_temp.existe(movimiento text) returns boolean language sql as $$
  select exists (select 1 from public.transactions where id = pg_temp.id(movimiento))
$$;

create function pg_temp.rechazos(pago text) returns text language sql as $$
  select coalesce(string_agg(format('%s %s', to_char(r.due_on, 'MM-DD'), i.name), ', ' order by r.due_on, i.name), 'ninguno')
  from public.recurring_charge_rejections r join ids i on i.id = r.transaction_id
  where r.series_id = pg_temp.id(pago)
$$;

-- Devolver a «por pagar» como la app: con el movimiento con el que lo ve, su versión y el origen que tiene el cargo. Devuelve
-- «MM-DD estado, …».
create function pg_temp.por_pagar(pago text, dia date, movimiento text) returns text language sql as $$
  select string_agg(format('%s %s', to_char(due_on, 'MM-DD'), status), ', ' order by due_on)
  from public.unpay_recurring_charge(pg_temp.cargo_id(pago, dia), pg_temp.id(movimiento), pg_temp.version(movimiento),
                                     (select movement_origin from public.recurring_charges where id = pg_temp.cargo_id(pago, dia)))
$$;

create function pg_temp.volver(pago text, dia date, movimiento text, origen text, importe bigint default null) returns text
language sql as $$
  select string_agg(format('%s %s', to_char(due_on, 'MM-DD'), status), ', ' order by due_on)
  from public.relink_recurring_charge(pg_temp.cargo_id(pago, dia), pg_temp.id(movimiento), origen, importe)
$$;

create function pg_temp.emparejar(pago text, dia date, movimiento text) returns void language sql as $$
  select public.update_recurring_charge(c.id, c.updated_at, 'confirmed', pg_temp.id(movimiento))
  from public.recurring_charges c where c.id = pg_temp.cargo_id(pago, dia)
$$;

-- Lo que se guarda ------------------------------------------------------------------------------------------------
select pg_temp.ana();
select pg_temp.pago('alquiler', '2026-09-05', 80000, array['2026-09-05', '2026-10-05', '2026-11-05', '2026-12-05']::date[]);
insert into ids select 'cargo oct', pg_temp.cargo_id('alquiler', '2026-10-05');

insert into ids select 'apuntado sep', public.confirm_recurring_charge(pg_temp.cargo_id('alquiler', '2026-09-05'),
  pg_temp.id('cuenta'), '2026-09-05', -81000, null, 'Alquiler');
select is(pg_temp.cargo('alquiler', '2026-09-05'), 'confirmed -81000 -80000 created con',
  'marcarlo pagado apunta el movimiento y lo guarda como apuntado por la app');

select pg_temp.mov('banco oct', '2026-10-04', -80000);
select pg_temp.emparejar('alquiler', '2026-10-05', 'banco oct');
select is(pg_temp.cargo('alquiler', '2026-10-05'), 'confirmed -80000 -80000 matched con',
  'emparejarlo con un movimiento que ya estaba lo guarda como emparejado');

select pg_temp.mov('banco nov', '2026-11-04', -80000);
update public.recurring_charges set status = 'confirmed', transaction_id = pg_temp.id('banco nov')
where id = pg_temp.cargo_id('alquiler', '2026-11-05');
select is(pg_temp.cargo('alquiler', '2026-11-05'), 'confirmed -80000 -80000 matched con',
  'también al emparejarlo con un update directo, como una app de antes');

update public.recurring_charges set status = 'confirmed', amount_minor = -79000 where id = pg_temp.cargo_id('alquiler', '2026-12-05');
select is(pg_temp.cargo('alquiler', '2026-12-05'), 'confirmed -79000 -80000 - sin', '«Pagado, sin movimiento» no tiene origen');

select throws_ok($$ update public.recurring_charges set movement_origin = 'created' where id = pg_temp.cargo_id('alquiler', '2026-10-05') $$,
  '42501', null, 'las apps no escriben el origen');

-- «No está pagado»: el movimiento lo apuntó la app ------------------------------------------------------------------
select throws_ok($$ select public.unpay_recurring_charge(pg_temp.cargo_id('alquiler', '2026-09-05'), pg_temp.id('apuntado sep'),
                                                         pg_temp.version('apuntado sep'), 'matched') $$,
  'STM05', null, 'si la app lo vio emparejado y lo apuntó ella, STM05');
select ok(pg_temp.existe('apuntado sep'), 'y no se borra el movimiento');
select is(pg_temp.cargo('alquiler', '2026-09-05'), 'confirmed -81000 -80000 created con', 'ni se suelta');
select throws_ok($$ select public.unpay_recurring_charge(pg_temp.cargo_id('alquiler', '2026-09-05'), pg_temp.id('apuntado sep'),
                                                         pg_temp.version('apuntado sep'), 'otro') $$,
  '22023', null, 'un origen que no existe, 22023');
select is(pg_temp.por_pagar('alquiler', '2026-09-05', 'apuntado sep'), '09-05 pending', 'devuelve el cargo, por pagar');
select is(pg_temp.cargo('alquiler', '2026-09-05'), 'pending -80000 -80000 - sin', 'sin movimiento y con el previsto');
select ok(not pg_temp.existe('apuntado sep'), 'y el movimiento que apuntó la app se borra');
select is(pg_temp.rechazos('alquiler'), 'ninguno', 'no queda ningún rechazo');
select is((select count(*)::int from public.unpay_recurring_charge(pg_temp.cargo_id('alquiler', '2026-09-05'), pg_temp.id('apuntado sep'),
                                                                   null, 'created')),
  1, 'repetirlo, con el origen que leyó la app, devuelve el cargo como quedó');
select is(pg_temp.cargo('alquiler', '2026-09-05'), 'pending -80000 -80000 - sin', 'y no hace nada más');

-- «No es este movimiento»: ya estaba -------------------------------------------------------------------------------
select throws_ok($$ select public.unpay_recurring_charge(pg_temp.cargo_id('alquiler', '2026-10-05'), pg_temp.id('banco oct'),
                                                         pg_temp.version('banco oct') - interval '1 second', 'matched') $$,
  'STM05', null, 'con otra versión del movimiento, STM05');
select throws_ok($$ select public.unpay_recurring_charge(pg_temp.cargo_id('alquiler', '2026-10-05'), pg_temp.id('banco nov'),
                                                         pg_temp.version('banco nov'), 'matched') $$,
  'STM05', null, 'con otro movimiento del que lo paga, STM05');
select throws_ok($$ select public.unpay_recurring_charge(pg_temp.cargo_id('alquiler', '2026-10-05'), pg_temp.id('banco oct'),
                                                         pg_temp.version('banco oct'), 'created') $$,
  'STM05', null, 'si la app cree que lo apuntó ella y estaba emparejado, STM05');
select ok(pg_temp.existe('banco oct') and pg_temp.rechazos('alquiler') = 'ninguno', 'y no se borra ni se rechaza el movimiento');
select is(pg_temp.cargo('alquiler', '2026-10-05'), 'confirmed -80000 -80000 matched con', 'y no se suelta nada');

select is(pg_temp.por_pagar('alquiler', '2026-10-05', 'banco oct'), '10-05 pending', 'vuelve a «por pagar»');
select is(pg_temp.cargo('alquiler', '2026-10-05'), 'pending -80000 -80000 - sin', 'sin movimiento');
select ok(pg_temp.existe('banco oct'), 'el movimiento se queda');
select is((select sum(amount_minor)::int from public.transactions where account_id = pg_temp.id('cuenta')), -160000,
  'y el saldo no cambia');
select is(pg_temp.rechazos('alquiler'), '10-05 banco oct', 'queda rechazado para ese cargo');
select is((select count(*)::int from public.recurring_charge_rejections
           where created_by = '00000000-0000-0000-0000-00000000490a' and household_id = pg_temp.id('hogar')), 1, 'a nombre de Ana');
select is((select string_agg(status::text, ', ') from public.unpay_recurring_charge(pg_temp.cargo_id('alquiler', '2026-10-05'),
             pg_temp.id('banco oct'), pg_temp.version('banco oct'), 'matched')),
  'pending', 'repetirlo, con el origen que leyó la app, devuelve el cargo');

select throws_ok($$ select pg_temp.emparejar('alquiler', '2026-10-05', 'banco oct') $$, 'STM09', null,
  'volver a emparejarlos falla con STM09');
select throws_ok($$ update public.recurring_charges set status = 'confirmed', transaction_id = pg_temp.id('banco oct')
                    where id = pg_temp.cargo_id('alquiler', '2026-10-05') $$, 'STM09', null, 'también con un update directo');
select is(pg_temp.cargo('alquiler', '2026-10-05'), 'pending -80000 -80000 - sin', 'y no cambia nada');
select pg_temp.mov('banco oct bis', '2026-10-06', -80000);
select lives_ok($$ select pg_temp.emparejar('alquiler', '2026-10-05', 'banco oct bis') $$, 'otro movimiento sí puede pagarlo');
select is(pg_temp.por_pagar('alquiler', '2026-10-05', 'banco oct bis'), '10-05 pending', 'y se devuelve igual');

-- A qué cargos vale un rechazo.
select pg_temp.pago('semanal', '2026-12-07', 1000, '{}'::date[], 1, 'week');
select pg_temp.pago('reparación', '2026-12-01', 5000, array['2026-12-01']::date[], 1, 'month', '2026-12-01');
select pg_temp.logout();
select is(
  (select string_agg(private.rejection_applies(s, x.rechazado::date, x.cargo::date)::text, ' ' order by x.n)
   from public.recurring_series s,
        (values (1, '2026-10-05', '2026-10-20'), (2, '2026-10-05', '2026-11-05'), (3, '2026-10-31', '2026-11-02')) x(n, rechazado, cargo)
   where s.id = pg_temp.id('alquiler')),
  'true false true', 'en un pago mensual: el mismo mes o a menos de medio mes, antes o después; no el mes siguiente');
select is(
  (select string_agg(private.rejection_applies(s, x.rechazado::date, x.cargo::date)::text, ' ' order by x.n)
   from public.recurring_series s,
        (values (1, '2026-12-07', '2026-12-13'), (2, '2026-12-07', '2026-12-14'), (3, '2026-12-13', '2026-12-15')) x(n, rechazado, cargo)
   where s.id = pg_temp.id('semanal')),
  'true false true', 'en uno semanal: la misma semana o a menos de media semana; no el vencimiento siguiente');
select is(
  (select private.rejection_applies(s, '2026-12-01', '2027-03-01')::text from public.recurring_series s where s.id = pg_temp.id('reparación')),
  'true', 'en un pago de una vez, a todos sus cargos');

-- Un pago de una vez que cambia de día lleva su rechazo al cargo del día nuevo.
select pg_temp.ana();
select pg_temp.mov('factura', '2026-12-01', -5000);
select pg_temp.emparejar('reparación', '2026-12-01', 'factura');
select is(pg_temp.por_pagar('reparación', '2026-12-01', 'factura'), '12-01 pending', 'el pago de una vez vuelve a «por pagar»');
update public.recurring_series set starts_on = '2026-12-03', ends_on = '2026-12-03' where id = pg_temp.id('reparación');
-- Por pagar, el cargo del día nuevo lo crea la app (ORC-447).
insert into public.recurring_charges (household_id, series_id, due_on, amount_minor)
values (pg_temp.id('hogar'), pg_temp.id('reparación'), '2026-12-03', -5000);
select is(pg_temp.cargos('reparación', '2026-12-01'), '12-01 skipped, 12-03 pending', 'cambia de día');
select throws_ok($$ select pg_temp.emparejar('reparación', '2026-12-03', 'factura') $$, 'STM09', null,
  'y su cargo del día nuevo tampoco acepta el movimiento rechazado');

-- «Deshacer» ----------------------------------------------------------------------------------------------------------
select is(pg_temp.volver('alquiler', '2026-10-05', 'banco oct', 'matched'), '10-05 confirmed',
  '«Deshacer» del «No es este movimiento» vuelve a pagarlo con él');
select is(pg_temp.cargo('alquiler', '2026-10-05'), 'confirmed -80000 -80000 matched con', 'con el mismo origen');
select is(pg_temp.rechazos('alquiler'), '10-05 banco oct bis', 'y quita su rechazo, no los de otros movimientos');
select is(pg_temp.volver('alquiler', '2026-10-05', 'banco oct', 'matched'), '10-05 confirmed', 'repetirlo devuelve el cargo');
select throws_ok($$ select pg_temp.volver('alquiler', '2026-10-05', 'banco oct bis', 'matched') $$, 'STM05', null,
  'con el cargo pagado con otro movimiento, STM05');
select is(pg_temp.cargo('alquiler', '2026-10-05'), 'confirmed -80000 -80000 matched con', 'y no cambia nada');

-- «Deshacer» del «No está pagado»: la app apunta otra vez el movimiento (con otro id).
select pg_temp.mov('apuntado sep', '2026-09-05', -81000);
select is(pg_temp.volver('alquiler', '2026-09-05', 'apuntado sep', 'created'), '09-05 confirmed', 'vuelve a estar pagado');
select is(pg_temp.cargo('alquiler', '2026-09-05'), 'confirmed -81000 -80000 created con', 'con el importe del movimiento y apuntado por la app');
select is(pg_temp.por_pagar('alquiler', '2026-09-05', 'apuntado sep'), '09-05 pending', 'así que «No está pagado» otra vez');
select ok(not pg_temp.existe('apuntado sep'), 'lo vuelve a borrar');

-- Otro móvil lo empareja con el movimiento apuntado otra vez antes del «Deshacer».
select pg_temp.mov('apuntado sep', '2026-09-05', -81000);
select pg_temp.emparejar('alquiler', '2026-09-05', 'apuntado sep');
select is(pg_temp.cargo('alquiler', '2026-09-05'), 'confirmed -81000 -80000 matched con', 'otro móvil lo empareja con ese mismo movimiento');
select is(pg_temp.volver('alquiler', '2026-09-05', 'apuntado sep', 'created'), '09-05 confirmed', '«Deshacer» devuelve el cargo');
select is(pg_temp.cargo('alquiler', '2026-09-05'), 'confirmed -81000 -80000 created con', 'con el origen que tenía');

select pg_temp.mov('importado', '2026-11-20', -80000, repeat('a', 64));
select throws_ok($$ select pg_temp.volver('alquiler', '2026-09-05', 'importado', 'created') $$, '22023', null,
  'un movimiento importado no lo apuntó la app');
select is(pg_temp.cargo('alquiler', '2026-09-05'), 'confirmed -81000 -80000 created con', 'y el cargo no cambia');
select throws_ok($$ select public.relink_recurring_charge(pg_temp.cargo_id('alquiler', '2026-10-05'), pg_temp.id('banco oct'), 'otro', null) $$,
  '22023', null, 'un origen que no existe, 22023');
select throws_ok($$ select public.relink_recurring_charge(pg_temp.cargo_id('alquiler', '2026-12-05'), null, null, null) $$,
  '22023', null, 'sin movimiento y sin importe, 22023');
select throws_ok($$ select public.relink_recurring_charge(pg_temp.cargo_id('alquiler', '2026-10-05'), gen_random_uuid(), 'matched', null) $$,
  'P0002', null, 'un movimiento que no existe, P0002');

-- «Pagado, sin movimiento».
select is((select string_agg(status::text || ' ' || amount_minor, ', ')
           from public.unpay_recurring_charge(pg_temp.cargo_id('alquiler', '2026-12-05'), null, null, null)),
  'pending -80000', '«Pagado, sin movimiento» vuelve a «por pagar» con el previsto');
select is((select string_agg(status::text || ' ' || amount_minor, ', ')
           from public.relink_recurring_charge(pg_temp.cargo_id('alquiler', '2026-12-05'), null, null, -79000)),
  'confirmed -79000', 'y su «Deshacer» le devuelve el importe que tenía');

-- Al borrar un movimiento -------------------------------------------------------------------------------------------
select pg_temp.mov('banco dic', '2026-12-04', -80000);
select pg_temp.pago('agua', '2026-12-03', 3000, array['2026-12-03']::date[]);
select pg_temp.mov('recibo agua', '2026-12-03', -3000);
select pg_temp.emparejar('agua', '2026-12-03', 'recibo agua');
delete from public.transactions where id in (pg_temp.id('banco nov'), pg_temp.id('recibo agua'));
select is(pg_temp.cargo('alquiler', '2026-11-05') || ', ' || pg_temp.cargo('agua', '2026-12-03'),
  'pending -80000 -80000 - sin, pending -3000 -3000 - sin', 'borrar los movimientos que pagan dos cargos los devuelve a «por pagar»');
select pg_temp.mov('banco nov', '2026-11-04', -80000);
select is(pg_temp.volver('alquiler', '2026-11-05', 'banco nov', 'matched'), '11-05 confirmed',
  'el «Deshacer» del borrado apunta otra vez el movimiento y lo une');

-- Un rechazo de un movimiento borrado se borra con él; al deshacerlo, la app lo apunta para el nuevo.
select pg_temp.emparejar('agua', '2026-12-03', 'banco dic');
select is(pg_temp.por_pagar('agua', '2026-12-03', 'banco dic'), '12-03 pending', 'el agua no se paga con el movimiento de diciembre');
delete from public.transactions where id = pg_temp.id('banco dic');
select is(pg_temp.rechazos('agua'), 'ninguno', 'al borrarlo, su rechazo se va con él');
select pg_temp.mov('banco dic', '2026-12-04', -80000);
select lives_ok($$ insert into public.recurring_charge_rejections (household_id, series_id, due_on, transaction_id)
                   values (pg_temp.id('hogar'), pg_temp.id('agua'), '2026-12-03', pg_temp.id('banco dic')) $$,
  'al deshacerlo, la app apunta el rechazo para el movimiento nuevo');
select is(pg_temp.rechazos('agua'), '12-03 banco dic', 'y vuelve a estar');

-- Borrar la cuenta entera no devuelve sus cargos.
select pg_temp.pago('internet', '2026-11-03', 3000, array['2026-11-03']::date[]);
with a as (insert into public.accounts (household_id, name) values (pg_temp.id('hogar'), 'Cuenta vieja') returning id)
insert into ids select 'cuenta vieja', id from a;
with t as (insert into public.transactions (household_id, account_id, booked_on, amount_minor, description)
           values (pg_temp.id('hogar'), pg_temp.id('cuenta vieja'), '2026-11-03', -3000, 'Internet de noviembre') returning id)
insert into ids select 'internet nov', id from t;
select pg_temp.emparejar('internet', '2026-11-03', 'internet nov');
delete from public.accounts where id = pg_temp.id('cuenta vieja');
select is(pg_temp.cargo('internet', '2026-11-03'), 'confirmed -3000 -3000 - sin', 'al borrar la cuenta, el cargo sigue pagado, sin movimiento');

-- Un pago que cambió de día después de pagarse -----------------------------------------------------------------------
select pg_temp.pago('luz', '2026-10-10', 6000, array['2026-10-10', '2026-11-10', '2026-12-10']::date[]);
insert into ids select 'luz dic', public.confirm_recurring_charge(pg_temp.cargo_id('luz', '2026-12-10'),
  pg_temp.id('cuenta'), '2026-12-10', -6000, null, 'Luz');
update public.recurring_series set starts_on = '2026-10-15' where id = pg_temp.id('luz');
select is(pg_temp.cargos('luz', '2026-12-01'), '12-10 confirmed, 12-15 skipped', 'la luz cambia del 10 al 15 y lo pagado tapa diciembre');
select is(pg_temp.por_pagar('luz', '2026-12-10', 'luz dic'), '12-10 skipped, 12-15 pending',
  '«No está pagado»: sale por pagar en su día nuevo y el viejo se salta');
select ok(not pg_temp.existe('luz dic'), 'y el movimiento se borra');
select is(pg_temp.cargo('luz', '2026-12-15'), 'pending -6000 -6000 - sin', 'el día nuevo, con el importe del pago');
select is(pg_temp.por_pagar('luz', '2026-12-10', 'luz dic'), '12-10 skipped, 12-15 pending',
  'repetirlo devuelve lo mismo, también el día nuevo, y no apunta otro');
select pg_temp.mov('luz dic', '2026-12-10', -6000);
select is(pg_temp.volver('luz', '2026-12-10', 'luz dic', 'created'), '12-10 confirmed, 12-15 skipped',
  '«Deshacer»: vuelve a su día y el nuevo se salta otra vez');
select is(pg_temp.por_pagar('luz', '2026-12-10', 'luz dic'), '12-10 skipped, 12-15 pending', 'otra vez «No está pagado»');
insert into ids select 'luz 15', public.confirm_recurring_charge(pg_temp.cargo_id('luz', '2026-12-15'),
  pg_temp.id('cuenta'), '2026-12-15', -6000, null, 'Luz');
select pg_temp.mov('luz dic', '2026-12-10', -6000);
select throws_ok($$ select pg_temp.volver('luz', '2026-12-10', 'luz dic', 'created') $$, 'STM05', null,
  'si el día nuevo ya está pagado, «Deshacer» no lo salta: STM05');
select is(pg_temp.cargos('luz', '2026-12-01'), '12-10 skipped, 12-15 confirmed', 'y no cambia nada');

-- Si su día sigue siendo del pago, vuelve siempre a «por pagar», aunque su periodo tenga otro pagado (el 20, de un día
-- de antes del pago).
select pg_temp.pago('gimnasio', '2026-12-01', 2000, array['2026-12-01', '2026-12-20']::date[]);
update public.recurring_charges set status = 'confirmed' where id = pg_temp.cargo_id('gimnasio', '2026-12-20');
insert into ids select 'gimnasio 1', public.confirm_recurring_charge(pg_temp.cargo_id('gimnasio', '2026-12-01'),
  pg_temp.id('cuenta'), '2026-12-01', -2000, null, 'Gimnasio');
select is(pg_temp.por_pagar('gimnasio', '2026-12-01', 'gimnasio 1'), '12-01 pending',
  'en su día de siempre vuelve a «por pagar», aunque otro de su mes esté pagado');

-- Archivado, y su día nuevo aún no ha llegado ni tiene cargo: se queda donde está.
select pg_temp.pago('seguro', '2026-12-20', 9000, array['2026-12-20']::date[]);
insert into ids select 'seguro dic', public.confirm_recurring_charge(pg_temp.cargo_id('seguro', '2026-12-20'),
  pg_temp.id('cuenta'), '2026-12-20', -9000, null, 'Seguro');
update public.recurring_series set starts_on = '2026-12-28', archived_at = '2026-12-24 10:00+00' where id = pg_temp.id('seguro');
-- Sin el cargo saltado del 28 que apunta el cambio de día: como un pago que cambió de día antes de ORC-497.
delete from public.recurring_charges where id = pg_temp.cargo_id('seguro', '2026-12-28');
select is(pg_temp.por_pagar('seguro', '2026-12-20', 'seguro dic'), '12-20 pending', 'archivado: se queda por pagar en su día');
select is(pg_temp.cargos('seguro', '2026-12-01'), '12-20 pending', 'sin apuntar el día nuevo, que aún no ha llegado');

-- Sin sesión (mantenimiento), el día nuevo que no tiene cargo se apunta a nombre de quien tiene el pago. Cambia de día el 10,
-- cuando el día nuevo aún no había llegado, y sin el cargo saltado del 12 que apunta el cambio de día.
select pg_temp.pago('gas', '2026-12-08', 4000, array['2026-12-08']::date[]);
select pg_temp.mov('recibo gas', '2026-12-08', -4000);
select pg_temp.emparejar('gas', '2026-12-08', 'recibo gas');
select pg_temp.logout();
create or replace function private.utc_today() returns date language sql stable set search_path = '' as $$ select '2026-12-10'::date $$;
select pg_temp.ana();
update public.recurring_series set starts_on = '2026-12-12' where id = pg_temp.id('gas');
delete from public.recurring_charges where id = pg_temp.cargo_id('gas', '2026-12-12');
select pg_temp.logout();
create or replace function private.utc_today() returns date language sql stable set search_path = '' as $$ select '2026-12-25'::date $$;
select is((select string_agg(to_char(due_on, 'MM-DD'), ', ') from public.recurring_charges where series_id = pg_temp.id('gas')),
  '12-08', 'el 12 no tiene cargo');
delete from public.transactions where id = pg_temp.id('recibo gas');
select is((select string_agg(format('%s %s %s', to_char(due_on, 'MM-DD'), status,
                                    created_by = '00000000-0000-0000-0000-00000000490a'), ', ' order by due_on)
           from public.recurring_charges where series_id = pg_temp.id('gas')),
  '12-08 skipped t, 12-12 pending t', 'borrado sin sesión: sale en su día nuevo, a nombre de Ana');

-- Emparejado y cambiado de día: repetirlo devuelve también el día nuevo.
select pg_temp.ana();
select pg_temp.pago('teléfono', '2026-11-10', 2500, array['2026-11-10', '2026-12-10']::date[]);
select pg_temp.mov('recibo tel', '2026-12-09', -2500);
select pg_temp.emparejar('teléfono', '2026-12-10', 'recibo tel');
update public.recurring_series set starts_on = '2026-11-16' where id = pg_temp.id('teléfono');
select is(pg_temp.por_pagar('teléfono', '2026-12-10', 'recibo tel'), '12-10 skipped, 12-16 pending',
  'emparejado y cambiado de día: sale por pagar en su día nuevo');
select is(pg_temp.por_pagar('teléfono', '2026-12-10', 'recibo tel'), '12-10 skipped, 12-16 pending',
  'repetirlo con el movimiento que se quedó devuelve lo mismo');

-- Un pago de una vez que apuntó la app y cambia de día sigue apuntado por la app.
select pg_temp.pago('dentista', '2026-12-09', 6000, array['2026-12-09']::date[], 1, 'month', '2026-12-09');
insert into ids select 'dentista dic', public.confirm_recurring_charge(pg_temp.cargo_id('dentista', '2026-12-09'),
  pg_temp.id('cuenta'), '2026-12-09', -6000, null, 'Dentista');
update public.recurring_series set starts_on = '2026-12-11', ends_on = '2026-12-11' where id = pg_temp.id('dentista');
select is(pg_temp.cargo('dentista', '2026-12-11'), 'confirmed -6000 -6000 created con',
  'un pago de una vez que cambia de día lleva el origen de su movimiento');
select is(pg_temp.por_pagar('dentista', '2026-12-11', 'dentista dic'), '12-11 pending', 'y «No está pagado»…');
select ok(not pg_temp.existe('dentista dic'), '…borra el movimiento que apuntó la app');

-- Un cargo de otro pago unido al mismo movimiento no hereda su origen.
select pg_temp.pago('comunidad', '2026-12-02', 7000, array['2026-12-02']::date[]);
select pg_temp.pago('derrama', '2026-12-02', 7000, array['2026-12-02']::date[]);
insert into ids select 'comunidad dic', public.confirm_recurring_charge(pg_temp.cargo_id('comunidad', '2026-12-02'),
  pg_temp.id('cuenta'), '2026-12-02', -7000, null, 'Comunidad');
select pg_temp.emparejar('derrama', '2026-12-02', 'comunidad dic');
select is(pg_temp.cargo('derrama', '2026-12-02'), 'confirmed -7000 -7000 matched con',
  'un cargo de otro pago unido al mismo movimiento queda emparejado');
select is(pg_temp.por_pagar('derrama', '2026-12-02', 'comunidad dic'), '12-02 pending', 'y su «por pagar»…');
select ok(pg_temp.existe('comunidad dic'), '…no borra el movimiento con el que se pagó el otro');
select is(pg_temp.cargo('comunidad', '2026-12-02'), 'confirmed -7000 -7000 created con', 'que sigue pagado');

-- Borrar una persona o un hogar no devuelve sus cargos, en el orden en que se borren sus filas. Las cuentas se borran antes
-- que los movimientos, por el orden de sus claves ajenas; aquí se cambia ese orden (se vuelve a crear la clave de las
-- cuentas, que pasa a ir después) para que no dependa de él.
create function pg_temp.pagado_y_cambiado(hogar text, cuenta text, pago text) returns void language plpgsql as $$
begin
  with s as (insert into public.recurring_series (household_id, name, kind, amount_minor, account_id, starts_on)
             values (pg_temp.id(hogar), pago, 'essential', 1000, pg_temp.id(cuenta), '2026-12-04') returning id)
  insert into ids select pago, id from s;
  insert into public.recurring_charges (household_id, series_id, due_on, amount_minor)
  values (pg_temp.id(hogar), pg_temp.id(pago), '2026-12-04', -1000);
  insert into ids select pago || ' mov', public.confirm_recurring_charge(pg_temp.cargo_id(pago, '2026-12-04'),
    pg_temp.id(cuenta), '2026-12-04', -1000, null, pago);
  update public.recurring_series set starts_on = '2026-12-14' where id = pg_temp.id(pago);
  delete from public.recurring_charges where series_id = pg_temp.id(pago) and due_on = '2026-12-14';
end;
$$;
select pg_temp.dani();
with a as (insert into public.accounts (household_id, name) values (pg_temp.id('hogar'), 'Cuenta de Dani') returning id)
insert into ids select 'cuenta de dani', id from a;
select pg_temp.pagado_y_cambiado('hogar', 'cuenta de dani', 'pago de dani');
select pg_temp.carla();
with a as (insert into public.accounts (household_id, name) values (pg_temp.id('hogar de carla'), 'Cuenta de Carla') returning id)
insert into ids select 'cuenta de carla', id from a;
select pg_temp.pagado_y_cambiado('hogar de carla', 'cuenta de carla', 'pago de carla');
select pg_temp.logout();
alter table public.accounts drop constraint accounts_created_by_fkey,
  add constraint accounts_created_by_fkey foreign key (created_by) references auth.users (id) on delete cascade;
alter table public.accounts drop constraint accounts_household_id_fkey,
  add constraint accounts_household_id_fkey foreign key (household_id) references public.households (id) on delete cascade;
select lives_ok($$ delete from auth.users where id = '00000000-0000-0000-0000-00000000490d' $$,
  'se borra a Dani, con un pago cambiado de día y pagado con movimiento');
select is((select count(*)::int from public.recurring_charges where series_id = pg_temp.id('pago de dani')), 0,
  'y sus cargos se van con él, sin apuntar el día nuevo');
select lives_ok($$ delete from public.households where id = pg_temp.id('hogar de carla') $$,
  'se borra el hogar de Carla, con un pago cambiado de día y pagado con movimiento');
select is((select count(*)::int from public.recurring_charges where household_id = pg_temp.id('hogar de carla')), 0,
  'y sus cargos se van con él');

-- Ida y vuelta: todas las combinaciones -------------------------------------------------------------------------------
-- Origen (apuntado, emparejado, de antes de ORC-490, sin movimiento) × día (el de siempre, cambiado) × repetir «No está
-- pagado». Después de «No está pagado»: cargo por pagar en su día; movimiento borrado si y solo si lo apuntó la app;
-- rechazado si y solo si se queda. Después de «Deshacer», con el movimiento apuntado otra vez si se borró: todo como estaba.
select pg_temp.ana();
create function pg_temp.ida_y_vuelta() returns text language plpgsql as $$
declare
  origen text;
  cambia boolean;
  veces integer;
  n integer := 0;
  nombre text;
  antes text;
  despues text;
  mov text;
  fallos text[] := '{}';
begin
  foreach origen in array array['created', 'matched', 'antes', 'sin'] loop
    foreach cambia in array array[false, true] loop
      for veces in 1..2 loop
        n := n + 1;
        nombre := format('combinación %s', n);
        mov := nombre || ' mov';
        perform pg_temp.pago(nombre, '2026-11-05', 1000 + n, array['2026-11-05', '2026-12-05']::date[]);
        if origen = 'created' then
          insert into ids select mov, public.confirm_recurring_charge(pg_temp.cargo_id(nombre, '2026-12-05'),
            pg_temp.id('cuenta'), '2026-12-05', -1000 - n, null, nombre);
        elsif origen = 'sin' then
          update public.recurring_charges set status = 'confirmed' where id = pg_temp.cargo_id(nombre, '2026-12-05');
        else
          perform pg_temp.mov(mov, '2026-12-04', -1000 - n);
          perform pg_temp.emparejar(nombre, '2026-12-05', mov);
          if origen = 'antes' then
            perform pg_temp.logout();
            alter table public.recurring_charges disable trigger recurring_charges_link;
            update public.recurring_charges set movement_origin = null where id = pg_temp.cargo_id(nombre, '2026-12-05');
            alter table public.recurring_charges enable trigger recurring_charges_link;
            perform pg_temp.ana();
          end if;
        end if;
        if cambia then
          update public.recurring_series set starts_on = '2026-11-15' where id = pg_temp.id(nombre);
        end if;
        antes := pg_temp.cargos(nombre, '2026-12-01') || ' / ' || pg_temp.cargo(nombre, '2026-12-05');

        for i in 1..veces loop
          if origen = 'sin' then
            perform public.unpay_recurring_charge(pg_temp.cargo_id(nombre, '2026-12-05'), null, null, null);
          else
            perform pg_temp.por_pagar(nombre, '2026-12-05', mov);
          end if;
        end loop;
        despues := pg_temp.cargos(nombre, '2026-12-01');
        if despues <> (case when cambia then '12-05 skipped, 12-15 pending' else '12-05 pending' end) then
          fallos := fallos || format('%s %s %s: por pagar %s', origen, cambia, veces, despues);
        end if;
        if origen <> 'sin' and pg_temp.existe(mov) = (origen = 'created') then
          fallos := fallos || format('%s %s %s: movimiento', origen, cambia, veces);
        end if;
        if pg_temp.rechazos(nombre) <> (case when origen in ('matched', 'antes') then '12-05 ' || mov else 'ninguno' end) then
          fallos := fallos || format('%s %s %s: rechazos %s', origen, cambia, veces, pg_temp.rechazos(nombre));
        end if;

        if origen = 'sin' then
          perform public.relink_recurring_charge(pg_temp.cargo_id(nombre, '2026-12-05'), null, null, -1000 - n);
        else
          if origen = 'created' then
            perform pg_temp.mov(mov, '2026-12-05', -1000 - n);
          end if;
          perform pg_temp.volver(nombre, '2026-12-05', mov,
                                 case origen when 'created' then 'created' when 'matched' then 'matched' end);
        end if;
        despues := pg_temp.cargos(nombre, '2026-12-01') || ' / ' || pg_temp.cargo(nombre, '2026-12-05');
        if despues <> antes then
          fallos := fallos || format('%s %s %s: deshacer %s en vez de %s', origen, cambia, veces, despues, antes);
        end if;
        if pg_temp.rechazos(nombre) <> 'ninguno' then
          fallos := fallos || format('%s %s %s: rechazos al deshacer', origen, cambia, veces);
        end if;
      end loop;
    end loop;
  end loop;
  return format('%s combinaciones', n) || coalesce(': ' || nullif(array_to_string(fallos, '; '), ''), '');
end;
$$;
select pg_temp.logout();
select pg_temp.ana();
select is(pg_temp.ida_y_vuelta(), '16 combinaciones', '«No está pagado» y su «Deshacer» lo dejan todo como estaba, en todas las combinaciones');

-- Aislamiento -----------------------------------------------------------------------------------------------------------
select pg_temp.bruno();
select is((select count(*)::int from public.recurring_charge_rejections), 0, 'Bruno, del mismo hogar, no ve los rechazos de Ana');
select throws_ok($$ select public.unpay_recurring_charge(pg_temp.id('cargo oct'), pg_temp.id('banco oct'), now(), 'matched') $$,
  'P0002', null, 'ni devuelve a «por pagar» un pago de Ana');
select throws_ok($$ select public.unpay_recurring_charge(pg_temp.id('cargo oct'), null, null, null) $$,
  'P0002', null, 'tampoco sin movimiento');
select throws_ok($$ select public.relink_recurring_charge(pg_temp.id('cargo oct'), pg_temp.id('mov de bruno'), 'matched', null) $$,
  'P0002', null, 'ni lo une con un movimiento suyo');
select is((select count(*)::int from public.undo_recurring_charge(pg_temp.id('banco oct'), now())), 0, 'ni deshace un pago de Ana');
select throws_ok($$ insert into public.recurring_charge_rejections (household_id, series_id, due_on, transaction_id)
                    values (pg_temp.id('hogar'), pg_temp.id('alquiler'), '2026-12-05', pg_temp.id('mov de bruno')) $$,
  '42501', null, 'ni apunta un rechazo en un pago de Ana');
delete from public.recurring_charge_rejections;
select pg_temp.logout();
select is(pg_temp.cargo('alquiler', '2026-10-05'), 'confirmed -80000 -80000 matched con', 'el pago de Ana sigue igual');
select is((select count(*)::int from public.recurring_charge_rejections where created_by = '00000000-0000-0000-0000-00000000490a'), 5,
  'y Bruno no ha borrado ninguno de sus rechazos');

select pg_temp.ana();
select throws_ok($$ insert into public.recurring_charge_rejections (household_id, series_id, due_on, transaction_id)
                    values (pg_temp.id('hogar'), pg_temp.id('alquiler'), '2026-12-05', pg_temp.id('mov de bruno')) $$,
  '42501', null, 'Ana no apunta rechazos con un movimiento de Bruno');
select throws_ok($$ insert into public.recurring_charge_rejections (household_id, series_id, due_on, transaction_id, created_by)
                    values (pg_temp.id('hogar'), pg_temp.id('alquiler'), '2026-12-05', pg_temp.id('banco dic'),
                            '00000000-0000-0000-0000-00000000490b') $$,
  '42501', null, 'ni a nombre de otro');
select throws_ok($$ update public.recurring_charge_rejections set due_on = '2026-12-06' $$, '42501', null, 'ni cambia los suyos');
select lives_ok($$ delete from public.recurring_charge_rejections where series_id = pg_temp.id('agua') $$, 'pero sí los borra');
select is(pg_temp.rechazos('agua'), 'ninguno', 'y ya no están');

select pg_temp.carla();
select is((select count(*)::int from public.recurring_charge_rejections), 0, 'Carla, de otro hogar, no ve ninguno');
select throws_ok($$ insert into public.recurring_charge_rejections (household_id, series_id, due_on, transaction_id)
                    values (pg_temp.id('hogar'), pg_temp.id('alquiler'), '2026-12-05', pg_temp.id('banco oct')) $$,
  '42501', null, 'ni apunta uno en el hogar de Ana');

-- Al salir del hogar, se borran con sus pagos.
select pg_temp.bruno();
with s as (insert into public.recurring_series (household_id, name, kind, amount_minor, starts_on)
           values (pg_temp.id('hogar'), 'Móvil de Bruno', 'essential', 1500, '2026-12-05') returning id)
insert into ids select 'móvil', id from s;
insert into public.recurring_charge_rejections (household_id, series_id, due_on, transaction_id)
values (pg_temp.id('hogar'), pg_temp.id('móvil'), '2026-12-05', pg_temp.id('mov de bruno'));
delete from public.household_members where household_id = pg_temp.id('hogar') and user_id = '00000000-0000-0000-0000-00000000490b';
select pg_temp.logout();
select is((select count(*)::int from public.recurring_charge_rejections where created_by = '00000000-0000-0000-0000-00000000490b'), 0,
  'Bruno sale del hogar y sus rechazos se van con él');

-- Permisos ----------------------------------------------------------------------------------------------------------------
select ok((select relrowsecurity from pg_class where oid = 'public.recurring_charge_rejections'::regclass), 'los rechazos tienen RLS');
select ok(not has_table_privilege('anon', 'public.recurring_charge_rejections', 'select')
          and not has_table_privilege('anon', 'public.recurring_charge_rejections', 'insert'), 'anon no los lee ni los apunta');
select is(
  (select string_agg(format('%s %s', p.proname, p.prosecdef), ', ' order by p.proname) from pg_proc p
   where p.pronamespace = 'public'::regnamespace
     and p.proname in ('unpay_recurring_charge', 'undo_recurring_charge', 'relink_recurring_charge', 'confirm_recurring_charge')),
  'confirm_recurring_charge f, relink_recurring_charge f, undo_recurring_charge f, unpay_recurring_charge f',
  'las funciones de las apps corren con los permisos de quien llama');
select is(
  (select string_agg(format('%s %s', p.proname, has_function_privilege('anon', p.oid, 'execute')), ', ' order by p.proname) from pg_proc p
   where p.pronamespace = 'public'::regnamespace
     and p.proname in ('unpay_recurring_charge', 'undo_recurring_charge', 'relink_recurring_charge')),
  'relink_recurring_charge f, undo_recurring_charge f, unpay_recurring_charge f', 'anon no puede llamarlas');
select is(
  (select string_agg(format('%s %s %s %s', p.proname, p.prosecdef, array_to_string(p.proconfig, ','),
                            has_function_privilege('authenticated', p.oid, 'execute')), ', ' order by p.proname)
   from pg_proc p where p.oid in ('private.charge_link()'::regprocedure, 'private.charge_loses_movement()'::regprocedure)),
  'charge_link t search_path="" f, charge_loses_movement t search_path="" f',
  'los disparadores corren con los permisos de su dueño, sin search_path, y nadie los llama');
select is((select count(*)::int from pg_proc where proname = 'undo_recurring_charge'), 1, 'solo queda el «Deshacer» con versión');

select * from finish();
rollback;
