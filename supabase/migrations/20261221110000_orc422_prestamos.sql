-- ORC-422: dinero prestado, «Me deben» y «Debo».
--
-- Cada préstamo es un apunte privado de quien lo crea: la otra persona es solo un nombre escrito a mano («Solo la ves
-- tú. No se le avisa.»), no un usuario de la app. Nadie más del hogar lo ve, tampoco el propietario.
--
--   * direction: 'owed_to_me' (me deben: presté yo) o 'i_owe' (debo: me prestaron).
--   * lent_on: fecha del préstamo; due_on: fecha acordada para devolverlo (opcional).
--   * remind: avisar el día antes de due_on, a las 9:00, en el dispositivo. Se guarda para que valga en todos.
--   * settled_on: día en que se devolvió («Ya lo devolví», «Devuelto el 1 dic»). Nulo = pendiente.
--   * El importe va en unidades menores de la moneda del hogar, como metas y pagos fijos (docs/decisiones/varias-monedas.md).
--
-- Escrituras como el resto de formularios (docs/decisiones/escrituras-idempotentes.md): create_loan con el
-- identificador de la app y update_loan con la versión leída. Se borra con un delete directo.
-- Al salir del hogar se borra con el resto de datos (purge_member_data recorre las tablas con household_id y
-- created_by desde 20261221090000_orc421_paneles.sql) y «Empezar de cero» también lo borra (abajo).

create table public.loans (
  id uuid primary key default gen_random_uuid(),
  household_id uuid not null references public.households (id) on delete cascade,
  created_by uuid not null default auth.uid() references auth.users (id) on delete cascade,
  direction text not null check (direction in ('owed_to_me', 'i_owe')),
  person text not null check (length(trim(person)) between 1 and 60),
  amount_minor bigint not null check (amount_minor > 0),
  lent_on date not null,
  due_on date,
  remind boolean not null default false,
  settled_on date,
  note text check (note is null or length(note) <= 200),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  check (due_on is null or due_on >= lent_on),
  check (settled_on is null or settled_on >= lent_on),
  -- Sin fecha acordada no hay día antes del que avisar.
  check (not remind or due_on is not null)
);

create index loans_household_id_idx on public.loans (household_id);
create index loans_created_by_idx on public.loans (created_by);

create trigger loans_touch before update on public.loans
  for each row execute function private.touch_updated_at();

alter table public.loans enable row level security;
revoke all on public.loans from anon, authenticated;
grant select,
  insert (id, household_id, direction, person, amount_minor, lent_on, due_on, remind, settled_on, note),
  update (direction, person, amount_minor, lent_on, due_on, remind, settled_on, note),
  delete
  on public.loans to authenticated;

create policy loans_select on public.loans for select to authenticated
  using ((select private.is_mine(household_id, created_by)));
create policy loans_insert on public.loans for insert to authenticated
  with check ((select private.is_member(household_id)) and created_by = (select auth.uid()));
create policy loans_update on public.loans for update to authenticated
  using ((select private.is_mine(household_id, created_by)))
  with check ((select private.is_mine(household_id, created_by)));
create policy loans_delete on public.loans for delete to authenticated
  using ((select private.is_mine(household_id, created_by)));

-- Alta y cambio ---------------------------------------------------------------------------------------------------

create function public.create_loan(
  loan uuid,
  household uuid,
  loan_direction text,
  person_name text,
  amount bigint,
  lent date,
  due date,
  remind_me boolean,
  remark text
) returns setof public.loans
language plpgsql
security invoker
set search_path = ''
as $$
declare
  saved public.loans;
begin
  if loan is null then
    raise exception 'Falta el identificador del préstamo' using errcode = '23514';
  end if;

  insert into public.loans (id, household_id, direction, person, amount_minor, lent_on, due_on, remind, note)
  values (loan, household, loan_direction, person_name, amount, lent, due, coalesce(remind_me, false), remark)
  on conflict (id) do nothing;

  select l.* into saved from public.loans l where l.id = loan;
  if not found then
    raise exception 'Ese identificador de préstamo ya está usado' using errcode = '23505';
  end if;

  if (saved.household_id = household and saved.direction = loan_direction and saved.person = person_name
      and saved.amount_minor = amount and saved.lent_on = lent) is not true then
    raise exception 'Ese préstamo ya está guardado con otros datos' using errcode = 'STM01';
  end if;

  return next saved;
end;
$$;

revoke all on function public.create_loan(uuid, uuid, text, text, bigint, date, date, boolean, text) from public, anon;
grant execute on function public.create_loan(uuid, uuid, text, text, bigint, date, date, boolean, text) to authenticated;

