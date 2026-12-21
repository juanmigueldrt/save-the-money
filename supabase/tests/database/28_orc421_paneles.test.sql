-- ORC-421: paneles y módulos de cada persona. Solo los ve quien los crea; se guardan sin duplicar ni pisar.
-- Usuarios, hogares y nombres inventados; nunca datos reales.
begin;
create extension if not exists pgtap with schema extensions;

select plan(50);

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-00000000421a', 'ana421@savethemoney.invalid', '{"username":"ana421"}'),
  ('00000000-0000-0000-0000-00000000421b', 'bruno421@savethemoney.invalid', '{"username":"bruno421"}'),
  ('00000000-0000-0000-0000-00000000421c', 'carla421@savethemoney.invalid', '{"username":"carla421"}');

create function pg_temp.login(user_id uuid) returns void language sql as $$
  select set_config('role', 'authenticated', true),
         set_config('request.jwt.claims', json_build_object('sub', user_id, 'role', 'authenticated')::text, true);
$$;

create function pg_temp.logout() returns void language sql as $$
  select set_config('role', 'postgres', true),
         set_config('request.jwt.claims', '', true);
$$;

-- Ana y Bruno comparten hogar; Carla tiene el suyo.
select pg_temp.login('00000000-0000-0000-0000-00000000421a');
create temp table hogar on commit drop as select * from public.create_household('Casa de prueba 421');
create temp table invitacion on commit drop as select * from public.create_invite((select id from hogar));
grant select on hogar, invitacion to authenticated;
select pg_temp.login('00000000-0000-0000-0000-00000000421c');
create temp table hogar_carla on commit drop as select * from public.create_household('Piso de prueba 421');
grant select on hogar_carla to authenticated;
select pg_temp.login('00000000-0000-0000-0000-00000000421b');
select public.accept_invite((select code from invitacion));

-- Permisos ------------------------------------------------------------------------------------------------------
select pg_temp.logout();
select ok((select relrowsecurity from pg_class where oid = 'public.dashboards'::regclass), 'paneles con RLS');
select ok((select relrowsecurity from pg_class where oid = 'public.dashboard_widgets'::regclass), 'módulos con RLS');
select table_privs_are('public', 'dashboards', 'anon', array[]::text[], 'anon no tiene permisos sobre los paneles');
select table_privs_are('public', 'dashboard_widgets', 'anon', array[]::text[], 'ni sobre los módulos');
select is(
  (select coalesce(string_agg(p.proname, ' ' order by p.proname), '') from pg_proc p
   where p.pronamespace = 'public'::regnamespace
     and p.proname in ('create_dashboard', 'update_dashboard', 'save_dashboard_widgets')
     and (has_function_privilege('anon', p.oid, 'execute') or p.prosecdef
          or not has_function_privilege('authenticated', p.oid, 'execute'))),
  '', 'las tres funciones: solo con sesión y con los permisos de quien llama');
select ok(
  not has_function_privilege('anon', 'private.replace_dashboard_widgets(uuid, uuid, jsonb)', 'execute')
    and not (select prosecdef from pg_proc where oid = 'private.replace_dashboard_widgets(uuid, uuid, jsonb)'::regprocedure),
  'la función interna que sustituye módulos corre con los permisos de quien llama y anon no la puede usar');

