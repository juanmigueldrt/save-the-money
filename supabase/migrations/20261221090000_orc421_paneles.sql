-- ORC-421: paneles (dashboards) y sus módulos, de cada persona, sincronizados entre el móvil y el Mac.
--
-- Cada persona puede tener varios paneles («Diario», «Casa», «Ahorro»…) y cada panel, sus módulos en un orden y con un
-- tamaño (1x1, 2x1 o 2x2). Se guarda el orden, no coordenadas: cada pantalla coloca los módulos en su rejilla (dos
-- columnas en el móvil, más en el Mac) siguiendo ese orden. Decisión completa: docs/decisiones/paneles.md.
--
-- Privacidad: como todo desde 20261115000000_privacidad_por_usuario.sql, un panel solo lo ve y lo toca quien lo creó.
-- Los módulos siguen a su panel.
--
-- Escrituras (docs/decisiones/escrituras-idempotentes.md):
--   * create_dashboard: la app elige el identificador; repetir la petición devuelve lo guardado (STM01 si cambian los
--     datos, 23505 si el identificador es de otra persona). Crea el panel con sus módulos de una vez (plantillas).
--   * update_dashboard: nombre y posición, con la versión leída (STM05 si ha cambiado).
--   * save_dashboard_widgets: sustituye todos los módulos del panel en una sola transacción (añadir, quitar,
--     reordenar, cambiar tamaño), con la versión leída del panel (STM05 si ha cambiado en otro dispositivo).
--
-- No cambia ninguna fila existente. Además, el borrado de los datos de quien sale del hogar (ORC-56) pasa a incluir
-- cualquier tabla de public con household_id y created_by, para que las tablas nuevas no se queden atrás.

-- 1. Tablas ------------------------------------------------------------------------------------------------------

