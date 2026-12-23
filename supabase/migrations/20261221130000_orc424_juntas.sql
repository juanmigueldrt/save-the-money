-- ORC-424: juntas (ahorro en grupo), de las dos formas que decidió el dueño: bote común con un objetivo y por turnos
-- (cada periodo cobra una persona).
--
-- Decisión del dueño (2026-12-21): las juntas NO se comparten. Cada junta es un apunte privado de quien la crea: sus
-- aportes, una nota libre y los nombres de las demás personas escritos por ella. Sin invitaciones, sin usuarios de
-- otras personas y sin datos ajenos. Nadie más del hogar la ve, tampoco el propietario. La app no mueve dinero: solo
-- lo apunta. Decisión completa: docs/decisiones/juntas.md.
--
-- Escrituras como el resto de formularios (docs/decisiones/escrituras-idempotentes.md): create_savings_circle y
-- create_savings_circle_contribution con el identificador de la app, update_savings_circle con la versión leída.
-- Se borran con un delete directo. Al salir del hogar y al empezar de cero se borran con el resto de datos (las dos
-- funciones recorren las tablas con household_id y created_by desde ORC-421 y ORC-422).

-- Nombres escritos a mano: de 1 a 40 letras cada uno.
create function private.valid_names(names text[])
returns boolean
language sql
immutable
set search_path = ''
as $$
  select coalesce(bool_and(n is not null and length(trim(n)) between 1 and 40), true) from unnest(names) as n;
$$;

-- Va en una restricción, que se comprueba con los permisos de quien escribe la fila (también service_role o una
-- restauración). Es pura y no lee nada, así que la puede ejecutar cualquiera.
grant execute on function private.valid_names(text[]) to public;

create table public.savings_circles (
  id uuid primary key default gen_random_uuid(),
  household_id uuid not null references public.households (id) on delete cascade,
  created_by uuid not null default auth.uid() references auth.users (id) on delete cascade,
  name text not null check (length(trim(name)) between 1 and 60),
  -- pot: bote común con un objetivo · rotating: por turnos, cada periodo cobra una persona.
  kind text not null check (kind in ('pot', 'rotating')),
  -- Cada cuánto se aporta: semana, 15 días o mes.
  cadence text not null default 'month' check (cadence in ('week', 'fortnight', 'month')),
  -- Primer periodo (por turnos) o primer aporte previsto (bote común).
  starts_on date not null,
  -- Bote común: lo que pone esta persona en total («Tu parte») y cuántas personas son. Es lo suyo, no el bote entero.
  my_target_minor bigint check (my_target_minor > 0),
  people smallint check (people between 2 and 50),
  -- Por turnos: lo que pone cada persona cada periodo y el orden de cobro. `turns` son los nombres en orden, también
  -- el hueco propio; `my_turn` (desde 1) dice cuál es el de esta persona.
  contribution_minor bigint check (contribution_minor > 0),
  turns text[] check (turns is null or (cardinality(turns) between 2 and 50 and private.valid_names(turns))),
  my_turn smallint,
  -- Por turnos: día en que dijo «Ya lo he recibido» en su turno. Nulo = aún no.
  payout_received_on date,
  note text check (note is null or length(note) <= 500),
  archived_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  check (kind <> 'pot' or (my_target_minor is not null and contribution_minor is null and turns is null
                           and my_turn is null and payout_received_on is null)),
  check (kind <> 'rotating' or (contribution_minor is not null and turns is not null and my_turn is not null
                                and my_turn between 1 and cardinality(turns) and my_target_minor is null
                                and people is null))
);

create index savings_circles_household_id_idx on public.savings_circles (household_id);
create index savings_circles_created_by_idx on public.savings_circles (created_by);

create trigger savings_circles_touch before update on public.savings_circles
  for each row execute function private.touch_updated_at();

