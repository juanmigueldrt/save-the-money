-- ORC-490: devolver a «por pagar» un pago que la app dio por pagado y no lo está.
--
-- Decisión del dueño (docs/decisiones/pagos.md, «Devolver a «por pagar» (ORC-490)»):
--   * El cargo vuelve a «por pagar», sin movimiento y con el previsto (ORC-465).
--   * Si el movimiento lo apuntó la app al marcarlo, se borra con él. Si ya estaba (CSV, a mano) o no se sabe, se queda y
--     ese movimiento queda rechazado para ese cargo: el servidor no acepta volver a unirlos, venga de donde venga.
--   * Al borrar el movimiento que paga un cargo, el cargo vuelve a «por pagar». Al borrar la cuenta entera, no.
--   * Si el pago cambió de día después de pagarse, vuelve en su día nuevo y el viejo se salta (ORC-497 para un cargo).
--   * «Deshacer» de cada cosa la deja como estaba.
--
-- Todo en una transacción por llamada. No cambia ninguna fila que ya exista: la columna nueva empieza nula («no se sabe»),
-- y los cargos que ya están pagados sin movimiento se quedan así.

-- 1. Lo que se guarda -------------------------------------------------------------------------------------------

-- De dónde salió el movimiento que paga el cargo. Lo pone la base (private.charge_link): las apps no lo escriben.
alter table public.recurring_charges
  add column movement_origin text check (movement_origin in ('created', 'matched')),
  add constraint recurring_charges_origin_needs_movement check (movement_origin is null or transaction_id is not null);
comment on column public.recurring_charges.movement_origin is
  'created: lo apuntó la app al marcar el pago. matched: ya estaba y se emparejó. Nulo: sin movimiento, o no se sabe (antes de ORC-490).';

