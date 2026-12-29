-- ORC-529: la pareja de colores que elige cada persona, guardada en su perfil para que sea la misma en todos sus
-- dispositivos.
--
-- Decisión (contrato A, docs/decisiones/colores-de-la-cuenta.md): una columna de public.profiles, junto a theme. Valores:
-- original (la de serie, también para quien ya tiene cuenta) y chicle; cualquier otro se rechaza. Cada persona la cambia
-- solo en su fila (profiles_update). Los miembros de su hogar la pueden leer, como theme: no es un dato sensible.
--
-- Las apps de hoy leen el perfil por columnas con nombre y lo cambian columna a columna, así que la columna nueva no les
-- cambia nada. El valor de serie es fijo: las filas que ya existen pasan a original sin cambiar su significado.

alter table public.profiles
  add column color_pair text not null default 'original' check (color_pair in ('original', 'chicle'));

comment on column public.profiles.color_pair is
  'Pareja de colores de la app que eligió la persona: original (de serie) o chicle. ORC-529.';

-- Solo esta columna más: las demás siguen como estaban (display_name, avatar_url, theme, default_household_id).
grant update (color_pair) on public.profiles to authenticated;