create table public.dashboards (
  id uuid primary key default gen_random_uuid(),
  household_id uuid not null references public.households (id) on delete cascade,
  created_by uuid not null default auth.uid() references auth.users (id) on delete cascade,
  name text not null check (length(trim(name)) between 1 and 24),
  -- Orden en «Mis paneles». Puede repetirse un momento entre dos dispositivos; se ordena por (position, created_at).
  position smallint not null default 0 check (position between 0 and 999),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create index dashboards_household_id_idx on public.dashboards (household_id);
create index dashboards_created_by_idx on public.dashboards (created_by);

create trigger dashboards_touch before update on public.dashboards
  for each row execute function private.touch_updated_at();

create table public.dashboard_widgets (
  id uuid primary key default gen_random_uuid(),
  household_id uuid not null references public.households (id) on delete cascade,
  created_by uuid not null default auth.uid() references auth.users (id) on delete cascade,
  dashboard_id uuid not null references public.dashboards (id) on delete cascade,
  -- Qué módulo es: total_balance, payments, loans, subscriptions, savings, compare, assistant, budget, cards,
  -- net_worth… La lista vive en las apps (docs/decisiones/paneles.md). Una app que no conoce un tipo lo salta:
  -- así una versión antigua no falla con un módulo nuevo creado desde otro dispositivo.
  kind text not null check (kind ~ '^[a-z][a-z0-9_]{0,39}$'),
  size text not null check (size in ('1x1', '2x1', '2x2')),
  position smallint not null check (position between 0 and 49),
  -- Ajustes propios del módulo (por ejemplo, qué meta enseña o qué periodo compara). Pequeño y siempre un objeto.
  settings jsonb not null default '{}'::jsonb
    check (jsonb_typeof(settings) = 'object' and pg_column_size(settings) <= 2048),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (dashboard_id, position)
);

create index dashboard_widgets_household_id_idx on public.dashboard_widgets (household_id);
create index dashboard_widgets_created_by_idx on public.dashboard_widgets (created_by);

create trigger dashboard_widgets_touch before update on public.dashboard_widgets
  for each row execute function private.touch_updated_at();

-- 2. Permisos y RLS ----------------------------------------------------------------------------------------------

alter table public.dashboards enable row level security;
alter table public.dashboard_widgets enable row level security;
revoke all on public.dashboards, public.dashboard_widgets from anon, authenticated;

grant select, insert (id, household_id, name, position), update (name, position), delete
  on public.dashboards to authenticated;
grant select, insert (id, household_id, dashboard_id, kind, size, position, settings),
  update (kind, size, position, settings), delete
  on public.dashboard_widgets to authenticated;

create policy dashboards_select on public.dashboards for select to authenticated
  using ((select private.is_mine(household_id, created_by)));
create policy dashboards_insert on public.dashboards for insert to authenticated
  with check ((select private.is_member(household_id)) and created_by = (select auth.uid()));
create policy dashboards_update on public.dashboards for update to authenticated
  using ((select private.is_mine(household_id, created_by)))
  with check ((select private.is_mine(household_id, created_by)));
create policy dashboards_delete on public.dashboards for delete to authenticated
  using ((select private.is_mine(household_id, created_by)));

-- Un módulo solo puede ir en un panel propio y del mismo hogar.
create policy dashboard_widgets_select on public.dashboard_widgets for select to authenticated
  using ((select private.is_mine(household_id, created_by)));
create policy dashboard_widgets_insert on public.dashboard_widgets for insert to authenticated
  with check ((select private.is_member(household_id)) and created_by = (select auth.uid())
    and exists (select 1 from public.dashboards d
                where d.id = dashboard_id and d.household_id = dashboard_widgets.household_id));
create policy dashboard_widgets_update on public.dashboard_widgets for update to authenticated
  using ((select private.is_mine(household_id, created_by)))
  with check ((select private.is_mine(household_id, created_by)));
create policy dashboard_widgets_delete on public.dashboard_widgets for delete to authenticated
  using ((select private.is_mine(household_id, created_by)));

-- 3. Funciones de escritura ----------------------------------------------------------------------------------------

-- Pone los módulos de un panel tal como vienen en la lista: [{id, kind, size, settings}, …], en orden.
-- Interna: la llaman create_dashboard y save_dashboard_widgets, que ya han comprobado el panel.
create function private.replace_dashboard_widgets(target uuid, household uuid, widgets jsonb)
returns void
language plpgsql
security invoker
set search_path = ''
as $$
begin
  if widgets is null or jsonb_typeof(widgets) <> 'array' then
    raise exception 'Los módulos van en una lista' using errcode = '22023';
  end if;
  if jsonb_array_length(widgets) > 50 then
    raise exception 'Un panel tiene como mucho 50 módulos' using errcode = '23514';
  end if;

  -- Un módulo que estaba en otro panel propio se mueve aquí («Pasar a otro panel»): ese panel cambia de versión.
  update public.dashboards d set position = d.position
  where d.id <> target
    and d.id in (select w.dashboard_id from public.dashboard_widgets w
                 where w.id in (select (e ->> 'id')::uuid from jsonb_array_elements(widgets) e));

  -- Se borran y se vuelven a poner: así el orden nunca choca con la restricción única a medio cambiar.
  -- El RLS limita el borrado a lo propio; un identificador de otra persona choca después con la clave primaria.
  delete from public.dashboard_widgets w
  where w.dashboard_id = target
     or w.id in (select (e ->> 'id')::uuid from jsonb_array_elements(widgets) e);

  insert into public.dashboard_widgets (id, household_id, dashboard_id, kind, size, position, settings)
  select (e ->> 'id')::uuid, household, target, e ->> 'kind', e ->> 'size', (n - 1)::smallint,
         coalesce(nullif(e -> 'settings', 'null'::jsonb), '{}'::jsonb)
  from jsonb_array_elements(widgets) with ordinality as l (e, n);
end;
$$;

-- La llaman las funciones de abajo con los permisos de quien llama, así que necesita el permiso de ejecutar. No da nada
-- más: corre con el RLS de esa persona, y el esquema private no se publica en la API.
revoke all on function private.replace_dashboard_widgets(uuid, uuid, jsonb) from public, anon;
grant execute on function private.replace_dashboard_widgets(uuid, uuid, jsonb) to authenticated;

create function public.create_dashboard(
  dashboard uuid,
  household uuid,
  label text,
  place smallint,
  widgets jsonb default '[]'::jsonb
) returns setof public.dashboards
language plpgsql
security invoker
set search_path = ''
as $$
declare
  saved public.dashboards;
begin
  if dashboard is null then
    raise exception 'Falta el identificador del panel' using errcode = '23514';
  end if;

  insert into public.dashboards (id, household_id, name, position)
  values (dashboard, household, label, coalesce(place, 0))
  on conflict (id) do nothing
  returning * into saved;

  if found then
    -- Recién creado: sus módulos van en la misma transacción.
    perform private.replace_dashboard_widgets(dashboard, household, coalesce(widgets, '[]'::jsonb));
    select d.* into saved from public.dashboards d where d.id = dashboard;
    return next saved;
    return;
  end if;

  -- Ya existía: si no se ve, el identificador es de otra persona.
  select d.* into saved from public.dashboards d where d.id = dashboard;
  if not found then
    raise exception 'Ese identificador de panel ya está usado' using errcode = '23505';
  end if;

  -- Repetir la petición devuelve lo guardado, sin tocar los módulos (puede que ya se hayan cambiado después).
  if (saved.household_id = household and saved.name = label) is not true then
    raise exception 'Ese panel ya está guardado con otros datos' using errcode = 'STM01';
  end if;

  return next saved;
end;
$$;

revoke all on function public.create_dashboard(uuid, uuid, text, smallint, jsonb) from public, anon;
grant execute on function public.create_dashboard(uuid, uuid, text, smallint, jsonb) to authenticated;

create function public.update_dashboard(
  dashboard uuid,
  seen timestamptz,
  label text,
  place smallint
) returns setof public.dashboards
language plpgsql
security invoker
set search_path = ''
as $$
begin
  return query
    update public.dashboards d
    set name = label, position = coalesce(place, d.position)
    where d.id = dashboard and d.updated_at = seen
    returning d.*;

  if not found then
    raise exception 'El panel ha cambiado desde que se leyó' using errcode = 'STM05';
  end if;
end;
$$;

revoke all on function public.update_dashboard(uuid, timestamptz, text, smallint) from public, anon;
grant execute on function public.update_dashboard(uuid, timestamptz, text, smallint) to authenticated;

-- Guarda la disposición entera de un panel. `seen` es el updated_at del panel tal como llegó del servidor.
create function public.save_dashboard_widgets(
  dashboard uuid,
  seen timestamptz,
  widgets jsonb
) returns setof public.dashboards
language plpgsql
security invoker
set search_path = ''
as $$
declare
  saved public.dashboards;
begin
  -- Comprobar la versión y cambiarla es la misma sentencia: entre dos dispositivos a la vez solo entra el primero.
  update public.dashboards d set position = d.position
  where d.id = dashboard and d.updated_at = seen
  returning d.* into saved;

  if not found then
    raise exception 'El panel ha cambiado desde que se leyó' using errcode = 'STM05';
  end if;

  perform private.replace_dashboard_widgets(dashboard, saved.household_id, widgets);
  return next saved;
end;
$$;

revoke all on function public.save_dashboard_widgets(uuid, timestamptz, jsonb) from public, anon;
grant execute on function public.save_dashboard_widgets(uuid, timestamptz, jsonb) to authenticated;

-- 4. Al salir del hogar también se borran los paneles ---------------------------------------------------------------

-- Igual que en 20261127090000_orc56_datos_al_salir.sql, y al final cualquier otra tabla de public con household_id
-- y created_by (los paneles y las tablas que lleguen después). Así una tabla nueva no puede quedarse con datos de
-- quien ya no es miembro aunque nadie se acuerde de añadirla aquí.
create or replace function private.purge_member_data(target_household uuid, target_user uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  handled constant text[] := array[
    'holdings', 'goals', 'recurring_series', 'extra_budgets', 'budgets', 'transactions', 'accounts', 'categories',
    'goal_contributions', 'holding_prices', 'investment_plans', 'recurring_charges', 'card_installments',
    'credit_cards', 'investment_trades',
    -- Las invitaciones no son datos de la persona: el hogar las sigue gestionando como hasta ahora.
    'household_invites'
  ];
  t text;
begin
  -- Primero lo que arrastra a sus hijos en cascada, en el orden de reset_household.
  delete from public.holdings where household_id = target_household and created_by = target_user;          -- precios, operaciones y planes
  delete from public.goals where household_id = target_household and created_by = target_user;             -- aportaciones
  delete from public.recurring_series where household_id = target_household and created_by = target_user;  -- cargos pendientes
  delete from public.extra_budgets where household_id = target_household and created_by = target_user;
  delete from public.budgets where household_id = target_household and created_by = target_user;           -- líneas
  delete from public.transactions where household_id = target_household and created_by = target_user;      -- plazos
  delete from public.accounts where household_id = target_household and created_by = target_user;          -- tarjetas
  delete from public.categories where household_id = target_household and created_by = target_user;

  -- Después, filas suyas que colgaran de algo de otro miembro (ver ORC-56).
  delete from public.goal_contributions where household_id = target_household and created_by = target_user;
  delete from public.holding_prices where household_id = target_household and created_by = target_user;
  delete from public.investment_plans where household_id = target_household and created_by = target_user;
  delete from public.recurring_charges where household_id = target_household and created_by = target_user;
  delete from public.card_installments where household_id = target_household and created_by = target_user;
  delete from public.credit_cards where household_id = target_household and created_by = target_user;
  begin
    delete from public.investment_trades where household_id = target_household and created_by = target_user;
  exception when sqlstate 'STM03' then
    null;
  end;

  -- Por último, el resto de tablas con dueño (desde ORC-421).
  for t in
    select c.relname
    from pg_catalog.pg_class c
    join pg_catalog.pg_namespace n on n.oid = c.relnamespace
    where n.nspname = 'public' and c.relkind = 'r'
      and exists (select 1 from pg_catalog.pg_attribute a
                  where a.attrelid = c.oid and a.attname = 'household_id' and not a.attisdropped)
      and exists (select 1 from pg_catalog.pg_attribute a
                  where a.attrelid = c.oid and a.attname = 'created_by' and not a.attisdropped)
      and c.relname::text <> all (handled)
    order by c.relname
  loop
    execute format('delete from public.%I where household_id = $1 and created_by = $2', t)
      using target_household, target_user;
  end loop;
end;
$$;

revoke all on function private.purge_member_data(uuid, uuid) from public, anon, authenticated;

-- «Empezar de cero» (reset_household) no borra los paneles: son cómo quiere ver la app, no datos. Un módulo que
-- enseñaba algo borrado sale vacío, como cualquier módulo sin datos.
