-- ORC-497: al cambiar de día un pago que se repite, el servidor pone al día sus cargos en la misma operación.
--
-- La regla es la de ORC-491 (docs/decisiones/pagos.md, «Cambiar de día un pago que se repite», y los casos de
-- testdata/vectors/day_change.json). Hasta ahora la aplicaba Android en varias llamadas después de guardar el pago: si se
-- cortaba, si se cerraba la app o si otro dispositivo pagaba a mitad, quedaba un pago de más, y con años de historial era una
-- llamada por cada mes pagado. Aquí va en un disparador de recurring_series, como el de los pagos de una vez
-- (move_one_off_charge, ORC-447): todo o nada, una sola vez y para todas las apps, también las que no están actualizadas.
-- Si el disparador falla, el cambio de día no se guarda.
--
-- Actúa si cambia starts_on y el pago se sigue repitiendo igual (mismos every y unit, y no es de una vez). «Hoy» es el día en
-- UTC del servidor. Cerca de medianoche puede no ser el del teléfono; con un día más o menos, la regla puede apuntar uno de más,
-- nunca esconder uno.
--
-- Las funciones de abajo copian las de Android (Planning.kt, PendingCharges.kt y DayChange.kt), que siguen como modelo del
-- servidor en InMemoryFinance.

-- 1. Las piezas -------------------------------------------------------------------------------------------------

-- Hoy en UTC. Aparte, para que las pruebas lo cambien dentro de su transacción.
create function private.utc_today()
returns date
language sql
stable
set search_path = ''
as $$ select (now() at time zone 'utc')::date $$;

-- El día de cargo número n (0 es el primero) contando desde start, como Recurrence.occurrence: los mensuales se cuentan desde
-- el primero para que un 31 no se quede en 28. Sumar meses a una fecha en Postgres se queda en el último día del mes, como en
-- Java.
create function private.recurrence_day(every integer, unit public.recurrence_unit, n integer, start date)
returns date
language sql
immutable
set search_path = ''
as $$
  select case unit
    when 'week' then start + 7 * every * n
    when 'month' then (start + make_interval(months => every * n))::date
    else (start + make_interval(months => 12 * every * n))::date
  end
$$;

-- Los días de cargo de la serie entre dos días, los dos incluidos, como RecurringSeries.occurrences.
create function private.series_days(s public.recurring_series, from_day date, through date)
returns setof date
language sql
stable
set search_path = ''
as $$
  with b as (
    select least(coalesce(s.ends_on, through), through) as last_day,
           case when s.unit = 'week' then 7 * s.every end as weeks,
           case s.unit when 'month' then s.every when 'year' then 12 * s.every end as months
  ), k as (
    -- Una cota por debajo y otra por encima del número del primer y del último cargo, para no recorrer años uno a uno.
    select b.last_day,
           case when b.weeks is not null then greatest(0, (from_day - s.starts_on) / b.weeks - 1)
                else greatest(0, ((extract(year from from_day) - extract(year from s.starts_on)) * 12
                                  + extract(month from from_day) - extract(month from s.starts_on))::integer / b.months - 1)
           end as first_n,
           case when b.weeks is not null then (b.last_day - s.starts_on) / b.weeks + 1
                else ((extract(year from b.last_day) - extract(year from s.starts_on)) * 12
                      + extract(month from b.last_day) - extract(month from s.starts_on))::integer / b.months + 1
           end as last_n
    from b
  )
  select x.d
  from k
  cross join lateral generate_series(k.first_n, greatest(k.first_n, k.last_n)) n
  cross join lateral (select private.recurrence_day(s.every, s.unit, n, s.starts_on) as d) x
  where x.d >= from_day and x.d >= s.starts_on and x.d <= k.last_day
  order by x.d
$$;

-- Lo que se cobra ese día, con signo: la oferta o el precio normal (RecurringSeries.amountOn). Los ingresos suman.
create function private.series_amount_on(s public.recurring_series, due date)
returns bigint
language sql
stable
set search_path = ''
as $$
  select case when s.kind = 'income' then 1 else -1 end
       * case when s.intro_amount_minor is not null and coalesce(s.intro_charges, 0) > 0
                   and greatest(0, (select count(*) from private.series_days(s, s.starts_on, due)) - 1) < s.intro_charges
              then s.intro_amount_minor else s.amount_minor end
$$;

