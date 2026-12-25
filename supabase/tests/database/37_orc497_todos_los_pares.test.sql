-- ORC-497: la regla del cambio de día, contra la base y por fuerza bruta. Todos los pares de días de dos meses (o de
-- semanas), dos cambios seguidos, sin pagar, pagado y saltado, pidiendo confirmar y sin pedirlo. La misma prueba que
-- DayChangeTest.kt en Android. Y el borde de medianoche: con el día del servidor (UTC) uno antes o uno después que el del
-- teléfono, no se esconde nada. Datos inventados.
begin;
create extension if not exists pgtap with schema extensions;

select plan(6);

insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-00000000497c', 'carla497@savethemoney.invalid', '{"username":"carla497"}');

create function pg_temp.login(user_id uuid) returns void language sql as $$
  select set_config('role', 'authenticated', true),
         set_config('request.jwt.claims', json_build_object('sub', user_id, 'role', 'authenticated')::text, true);
$$;

create function pg_temp.logout() returns void language sql as $$
  select set_config('role', 'postgres', true),
         set_config('request.jwt.claims', '', true);
$$;

create temp table hogar (id uuid) on commit drop;
grant select, insert on hogar to authenticated;
select pg_temp.login('00000000-0000-0000-0000-00000000497c');
insert into hogar select id from public.create_household('Casa de Carla 497');
select pg_temp.logout();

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

-- Lo que apunta la app al cargar: los cargos que han llegado y piden confirmarse (PendingCharges.missing).
create function pg_temp.sincroniza(serie uuid, hoy date) returns void language plpgsql as $$
declare
  s public.recurring_series;
begin
  select * into s from public.recurring_series where id = serie;
  if s.archived_at is not null or not s.creates_pending then
    return;
  end if;
  insert into public.recurring_charges (household_id, series_id, due_on, amount_minor, created_by)
  select s.household_id, s.id, d, private.series_amount_on(s, d), s.created_by
  from private.series_days(s, greatest(s.starts_on, s.pending_from, hoy - 62), hoy) d
  on conflict (series_id, due_on) do nothing;
end;
$$;

-- Lo que sale en Pagos entre dos días: cargos pendientes y días sin cargo que no han llegado o piden confirmarse. Si la serie no
-- pide confirmar, también los ya pasados, que salen «Sin confirmar».
create function pg_temp.abiertos(s public.recurring_series, ch jsonb, p date, q date, hoy date) returns date[] language sql as $$
  select coalesce(array_agg(x.d order by x.d), '{}') from (
    select key::date as d from jsonb_each_text(ch) where value = 'pending' and key::date between p and q
    union all
    select d from private.series_days(s, p, q) d
    where not ch ? d::text
      and (d >= hoy
           or (s.archived_at is null and s.creates_pending and d >= greatest(s.starts_on, s.pending_from, hoy - 62))
           or (s.archived_at is null and not s.creates_pending and d >= greatest(s.starts_on, hoy - 62)))
  ) x
$$;

-- Por fuerza bruta: todos los pares de días, dos cambios seguidos, sin pagar, pagado y saltado, pidiendo confirmar y sin pedirlo.
-- Después de cada cambio, en cada periodo: lo que tenía algo por pagar lo sigue enseñando (si tiene día nuevo o se queda el
-- viejo), nunca enseña dos, y si ya está pagado no enseña ninguno. Con «desfase», el servidor va ese número de días por
-- delante o por detrás del teléfono, y solo se mira que no se esconda nada.
create function pg_temp.fuerza_bruta(hogar uuid, quien uuid, cada integer, unidad public.recurrence_unit, dias date[],
                                     hoyes date[], desdes date[], desfase integer default 0,
                                     pides boolean[] default array[true, false])
returns text[] language plpgsql as $$
declare
  malos text[] := '{}';
  hoy date;
  desde date;
  a date;
  b date;
  c date;
  pide boolean;
  est text;
  cadena date[];
  sid uuid;
  s public.recurring_series;
  s_antes public.recurring_series;
  ch jsonb;
  antes jsonb;
  ultimo date;
  i integer;
  p date;
  q date;
  ab date[];
  de date[];
  pagado boolean;
  habia boolean;
  caso text;
  fin date;
  ab_todo date[];
  de_todo date[];
  dias_nuevos date[];
  pagados date[];
  con_cargo date[];