-- Alta ----------------------------------------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000421a');
select is(
  (select name from public.create_dashboard('42100000-0000-0000-0000-000000000001', (select id from hogar),
     'Diario', 0::smallint,
     '[{"id":"42110000-0000-0000-0000-000000000001","kind":"total_balance","size":"2x1"},
       {"id":"42110000-0000-0000-0000-000000000002","kind":"payments","size":"2x2","settings":{"view":"month"}},
       {"id":"42110000-0000-0000-0000-000000000003","kind":"loans","size":"1x1"}]'::jsonb)),
  'Diario', 'Ana crea un panel con sus módulos de una vez');
select results_eq(
  $$ select kind, size, position::int from public.dashboard_widgets
     where dashboard_id = '42100000-0000-0000-0000-000000000001' order by position $$,
  $$ values ('total_balance', '2x1', 0), ('payments', '2x2', 1), ('loans', '1x1', 2) $$,
  'los módulos quedan en el orden de la lista, con su tamaño');
select is(
  (select settings ->> 'view' from public.dashboard_widgets where id = '42110000-0000-0000-0000-000000000002'),
  'month', 'y con sus ajustes');

select lives_ok(
  $$ select public.create_dashboard('42100000-0000-0000-0000-000000000001', (select id from hogar), 'Diario',
       0::smallint, '[]'::jsonb) $$,
  'repetir el alta (un reintento) no falla');
select is((select count(*)::int from public.dashboards), 1, 'ni crea otro panel');
select is((select count(*)::int from public.dashboard_widgets), 3, 'ni toca los módulos que ya tenía');
select throws_ok(
  $$ select public.create_dashboard('42100000-0000-0000-0000-000000000001', (select id from hogar), 'Otro nombre',
       0::smallint) $$,
  'STM01', null, 'repetir el identificador con otros datos falla con STM01');
select throws_ok(
  $$ select public.create_dashboard('42100000-0000-0000-0000-000000000009', (select id from hogar_carla), 'Intruso',
       0::smallint) $$,
  '42501', null, 'no se puede crear un panel en un hogar ajeno');
select throws_ok(
  $$ select public.create_dashboard('42100000-0000-0000-0000-000000000008', (select id from hogar),
       repeat('x', 25), 0::smallint) $$,
  '23514', null, 'el nombre tiene como mucho 24 letras');

select lives_ok(
  $$ select public.create_dashboard('42100000-0000-0000-0000-000000000002', (select id from hogar), 'Ahorro',
       1::smallint, '[{"id":"42110000-0000-0000-0000-000000000004","kind":"savings","size":"2x2"}]'::jsonb) $$,
  'Ana crea un segundo panel');

-- Otro miembro y otro hogar no ven nada -------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000421b');
select is((select count(*)::int from public.dashboards), 0, 'Bruno, del mismo hogar, no ve los paneles de Ana');
select is((select count(*)::int from public.dashboard_widgets), 0, 'ni sus módulos');
select throws_ok(
  $$ select public.create_dashboard('42100000-0000-0000-0000-000000000001', (select id from hogar), 'Diario',
       0::smallint) $$,
  '23505', null, 'Bruno no puede usar el identificador de un panel de Ana');
select throws_ok(
  $$ select public.update_dashboard('42100000-0000-0000-0000-000000000001', now(), 'Mío', 0::smallint) $$,
  'STM05', null, 'ni cambiarle el nombre');
select throws_ok(
  $$ select public.save_dashboard_widgets('42100000-0000-0000-0000-000000000001', now(), '[]'::jsonb) $$,
  'STM05', null, 'ni vaciarle el panel');
select throws_ok(
  $$ insert into public.dashboard_widgets (household_id, dashboard_id, kind, size, position)
     values ((select id from hogar), '42100000-0000-0000-0000-000000000001', 'loans', '1x1', 9) $$,
  '42501', null, 'ni meter un módulo en un panel de Ana');
delete from public.dashboards;
delete from public.dashboard_widgets;
select lives_ok(
  $$ select public.create_dashboard('42100000-0000-0000-0000-000000000003', (select id from hogar), 'De Bruno',
       0::smallint, '[{"id":"42110000-0000-0000-0000-000000000005","kind":"budget","size":"1x1"}]'::jsonb) $$,
  'Bruno crea su propio panel');
select throws_ok(
  $$ select public.save_dashboard_widgets('42100000-0000-0000-0000-000000000003',
       (select updated_at from public.dashboards where id = '42100000-0000-0000-0000-000000000003'),
       '[{"id":"42110000-0000-0000-0000-000000000001","kind":"loans","size":"1x1"}]'::jsonb) $$,
  '23505', null, 'y no puede llevarse a su panel un módulo de Ana');

select pg_temp.login('00000000-0000-0000-0000-00000000421c');
select is((select count(*)::int from public.dashboards), 0, 'Carla, de otro hogar, no ve ningún panel');
select is((select count(*)::int from public.dashboard_widgets), 0, 'ni ningún módulo');

select pg_temp.logout();
select is((select count(*)::int from public.dashboards where created_by = '00000000-0000-0000-0000-00000000421a'), 2,
  'los borrados de Bruno no han tocado los paneles de Ana');
select is((select count(*)::int from public.dashboard_widgets where created_by = '00000000-0000-0000-0000-00000000421a'), 4,
  'ni sus módulos');

-- Cambiar la disposición -------------------------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000421a');
create temp table version (seen timestamptz) on commit drop;
grant select, insert, update, delete on version to authenticated;
insert into version select updated_at from public.dashboards where id = '42100000-0000-0000-0000-000000000001';

select lives_ok(
  $$ select public.save_dashboard_widgets('42100000-0000-0000-0000-000000000001', (select seen from version),
       '[{"id":"42110000-0000-0000-0000-000000000003","kind":"loans","size":"2x1"},
         {"id":"42110000-0000-0000-0000-000000000001","kind":"total_balance","size":"2x1"},
         {"id":"42110000-0000-0000-0000-000000000006","kind":"subscriptions","size":"2x1"}]'::jsonb) $$,
  'Ana reordena, cambia un tamaño, quita un módulo y añade otro de una vez');
select results_eq(
  $$ select id::text, size, position::int from public.dashboard_widgets
     where dashboard_id = '42100000-0000-0000-0000-000000000001' order by position $$,
  $$ values ('42110000-0000-0000-0000-000000000003', '2x1', 0), ('42110000-0000-0000-0000-000000000001', '2x1', 1),
            ('42110000-0000-0000-0000-000000000006', '2x1', 2) $$,
  'el panel queda exactamente como la lista');

-- Otro dispositivo guardó antes: la versión que tenía este ya no vale.
-- (Dentro de una transacción now() no avanza: se simula dando a este dispositivo una versión anterior.)
update version set seen = seen - interval '1 second';
select throws_ok(
  $$ select public.save_dashboard_widgets('42100000-0000-0000-0000-000000000001', (select seen from version),
       '[]'::jsonb) $$,
  'STM05', null, 'guardar sobre una versión antigua falla con STM05');
select is((select count(*)::int from public.dashboard_widgets where dashboard_id = '42100000-0000-0000-0000-000000000001'),
  3, 'y no cambia nada');
select throws_ok(
  $$ select public.update_dashboard('42100000-0000-0000-0000-000000000001', (select seen from version), 'Día a día',
       0::smallint) $$,
  'STM05', null, 'renombrar sobre una versión antigua, tampoco');

delete from version;
insert into version select updated_at from public.dashboards where id = '42100000-0000-0000-0000-000000000001';
select is(
  (select name from public.update_dashboard('42100000-0000-0000-0000-000000000001', (select seen from version),
     'Día a día', null)),
  'Día a día', 'con la versión actual sí se renombra');
select is((select position::int from public.dashboards where id = '42100000-0000-0000-0000-000000000001'), 0,
  'sin posición, se queda en su sitio');

delete from version;
insert into version select updated_at from public.dashboards where id = '42100000-0000-0000-0000-000000000001';
select throws_ok(
  $$ select public.save_dashboard_widgets('42100000-0000-0000-0000-000000000001', (select seen from version),
       '[{"id":"42110000-0000-0000-0000-000000000007","kind":"loans","size":"3x3"}]'::jsonb) $$,
  '23514', null, 'solo hay tamaños 1x1, 2x1 y 2x2');
select throws_ok(
  $$ select public.save_dashboard_widgets('42100000-0000-0000-0000-000000000001', (select seen from version),
       (select jsonb_agg(jsonb_build_object('id', gen_random_uuid(), 'kind', 'loans', 'size', '1x1'))
        from generate_series(1, 51))) $$,
  '23514', null, 'un panel tiene como mucho 50 módulos');
select throws_ok(
  $$ select public.save_dashboard_widgets('42100000-0000-0000-0000-000000000001', (select seen from version),
       '{"id":"x"}'::jsonb) $$,
  '22023', null, 'los módulos van en una lista');

select lives_ok(
  $$ select public.save_dashboard_widgets('42100000-0000-0000-0000-000000000001', (select seen from version),
       '[{"id":"42110000-0000-0000-0000-000000000003","kind":"loans","size":"2x1","settings":null},
         {"id":"42110000-0000-0000-0000-000000000001","kind":"total_balance","size":"2x1"},
         {"id":"42110000-0000-0000-0000-000000000006","kind":"subscriptions","size":"2x1"}]'::jsonb) $$,
  '"settings": null cuenta como sin ajustes');
select is((select settings from public.dashboard_widgets where id = '42110000-0000-0000-0000-000000000003'), '{}'::jsonb,
  'y se guarda como un objeto vacío');

-- «Pasar a otro panel»: el módulo de Préstamos pasa de «Día a día» a «Ahorro».
select lives_ok(
  $$ select public.save_dashboard_widgets('42100000-0000-0000-0000-000000000002',
       (select updated_at from public.dashboards where id = '42100000-0000-0000-0000-000000000002'),
       '[{"id":"42110000-0000-0000-0000-000000000004","kind":"savings","size":"2x2"},
         {"id":"42110000-0000-0000-0000-000000000003","kind":"loans","size":"2x1"}]'::jsonb) $$,
  'Ana pasa un módulo a otro panel');
select is(
  (select dashboard_id::text from public.dashboard_widgets where id = '42110000-0000-0000-0000-000000000003'),
  '42100000-0000-0000-0000-000000000002', 'el módulo está en el panel nuevo');
select is(
  (select count(*)::int from public.dashboard_widgets where id = '42110000-0000-0000-0000-000000000003'), 1,
  'y solo una vez');

-- Empezar de cero no borra los paneles; salir del hogar, sí --------------------------------------------------------
select public.reset_household((select id from hogar));
select is((select count(*)::int from public.dashboards), 2, 'empezar de cero deja los paneles de Ana');

select pg_temp.login('00000000-0000-0000-0000-00000000421b');
delete from public.household_members where user_id = '00000000-0000-0000-0000-00000000421b';
select pg_temp.logout();
select is((select count(*)::int from public.dashboards where created_by = '00000000-0000-0000-0000-00000000421b'), 0,
  'al salir Bruno del hogar se borran sus paneles');
select is((select count(*)::int from public.dashboard_widgets where created_by = '00000000-0000-0000-0000-00000000421b'), 0,
  'y sus módulos');
select is((select count(*)::int from public.dashboards where created_by = '00000000-0000-0000-0000-00000000421a'), 2,
  'los de Ana siguen');

-- Borrar el usuario borra sus paneles en cascada.
delete from auth.users where id = '00000000-0000-0000-0000-00000000421a';
select is((select count(*)::int from public.dashboard_widgets where created_by = '00000000-0000-0000-0000-00000000421a'), 0,
  'al borrar a Ana no queda ningún módulo suyo');

-- El borrado genérico al salir del hogar recoge toda tabla de public con household_id y created_by. Cada una tiene
-- que ser de verdad «de quien la creó»: con RLS y con un borrado que solo deja tocar lo propio (is_mine). Una tabla
-- nueva que no lo cumpla hace fallar esta prueba, y hay que decidir antes si su salida debe borrarla.
select pg_temp.logout();
select is(
  (select coalesce(string_agg(c.relname, ' ' order by c.relname), '') from pg_class c
   where c.relnamespace = 'public'::regnamespace and c.relkind = 'r' and not c.relrowsecurity
     and exists (select 1 from pg_attribute a where a.attrelid = c.oid and a.attname = 'household_id' and not a.attisdropped)),
  '', 'toda tabla de public con household_id tiene RLS');
select is(
  (select coalesce(string_agg(c.relname, ' ' order by c.relname), '') from pg_class c
   where c.relnamespace = 'public'::regnamespace and c.relkind = 'r'
     and exists (select 1 from pg_attribute a where a.attrelid = c.oid and a.attname = 'household_id' and not a.attisdropped)
     and exists (select 1 from pg_attribute a where a.attrelid = c.oid and a.attname = 'created_by' and not a.attisdropped)
     and not exists (select 1 from pg_policies p
                     where p.schemaname = 'public' and p.tablename = c.relname and p.cmd = 'DELETE'
                       and p.qual like '%is_mine(%')),
  '', 'toda tabla con household_id y created_by solo deja borrar lo propio (is_mine)');

select * from finish();
rollback;
