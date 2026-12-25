-- ORC-465: un cargo pagado lleva siempre el importe de su movimiento; al volver a «por pagar», el previsto.
--
-- Antes: al pagarlo a mano, confirm_recurring_charge guardaba en el cargo el importe pagado, pero al emparejarlo con un
-- movimiento que ya existía (update_recurring_charge) se quedaba el previsto. Pagos enseñaba «Pagado −45,00 €» con un
-- recibo de 46 €, y «Pagado» no sumaba lo que salió de la cuenta. Tampoco seguía al movimiento si después cambiaba su
-- importe, y tras «Deshacer» un pago por otro importe el recibo se quedaba con el pagado.
--
-- Ahora:
--   * expected_minor guarda el importe previsto del cargo. Lo pone la base: al crearlo, el que llega.
--   * Un cargo confirmado con su movimiento lleva el importe del movimiento, si tiene el mismo signo que el previsto
--     (un gasto pagado con un gasto); si no, el previsto. Vale al pagarlo a mano, al emparejarlo y si después cambia el
--     importe del movimiento.
--   * Al volver a «por pagar», recupera el previsto. Si cambia el importe de un cargo que está por pagar, el previsto
--     pasa a ser ese.
--   * Un cargo confirmado cuyo movimiento se borra se queda como está (eso es ORC-490).
--   * Al cambiar de día un pago de una vez ya pagado (ORC-447), el cargo del día nuevo se lleva el previsto del viejo.
--
-- Son disparadores y no cambios en cada función, para que valga con todas (también undo_recurring_charge, ORC-447) y con
-- las apps sin actualizar. Las apps leen columnas con nombre: la nueva no les llega. Decisión: docs/decisiones/pagos.md.
-- Comprobación previa, posterior y vuelta atrás: docs/operaciones/copias-y-vuelta-atras.md.

-- 1. El importe previsto ------------------------------------------------------------------------------------------

alter table public.recurring_charges add column expected_minor bigint;
comment on column public.recurring_charges.expected_minor is
  'Importe previsto del cargo, con signo. amount_minor es el del movimiento si está pagado; si no, este.';

-- Lo ya guardado: en lo emparejado es justo el previsto; en lo pagado a mano, el pagado (el previsto no se guardó).
-- Sin cambiar la versión de los cargos: nada de lo que leen las apps cambia, y cada dispositivo abierto vería una vez
-- «ha cambiado en otro dispositivo». La corrección de la sección 3 sí la cambia.
alter table public.recurring_charges disable trigger recurring_charges_updated_at;
update public.recurring_charges set expected_minor = amount_minor;
alter table public.recurring_charges enable trigger recurring_charges_updated_at;

alter table public.recurring_charges
  alter column expected_minor set not null,
  add constraint recurring_charges_expected_minor_check check (expected_minor <> 0);

-- 2. El cargo sigue a su movimiento ---------------------------------------------------------------------------------

-- Lee el importe del movimiento con los permisos de la función: el RLS de recurring_charges ya exige que el movimiento
-- sea de quien cambia el cargo, y aquí solo se lee el del cargo.
create function private.charge_amount()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  paid bigint;
begin
  if tg_op = 'INSERT' then
    new.expected_minor := coalesce(new.expected_minor, new.amount_minor);
  elsif new.status = 'pending' then
    if old.status = 'pending' then
      -- Un cargo por pagar que cambia de importe: ese es el previsto.
      new.expected_minor := new.amount_minor;
    else
      -- Vuelve a «por pagar»: lleva el previsto.
      new.amount_minor := new.expected_minor;
    end if;
  end if;

  if new.status = 'confirmed' and new.transaction_id is not null then
    -- Bloqueado: si otro dispositivo cambia a la vez el importe del movimiento, uno espera al otro. Sin esto, su disparador no
    -- vería aún el cargo enlazado y aquí se leería el importe de antes, sin que nada lo corrigiera después.
    select t.amount_minor into paid from public.transactions t where t.id = new.transaction_id for share;
    new.amount_minor := case when sign(paid) = sign(new.expected_minor) then paid else new.expected_minor end;
  end if;
  return new;
end;
$$;

revoke all on function private.charge_amount() from public, anon, authenticated;

create trigger recurring_charges_amount before insert or update on public.recurring_charges
  for each row execute function private.charge_amount();

-- Si cambia el importe de un movimiento, el cargo que paga cambia con él (por charge_amount).
create function private.charge_follows_movement()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  update public.recurring_charges c set amount_minor = new.amount_minor
  where c.transaction_id = new.id and c.status = 'confirmed' and c.amount_minor is distinct from new.amount_minor;
  return null;
end;
$$;

revoke all on function private.charge_follows_movement() from public, anon, authenticated;

create trigger transactions_charge_amount after update of amount_minor on public.transactions
  for each row when (old.amount_minor is distinct from new.amount_minor)
  execute function private.charge_follows_movement();

-- 3. Lo ya emparejado se corrige ----------------------------------------------------------------------------------

-- Pasa por charge_amount: lleva el importe de su movimiento si tiene el mismo signo.
update public.recurring_charges c set amount_minor = t.amount_minor
from public.transactions t
where t.id = c.transaction_id and c.status = 'confirmed'
  and c.amount_minor <> t.amount_minor and sign(c.amount_minor) = sign(t.amount_minor);

-- 4. Cambiar de día un pago de una vez ya pagado --------------------------------------------------------------------

-- La de 20261224090000_orc447_un_solo_paso.sql, con dos cambios: bloquea el movimiento antes que el cargo, y el cargo del día
-- nuevo se crea con el previsto del viejo y no con lo pagado, que charge_amount guardaría como previsto. Al confirmarlo a
-- continuación lleva el importe de su movimiento.
-- Corre con los permisos de quien llama, que no puede escribir expected_minor: por eso va en amount_minor.
create or replace function private.move_one_off_charge()
returns trigger
language plpgsql
security invoker
set search_path = ''
as $$
declare
  charge public.recurring_charges;
  movement uuid;
begin
  -- Primero el movimiento y después el cargo, como undo_recurring_charge y el disparador de transactions: al revés se
  -- bloquearían entre sí. Bloqueado, su importe no cambia hasta que el cargo nuevo lo haya leído (charge_amount).
  select c.transaction_id into movement from public.recurring_charges c
  where c.series_id = new.id and c.due_on = old.starts_on and c.status <> 'skipped';
  if movement is not null then
    perform 1 from public.transactions t where t.id = movement for share;
  end if;

  select c.* into charge from public.recurring_charges c
  where c.series_id = new.id and c.due_on = old.starts_on and c.status <> 'skipped'
  for update;
  -- Otro dispositivo lo enlazó con otro movimiento entre las dos lecturas: también se bloquea ese.
  if charge.transaction_id is distinct from movement and charge.transaction_id is not null then
    perform 1 from public.transactions t where t.id = charge.transaction_id for share;
  end if;

  if charge.status = 'confirmed' then
    insert into public.recurring_charges (household_id, series_id, due_on, amount_minor)
    values (new.household_id, new.id, new.starts_on, charge.expected_minor)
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
