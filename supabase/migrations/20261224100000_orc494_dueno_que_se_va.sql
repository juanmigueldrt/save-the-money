-- ORC-494: una cuenta o un activo a nombre de quien ya no está en el hogar se puede seguir cambiando.
--
-- Antes: accounts_update y holdings_update (20261115000000_privacidad_por_usuario.sql) exigen que owner_id sea
-- nulo o de un miembro, y al salir alguien nadie lo quitaba de las filas de los demás. Quien apuntó la cuenta o
-- el activo ya no podía editarlo, archivarlo ni ponerle precio. Hasta ahora se arreglaba eligiendo otro dueño en
-- el formulario; ORC-448 quita ese campo de las apps.
--
-- Ahora, al salir o ser quitado alguien, las cuentas y los activos de los demás que estaban a su nombre se
-- quedan sin dueño (nulo). Lo suyo no se toca: al salir se borra, y si lo quitan lo guarda el plazo de
-- 30 días (ORC-56). Una vez, lo mismo con las filas que ya están así.
--
-- owner_id no decide quién ve los datos (eso es created_by), así que esto no cambia quién ve qué. Cambia
-- updated_at de esas filas: una app con la versión de antes recibe STM05, vuelve a leer y sigue.

-- 1. Al salir o ser quitado ------------------------------------------------------------------------

-- Lo mismo que en ORC-59 (20261127120000_orc59_hogar_sin_dueno.sql), más quitar el dueño de las filas de los demás.
create or replace function private.on_member_deleted()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  -- Se está borrando el hogar entero: sus filas caen por las claves foráneas.
  if not exists (select 1 from public.households h where h.id = old.household_id) then
    return null;
  end if;

  -- Ya no es del hogar: lo de los demás a su nombre se queda sin dueño, o nadie podría volver a cambiarlo.
  update public.accounts a set owner_id = null
  where a.household_id = old.household_id and a.owner_id = old.user_id and a.created_by is distinct from old.user_id;
  update public.holdings h set owner_id = null
  where h.household_id = old.household_id and h.owner_id = old.user_id and h.created_by is distinct from old.user_id;

  if not exists (select 1 from auth.users u where u.id = old.user_id) then
    -- Se está borrando el usuario: sus filas caen por created_by. Si era el dueño, el hogar pasa al miembro
    -- más antiguo, para que no se quede sin nadie que pueda gestionarlo.
    if old.role = 'owner' then
      update public.household_members m set role = 'owner'
      where m.id = (
        select o.id from public.household_members o
        where o.household_id = old.household_id
        order by o.created_at, o.id
        limit 1);
    end if;
  elsif old.user_id = (select auth.uid()) then
    -- Sale por su cuenta.
    perform private.purge_member_data(old.household_id, old.user_id);
    delete from private.removed_members where household_id = old.household_id and user_id = old.user_id;
  else
    -- Lo quita otro: el dueño desde la app, o alguien desde el panel (sin sesión). Empieza el plazo.
    insert into private.removed_members (household_id, user_id)
    values (old.household_id, old.user_id)
    on conflict (household_id, user_id) do update set removed_at = now();
  end if;

  -- Sin miembros no queda nadie que pueda invitar, y quien entrara lo haría en un hogar sin dueño
  -- (puede seguir existiendo unos días por el plazo de alguien): sus invitaciones dejan de valer.
  if not exists (select 1 from public.household_members m where m.household_id = old.household_id) then
    update public.household_invites i set status = 'revoked'
    where i.household_id = old.household_id and i.status = 'pending';
  end if;

  perform private.delete_household_if_empty(old.household_id);
  return null;
end;
$$;

revoke all on function private.on_member_deleted() from public, anon, authenticated;

-- 2. Las filas que ya están así --------------------------------------------------------------------

-- A nombre de alguien que ya no es miembro de ese hogar, y creadas por otra persona. Comprobación previa y
-- posterior en docs/operaciones/copias-y-vuelta-atras.md.
update public.accounts a set owner_id = null
where a.owner_id is not null
  and a.created_by is distinct from a.owner_id
  and not exists (select 1 from public.household_members m where m.household_id = a.household_id and m.user_id = a.owner_id);

update public.holdings h set owner_id = null
where h.owner_id is not null
  and h.created_by is distinct from h.owner_id
  and not exists (select 1 from public.household_members m where m.household_id = h.household_id and m.user_id = h.owner_id);