-- El movimiento que una persona ha dicho que no es del cargo de un día. Vale para los cargos de la serie del mismo periodo o
-- a menos de medio intervalo de ese día (private.rejection_applies): así sigue al cargo cuando cambia de día, y un movimiento
-- entre dos vencimientos de un pago semanal sigue pudiendo pagar el otro.
create table public.recurring_charge_rejections (
  household_id uuid not null references public.households (id) on delete cascade,
  series_id uuid not null references public.recurring_series (id) on delete cascade,
  due_on date not null,
  transaction_id uuid not null references public.transactions (id) on delete cascade,
  created_by uuid not null default auth.uid() references auth.users (id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (series_id, due_on, transaction_id)
);
create index recurring_charge_rejections_transaction_idx on public.recurring_charge_rejections (transaction_id);
create index recurring_charge_rejections_household_idx on public.recurring_charge_rejections (household_id, created_by);

alter table public.recurring_charge_rejections enable row level security;
revoke all on public.recurring_charge_rejections from anon, authenticated;
-- Se lee para no proponer el emparejado. Las apps lo apuntan para el movimiento que vuelve al deshacer un borrado (con otro
-- id): solo para una serie y un movimiento propios del mismo hogar. Lo escriben y lo borran las funciones de abajo, con los
-- permisos de quien llama: cada persona solo los suyos.
grant select, insert (household_id, series_id, due_on, transaction_id), delete on public.recurring_charge_rejections to authenticated;
create policy recurring_charge_rejections_select on public.recurring_charge_rejections for select to authenticated
  using ((select private.is_mine(household_id, created_by)));
create policy recurring_charge_rejections_delete on public.recurring_charge_rejections for delete to authenticated
  using ((select private.is_mine(household_id, created_by)));
create policy recurring_charge_rejections_insert on public.recurring_charge_rejections for insert to authenticated
  with check ((select private.is_mine(household_id, created_by))
    and exists (select 1 from public.recurring_series s
                where s.id = series_id and s.household_id = recurring_charge_rejections.household_id)
    and exists (select 1 from public.transactions t
                where t.id = transaction_id and t.household_id = recurring_charge_rejections.household_id));

-- Si un rechazo del día «rejected» vale para el cargo del día «due» de la serie s: en un pago de una vez, siempre; si no,
-- si caen en el mismo periodo o a menos de medio intervalo, antes o después (las piezas de ORC-497).
create function private.rejection_applies(s public.recurring_series, rejected date, due date)
returns boolean
language sql
stable
set search_path = ''
as $$
  select s.ends_on is not distinct from s.starts_on
      or private.period_start(rejected, s.unit) = private.period_start(due, s.unit)
      or private.close_before(rejected, due, s.every, s.unit)
      or private.close_before(due, rejected, s.every, s.unit)
$$;

revoke all on function private.rejection_applies(public.recurring_series, date, date) from public, anon, authenticated;

-- 2. Al enlazar un cargo con un movimiento ----------------------------------------------------------------------

-- Antes de cada alta o cambio de un cargo: rechaza el enlace con un movimiento rechazado para ese pago (STM09), y apunta de
-- dónde salió el movimiento. Por cualquier camino: update_recurring_charge, un update directo, una app sin actualizar.
-- confirm_recurring_charge y relink_recurring_charge dicen el origen con stm.link_origin («cargo:movimiento:origen»), que solo
-- ponen ellas: PostgREST no deja a un cliente poner variables de la sesión.
create function private.charge_link()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  said text := current_setting('stm.link_origin', true);
  origin text;
begin
  if new.transaction_id is null then
    new.movement_origin := null;
    return new;
  end if;
  -- El mismo movimiento: se queda su origen, salvo que relink_recurring_charge diga otro (ver allí).
  if tg_op = 'UPDATE' and new.transaction_id is not distinct from old.transaction_id then
    if said = new.id::text || ':' || new.transaction_id::text || ':' || split_part(said, ':', 3) then
      new.movement_origin := nullif(split_part(said, ':', 3), 'unknown');
    else
      new.movement_origin := old.movement_origin;
    end if;
    return new;
  end if;

  if exists (select 1 from public.recurring_charge_rejections r
             join public.recurring_series s on s.id = r.series_id
             where r.series_id = new.series_id and r.transaction_id = new.transaction_id
               and private.rejection_applies(s, r.due_on, new.due_on)) then
    raise exception 'Ese movimiento no es de este pago' using errcode = 'STM09';
  end if;

  if said = new.id::text || ':' || new.transaction_id::text || ':' || split_part(said, ':', 3) then
    new.movement_origin := nullif(split_part(said, ':', 3), 'unknown');
  else
    -- El mismo movimiento en otro cargo del mismo pago (uno de una vez que cambia de día, ORC-447): lleva su origen. En un
    -- cargo de otro pago es emparejado: si no, su «por pagar» borraría el movimiento con el que se pagó el primero.
    select c.movement_origin into origin from public.recurring_charges c
    where c.transaction_id = new.transaction_id and c.series_id = new.series_id and c.id <> new.id
    limit 1;
    new.movement_origin := case when found then origin else 'matched' end;
  end if;
  return new;
end;
$$;

revoke all on function private.charge_link() from public, anon, authenticated;

create trigger recurring_charges_link before insert or update on public.recurring_charges
  for each row execute function private.charge_link();

-- Confirmar un cargo: igual que antes, y su movimiento queda como apuntado por la app.
create or replace function public.confirm_recurring_charge(
  charge uuid,
  account uuid,
  booked date,
  amount bigint,
  category uuid,
  label text
) returns uuid
language plpgsql
security invoker
set search_path = ''
as $$
declare
  item public.recurring_charges;
  movement uuid;
begin
  select * into item from public.recurring_charges where id = charge for update;
  if item.id is null then
    raise exception 'El cargo no existe' using errcode = 'P0002';
  end if;
  if item.status <> 'pending' then
    raise exception 'El cargo ya no está pendiente' using errcode = '23514';
  end if;

  insert into public.transactions (household_id, account_id, category_id, booked_on, amount_minor, description)
  values (item.household_id, account, category, booked, amount, label)
  returning id into movement;

  perform set_config('stm.link_origin', charge::text || ':' || movement::text || ':created', true);
  update public.recurring_charges
    set status = 'confirmed', transaction_id = movement, amount_minor = amount
    where id = charge;
  return movement;
end;
$$;

-- 3. Un cargo que cambia de día después de pagarse ----------------------------------------------------------------

-- Las funciones de las apps corren con los permisos de quien llama, como todas las que tocan movimientos y cargos: el RLS
-- decide qué se lee y qué se cambia. Para eso pueden llamar a las piezas de la regla de ORC-497, que solo calculan con lo que
-- reciben y no leen tablas. El esquema private no se publica en la API.
grant execute on function private.utc_today() to authenticated;
grant execute on function private.recurrence_day(integer, public.recurrence_unit, integer, date) to authenticated;
grant execute on function private.series_days(public.recurring_series, date, date) to authenticated;
grant execute on function private.series_amount_on(public.recurring_series, date) to authenticated;
grant execute on function private.period_start(date, public.recurrence_unit) to authenticated;
grant execute on function private.period_end(date, public.recurrence_unit) to authenticated;
grant execute on function private.close_before(date, date, integer, public.recurrence_unit) to authenticated;
grant execute on function private.day_change_target(public.recurring_series, date, date[]) to authenticated;
grant execute on function private.rejection_applies(public.recurring_series, date, date) to authenticated;

-- El cargo, ya por pagar, cae en un día que el pago ya no tiene: sale por pagar en su día nuevo y el viejo se salta. Es la
-- regla de ORC-497 (private.change_recurring_day) para un solo cargo. Si su día sigue siendo del pago, no hace nada: vuelve
-- siempre a «por pagar». Si no, y su periodo ya está cubierto por otro pagado, se salta y no se muda; si no hay día nuevo, o
-- el pago queda archivado y su día nuevo no ha llegado ni tiene cargo, se queda; el día nuevo vuelve a pendiente si estaba
-- saltado, y se apunta si ya ha llegado. Quien llama ya tiene bloqueados la serie, si se repite, y el cargo.
create function private.charge_to_new_day(charge uuid)
returns uuid
language plpgsql
security invoker
set search_path = ''
as $$
declare
  today date := private.utc_today();
  c public.recurring_charges;
  s public.recurring_series;
  covered date[] := '{}';
  paid date;
  start date;
  target date;
  t public.recurring_charges;
  opened uuid;
begin
  select * into c from public.recurring_charges r where r.id = charge;
  if c.id is null or c.status <> 'pending' then
    return null;
  end if;
  select * into s from public.recurring_series r where r.id = c.series_id;
  -- Uno de una vez lo mueve su propio disparador (ORC-447).
  if s.id is null or s.ends_on is not distinct from s.starts_on
     or exists (select 1 from private.series_days(s, c.due_on, c.due_on)) then
    return null;
  end if;

  if exists (select 1 from public.recurring_charges r
             where r.series_id = s.id and r.status = 'confirmed'
               and private.period_start(r.due_on, s.unit) = private.period_start(c.due_on, s.unit)) then
    update public.recurring_charges r set status = 'skipped' where r.id = c.id;
    return null;
  end if;

  -- Los días nuevos que tapan los otros cargos viejos pagados, como en ORC-497.
  for paid in
    select r.due_on from public.recurring_charges r
    where r.series_id = s.id and r.status = 'confirmed'
      and not exists (select 1 from private.series_days(s, r.due_on, r.due_on))
  loop
    start := private.period_start(paid, s.unit);
    covered := covered || array(select private.series_days(s, start, private.period_end(start, s.unit)));
    if s.unit = 'year' or s.every >= 2 then
      covered := covered || array(
        select d from private.series_days(s, private.recurrence_day(s.every, s.unit, -1, paid), paid - 1) d
        where private.close_before(d, paid, s.every, s.unit));
    end if;
  end loop;

  target := private.day_change_target(s, c.due_on, covered);
  if target is null then
    return null;
  end if;
  select * into t from public.recurring_charges r where r.series_id = s.id and r.due_on = target for update;
  if t.id is null and target > today and s.archived_at is not null then
    return null;
  end if;

  opened := t.id;
  if t.status = 'skipped' then
    update public.recurring_charges r set status = 'pending', transaction_id = null where r.id = t.id;
  elsif t.id is null and target <= today then
    -- De quien tiene el cargo viejo. Las apps no pueden poner created_by (sale de auth.uid()): solo se pone a mano desde el
    -- disparador de un borrado, que corre con los permisos de su dueño y puede ir sin sesión (mantenimiento).
    if coalesce(c.created_by, s.created_by) is not distinct from auth.uid() then
      insert into public.recurring_charges (household_id, series_id, due_on, amount_minor)
      values (s.household_id, s.id, target, private.series_amount_on(s, target))
      returning id into opened;
    else
      insert into public.recurring_charges (household_id, series_id, due_on, amount_minor, created_by)
      values (s.household_id, s.id, target, private.series_amount_on(s, target), coalesce(c.created_by, s.created_by))
      returning id into opened;
    end if;
  end if;
  update public.recurring_charges r set status = 'skipped' where r.id = c.id;
  return opened;
end;
$$;

-- Lo contrario, para «Deshacer»: el cargo vuelve a estar pagado en un día que el pago ya no tiene, así que los días nuevos
-- que tapa (los de su periodo y, de lejos en lejos, el de justo antes) se saltan otra vez si están por pagar. Si uno de ellos
-- ya se ha pagado entretanto, STM05: no se salta nunca un cargo pagado.
create function private.charge_to_old_day(charge uuid)
returns uuid[]
language plpgsql
security invoker
set search_path = ''
as $$
declare
  c public.recurring_charges;
  s public.recurring_series;
  start date;
  covered date[];
  skipped uuid[];
begin
  select * into c from public.recurring_charges r where r.id = charge;
  if c.id is null or c.status <> 'confirmed' then
    return '{}';
  end if;
  select * into s from public.recurring_series r where r.id = c.series_id;
  if s.id is null or s.ends_on is not distinct from s.starts_on
     or exists (select 1 from private.series_days(s, c.due_on, c.due_on)) then
    return '{}';
  end if;

  start := private.period_start(c.due_on, s.unit);
  covered := array(select private.series_days(s, start, private.period_end(start, s.unit)));
  if s.unit = 'year' or s.every >= 2 then
    covered := covered || array(
      select d from private.series_days(s, private.recurrence_day(s.every, s.unit, -1, c.due_on), c.due_on - 1) d
      where private.close_before(d, c.due_on, s.every, s.unit));
  end if;
  if exists (select 1 from public.recurring_charges r
             where r.series_id = s.id and r.id <> c.id and r.status = 'confirmed' and r.due_on = any (covered)) then
    raise exception 'El pago ha cambiado desde que se leyó' using errcode = 'STM05';
  end if;
  with x as (
    update public.recurring_charges r set status = 'skipped'
    where r.series_id = s.id and r.status = 'pending' and r.due_on = any (covered)
    returning r.id)
  select coalesce(array_agg(x.id), '{}') into skipped from x;
  return skipped;
end;
$$;

-- Bloquea la serie de un cargo, si se repite: primero la serie y después los cargos, como el cambio de día (ORC-497). La de
-- un pago de una vez no, porque su disparador (ORC-447) bloquea después el movimiento. En exclusiva («for no key update»,
-- como el update del cambio de día): dos «por pagar» a la vez de cargos fuera de día de la misma serie pueden querer apuntar
-- el mismo día nuevo, y con «for share» chocarían (23505). Las altas de cargos solo la bloquean «for key share» y no esperan.
create function private.lock_charge_series(charge uuid)
returns void
language plpgsql
security invoker
set search_path = ''
as $$
begin
  perform 1 from public.recurring_series s
  where s.id = (select c.series_id from public.recurring_charges c where c.id = charge)
    and s.ends_on is distinct from s.starts_on
  for no key update;
end;
$$;

-- Lo que devuelven las funciones de las apps: el cargo pedido y los otros que han cambiado, por día.
create function private.changed_charges(charge uuid, others uuid[])
returns setof public.recurring_charges
language sql
stable
security invoker
set search_path = ''
as $$
  select c.* from public.recurring_charges c where c.id = charge or c.id = any (others) order by c.due_on
$$;

revoke all on function private.charge_to_new_day(uuid) from public, anon;
revoke all on function private.charge_to_old_day(uuid) from public, anon;
revoke all on function private.lock_charge_series(uuid) from public, anon;
revoke all on function private.changed_charges(uuid, uuid[]) from public, anon;
grant execute on function private.charge_to_new_day(uuid) to authenticated;
grant execute on function private.charge_to_old_day(uuid) to authenticated;
grant execute on function private.lock_charge_series(uuid) to authenticated;
grant execute on function private.changed_charges(uuid, uuid[]) to authenticated;

-- 4. Al borrar un movimiento --------------------------------------------------------------------------------------

-- El cargo que pagaba vuelve a «por pagar» (con el previsto, por charge_amount) y, si cambió de día, en su día nuevo. Vale
-- al borrar uno, varios o una transferencia, desde cualquier app. No al borrar la cuenta, la persona o el hogar: entonces la
-- clave ajena deja el cargo pagado y sin movimiento, como antes; si no, volverían como vencidos todos los de antes.
-- Con los permisos de su dueño porque mira auth.users, y solo toca los cargos que tenían ese movimiento. Nadie lo llama.
create function private.charge_loses_movement()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  charge uuid;
begin
  if not exists (select 1 from public.households h where h.id = old.household_id)
     or not exists (select 1 from public.accounts a where a.id = old.account_id)
     or (old.created_by is not null and not exists (select 1 from auth.users u where u.id = old.created_by)) then
    return old;
  end if;
  for charge in select c.id from public.recurring_charges c where c.transaction_id = old.id order by c.id loop
    perform private.lock_charge_series(charge);
    update public.recurring_charges c set status = 'pending', transaction_id = null
    where c.id = charge and c.transaction_id = old.id;
    perform private.charge_to_new_day(charge);
  end loop;
  return old;
end;
$$;

revoke all on function private.charge_loses_movement() from public, anon, authenticated;

create trigger transactions_charge_back before delete on public.transactions
  for each row execute function private.charge_loses_movement();

-- 5. Las funciones de las apps ------------------------------------------------------------------------------------

-- Devolver a «por pagar». movement: con el que la persona lo vio pagado (nulo si sin movimiento); seen: su updated_at; origin:
-- el movement_origin que leyó en el cargo. Lo que se borra depende del origen, así que tiene que ser el que vio la persona.
create function public.unpay_recurring_charge(charge uuid, movement uuid, seen timestamptz, origin text)
returns setof public.recurring_charges
language plpgsql
security invoker
set search_path = ''
as $$
declare
  m public.transactions;
  c public.recurring_charges;
  opened uuid;
begin
  if origin is not null and origin not in ('created', 'matched') then
    raise exception 'Origen no válido' using errcode = '22023';
  end if;

  -- Primero el movimiento, después la serie y después el cargo, como un borrado directo y el cambio de día.
  if movement is not null then
    select * into m from public.transactions t where t.id = movement for update;
  end if;
  select * into c from public.recurring_charges r where r.id = charge;
  if c.id is null then
    raise exception 'El cargo no existe' using errcode = 'P0002';
  end if;
  perform private.lock_charge_series(c.id);
  select * into c from public.recurring_charges r where r.id = charge for update;

  -- Ya está hecho (se repite la petición): por pagar o saltado, sin movimiento, y el movimiento borrado o rechazado. Devuelve
  -- lo mismo que la primera vez: si se saltó al mudarse, también el cargo del día nuevo, que está por pagar en su mismo
  -- periodo o cerca (donde lo busca el cambio de día) y cambió en la misma transacción, así que lleva su mismo updated_at.
  if c.status <> 'confirmed' then
    if movement is null or m.id is null
       or exists (select 1 from public.recurring_charge_rejections r
                  where r.series_id = c.series_id and r.due_on = c.due_on and r.transaction_id = movement) then
      return query select r.* from public.recurring_charges r
        where r.id = c.id
           or (c.status = 'skipped' and r.series_id = c.series_id and r.status = 'pending' and r.updated_at = c.updated_at
               and exists (select 1 from public.recurring_series s
                           where s.id = c.series_id and private.rejection_applies(s, c.due_on, r.due_on)))
        order by r.due_on;
      return;
    end if;
    raise exception 'El pago ha cambiado desde que se leyó' using errcode = 'STM05';
  end if;

  -- Ya no es lo que vio la persona: otro movimiento, el mismo cambiado, u otro origen (otro dispositivo deshizo y, entre
  -- apuntar otra vez el movimiento y unirlo, este lo emparejó: la versión del movimiento no cambia).
  if c.transaction_id is distinct from movement or c.movement_origin is distinct from origin
     or (movement is not null and (m.id is null or m.updated_at is distinct from seen)) then
    raise exception 'El pago ha cambiado desde que se leyó' using errcode = 'STM05';
  end if;

  -- Si ya estaba (o no se sabe), el movimiento se queda y no vuelve a unirse a este cargo.
  if movement is not null and c.movement_origin is distinct from 'created' then
    insert into public.recurring_charge_rejections (household_id, series_id, due_on, transaction_id)
    values (c.household_id, c.series_id, c.due_on, movement)
    on conflict (series_id, due_on, transaction_id) do nothing;
  end if;
  update public.recurring_charges r set status = 'pending', transaction_id = null where r.id = c.id;
  opened := private.charge_to_new_day(c.id);
  -- Si lo apuntó la app, se borra con él. El cargo ya no lo tiene, así que su disparador no hace nada más.
  if movement is not null and c.movement_origin = 'created' then
    delete from public.transactions t where t.id = movement;
  end if;
  return query select * from private.changed_charges(c.id, array_remove(array[opened], null));
end;
$$;

-- «Deshacer» un pago recién marcado: lo mismo, con el cargo que tiene ese movimiento y el origen que tiene. Lo busca por el
-- movimiento porque el pago puede haber cambiado de día en otro dispositivo. Si el movimiento ya no existe, no hace nada y no
-- devuelve filas.
drop function public.undo_recurring_charge(uuid);

create function public.undo_recurring_charge(movement uuid, seen timestamptz)
returns setof public.recurring_charges
language plpgsql
security invoker
set search_path = ''
as $$
declare
  charge uuid;
  origin text;
begin
  perform 1 from public.transactions t where t.id = movement for update;
  if not found then
    return;
  end if;
  select c.id, c.movement_origin into charge, origin from public.recurring_charges c
  where c.transaction_id = movement order by c.due_on limit 1;
  if charge is null then
    raise exception 'El pago ha cambiado desde que se leyó' using errcode = 'STM05';
  end if;
  return query select * from public.unpay_recurring_charge(charge, movement, seen, origin);
end;
$$;

-- «Deshacer» de lo anterior y del borrado de un movimiento: quita el rechazo y vuelve a pagar el cargo con ese movimiento,
-- con el origen que tenía. Sin movimiento, vuelve a «Pagado, sin movimiento» con el importe que tenía.
create function public.relink_recurring_charge(charge uuid, movement uuid, origin text, amount bigint)
returns setof public.recurring_charges
language plpgsql
security invoker
set search_path = ''
as $$
declare
  m public.transactions;
  c public.recurring_charges;
  skipped uuid[];
begin
  if origin is not null and origin not in ('created', 'matched') or (movement is null and (origin is not null or amount is null)) then
    raise exception 'Origen o importe no válidos' using errcode = '22023';
  end if;

  if movement is not null then
    select * into m from public.transactions t where t.id = movement for share;
    if m.id is null then
      raise exception 'El movimiento no existe' using errcode = 'P0002';
    end if;
    -- Uno importado ya estaba: la app no lo apuntó al marcarlo.
    if origin = 'created' and m.import_hash is not null then
      raise exception 'Un movimiento importado no lo apuntó la app' using errcode = '22023';
    end if;
  end if;
  select * into c from public.recurring_charges r where r.id = charge;
  if c.id is null or (m.id is not null and m.household_id <> c.household_id) then
    raise exception 'El cargo no existe' using errcode = 'P0002';
  end if;
  perform private.lock_charge_series(c.id);
  select * into c from public.recurring_charges r where r.id = charge for update;

  if c.status = 'confirmed' then
    if c.transaction_id is not distinct from movement then
      -- Ya hecho, o entre apuntar otra vez el movimiento y llamar aquí otro dispositivo lo emparejó con ese mismo: queda
      -- con el origen que tenía.
      if movement is not null and c.movement_origin is distinct from origin then
        perform set_config('stm.link_origin', c.id::text || ':' || movement::text || ':' || coalesce(origin, 'unknown'), true);
        update public.recurring_charges r set transaction_id = movement where r.id = c.id;
      end if;
      return query select * from public.recurring_charges r where r.id = c.id;
      return;
    end if;
    raise exception 'El pago ha cambiado desde que se leyó' using errcode = 'STM05';
  end if;

  if movement is not null then
    delete from public.recurring_charge_rejections r
    using public.recurring_series s
    where s.id = c.series_id and r.series_id = c.series_id and r.transaction_id = movement
      and private.rejection_applies(s, r.due_on, c.due_on);
    perform set_config('stm.link_origin', c.id::text || ':' || movement::text || ':' || coalesce(origin, 'unknown'), true);
    update public.recurring_charges r set status = 'confirmed', transaction_id = movement where r.id = c.id;
  else
    update public.recurring_charges r set status = 'confirmed', amount_minor = amount where r.id = c.id;
  end if;
  skipped := private.charge_to_old_day(c.id);
  return query select * from private.changed_charges(c.id, skipped);
end;
$$;

revoke all on function public.unpay_recurring_charge(uuid, uuid, timestamptz, text) from public, anon;
grant execute on function public.unpay_recurring_charge(uuid, uuid, timestamptz, text) to authenticated;
revoke all on function public.undo_recurring_charge(uuid, timestamptz) from public, anon;
grant execute on function public.undo_recurring_charge(uuid, timestamptz) to authenticated;
revoke all on function public.relink_recurring_charge(uuid, uuid, text, bigint) from public, anon;
grant execute on function public.relink_recurring_charge(uuid, uuid, text, bigint) to authenticated;
