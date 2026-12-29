# Colores de la cuenta (ORC-529)

Decisión del dueño, 28 de diciembre: cada persona elige la pareja de colores de la app y es la misma en todos sus dispositivos («iguales en móvil y Mac»). Pantallas y textos en la página «Móvil · Colores» del diseño.

## Dónde se guarda

- **`public.profiles.color_pair`** (`text`, no nulo): `original`, la de serie, o `chicle`. Cualquier otro valor falla con `23514`. Quien ya tenía cuenta queda con `original`. La añade `20261228090000_orc529_pareja_de_colores.sql`.
- **Leer:** en la misma lectura del perfil propio, añadiendo `color_pair` a las columnas (`select=id,username,display_name,theme,default_household_id,color_pair`). Un valor que la app no conozca se trata como `original`.
- **Cambiar:** un `update` de la fila propia con solo esa columna (`PATCH /rest/v1/profiles?id=eq.<mi id>` con `{"color_pair": "chicle"}`). No hace falta mandar las demás.
- **Quién:** cada persona cambia solo la suya (`profiles_update`). Los miembros de su hogar la pueden leer, como `theme`: no es un dato sensible. Las personas de otros hogares no ven la fila.

Las apps de antes leen el perfil por columnas con nombre y no ven la columna nueva. Al borrar la cuenta se borra con el perfil.