begin
  foreach hoy in array hoyes loop
    perform pg_temp.hoy_del_servidor(hoy + desfase);
    foreach desde in array desdes loop
      foreach a in array dias loop
        foreach b in array dias loop
          foreach c in array dias loop
            continue when a = b or b = c;
            cadena := array[a, b, c];
            foreach pide in array pides loop
              foreach est in array case when pide then array['pending', 'confirmed', 'skipped']
                                        else array['ninguno', 'pending', 'confirmed', 'skipped'] end loop
                insert into public.recurring_series (household_id, name, kind, amount_minor, every, unit, starts_on,
                                                     pending_from, creates_pending, created_by)
                values (hogar, 'Pago', 'essential', 1000, cada, unidad, a, desde, pide, quien)
                returning * into s;
                sid := s.id;
                perform pg_temp.sincroniza(sid, hoy);
                ultimo := null;
                if pide and est <> 'pending' then
                  select max(due_on) into ultimo from public.recurring_charges where series_id = sid and status = 'pending';
                  if ultimo is not null then
                    update public.recurring_charges set status = est where series_id = sid and due_on = ultimo;
                  end if;
                elsif not pide and est <> 'ninguno' then
                  -- Sin pedir confirmar, el cargo lo apunta quien lo paga, lo salta o lo pedía antes.
                  select max(d) into ultimo from private.series_days(s, a, hoy) d;
                  if ultimo is not null then
                    insert into public.recurring_charges (household_id, series_id, due_on, amount_minor, status, created_by)
                    values (hogar, sid, ultimo, -1000, est, quien);
                  end if;
                end if;
                if ultimo is not null or est = 'ninguno' or (pide and est = 'pending') then
                  for i in 2..3 loop
                    select * into s_antes from public.recurring_series where id = sid;
                    antes := pg_temp.cargos(sid);
                    update public.recurring_series set starts_on = cadena[i] where id = sid;
                    perform pg_temp.sincroniza(sid, hoy);
                    select * into s from public.recurring_series where id = sid;
                    ch := pg_temp.cargos(sid);
                    p := private.period_start(least(a, b, c), unidad);
                    fin := private.period_end(private.period_start(hoy + 62, unidad), unidad);
                    -- Una vez por cambio, y por periodo solo se filtra.
                    ab_todo := pg_temp.abiertos(s_antes, antes, p, fin, hoy);
                    de_todo := pg_temp.abiertos(s, ch, p, fin, hoy);
                    dias_nuevos := array(select private.series_days(s, p, fin));
                    pagados := array(select key::date from jsonb_each_text(ch) where value = 'confirmed');
                    con_cargo := array(select key::date from jsonb_each_text(antes));
                    while p <= hoy + 62 loop
                      q := private.period_end(p, unidad);
                      ab := array(select d from unnest(ab_todo) d where d between p and q);
                      de := array(select d from unnest(de_todo) d where d between p and q);
                      pagado := exists (select 1 from unnest(pagados) d where d between p and q);
                      habia := exists (select 1 from unnest(ab) d where d = any (con_cargo))
                               or exists (select 1 from unnest(dias_nuevos) d where d between p and q);
                      if (cardinality(ab) > 0 and habia and cardinality(de) = 0 and not pagado)
                         or (desfase = 0 and cardinality(de) > greatest(1, cardinality(ab)))
                         or (desfase = 0 and pagado and cardinality(de) > 0 and cardinality(ab) = 0) then
                        caso := format('cada %s %s, hoy %s (servidor %s), desde %s, %s, pide %s, %s, periodo %s: antes %s, después %s',
                                       cada, unidad, hoy, hoy + desfase, desde, array_to_string(cadena[1:i], ' -> '), pide, est,
                                       p, ab, de);
                        if cardinality(ab) > 0 and habia and cardinality(de) = 0 and not pagado then
                          malos := malos || ('escondido: ' || caso);
                        end if;
                        if desfase = 0 and cardinality(de) > greatest(1, cardinality(ab)) then
                          malos := malos || ('doble: ' || caso);
                        end if;
                        if desfase = 0 and pagado and cardinality(de) > 0 and cardinality(ab) = 0 then
                          malos := malos || ('pagado y sale: ' || caso);
                        end if;
                      end if;
                      p := q + 1;
                    end loop;
                  end loop;
                end if;
                delete from public.recurring_series where id = sid;
              end loop;
            end loop;
          end loop;
        end loop;
      end loop;
    end loop;
  end loop;
  return malos;