-- También para «Ya lo devolví» (settled = hoy), deshacerlo (settled = null) y «Cambiar fecha».
create function public.update_loan(
  loan uuid,
  seen timestamptz,
  loan_direction text,
  person_name text,
  amount bigint,
  lent date,
  due date,
  remind_me boolean,
  settled date,
  remark text
) returns setof public.loans
language plpgsql
security invoker
set search_path = ''
as $$
begin
  return query
    update public.loans l
    set direction = loan_direction, person = person_name, amount_minor = amount, lent_on = lent, due_on = due,
        remind = coalesce(remind_me, false), settled_on = settled, note = remark
    where l.id = loan and l.updated_at = seen
    returning l.*;

  if not found then
    raise exception 'El préstamo ha cambiado desde que se leyó' using errcode = 'STM05';
  end if;
end;
$$;

revoke all on function public.update_loan(uuid, timestamptz, text, text, bigint, date, date, boolean, date, text) from public, anon;
grant execute on function public.update_loan(uuid, timestamptz, text, text, bigint, date, date, boolean, date, text) to authenticated;

-- «Empezar de cero» -----------------------------------------------------------------------------------------------

-- Como en 20261117000000_presupuesto_por_periodos.sql, y al final cualquier otra tabla de public con household_id y
-- created_by (los préstamos y las que lleguen después), menos los paneles, que son cómo se ve la app y no datos.
-- El RLS limita cada borrado a lo de quien lo pide.
create or replace function public.reset_household(target_household uuid)
returns void
language plpgsql
security invoker
set search_path = ''
as $$
declare
  handled constant text[] := array[
    'holdings', 'goals', 'recurring_series', 'extra_budgets', 'budgets', 'transactions', 'accounts', 'categories',
    -- Hijas de las de arriba: caen en cascada con su padre.
    'goal_contributions', 'holding_prices', 'investment_plans', 'recurring_charges', 'card_installments',
    'credit_cards', 'investment_trades', 'budget_lines',
    -- No son datos de la persona.
    'household_invites',
    -- Se quedan (docs/decisiones/paneles.md).
    'dashboards', 'dashboard_widgets'
  ];
  t text;
begin
  if target_household is null or not (select private.is_member(target_household)) then
    raise exception 'no eres miembro de ese hogar' using errcode = '42501';
  end if;

  delete from public.holdings where household_id = target_household;         -- y sus precios, operaciones y planes
  delete from public.goals where household_id = target_household;            -- y sus aportaciones
  delete from public.recurring_series where household_id = target_household;
  delete from public.extra_budgets where household_id = target_household;
  delete from public.budgets where household_id = target_household;          -- y sus líneas
  delete from public.transactions where household_id = target_household;
  delete from public.accounts where household_id = target_household;         -- y sus tarjetas y plazos
  delete from public.categories where household_id = target_household;

  for t in
    select c.relname::text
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
    -- Además del RLS, solo lo propio: así una tabla con un borrado más amplio nunca se lleva datos de otros.
    execute format('delete from public.%I where household_id = $1 and created_by = $2', t)
      using target_household, (select auth.uid());
  end loop;

  insert into public.categories (household_id, name, kind, budget_group, icon)
  select target_household, d.name, d.kind, d.budget_group, d.icon from private.default_categories() d;
end;
$$;

-- Exportación en los 30 días tras ser quitado del hogar (ORC-56) ----------------------------------------------------

-- Igual que en 20261127090000_orc56_datos_al_salir.sql, y además sus préstamos: también se borran al acabar el plazo.
create or replace function public.removed_household_export(target_household uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  uid uuid := auth.uid();
begin
  if uid is null then
    raise exception 'not authenticated' using errcode = '28000';
  end if;
  if not exists (
    select 1 from private.removed_members r
    where r.household_id = target_household and r.user_id = uid
      and private.removed_until(r.removed_at) > now()
  ) then
    raise exception 'no hay datos que exportar de ese hogar' using errcode = '42501';
  end if;

  return jsonb_build_object(
    'accounts', (
      select coalesce(jsonb_agg(to_jsonb(a) - 'created_by' order by a.name, a.id), '[]'::jsonb)
      from public.accounts a where a.household_id = target_household and a.created_by = uid),
    'categories', (
      select coalesce(jsonb_agg(to_jsonb(c) - 'created_by' order by c.name, c.id), '[]'::jsonb)
      from public.categories c where c.household_id = target_household and c.created_by = uid),
    'movements', (
      select coalesce(jsonb_agg(to_jsonb(t) - 'created_by' order by t.booked_on, t.id), '[]'::jsonb)
      from public.transactions t where t.household_id = target_household and t.created_by = uid),
    'loans', (
      select coalesce(jsonb_agg(to_jsonb(l) - 'created_by' order by l.lent_on, l.id), '[]'::jsonb)
      from public.loans l where l.household_id = target_household and l.created_by = uid)
  );
end;
$$;
