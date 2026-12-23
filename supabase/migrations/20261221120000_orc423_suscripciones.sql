-- ORC-423: suscripciones.
--
-- La lista de suscripciones (ranking de más cara a más barata, ciclo, día de cobro y total al mes) sale de los pagos
-- fijos que ya existen: las filas de recurring_series con kind = 'subscription'. Nombre, importe, ciclo (every, unit),
-- día de cobro (starts_on), oferta inicial y fin ya están ahí, y la cuota al mes ya la calculan las dos apps con el
-- vector testdata/vectors/monthly_total.json. Decisión completa: docs/decisiones/suscripciones.md.
--
-- Lo único que faltaba es el icono de cada una (gimnasio, televisión, música…). Se añade a todos los pagos fijos, con
-- el mismo formato que el de metas y categorías, y se guarda con su propia función para no cambiar las funciones de
-- alta y cambio que ya usan las apps (rpc_escrituras.json). No cambia ninguna fila: el icono empieza vacío.

alter table public.recurring_series
  add column icon text check (char_length(icon) <= 40);

grant insert (icon), update (icon) on public.recurring_series to authenticated;

-- `seen` es el updated_at del pago fijo tal cual llegó del servidor (docs/decisiones/escrituras-idempotentes.md).
create function public.set_recurring_series_icon(
  series uuid,
  seen timestamptz,
  icon_name text
) returns setof public.recurring_series
language plpgsql
security invoker
set search_path = ''
as $$
begin
  return query
    update public.recurring_series r
    set icon = icon_name
    where r.id = series and r.updated_at = seen
    returning r.*;

  if not found then
    raise exception 'El pago fijo ha cambiado desde que se leyó' using errcode = 'STM05';
  end if;
end;
$$;

revoke all on function public.set_recurring_series_icon(uuid, timestamptz, text) from public, anon;
grant execute on function public.set_recurring_series_icon(uuid, timestamptz, text) to authenticated;