-- Lo que esta persona ha puesto. No se cambia: se apunta o se borra (como las aportaciones a metas).
create table public.savings_circle_contributions (
  id uuid primary key default gen_random_uuid(),
  household_id uuid not null references public.households (id) on delete cascade,
  created_by uuid not null default auth.uid() references auth.users (id) on delete cascade,
  circle_id uuid not null references public.savings_circles (id) on delete cascade,
  amount_minor bigint not null check (amount_minor > 0),
  made_on date not null,
  created_at timestamptz not null default now()
);

create index savings_circle_contributions_circle_id_idx on public.savings_circle_contributions (circle_id, made_on);
create index savings_circle_contributions_household_id_idx on public.savings_circle_contributions (household_id);
create index savings_circle_contributions_created_by_idx on public.savings_circle_contributions (created_by);

-- Permisos y RLS ----------------------------------------------------------------------------------------------------

alter table public.savings_circles enable row level security;
alter table public.savings_circle_contributions enable row level security;
revoke all on public.savings_circles, public.savings_circle_contributions from anon, authenticated;

grant select,
  insert (id, household_id, name, kind, cadence, starts_on, my_target_minor, people, contribution_minor, turns, my_turn,
          payout_received_on, note, archived_at),
  update (name, cadence, starts_on, my_target_minor, people, contribution_minor, turns, my_turn, payout_received_on,
          note, archived_at),
  delete
  on public.savings_circles to authenticated;
grant select, insert (id, household_id, circle_id, amount_minor, made_on), delete
  on public.savings_circle_contributions to authenticated;

create policy savings_circles_select on public.savings_circles for select to authenticated
  using ((select private.is_mine(household_id, created_by)));
create policy savings_circles_insert on public.savings_circles for insert to authenticated
  with check ((select private.is_member(household_id)) and created_by = (select auth.uid()));
create policy savings_circles_update on public.savings_circles for update to authenticated
  using ((select private.is_mine(household_id, created_by)))
  with check ((select private.is_mine(household_id, created_by)));
create policy savings_circles_delete on public.savings_circles for delete to authenticated
  using ((select private.is_mine(household_id, created_by)));

-- Un aporte solo va en una junta propia del mismo hogar.
create policy savings_circle_contributions_select on public.savings_circle_contributions for select to authenticated
  using ((select private.is_mine(household_id, created_by)));
create policy savings_circle_contributions_insert on public.savings_circle_contributions for insert to authenticated
  with check ((select private.is_member(household_id)) and created_by = (select auth.uid())
    and exists (select 1 from public.savings_circles c
                where c.id = circle_id and c.household_id = savings_circle_contributions.household_id));
create policy savings_circle_contributions_delete on public.savings_circle_contributions for delete to authenticated
  using ((select private.is_mine(household_id, created_by)));

-- Funciones de escritura ------------------------------------------------------------------------------------------

create function public.create_savings_circle(
  circle uuid,
  household uuid,
  label text,
  circle_kind text,
  cadence_kind text,
  starts date,
  my_target bigint,
  people_count smallint,
  contribution bigint,
  turn_names text[],
  mine smallint,
  remark text
) returns setof public.savings_circles
language plpgsql
security invoker
set search_path = ''
as $$
declare
  saved public.savings_circles;
begin
  if circle is null then
    raise exception 'Falta el identificador de la junta' using errcode = '23514';
  end if;

  insert into public.savings_circles (id, household_id, name, kind, cadence, starts_on, my_target_minor, people,
                                      contribution_minor, turns, my_turn, note)
  values (circle, household, label, circle_kind, cadence_kind, starts, my_target, people_count, contribution, turn_names,
          mine, remark)
  on conflict (id) do nothing;

  select c.* into saved from public.savings_circles c where c.id = circle;
  if not found then
    raise exception 'Ese identificador de junta ya está usado' using errcode = '23505';
  end if;

  if (saved.household_id = household and saved.name = label and saved.kind = circle_kind) is not true then
    raise exception 'Esa junta ya está guardada con otros datos' using errcode = 'STM01';
  end if;

  return next saved;