-- El periodo de un día: la semana de lunes a domingo si se repite por semanas; el mes natural si por meses o por años.
create function private.period_start(d date, unit public.recurrence_unit)
returns date
language sql
immutable
set search_path = ''
as $$
  select case when unit = 'week' then d - (extract(isodow from d)::integer - 1) else d - (extract(day from d)::integer - 1) end
$$;

create function private.period_end(start date, unit public.recurrence_unit)
returns date
language sql
immutable
set search_path = ''
as $$
  select case when unit = 'week' then start + 6 else (start + interval '1 month')::date - 1 end
$$;

-- day cae antes de later a menos de medio intervalo, contado de day al siguiente día de cargo.
create function private.close_before(day date, later date, every integer, unit public.recurrence_unit)
returns boolean
language sql
immutable
set search_path = ''
as $$
  select day < later and 2 * (later - day) < private.recurrence_day(every, unit, 1, day) - day
$$;

-- El día nuevo al que se muda lo que estaba por pagar el día «day»: el de su mismo periodo y, si ahí no hay y se repite de
-- lejos en lejos (cada 2 semanas, cada 2 meses, por años o más), el que cae a menos de medio intervalo, antes o después.
-- Nunca uno tapado por uno pagado.
create function private.day_change_target(s public.recurring_series, day date, covered date[])
returns date
language sql
stable
set search_path = ''
as $$
  select coalesce(
    (select d from private.series_days(s, private.period_start(day, s.unit),
                                       private.period_end(private.period_start(day, s.unit), s.unit)) d
     where d <> all (covered) order by d limit 1),
    (select d from private.series_days(s, private.recurrence_day(s.every, s.unit, -1, day),
                                       private.recurrence_day(s.every, s.unit, 1, day)) d
     where (s.unit = 'year' or s.every >= 2) and d <> all (covered)
       and (private.close_before(d, day, s.every, s.unit) or private.close_before(day, d, s.every, s.unit))
     order by d limit 1)
  )
$$;

-- 2. La regla --------------------------------------------------------------------------------------------------

-- DayChange.skips y lo que hacía después Android, en este orden: los cargos saltados de los días nuevos que tienen que quedar
-- por pagar vuelven a pendientes; los días nuevos ya llegados sin cargo se apuntan pendientes; los días nuevos que tapa un cargo
-- pagado se apuntan saltados; y los cargos viejos por pagar se saltan.
--
-- Con los permisos de la función: así no se queda a medias por el RLS, y apunta los saltados sin pasar por pendientes. Solo toca
-- los cargos de la serie que se acaba de cambiar, y el RLS de recurring_series ya ha comprobado que es de quien la cambia. Los
-- cargos nuevos son de quien creó la serie, como los que apunta la app.
create function private.change_recurring_day()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  today date := private.utc_today();
  spaced boolean := new.unit = 'year' or new.every >= 2;
  estado jsonb;
  ids jsonb;
  covered date[] := '{}';
  paid_periods date[];
  pending_days date[];
  to_skip date[] := '{}';
  reopen uuid[] := '{}';
  open_days date[] := '{}';
  paid date;
  day date;
  target date;
  start date;