end;
$$;
create function pg_temp.prueba(cada integer, unidad public.recurrence_unit, dias date[], hoyes date[], desdes date[],
                               desfase integer, pides boolean[]) returns text[] language sql as $$
  select (pg_temp.fuerza_bruta((select id from hogar), '00000000-0000-0000-0000-00000000497c', cada, unidad, dias, hoyes,
                               desdes, desfase, pides))[1:3]
$$;

do $$ begin raise notice 'Fuerza bruta del cambio de día: empieza a las %', clock_timestamp(); end $$;

-- Ocho días de dos meses (o seis de dos semanas y media), que cubren principio, mitad y final de periodo. En los mensuales, el 2,
-- el 13, el 28 y el último del mes: el 30 de noviembre y el 31 de diciembre, para que un pago que pasa al 31 caiga el 30 en un mes
-- de 30 días. La misma prueba con más días y más «hoy» y «Desde» está en DayChangeTest.kt; aquí, contra la base, cada caso cuesta
-- unos milisegundos.
create function pg_temp.dias_del_mes() returns date[] language sql as $$
  select array(select d from unnest(array[11, 12]) m,
                 lateral (select make_date(2026, m, x) from unnest(array[2, 13, 28]) x
                          union all select (make_date(2026, m, 1) + interval '1 month - 1 day')::date) y(d)
               order by 1)
$$;
select is(pg_temp.prueba(1, 'month', pg_temp.dias_del_mes(),
                         array['2026-12-10', '2026-12-21']::date[], array['2026-11-15', '2026-12-01']::date[], 0, array[true]),
  '{}'::text[], 'mensual, pidiendo confirmar: nada se esconde, nada sale dos veces y lo pagado no vuelve a salir');
-- Sin pedir confirmar, «Desde» no cambia nada.
select is(pg_temp.prueba(1, 'month', pg_temp.dias_del_mes(),
                         array['2026-12-10', '2026-12-21']::date[], array['2026-12-01']::date[], 0, array[false]),
  '{}'::text[], 'mensual, sin pedir confirmar: lo que salía «Sin confirmar» sigue saliendo');
select is(pg_temp.prueba(1, 'week', array(select '2026-12-07'::date + i from unnest(array[0, 3, 6, 7, 10, 14]) i order by 1),
                         array['2026-12-16', '2026-12-21']::date[], array['2026-12-01', '2026-12-10']::date[], 0, array[true]),
  '{}'::text[], 'semanal, pidiendo confirmar');
select is(pg_temp.prueba(1, 'week', array(select '2026-12-07'::date + i from unnest(array[0, 3, 6, 7, 10, 14]) i order by 1),
                         array['2026-12-16', '2026-12-21']::date[], array['2026-12-01']::date[], 0, array[false]),
  '{}'::text[], 'semanal, sin pedir confirmar');
select is(
  (select array_agg(m) from unnest(array[-1, 1]) desfase,
     lateral unnest(pg_temp.prueba(1, 'month', array['2026-11-21', '2026-12-20', '2026-12-21', '2026-12-22']::date[],
                                   array['2026-12-21']::date[], array['2026-12-01']::date[], desfase, array[true, false])) m),
  null, 'medianoche, mensual: con el servidor un día antes o después, no se esconde nada');
select is(
  (select array_agg(m) from unnest(array[-1, 1]) desfase,
     lateral unnest(pg_temp.prueba(1, 'week', array['2026-12-14', '2026-12-20', '2026-12-21', '2026-12-22']::date[],
                                   array['2026-12-21']::date[], array['2026-12-01']::date[], desfase, array[true, false])) m),
  null, 'medianoche, semanal');

do $$ begin raise notice 'Fuerza bruta del cambio de día: acaba a las %', clock_timestamp(); end $$;

select * from finish();
rollback;
