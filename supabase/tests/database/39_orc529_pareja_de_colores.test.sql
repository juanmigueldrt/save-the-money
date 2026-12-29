-- ORC-529: la pareja de colores de cada persona, en su perfil. Ana y Bruno comparten hogar; Carla tiene el suyo. Datos
-- inventados.
begin;
create extension if not exists pgtap with schema extensions;

select plan(14);

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-00000000529a', 'ana529@savethemoney.invalid', '{"username":"ana529"}'),
  ('00000000-0000-0000-0000-00000000529b', 'bruno529@savethemoney.invalid', '{"username":"bruno529"}'),
  ('00000000-0000-0000-0000-00000000529c', 'carla529@savethemoney.invalid', '{"username":"carla529"}');

create function pg_temp.login(user_id uuid) returns void language sql as $$
  select set_config('role', 'authenticated', true),
         set_config('request.jwt.claims', json_build_object('sub', user_id, 'role', 'authenticated')::text, true);
$$;
create function pg_temp.logout() returns void language sql as $$
  select set_config('role', 'postgres', true),
         set_config('request.jwt.claims', '', true);
$$;

-- Lo que hay en la fila, sin pasar por el RLS: «pareja tema nombre».
create function pg_temp.perfil(user_id uuid) returns text language sql security definer set search_path = '' as $$
  select format('%s %s %s', color_pair, theme, coalesce(display_name, '-')) from public.profiles where id = user_id
$$;

-- Cuántas filas cambia un update de la pareja hecho con la sesión de quien llama.
create function pg_temp.cambiar(user_id uuid, pareja text) returns integer language plpgsql as $$
declare
  n integer;
begin
  update public.profiles set color_pair = pareja where id = user_id;
  get diagnostics n = row_count;
  return n;
end;
$$;

select pg_temp.login('00000000-0000-0000-0000-00000000529a');
create temp table hogar on commit drop as select * from public.create_household('Casa de prueba 529');
create temp table invitacion on commit drop as select * from public.create_invite((select id from hogar));
grant select on hogar, invitacion to authenticated;
update public.profiles set display_name = 'Ana', theme = 'dark' where id = '00000000-0000-0000-0000-00000000529a';
select pg_temp.login('00000000-0000-0000-0000-00000000529b');
select public.accept_invite((select code from invitacion));
select pg_temp.login('00000000-0000-0000-0000-00000000529c');
select public.create_household('Casa de Carla 529');
select pg_temp.logout();

-- Valor de serie ------------------------------------------------------------------------------------------------
select is(pg_temp.perfil('00000000-0000-0000-0000-00000000529a'), 'original dark Ana', 'una cuenta nueva tiene la pareja de serie');
select is(
  (select format('%s %s', column_default, is_nullable) from information_schema.columns
   where table_schema = 'public' and table_name = 'profiles' and column_name = 'color_pair'),
  '''original''::text NO', 'la columna es obligatoria y vale original de serie, también para las cuentas de antes');

-- Valor no válido -----------------------------------------------------------------------------------------------
select throws_ok($$ update public.profiles set color_pair = 'naranja' where id = '00000000-0000-0000-0000-00000000529a' $$,
  '23514', null, 'otra pareja se rechaza');
select throws_ok($$ update public.profiles set color_pair = null where id = '00000000-0000-0000-0000-00000000529a' $$,
  '23502', null, 'y sin pareja tampoco');

-- Leer y cambiar la propia --------------------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000529a');
select is((select color_pair from public.profiles where id = '00000000-0000-0000-0000-00000000529a'), 'original', 'Ana lee la suya');
select is(pg_temp.cambiar('00000000-0000-0000-0000-00000000529a', 'chicle'), 1, 'y la cambia, mandando solo esa columna');
select is((select color_pair from public.profiles where id = '00000000-0000-0000-0000-00000000529a'), 'chicle', 'la lee cambiada');
select pg_temp.logout();
select is(pg_temp.perfil('00000000-0000-0000-0000-00000000529a'), 'chicle dark Ana', 'y el resto de su perfil sigue igual');

-- Las ajenas ----------------------------------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000529b');
select is((select color_pair from public.profiles where id = '00000000-0000-0000-0000-00000000529a'), 'chicle',
  'Bruno, de su hogar, la puede leer, como el tema');
select is(pg_temp.cambiar('00000000-0000-0000-0000-00000000529a', 'original'), 0, 'pero no cambiarla');
select pg_temp.login('00000000-0000-0000-0000-00000000529c');
select is((select count(*)::int from public.profiles where id = '00000000-0000-0000-0000-00000000529a'), 0,
  'Carla, de otro hogar, no la ve');
select is(pg_temp.cambiar('00000000-0000-0000-0000-00000000529a', 'original'), 0, 'ni la cambia');
select pg_temp.logout();
select is(pg_temp.perfil('00000000-0000-0000-0000-00000000529a'), 'chicle dark Ana', 'la de Ana sigue como la dejó');

-- Permisos ------------------------------------------------------------------------------------------------------
select is(
  (select string_agg(column_name || ' ' || privilege_type, ', ' order by column_name, privilege_type)
   from information_schema.column_privileges
   where table_schema = 'public' and table_name = 'profiles' and grantee in ('authenticated', 'anon')
     and privilege_type in ('INSERT', 'UPDATE')),
  'avatar_url UPDATE, color_pair UPDATE, default_household_id UPDATE, display_name UPDATE, theme UPDATE',
  'las apps solo cambian esas cinco columnas, y nadie las da de alta');

select * from finish();
rollback;