begin
  -- Los cargos de la serie, bloqueados: otro dispositivo no puede pagarlos ni saltarlos a mitad.
  select coalesce(jsonb_object_agg(c.due_on::text, c.status), '{}'), coalesce(jsonb_object_agg(c.due_on::text, c.id), '{}')
  into estado, ids
  from (select r.due_on, r.status, r.id from public.recurring_charges r where r.series_id = new.id for update) c;

  -- Los días nuevos que tapa un cargo viejo pagado: los de su periodo y, de lejos en lejos, el de justo antes.
  for paid in
    select r.due_on from public.recurring_charges r
    where r.series_id = new.id and r.status = 'confirmed'
      and not exists (select 1 from private.series_days(new, r.due_on, r.due_on))
  loop
    start := private.period_start(paid, new.unit);
    covered := covered || array(select private.series_days(new, start, private.period_end(start, new.unit)));
    if spaced then
      covered := covered || array(
        select d from private.series_days(new, private.recurrence_day(new.every, new.unit, -1, paid), paid - 1) d
        where private.close_before(d, paid, new.every, new.unit));
    end if;
  end loop;
  covered := array(select distinct d from unnest(covered) d order by d);

  paid_periods := array(
    select distinct private.period_start(r.due_on, new.unit) from public.recurring_charges r
    where r.series_id = new.id and r.status = 'confirmed');

  -- Lo que estaba por pagar antes del cambio, con cargo o sin él: un cargo viejo pendiente, o un día del calendario de antes
  -- (hasta dos intervalos después de hoy) sin cargo que no ha llegado, que la serie pedía confirmar o, si no lo pide, que es
  -- de los últimos 62 días. Un pago archivado, antes o después del cambio, solo enseña los cargos que ya tiene: sus días sin
  -- cargo no cuentan, hayan llegado o no.
  pending_days := array(
    select x.d from (
      select r.due_on as d from public.recurring_charges r
      where r.series_id = new.id and r.status = 'pending'
        and not exists (select 1 from private.series_days(new, r.due_on, r.due_on))
      union
      select d from private.series_days(old, old.starts_on, private.recurrence_day(new.every, new.unit, 2, today)) d
      where not estado ? d::text
        and not exists (select 1 from private.series_days(new, d, d))
        and old.archived_at is null and new.archived_at is null
        and (d >= today
             or (old.creates_pending and d >= greatest(old.starts_on, old.pending_from, today - 62))
             -- Sin pedir confirmar, lo ya pasado sale «Sin confirmar»: también se muda, si es de los últimos 62 días.
             or (not old.creates_pending and d >= greatest(old.starts_on, today - 62)))
    ) x
    order by x.d);

  to_skip := array(select d from unnest(covered) d where estado ->> d::text = 'pending');

  foreach day in array pending_days loop
    if private.period_start(day, new.unit) = any (paid_periods) then
      if estado ->> day::text = 'pending' then
        to_skip := to_skip || day;
      end if;
      continue;
    end if;
    target := private.day_change_target(new, day, covered);
    continue when target is null;
    -- Archivado, nadie apunta el día nuevo al llegar: si aún no ha llegado y no tiene cargo, el viejo se queda donde está.
    continue when new.archived_at is not null and target > today and not estado ? target::text;
    -- Su día nuevo tiene que quedar por pagar; solo después se salta el viejo.
    if estado ->> target::text = 'skipped' then
      reopen := reopen || (ids ->> target::text)::uuid;
      estado := estado || jsonb_build_object(target::text, 'pending');
    -- Uno que ya ha llegado solo se apunta si la serie pide confirmarlo o el viejo ya tenía su cargo: si no, «Sin confirmar».
    elsif not estado ? target::text and target <= today and (new.creates_pending or estado ->> day::text = 'pending') then
      open_days := open_days || target;
      estado := estado || jsonb_build_object(target::text, 'pending');
    end if;
    if estado ->> day::text = 'pending' then
      to_skip := to_skip || day;
    end if;
  end loop;

  update public.recurring_charges r set status = 'pending', transaction_id = null
  where r.id = any (reopen) and r.status = 'skipped';

  insert into public.recurring_charges (household_id, series_id, due_on, amount_minor, created_by)
  select new.household_id, new.id, d, private.series_amount_on(new, d), new.created_by
  from unnest(open_days) d
  on conflict (series_id, due_on) do nothing;

  insert into public.recurring_charges (household_id, series_id, due_on, amount_minor, status, created_by)
  select new.household_id, new.id, d, private.series_amount_on(new, d), 'skipped', new.created_by
  from unnest(covered) d
  where not estado ? d::text
  on conflict (series_id, due_on) do nothing;

  update public.recurring_charges r set status = 'skipped'
  where r.series_id = new.id and r.status = 'pending' and r.due_on = any (to_skip);

  return null;
end;
$$;

create trigger recurring_series_change_day
  after update of starts_on on public.recurring_series
  for each row
  when (new.starts_on <> old.starts_on and new.every = old.every and new.unit = old.unit
        and old.ends_on is distinct from old.starts_on and new.ends_on is distinct from new.starts_on)
  execute function private.change_recurring_day();

-- Nadie las llama: solo el disparador, con los permisos de su dueño.
revoke all on function private.utc_today() from public, anon, authenticated;
revoke all on function private.recurrence_day(integer, public.recurrence_unit, integer, date) from public, anon, authenticated;
revoke all on function private.series_days(public.recurring_series, date, date) from public, anon, authenticated;
revoke all on function private.series_amount_on(public.recurring_series, date) from public, anon, authenticated;
revoke all on function private.period_start(date, public.recurrence_unit) from public, anon, authenticated;
revoke all on function private.period_end(date, public.recurrence_unit) from public, anon, authenticated;
revoke all on function private.close_before(date, date, integer, public.recurrence_unit) from public, anon, authenticated;
revoke all on function private.day_change_target(public.recurring_series, date, date[]) from public, anon, authenticated;
revoke all on function private.change_recurring_day() from public, anon, authenticated;
