-- ORC-447: tres cosas que las apps hacían en varias llamadas y que a medias dejaban un gasto apuntado dos veces o dos
-- paneles iguales. Cada una pasa a ser una sola transacción.
--
--   1. undo_recurring_charge: «Deshacer» un pago. Suelta el cargo y borra su movimiento.
--   2. Cambiar de día un pago de una vez: su cargo cambia con él (un trigger, como en ORC-75, para que valga con
--      update_recurring_series y con las apps que aún lo hacen por su cuenta). Con una función aparte quedaría un
--      momento en el que otro dispositivo ve el pago en su día nuevo, por pagar, y lo paga otra vez.
--   3. create_first_dashboard: el primer panel, solo si la persona no tiene ninguno en ese hogar.
--
-- Todo corre con los permisos de quien llama: el RLS sigue decidiendo qué se ve y qué se cambia. No cambia ninguna fila
-- existente. Decisiones: docs/decisiones/pagos.md y docs/decisiones/paneles.md.

-- 1. Deshacer un pago ---------------------------------------------------------------------------------------------

-- La inversa de confirm_recurring_charge. Recibe el movimiento, no el cargo: el pago puede haber cambiado de día en otro
-- dispositivo, y entonces lo tiene otro cargo. Devuelve el cargo, ya pendiente.
--   * Si el movimiento ya no existe (se repite la petición, o lo borró otro dispositivo) no hace nada y no devuelve filas.
--   * Si existe pero ningún cargo lo tiene, no se borra: STM05.
create function public.undo_recurring_charge(movement uuid)
returns setof public.recurring_charges
language plpgsql
security invoker
set search_path = ''
as $$
begin
  -- Primero el movimiento y después el cargo, en el mismo orden que un borrado directo (el `on delete set null` del cargo).
  perform 1 from public.transactions t where t.id = movement for update;
  if not found then
    return;
  end if;

  return query
    update public.recurring_charges c
    set status = 'pending', transaction_id = null
    where c.transaction_id = movement
    returning c.*;
  if not found then
    raise exception 'El pago ha cambiado desde que se leyó' using errcode = 'STM05';
  end if;

  delete from public.transactions t where t.id = movement;
end;
$$;

revoke all on function public.undo_recurring_charge(uuid) from public, anon;
grant execute on function public.undo_recurring_charge(uuid) to authenticated;

-- 2. Cambiar de día un pago de una vez --------------------------------------------------------------------------------

-- Lo pagado sigue pagado en el día nuevo, con su mismo movimiento y su importe. El cargo del día anterior se queda saltado:
-- así un dispositivo que aún no ha leído el cambio no puede volver a crearlo ni pagarlo.
create function private.move_one_off_charge()
returns trigger
language plpgsql
security invoker
set search_path = ''
as $$
declare
  charge public.recurring_charges;
begin
  select c.* into charge from public.recurring_charges c
  where c.series_id = new.id and c.due_on = old.starts_on and c.status <> 'skipped'
  for update;

  if charge.status = 'confirmed' then
    insert into public.recurring_charges (household_id, series_id, due_on, amount_minor)
    values (new.household_id, new.id, new.starts_on, charge.amount_minor)
    on conflict (series_id, due_on) do nothing;

    update public.recurring_charges c
    set status = 'confirmed', transaction_id = charge.transaction_id, amount_minor = charge.amount_minor
    where c.series_id = new.id and c.due_on = new.starts_on and c.status <> 'confirmed';
    -- El día nuevo ya tenía otro pago, de cuando la serie se repetía: son dos pagos de verdad y se quedan los dos.
    if not found then
      return null;
    end if;
  else
    -- Sin pagar: el cargo del día nuevo lo crea la app cuando toca, con el importe de ahora. Uno saltado lo impediría.
    delete from public.recurring_charges c
    where c.series_id = new.id and c.due_on = new.starts_on and c.status = 'skipped';
  end if;

  update public.recurring_charges c
  set status = 'skipped', transaction_id = null
  where c.id = charge.id;
  return null;
end;
$$;

revoke all on function private.move_one_off_charge() from public, anon, authenticated;

create trigger recurring_series_move_one_off
  after update of starts_on, ends_on on public.recurring_series
  for each row
  when (old.ends_on = old.starts_on and new.ends_on = new.starts_on and new.starts_on <> old.starts_on)
  execute function private.move_one_off_charge();

-- 3. El primer panel ----------------------------------------------------------------------------------------------

-- Crea el panel solo si quien llama no tiene ninguno en ese hogar. Si ya tiene, devuelve el primero sin tocarlo: la app sabe
-- por el identificador si es el suyo o el de otro dispositivo.
create function public.create_first_dashboard(
  dashboard uuid,
  household uuid,
  label text,
  widgets jsonb default '[]'::jsonb
) returns setof public.dashboards
language plpgsql
security invoker
set search_path = ''
as $$
begin
  -- Una llamada a la vez por persona y hogar: dos a la vez verían las dos que no hay ninguno.
  perform pg_advisory_xact_lock(hashtext('create_first_dashboard'), hashtext(household::text || auth.uid()::text));

  return query
    select d.* from public.dashboards d
    where d.household_id = household and d.created_by = auth.uid()
    order by d.position, d.created_at
    limit 1;
  if not found then
    return query select * from public.create_dashboard(dashboard, household, label, 0::smallint, widgets);
  end if;
end;
$$;

revoke all on function public.create_first_dashboard(uuid, uuid, text, jsonb) from public, anon;
grant execute on function public.create_first_dashboard(uuid, uuid, text, jsonb) to authenticated;