end;
$$;

revoke all on function public.create_savings_circle(uuid, uuid, text, text, text, date, bigint, smallint, bigint, text[], smallint, text)
  from public, anon;
grant execute on function public.create_savings_circle(uuid, uuid, text, text, text, date, bigint, smallint, bigint, text[], smallint, text)
  to authenticated;

-- El tipo no cambia después de crearla. También para «Cambiar el orden», «Ya lo he recibido» (received = hoy),
-- «Aún no me ha llegado» (received = null), la nota y archivar.
create function public.update_savings_circle(
  circle uuid,
  seen timestamptz,
  label text,
  cadence_kind text,
  starts date,
  my_target bigint,
  people_count smallint,
  contribution bigint,
  turn_names text[],
  mine smallint,
  received date,
  remark text,
  archived timestamptz
) returns setof public.savings_circles
language plpgsql
security invoker
set search_path = ''
as $$
begin
  return query
    update public.savings_circles c
    set name = label, cadence = cadence_kind, starts_on = starts, my_target_minor = my_target, people = people_count,
        contribution_minor = contribution, turns = turn_names, my_turn = mine, payout_received_on = received,
        note = remark, archived_at = archived
    where c.id = circle and c.updated_at = seen
    returning c.*;

  if not found then
    raise exception 'La junta ha cambiado desde que se leyó' using errcode = 'STM05';
  end if;
end;
$$;

revoke all on function public.update_savings_circle(uuid, timestamptz, text, text, date, bigint, smallint, bigint, text[], smallint, date, text, timestamptz)
  from public, anon;
grant execute on function public.update_savings_circle(uuid, timestamptz, text, text, date, bigint, smallint, bigint, text[], smallint, date, text, timestamptz)
  to authenticated;

create function public.create_savings_circle_contribution(
  contribution uuid,
  household uuid,
  circle uuid,
  amount bigint,
  made date
) returns setof public.savings_circle_contributions
language plpgsql
security invoker
set search_path = ''
as $$
declare
  saved public.savings_circle_contributions;
begin
  if contribution is null then
    raise exception 'Falta el identificador del aporte' using errcode = '23514';
  end if;

  insert into public.savings_circle_contributions (id, household_id, circle_id, amount_minor, made_on)
  values (contribution, household, circle, amount, made)
  on conflict (id) do nothing;

  select k.* into saved from public.savings_circle_contributions k where k.id = contribution;
  if not found then
    raise exception 'Ese identificador de aporte ya está usado' using errcode = '23505';
  end if;

  if (saved.circle_id = circle and saved.amount_minor = amount and saved.made_on = made) is not true then
    raise exception 'Ese aporte ya está guardado con otros datos' using errcode = 'STM01';
  end if;

  return next saved;
end;
$$;

revoke all on function public.create_savings_circle_contribution(uuid, uuid, uuid, bigint, date) from public, anon;
grant execute on function public.create_savings_circle_contribution(uuid, uuid, uuid, bigint, date) to authenticated;

-- Exportación en los 30 días tras ser quitado del hogar (ORC-56) ----------------------------------------------------

-- Como en 20261221110000_orc422_prestamos.sql, y además sus juntas con sus aportes.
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
      from public.loans l where l.household_id = target_household and l.created_by = uid),
    'savings_circles', (
      select coalesce(jsonb_agg(to_jsonb(c) - 'created_by' order by c.name, c.id), '[]'::jsonb)
      from public.savings_circles c where c.household_id = target_household and c.created_by = uid),
    'savings_circle_contributions', (
      select coalesce(jsonb_agg(to_jsonb(k) - 'created_by' order by k.made_on, k.id), '[]'::jsonb)
      from public.savings_circle_contributions k where k.household_id = target_household and k.created_by = uid)
  );
end;
$$;
