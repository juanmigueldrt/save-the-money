-- ORC-497: al cambiar de día un pago que se repite, el servidor pone al día sus cargos en el mismo guardado. Datos inventados.
begin;
create extension if not exists pgtap with schema extensions;

select plan(13);

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-00000000497a', 'ana497@savethemoney.invalid', '{"username":"ana497"}'),
  ('00000000-0000-0000-0000-00000000497b', 'bruno497@savethemoney.invalid', '{"username":"bruno497"}');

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
create function pg_temp.id(nombre text) returns uuid language sql as $$ select id from ids where name = nombre $$;
grant execute on function pg_temp.id(text) to authenticated;

-- «estado importe» del cargo de una serie ese día. Sin sesión: no pasa por el RLS.
create function pg_temp.cargo(serie text, dia date) returns text language sql as $$
  select format('%s %s', status, amount_minor) from public.recurring_charges where series_id = pg_temp.id(serie) and due_on = dia
$$;

-- «Hoy» del servidor, solo dentro de esta transacción.
create function pg_temp.hoy_del_servidor(dia date) returns void language plpgsql as $$
begin
  execute format('create or replace function private.utc_today() returns date language sql stable set search_path = '''' as $f$ select %L::date $f$', dia);
end;
$$;

-- Los cargos de una serie: día → estado.
create function pg_temp.cargos(serie uuid) returns jsonb language sql as $$
  select coalesce(jsonb_object_agg(due_on::text, status), '{}') from public.recurring_charges where series_id = serie
$$;

-- Los casos de testdata/vectors/day_change.json: lo que queda en los cargos de cada caso y, si el caso los da, sus importes.
create function pg_temp.vector(hogar uuid, quien uuid, v jsonb) returns text[] language plpgsql as $$
declare
  malos text[] := '{}';
  caso jsonb;
  sid uuid;
  importe bigint;
  esperado jsonb;
  queda jsonb;
  importes jsonb;
begin
  perform pg_temp.hoy_del_servidor((v ->> 'today')::date);
  for caso in select * from jsonb_array_elements(v -> 'vectors') loop
    importe := coalesce((caso ->> 'amount')::bigint, 1000);
    insert into public.recurring_series (household_id, name, kind, amount_minor, every, unit, starts_on, ends_on, archived_at,
                                         intro_amount_minor, intro_charges, pending_from, creates_pending, created_by)
    values (hogar, 'Pago', 'essential', importe, (caso -> 'before' ->> 'every')::integer,
            (caso -> 'before' ->> 'unit')::public.recurrence_unit, (caso -> 'before' ->> 'startsOn')::date,
            (caso ->> 'endsOn')::date, (caso ->> 'archivedAt')::timestamptz, (caso ->> 'introAmount')::bigint,
            (caso ->> 'introCharges')::smallint, (caso ->> 'pendingFrom')::date,
            coalesce((caso ->> 'createsPending')::boolean, true), quien)
    returning id into sid;
    insert into public.recurring_charges (household_id, series_id, due_on, amount_minor, status, created_by)
    select hogar, sid, (c ->> 'due')::date, coalesce((c ->> 'amount')::bigint, -importe), c ->> 'status', quien
    from jsonb_array_elements(caso -> 'charges') c;
    esperado := pg_temp.cargos(sid)
      || (select coalesce(jsonb_object_agg(x, 'pending'), '{}') from jsonb_array_elements_text(caso -> 'reopenCharges') x)
      || (select coalesce(jsonb_object_agg(x, 'pending'), '{}') from jsonb_array_elements_text(caso -> 'openDays') x)
      || (select coalesce(jsonb_object_agg(x, 'skipped'), '{}') from jsonb_array_elements_text(caso -> 'skipDays') x)
      || (select coalesce(jsonb_object_agg(x, 'skipped'), '{}') from jsonb_array_elements_text(caso -> 'skipCharges') x);
    update public.recurring_series
    set starts_on = (caso -> 'after' ->> 'startsOn')::date, every = (caso -> 'after' ->> 'every')::integer,
        unit = (caso -> 'after' ->> 'unit')::public.recurrence_unit
    where id = sid;
    queda := pg_temp.cargos(sid);
    if queda <> esperado then
      malos := malos || format('%s: esperaba %s, queda %s', caso ->> 'name', esperado, queda);
    end if;
    select coalesce(jsonb_object_agg(c.due_on::text, c.amount_minor), '{}') into importes
    from public.recurring_charges c where c.series_id = sid and caso -> 'amounts' ? c.due_on::text;
    if importes <> coalesce(caso -> 'amounts', '{}') then
      malos := malos || format('%s: importes, esperaba %s, quedan %s', caso ->> 'name', caso -> 'amounts', importes);
    end if;
    delete from public.recurring_series where id = sid;
  end loop;
  return malos;
end;
$$;

select pg_temp.login('00000000-0000-0000-0000-00000000497a');
insert into ids select 'hogar', id from public.create_household('Casa de Ana 497');
with a as (insert into public.accounts (household_id, name) values (pg_temp.id('hogar'), 'Cuenta de Ana') returning id)
insert into ids select 'cuenta', id from a;
select pg_temp.login('00000000-0000-0000-0000-00000000497b');
insert into ids select 'hogar de bruno', id from public.create_household('Casa de Bruno 497');
select pg_temp.logout();

-- Los casos de testdata/vectors/day_change.json ----------------------------------------------------------------
-- Copia del vector: la pone al día tools/vector_cambio_de_dia.py, y el CI comprueba que es igual.
select is(
  pg_temp.vector(pg_temp.id('hogar'), '00000000-0000-0000-0000-00000000497a', $vector${
  "_source": "Worked out from docs/decisiones/pagos.md (ORC-491), checked with a brute-force copy of the rule. A repeating payment changes day and keeps every and unit; if every or unit change, nothing changes. Charges whose day is not a day of the new schedule are the old ones. Same period: the Monday-to-Sunday week for weekly payments, the calendar month for monthly and yearly ones. Paid: in a period where an old charge is paid, the new days of that period are skipped; if the payment repeats every 2 weeks, every 2 months, yearly or more, a paid charge also covers a new day before it at less than half an interval (from that new day to the next one). Unpaid: what was due before the change, with a charge or without one (an old pending charge, or a day of the old schedule up to two intervals after today that has not come yet, that the series asks to confirm or, if the series does not ask, that came in the last 62 days, which Payments shows as «past»), moves to its new day: the uncovered new day of its own period or, if none and the payment repeats every 2 weeks, every 2 months, yearly or more, the uncovered one less than half an interval before or after. If its period has a paid charge, the old pending one is skipped and nothing moves. The new day has to stay due: a skipped charge goes back to pending (reopenCharges) and a day that has come without a charge gets a pending one (openDays), only if the series asks for confirmation (createsPending, true unless given) or the old day already had its pending charge; otherwise it stays «past»; only then is the old pending charge skipped (skipCharges). If there is no new day, the old one stays. skipDays: covered new days without a charge, stored as skipped. Charges are listed by day. shows: what Payments shows afterwards for that payment, by month, with today. Amounts are 1000 cents, an expense, unless given; pendingFrom as given. Optional, for the series before and after: endsOn, archivedAt, amount, and introAmount for its first introCharges charges (counted from startsOn). Optional, for a charge: its signed amount (the series amount, as an expense, if not given). amounts: the signed amount of those charges afterwards; a new charge, skipped or pending, takes the price of its day in the new schedule, and a charge back to pending keeps its own.",
  "today": "2026-12-21",
  "vectors": [
    {
      "name": "Mensual, pagado el 5 de diciembre, pasa al 20",
      "before": {"startsOn": "2026-12-05", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-12-20", "every": 1, "unit": "month"},
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2026-12-05", "status": "confirmed"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": ["2026-12-20"],
      "skipCharges": [],
      "shows": {"2026-12": [["2026-12-05", "paid"]], "2027-01": [["2027-01-20", "scheduled"]]}
    },
    {
      "name": "Lo mismo, con «Desde» en enero y noviembre también pagado",
      "before": {"startsOn": "2026-01-05", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-01-20", "every": 1, "unit": "month"},
      "pendingFrom": "2026-11-01",
      "charges": [{"due": "2026-11-05", "status": "confirmed"}, {"due": "2026-12-05", "status": "confirmed"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": ["2026-11-20", "2026-12-20"],
      "skipCharges": [],
      "shows": {"2026-11": [["2026-11-05", "paid"]], "2026-12": [["2026-12-05", "paid"]], "2027-01": [["2027-01-20", "scheduled"]]}
    },
    {
      "name": "El del 5 está sin pagar: solo el del 20",
      "before": {"startsOn": "2026-12-05", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-12-20", "every": 1, "unit": "month"},
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2026-12-05", "status": "pending"}],
      "reopenCharges": [],
      "openDays": ["2026-12-20"],
      "skipDays": [],
      "skipCharges": ["2026-12-05"],
      "shows": {"2026-12": [["2026-12-20", "overdue"]]}
    },
    {
      "name": "Pagado el 28 de diciembre, pasa al día 2: el 2 de enero es otro mes",
      "before": {"startsOn": "2026-12-28", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-12-02", "every": 1, "unit": "month"},
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2026-12-28", "status": "confirmed"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": ["2026-12-02"],
      "skipCharges": [],
      "shows": {"2026-12": [["2026-12-28", "paid"]], "2027-01": [["2027-01-02", "scheduled"]]}
    },
    {
      "name": "Anual, pagado el 5 de diciembre, pasa al 20 de diciembre",
      "before": {"startsOn": "2026-12-05", "every": 1, "unit": "year"},
      "after": {"startsOn": "2026-12-20", "every": 1, "unit": "year"},
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2026-12-05", "status": "confirmed"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": ["2026-12-20"],
      "skipCharges": [],
      "shows": {"2026-12": [["2026-12-05", "paid"]], "2027-12": [["2027-12-20", "scheduled"]]}
    },
    {
      "name": "Semanal, pagado el lunes, pasa al jueves: este jueves no, el siguiente sí",
      "before": {"startsOn": "2026-12-21", "every": 1, "unit": "week"},
      "after": {"startsOn": "2026-12-24", "every": 1, "unit": "week"},
      "pendingFrom": "2026-12-21",
      "charges": [{"due": "2026-12-21", "status": "confirmed"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": ["2026-12-24"],
      "skipCharges": [],
      "shows": {"2026-12": [["2026-12-21", "paid"], ["2026-12-31", "scheduled"]]}
    },
    {
      "name": "Pasa al 20 y después vuelve al 5: el 5, pagado, y nada más",
      "before": {"startsOn": "2026-12-20", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-12-05", "every": 1, "unit": "month"},
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2026-12-05", "status": "confirmed"}, {"due": "2026-12-20", "status": "skipped"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": [],
      "skipCharges": [],
      "shows": {"2026-12": [["2026-12-05", "paid"]], "2027-01": [["2027-01-05", "scheduled"]]}
    },
    {
      "name": "Pasa de semanal a mensual: no se salta nada",
      "before": {"startsOn": "2026-12-21", "every": 1, "unit": "week"},
      "after": {"startsOn": "2026-12-24", "every": 1, "unit": "month"},
      "pendingFrom": "2026-12-21",
      "charges": [{"due": "2026-12-21", "status": "confirmed"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": [],
      "skipCharges": [],
      "shows": {"2026-12": [["2026-12-21", "paid"], ["2026-12-24", "due"]]}
    },
    {
      "name": "Anual, pagado el 5 de diciembre de 2026, pasa al 20 de noviembre, «Desde» 2026",
      "before": {"startsOn": "2026-12-05", "every": 1, "unit": "year"},
      "after": {"startsOn": "2026-11-20", "every": 1, "unit": "year"},
      "pendingFrom": "2026-11-01",
      "charges": [{"due": "2026-12-05", "status": "confirmed"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": ["2026-11-20"],
      "skipCharges": [],
      "shows": {"2026-11": [], "2026-12": [["2026-12-05", "paid"]], "2027-11": [["2027-11-20", "scheduled"]]}
    },
    {
      "name": "Anual, pagado el 5 de enero de 2026, pasa al 20 de diciembre, «Desde» 2025",
      "before": {"startsOn": "2026-01-05", "every": 1, "unit": "year"},
      "after": {"startsOn": "2025-12-20", "every": 1, "unit": "year"},
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2026-01-05", "status": "confirmed"}],
      "reopenCharges": [],
      "openDays": ["2026-12-20"],
      "skipDays": ["2025-12-20"],
      "skipCharges": [],
      "shows": {"2025-12": [], "2026-12": [["2026-12-20", "overdue"]]}
    },
    {
      "name": "Anual, pagado el 5 de diciembre de 2026, pasa al 10 de enero de 2027: sale",
      "before": {"startsOn": "2026-12-05", "every": 1, "unit": "year"},
      "after": {"startsOn": "2027-01-10", "every": 1, "unit": "year"},
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2026-12-05", "status": "confirmed"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": [],
      "skipCharges": [],
      "shows": {"2026-12": [["2026-12-05", "paid"]], "2027-01": [["2027-01-10", "scheduled"]]}
    },
    {
      "name": "Cada 3 meses, pagado el 5 de diciembre, pasa al 20 de noviembre",
      "before": {"startsOn": "2026-12-05", "every": 3, "unit": "month"},
      "after": {"startsOn": "2026-11-20", "every": 3, "unit": "month"},
      "pendingFrom": "2026-11-01",
      "charges": [{"due": "2026-12-05", "status": "confirmed"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": ["2026-11-20"],
      "skipCharges": [],
      "shows": {"2026-11": [], "2026-12": [["2026-12-05", "paid"]], "2027-02": [["2027-02-20", "scheduled"]]}
    },
    {
      "name": "Cada 2 semanas, pagado el lunes 21, pasa al viernes 18",
      "before": {"startsOn": "2026-12-21", "every": 2, "unit": "week"},
      "after": {"startsOn": "2026-12-18", "every": 2, "unit": "week"},
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2026-12-21", "status": "confirmed"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": ["2026-12-18"],
      "skipCharges": [],
      "shows": {"2026-12": [["2026-12-21", "paid"]], "2027-01": [["2027-01-01", "scheduled"], ["2027-01-15", "scheduled"], ["2027-01-29", "scheduled"]]}
    },
    {
      "name": "Mensual, el 2 de noviembre sin pagar y el 2 de diciembre pagado, pasa al 28, «Desde» noviembre",
      "before": {"startsOn": "2026-11-02", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-11-28", "every": 1, "unit": "month"},
      "pendingFrom": "2026-11-01",
      "charges": [{"due": "2026-11-02", "status": "pending"}, {"due": "2026-12-02", "status": "confirmed"}],
      "reopenCharges": [],
      "openDays": ["2026-11-28"],
      "skipDays": ["2026-12-28"],
      "skipCharges": ["2026-11-02"],
      "shows": {"2026-11": [["2026-11-28", "overdue"]], "2026-12": [["2026-11-28", "overdue"], ["2026-12-02", "paid"]]}
    },
    {
      "name": "Mensual sin pagar, del 5 al 20 y vuelta al 5 (el 5 saltado, el 20 pendiente): solo el 5, vencido",
      "before": {"startsOn": "2026-12-20", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-12-05", "every": 1, "unit": "month"},
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2026-12-05", "status": "skipped"}, {"due": "2026-12-20", "status": "pending"}],
      "reopenCharges": ["2026-12-05"],
      "openDays": [],
      "skipDays": [],
      "skipCharges": ["2026-12-20"],
      "shows": {"2026-12": [["2026-12-05", "overdue"]]}
    },
    {
      "name": "Lo mismo, con el 20 pagado antes de volver: el 20, pagado, y nada más",
      "before": {"startsOn": "2026-12-20", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-12-05", "every": 1, "unit": "month"},
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2026-12-05", "status": "skipped"}, {"due": "2026-12-20", "status": "confirmed"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": [],
      "skipCharges": [],
      "shows": {"2026-12": [["2026-12-20", "paid"]]}
    },
    {
      "name": "El 5 y el 20 saltados a mano, y vuelta al 5: nada en diciembre",
      "before": {"startsOn": "2026-12-20", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-12-05", "every": 1, "unit": "month"},
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2026-12-05", "status": "skipped"}, {"due": "2026-12-20", "status": "skipped"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": [],
      "skipCharges": [],
      "shows": {"2026-12": []}
    },
    {
      "name": "Semanal sin pagar, del lunes 21 al jueves 24 y vuelta al lunes, sin cargo el 24: solo el lunes",
      "before": {"startsOn": "2026-12-24", "every": 1, "unit": "week"},
      "after": {"startsOn": "2026-12-21", "every": 1, "unit": "week"},
      "pendingFrom": "2026-12-21",
      "charges": [{"due": "2026-12-21", "status": "skipped"}],
      "reopenCharges": ["2026-12-21"],
      "openDays": [],
      "skipDays": [],
      "skipCharges": [],
      "shows": {"2026-12": [["2026-12-21", "due"], ["2026-12-28", "scheduled"]]}
    },
    {
      "name": "Mensual, el 28 de noviembre sin pagar, pasa al 2 de noviembre, con pendingFrom el 15 de noviembre: el 2, vencido",
      "before": {"startsOn": "2026-11-28", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-11-02", "every": 1, "unit": "month"},
      "pendingFrom": "2026-11-15",
      "charges": [{"due": "2026-11-28", "status": "pending"}],
      "reopenCharges": [],
      "openDays": ["2026-11-02", "2026-12-02"],
      "skipDays": [],
      "skipCharges": ["2026-11-28"],
      "shows": {"2026-11": [["2026-11-02", "overdue"]], "2026-12": [["2026-11-02", "overdue"], ["2026-12-02", "overdue"]]}
    },
    {
      "name": "Anual sin pagar, del 5 de diciembre al 10 de enero: solo el 10 de enero",
      "before": {"startsOn": "2026-12-05", "every": 1, "unit": "year"},
      "after": {"startsOn": "2027-01-10", "every": 1, "unit": "year"},
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2026-12-05", "status": "pending"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": [],
      "skipCharges": ["2026-12-05"],
      "shows": {"2026-12": [], "2027-01": [["2027-01-10", "scheduled"]]}
    },
    {
      "name": "Lo mismo, y vuelta al 5 de diciembre: solo el 5 de diciembre",
      "before": {"startsOn": "2027-01-10", "every": 1, "unit": "year"},
      "after": {"startsOn": "2026-12-05", "every": 1, "unit": "year"},
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2026-12-05", "status": "skipped"}],
      "reopenCharges": ["2026-12-05"],
      "openDays": [],
      "skipDays": [],
      "skipCharges": [],
      "shows": {"2026-12": [["2026-12-05", "overdue"]], "2027-01": []}
    },
    {
      "name": "Sin «Apuntarlo como pendiente», sin pagar, del 28 al 10: el 10 ya pasado queda «Sin confirmar»",
      "before": {"startsOn": "2026-11-28", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-11-10", "every": 1, "unit": "month"},
      "pendingFrom": "2026-11-01",
      "createsPending": false,
      "charges": [],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": [],
      "skipCharges": [],
      "shows": {"2026-12": [["2026-12-10", "past"]]}
    },
    {
      "name": "Lo mismo, con el 28 de noviembre ya apuntado y sin pagar: se muda al 10 de noviembre, vencido",
      "before": {"startsOn": "2026-11-28", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-11-10", "every": 1, "unit": "month"},
      "pendingFrom": "2026-11-01",
      "createsPending": false,
      "charges": [{"due": "2026-11-28", "status": "pending"}],
      "reopenCharges": [],
      "openDays": ["2026-11-10"],
      "skipDays": [],
      "skipCharges": ["2026-11-28"],
      "shows": {"2026-11": [["2026-11-10", "overdue"]], "2026-12": [["2026-11-10", "overdue"], ["2026-12-10", "past"]]}
    },
    {
      "name": "Sin «Apuntarlo como pendiente», el 2 de diciembre saltado, pasa al 5 y vuelve al 2: el 5, «Sin confirmar», se muda al 2",
      "before": {"startsOn": "2026-11-05", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-11-02", "every": 1, "unit": "month"},
      "pendingFrom": "2026-11-01",
      "createsPending": false,
      "charges": [{"due": "2026-12-02", "status": "skipped"}],
      "reopenCharges": ["2026-12-02"],
      "openDays": [],
      "skipDays": [],
      "skipCharges": [],
      "shows": {"2026-11": [["2026-11-02", "past"]], "2026-12": [["2026-12-02", "overdue"]]}
    },
    {
      "name": "Mensual, del 15 al 31: con meses de 30 días y febrero, el día nuevo es el último del mes",
      "before": {"startsOn": "2026-01-15", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-01-31", "every": 1, "unit": "month"},
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2026-02-15", "status": "confirmed"}, {"due": "2026-11-15", "status": "confirmed"}, {"due": "2026-12-15", "status": "pending"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": ["2026-02-28", "2026-11-30"],
      "skipCharges": ["2026-12-15"],
      "shows": {"2026-11": [["2026-11-15", "paid"]], "2026-12": [["2026-12-31", "scheduled"]], "2027-02": [["2027-02-28", "scheduled"]]}
    },
    {
      "name": "Anual, del 10 al 29 de febrero de 2024: los años que no son bisiestos, el 28",
      "before": {"startsOn": "2024-02-10", "every": 1, "unit": "year"},
      "after": {"startsOn": "2024-02-29", "every": 1, "unit": "year"},
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2025-02-10", "status": "confirmed"}, {"due": "2026-02-10", "status": "confirmed"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": ["2025-02-28", "2026-02-28"],
      "skipCharges": [],
      "shows": {"2026-02": [["2026-02-10", "paid"]], "2027-02": [["2027-02-28", "scheduled"]], "2028-02": [["2028-02-29", "scheduled"]]}
    },
    {
      "name": "Con fin el 25 de noviembre y un cargo después, del 5 al 20: el de noviembre se muda; el de diciembre no tiene día nuevo y se queda",
      "before": {"startsOn": "2026-10-05", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-10-20", "every": 1, "unit": "month"},
      "endsOn": "2026-11-25",
      "pendingFrom": "2026-10-01",
      "charges": [{"due": "2026-10-05", "status": "confirmed"}, {"due": "2026-11-05", "status": "pending"}, {"due": "2026-12-05", "status": "pending"}],
      "reopenCharges": [],
      "openDays": ["2026-11-20"],
      "skipDays": ["2026-10-20"],
      "skipCharges": ["2026-11-05"],
      "shows": {"2026-10": [["2026-10-05", "paid"]], "2026-11": [["2026-11-20", "overdue"]], "2026-12": [["2026-11-20", "overdue"], ["2026-12-05", "overdue"]], "2027-01": []}
    },
    {
      "name": "Sin archivar, sin cargos, del 10 al 25: el 10 de noviembre, ya pasado, se muda al 25",
      "before": {"startsOn": "2026-11-10", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-11-25", "every": 1, "unit": "month"},
      "pendingFrom": "2026-11-01",
      "charges": [],
      "reopenCharges": [],
      "openDays": ["2026-11-25"],
      "skipDays": [],
      "skipCharges": [],
      "shows": {"2026-11": [["2026-11-25", "overdue"]], "2026-12": [["2026-11-25", "overdue"], ["2026-12-25", "due"]]}
    },
    {
      "name": "Lo mismo, archivado: lo ya pasado no se muda",
      "before": {"startsOn": "2026-11-10", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-11-25", "every": 1, "unit": "month"},
      "archivedAt": "2026-12-15T10:00:00Z",
      "pendingFrom": "2026-11-01",
      "charges": [],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": [],
      "skipCharges": [],
      "shows": {"2026-11": [], "2026-12": []}
    },
    {
      "name": "Oferta de dos cargos a 4,99 € y luego 15 €: pagado el 5 de noviembre y el 5 de diciembre sin pagar, pasa al 20 de octubre",
      "before": {"startsOn": "2026-11-05", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-10-20", "every": 1, "unit": "month"},
      "amount": 1500,
      "introAmount": 499,
      "introCharges": 2,
      "pendingFrom": "2026-11-01",
      "charges": [{"due": "2026-11-05", "status": "confirmed", "amount": -499}, {"due": "2026-12-05", "status": "pending", "amount": -499}],
      "reopenCharges": [],
      "openDays": ["2026-12-20"],
      "skipDays": ["2026-11-20"],
      "skipCharges": ["2026-12-05"],
      "amounts": {"2026-11-05": -499, "2026-11-20": -499, "2026-12-05": -499, "2026-12-20": -1500},
      "shows": {"2026-11": [["2026-11-05", "paid"]], "2026-12": [["2026-12-20", "overdue"]], "2027-01": [["2027-01-20", "scheduled"]]}
    },
    {
      "name": "Lo mismo, y vuelta al 5 de noviembre: el 5 de diciembre vuelve a estar pendiente con su importe, 4,99 €",
      "before": {"startsOn": "2026-10-20", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-11-05", "every": 1, "unit": "month"},
      "amount": 1500,
      "introAmount": 499,
      "introCharges": 2,
      "pendingFrom": "2026-11-01",
      "charges": [{"due": "2026-11-05", "status": "confirmed", "amount": -499}, {"due": "2026-11-20", "status": "skipped", "amount": -499}, {"due": "2026-12-05", "status": "skipped", "amount": -499}, {"due": "2026-12-20", "status": "pending", "amount": -1500}],
      "reopenCharges": ["2026-12-05"],
      "openDays": [],
      "skipDays": [],
      "skipCharges": ["2026-12-20"],
      "amounts": {"2026-12-05": -499, "2026-12-20": -1500},
      "shows": {"2026-11": [["2026-11-05", "paid"]], "2026-12": [["2026-12-05", "overdue"]], "2027-01": [["2027-01-05", "scheduled"]]}
    },
    {
      "name": "Con «Desde» el 1 de enero, después de hoy, del 28 al 10: el 28 de noviembre ya pasado no cuenta; el 28 de diciembre, que no había llegado, se muda al 10, vencido",
      "before": {"startsOn": "2026-11-28", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-11-10", "every": 1, "unit": "month"},
      "pendingFrom": "2027-01-01",
      "charges": [],
      "reopenCharges": [],
      "openDays": ["2026-12-10"],
      "skipDays": [],
      "skipCharges": [],
      "shows": {"2026-11": [["2026-11-10", "past"]], "2026-12": [["2026-12-10", "overdue"]], "2027-01": [["2027-01-10", "scheduled"]]}
    },
    {
      "name": "Sin archivar, sin cargos, del 28 al 10: el 28 de noviembre ya pasado y el 28 de diciembre se mudan al 10, vencidos",
      "before": {"startsOn": "2026-11-28", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-11-10", "every": 1, "unit": "month"},
      "pendingFrom": "2026-11-01",
      "charges": [],
      "reopenCharges": [],
      "openDays": ["2026-11-10", "2026-12-10"],
      "skipDays": [],
      "skipCharges": [],
      "shows": {"2026-11": [["2026-11-10", "overdue"]], "2026-12": [["2026-11-10", "overdue"], ["2026-12-10", "overdue"]]}
    },
    {
      "name": "Lo mismo, archivado: no se debía nada y no aparece nada",
      "before": {"startsOn": "2026-11-28", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-11-10", "every": 1, "unit": "month"},
      "archivedAt": "2026-12-15T10:00:00Z",
      "pendingFrom": "2026-11-01",
      "charges": [],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": [],
      "skipCharges": [],
      "shows": {"2026-11": [], "2026-12": []}
    },
    {
      "name": "Sin archivar, el 10 de diciembre por pagar, del 10 al 28: se salta el 10 y el 28 sale al llegar",
      "before": {"startsOn": "2026-11-10", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-11-28", "every": 1, "unit": "month"},
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2026-12-10", "status": "pending"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": [],
      "skipCharges": ["2026-12-10"],
      "shows": {"2026-11": [["2026-11-28", "past"]], "2026-12": [["2026-12-28", "scheduled"]]}
    },
    {
      "name": "Lo mismo, archivado: nadie apuntaría el 28, así que el 10 se queda por pagar",
      "before": {"startsOn": "2026-11-10", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-11-28", "every": 1, "unit": "month"},
      "archivedAt": "2026-12-15T10:00:00Z",
      "pendingFrom": "2026-12-01",
      "charges": [{"due": "2026-12-10", "status": "pending"}],
      "reopenCharges": [],
      "openDays": [],
      "skipDays": [],
      "skipCharges": [],
      "shows": {"2026-11": [], "2026-12": [["2026-12-10", "overdue"]]}
    },
    {
      "name": "Sin archivar, el 28 de noviembre por pagar, del 28 al 10: se muda al 10 de noviembre, y el 28 de diciembre al 10 de diciembre",
      "before": {"startsOn": "2026-11-28", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-11-10", "every": 1, "unit": "month"},
      "pendingFrom": "2026-11-01",
      "charges": [{"due": "2026-11-28", "status": "pending"}],
      "reopenCharges": [],
      "openDays": ["2026-11-10", "2026-12-10"],
      "skipDays": [],
      "skipCharges": ["2026-11-28"],
      "shows": {"2026-11": [["2026-11-10", "overdue"]], "2026-12": [["2026-11-10", "overdue"], ["2026-12-10", "overdue"]]}
    },
    {
      "name": "Lo mismo, archivado: el 28 de noviembre se muda al 10 de noviembre, que ya ha llegado; el 28 de diciembre no tenía cargo y no cuenta",
      "before": {"startsOn": "2026-11-28", "every": 1, "unit": "month"},
      "after": {"startsOn": "2026-11-10", "every": 1, "unit": "month"},
      "archivedAt": "2026-12-15T10:00:00Z",
      "pendingFrom": "2026-11-01",
      "charges": [{"due": "2026-11-28", "status": "pending"}],
      "reopenCharges": [],
      "openDays": ["2026-11-10"],
      "skipDays": [],
      "skipCharges": ["2026-11-28"],
      "shows": {"2026-11": [["2026-11-10", "overdue"]], "2026-12": [["2026-11-10", "overdue"]]}
    }
  ]
}$vector$::jsonb),
  '{}'::text[], 'los casos de day_change.json, contra la base');

-- Con sesión, signo y precio de oferta -------------------------------------------------------------------------
select pg_temp.hoy_del_servidor('2026-12-21');
select pg_temp.login('00000000-0000-0000-0000-00000000497a');
-- Una suscripción de 15 € con dos cargos de oferta a 4,99 €, y un ingreso de 20 €, los dos el día 5.
with s as (insert into public.recurring_series (household_id, name, kind, amount_minor, starts_on, intro_amount_minor, intro_charges,
                                                pending_from)
           values (pg_temp.id('hogar'), 'Música', 'subscription', 1500, '2026-10-05', 499, 2, '2026-12-01') returning id)
insert into ids select 'oferta', id from s;
with s as (insert into public.recurring_series (household_id, name, kind, amount_minor, starts_on, pending_from)
           values (pg_temp.id('hogar'), 'Nómina', 'income', 2000, '2026-11-05', '2026-12-01') returning id)
insert into ids select 'ingreso', id from s;
insert into public.recurring_charges (household_id, series_id, due_on, amount_minor) values
  (pg_temp.id('hogar'), pg_temp.id('oferta'), '2026-11-05', -499),
  (pg_temp.id('hogar'), pg_temp.id('oferta'), '2026-12-05', -1500),
  (pg_temp.id('hogar'), pg_temp.id('ingreso'), '2026-12-05', 2000);
select public.confirm_recurring_charge(
  (select id from public.recurring_charges where series_id = pg_temp.id('oferta') and due_on = '2026-11-05'),
  pg_temp.id('cuenta'), '2026-11-05', -499, null, 'Música');
update public.recurring_series set starts_on = '2026-10-20' where id = pg_temp.id('oferta');
update public.recurring_series set starts_on = '2026-11-20' where id = pg_temp.id('ingreso');
select pg_temp.logout();
select is(pg_temp.cargo('oferta', '2026-11-20'), 'skipped -499',
  'el día nuevo que tapa lo pagado se apunta saltado, con el precio de oferta de ese cargo');
select is(pg_temp.cargo('oferta', '2026-12-20'), 'pending -1500',
  'lo que estaba por pagar se muda a su día nuevo, ya con el precio normal');
select is(pg_temp.cargo('oferta', '2026-12-05'), 'skipped -1500', 'y el viejo se salta');
select is(pg_temp.cargo('ingreso', '2026-12-20'), 'pending 2000', 'un ingreso, en positivo');
select is(
  (select count(*)::int from public.recurring_charges
   where series_id = pg_temp.id('oferta') and created_by = '00000000-0000-0000-0000-00000000497a'),
  4, 'los cargos nuevos son de quien tiene el pago, y los ve');

-- Por la función que usan las apps -----------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000497a');
select lives_ok(
  $$ select public.update_recurring_series(s.id, s.updated_at, s.name, s.kind, s.amount_minor, s.account_id, s.category_id,
       s.every, s.unit, '2026-11-05', s.ends_on, s.remind_days_before, s.archived_at, s.intro_amount_minor, s.intro_charges,
       s.creates_pending, s.pending_from)
     from public.recurring_series s where s.id = pg_temp.id('ingreso') $$,
  'Ana vuelve a cambiar de día el ingreso desde la app');
select pg_temp.logout();
select is(pg_temp.cargos(pg_temp.id('ingreso')), '{"2026-12-05": "pending", "2026-12-20": "skipped"}'::jsonb,
  'y el servidor lo pone al día en el mismo guardado');

-- Todo o nada --------------------------------------------------------------------------------------------------
-- Si el disparador falla (aquí, una restricción que no deja saltar nada), el cambio de día no se guarda.
alter table public.recurring_charges add constraint prueba_sin_saltar check (status <> 'skipped') not valid;
select pg_temp.login('00000000-0000-0000-0000-00000000497a');
select throws_ok(
  $$ update public.recurring_series set starts_on = '2026-11-20' where id = pg_temp.id('ingreso') $$,
  '23514', null, 'si no se pueden poner al día los cargos, falla');
select pg_temp.logout();
alter table public.recurring_charges drop constraint prueba_sin_saltar;
select is(
  (select format('%s %s', s.starts_on, pg_temp.cargos(s.id)) from public.recurring_series s where s.id = pg_temp.id('ingreso')),
  '2026-11-05 {"2026-12-05": "pending", "2026-12-20": "skipped"}', 'y no se guarda nada: ni el día ni los cargos');

-- Otro hogar ---------------------------------------------------------------------------------------------------
select pg_temp.login('00000000-0000-0000-0000-00000000497b');
update public.recurring_series set starts_on = '2026-11-20' where id = pg_temp.id('ingreso');
select pg_temp.logout();
select is(
  (select format('%s %s', s.starts_on, pg_temp.cargos(s.id)) from public.recurring_series s where s.id = pg_temp.id('ingreso')),
  '2026-11-05 {"2026-12-05": "pending", "2026-12-20": "skipped"}', 'Bruno no cambia el pago de Ana ni sus cargos');

-- Permisos -----------------------------------------------------------------------------------------------------
-- Desde ORC-490, las piezas que solo calculan las pueden llamar las funciones que corren con los permisos de quien llama.
select is(
  (select string_agg(p.proname, ' ' order by p.proname) from pg_proc p
   where p.pronamespace = 'private'::regnamespace
     and p.proname in ('utc_today', 'recurrence_day', 'series_days', 'series_amount_on', 'period_start', 'period_end',
                       'close_before', 'day_change_target', 'change_recurring_day')
     and not has_function_privilege('authenticated', p.oid, 'execute')),
  'change_recurring_day', 'nadie puede llamar al disparador; las piezas de la regla solo calculan');
select is(
  (select prosecdef::text || ' ' || array_to_string(proconfig, ',') from pg_proc
   where oid = 'private.change_recurring_day()'::regprocedure),
  'true search_path=""', 'el disparador corre con los permisos de su dueño y sin search_path');

select * from finish();
rollback;
