-- Patrimonio con inversiones: qué incluye el saldo de una cuenta de tipo «Inversión».
--
-- Regla decidida por el dueño el 2026-12-21 (docs/decisiones/patrimonio-con-inversiones.md): el patrimonio suma la
-- cartera, y para no contar dos veces el dinero de un bróker cada cuenta de tipo «Inversión» guarda qué incluye su saldo:
--
--   * null          -> sin contestar: se trata como «todo» y la app lo pregunta;
--   * 'cash'        -> solo el efectivo sin invertir: suman el saldo y la cartera;
--   * 'everything'  -> todo, también lo invertido: el saldo no suma; suma la cartera.
--
-- Va en el servidor para que el móvil y el Mac den la misma cifra. Las cuentas que ya existen quedan sin contestar:
-- la columna nueva es nula y no se cambia ninguna fila. En las cuentas de otro tipo no se mira.

alter table public.accounts
  add column balance_includes text check (balance_includes in ('cash', 'everything'));

comment on column public.accounts.balance_includes is
  'Solo en cuentas de tipo investment: qué incluye su saldo (cash, everything). Nulo = sin contestar.';

-- Se cambia con su función (también «Deshacer», que la deja otra vez a null).
grant update (balance_includes) on public.accounts to authenticated;

-- `seen` es el updated_at de la cuenta tal cual llegó del servidor (docs/decisiones/escrituras-idempotentes.md).
create function public.set_account_balance_includes(
  account uuid,
  seen timestamptz,
  includes text
) returns setof public.accounts
language plpgsql
security invoker
set search_path = ''
as $$
declare
  current_kind public.account_kind;
begin
  select a.kind into current_kind from public.accounts a where a.id = account;
  if found and current_kind <> 'investment' then
    raise exception 'Solo las cuentas de tipo inversión dicen qué incluye su saldo' using errcode = '23514';
  end if;

  return query
    update public.accounts a
    set balance_includes = includes
    where a.id = account and a.updated_at = seen
    returning a.*;

  -- Sin fila: ha cambiado desde que se leyó, se ha borrado o no es de quien llama (el RLS no la deja ver).
  if not found then
    raise exception 'La cuenta ha cambiado desde que se leyó' using errcode = 'STM05';
  end if;
end;
$$;

revoke all on function public.set_account_balance_includes(uuid, timestamptz, text) from public, anon;
grant execute on function public.set_account_balance_includes(uuid, timestamptz, text) to authenticated;

-- Solo las cuentas de tipo inversión guardan la respuesta. También si se cambia la fila directamente o si
-- update_account cambia el tipo: al dejar de ser de inversión, la respuesta se borra.
create function private.balance_includes_only_investment()
returns trigger
language plpgsql
security invoker
set search_path = ''
as $$
begin
  if new.kind <> 'investment' then
    new.balance_includes := null;
  end if;
  return new;
end;
$$;

revoke all on function private.balance_includes_only_investment() from public, anon, authenticated;

create trigger accounts_balance_includes_only_investment
  before insert or update of kind, balance_includes on public.accounts
  for each row execute function private.balance_includes_only_investment();
