# Paneles y módulos por persona (ORC-421)

Estado: servidor hecho (`20261221090000_orc421_paneles.sql`, pruebas en `28_orc421_paneles.test.sql`). iPhone y Mac lo usan (ORC-425), con diez tarjetas: `total_balance`, `payments`, `budget`, `cards`, `loans`, `compare`, `savings`, `savings_pot`, `savings_turns` y `subscriptions`; el resto son de ORC-427. Android lo hace en ORC-426.

## Qué se guarda

- **Panel** (`dashboards`): nombre (de 1 a 24 letras) y posición en «Mis paneles». Cada persona tiene los que quiera.
- **Módulo** (`dashboard_widgets`): a qué panel pertenece, tipo, tamaño (`1x1`, `2x1` o `2x2`), posición dentro del panel y unos ajustes pequeños (`settings`, un objeto JSON de hasta 2 KB; por ejemplo, qué meta enseña). Hasta 50 por panel.
- Se guarda **el orden, no coordenadas**. Cada pantalla coloca los módulos en su rejilla siguiendo ese orden: dos columnas en el móvil, más en el Mac. Así el mismo panel vale en los dos sin guardar dos disposiciones.
- Qué panel está abierto es de cada dispositivo y no se guarda en el servidor.

## Quién lo ve

Como todo desde la privacidad por usuario: un panel y sus módulos sólo los ve y los cambia quien los creó. Otro miembro del hogar no los ve, tampoco el propietario. Un módulo sólo puede ir en un panel propio del mismo hogar.

## Cómo escriben las apps

Siguen [escrituras-idempotentes.md](escrituras-idempotentes.md):

| Para | Función | Notas |
| --- | --- | --- |
| Crear un panel (vacío, desde una plantilla o como copia) | `create_dashboard(dashboard, household, label, place, widgets)` | El panel y sus módulos en una sola transacción. Repetirlo devuelve lo guardado sin tocar los módulos; con otro nombre u otro hogar, `STM01`. |
| Crear el primero (ORC-447; iPhone y Mac aún no la usan) | `create_first_dashboard(dashboard, household, label, widgets)` | Solo si la persona no tiene ninguno en ese hogar; si tiene, devuelve el primero sin tocarlo. |
| Renombrar o mover en «Mis paneles» | `update_dashboard(dashboard, seen, label, place)` | `place` nulo deja la posición. `STM05` si cambió. |
| Añadir, quitar, reordenar o cambiar el tamaño | `save_dashboard_widgets(dashboard, seen, widgets)` | Sustituye la lista entera. `STM05` si otro dispositivo guardó antes: la app recarga y avisa. |
| Pasar un módulo a otro panel | `save_dashboard_widgets` del panel de destino con el módulo dentro | El módulo sale del panel de origen, que cambia de versión. |
| Borrar un panel | `delete` directo | Se llevan sus módulos. |

`widgets` es una lista en orden: `[{"id": "…", "kind": "loans", "size": "2x1", "settings": {}}, …]`. Sin `settings`, o con `"settings": null`, se guarda `{}`. El identificador de cada módulo lo elige la app y se conserva al moverlo.

Las claves de las tres funciones están en `testdata/vectors/rpc_paneles.json`, y las reglas de la rejilla (colocar y mover), en `dashboard_grid.json`. Los leen las pruebas de las dos plataformas.

## En las apps

- **Editar:** los cambios se quedan en el dispositivo hasta «Listo», que guarda la lista entera de una vez; salir del panel, pasar la app a segundo plano o cerrarla con ⌘Q guarda igual. En Mac, el menú y los atajos de una tarjeta guardan sin entrar en la edición, y «Quitar del panel» se puede deshacer desde el aviso o con ⌘Z.
- **Pasar una tarjeta a otro panel** se guarda al momento. Android dice en qué panel está y deja deshacerlo mientras se ve el aviso: vuelve a su puesto del panel de antes. Si otro dispositivo ha cambiado las tarjetas de alguno de los dos, no se deshace y lo dice. En iPhone y Mac está pendiente.
- **Si no se guarda:** el cambio se sigue viendo, el panel dice «Cambios sin guardar» y deja reintentar. No sobrevive a cerrar la app.
- **Lo no guardado de un panel que ya no está** (otro dispositivo lo borró, o creó los suyos y el de partida sobra): se descarta y se avisa.
- **Qué panel estaba abierto** se recuerda en cada dispositivo y se borra al cerrar sesión y al borrar la cuenta. En iPhone y Mac, también al entrar otra cuenta.
- **`STM05` o `STM01`:** se recarga. Si lo que hay en el servidor es justo lo que se mandó (se perdió la respuesta), está guardado; si no, el cambio se descarta y se avisa.
- **Sin la migración aplicada** (`PGRST205`, `PGRST202`, `42P01` o `42883`): se ve y se edita el panel de partida, y al guardar dice que todavía no se puede. No bloquea nada más.
- **Si los paneles no llegan** por otra causa: se ve el de partida sin poder editarlo, porque puede haber otros guardados.
- **Más de dos tarjetas de contraste** en un panel: la tercera sale en blanco. Es cómo se pinta, no se guarda.
- **Borrar un panel** (aprobado el 2026-12-23): siempre pide confirmación, no borra datos y nunca deja sin paneles: el último no se puede borrar. Si era el abierto, se abre el primero de la lista. Si falla, el diálogo sigue abierto y deja reintentar.

## Tipos de módulo

El servidor sólo exige un nombre corto en minúsculas: la lista la llevan las apps, para no necesitar una migración por cada módulo nuevo. Nombres previstos según el diseño: `total_balance`, `payments`, `loans`, `subscriptions`, `savings`, `goal`, `compare`, `weekly_spending`, `budget`, `cards`, `net_worth`, `assistant`.

Una app que recibe un tipo que no conoce **lo salta** sin fallar y sin borrarlo: puede haberlo creado una versión más nueva en otro dispositivo. Al guardar la disposición, lo conserva en la lista.

## Primer uso

Nadie tiene paneles al principio. La app enseña el panel de partida sin guardarlo, y sólo lo crea en el servidor cuando la persona lo cambia. Quien ha borrado todos los suyos vuelve a ver el de partida, igual.

Android lo crea con `create_first_dashboard`: aunque dos dispositivos guarden a la vez, sólo queda un «Diario». El segundo lee el del otro, descarta su cambio y avisa. Al crear un panel nuevo, si el otro se ha adelantado, el de partida no se guarda y se crea sólo el nuevo.

iPhone y Mac vuelven a mirar si hay alguno y llaman a `create_dashboard`: si dos dispositivos guardan en el mismo instante aún pueden salir dos, y uno se borra a mano. Lo cierra usar la misma función.

## Al salir del hogar o empezar de cero

- **Salir, ser quitado o borrar la cuenta:** se borran como el resto de datos ([SECURITY.md](../../SECURITY.md#qué-pasa-con-tus-datos-al-dejar-un-hogar)). Desde esta migración, `private.purge_member_data` borra además cualquier otra tabla de `public` con `household_id` y `created_by`, para que una tabla nueva no se quede con datos de quien ya no es miembro. La prueba `28_orc421_paneles.test.sql` falla si una tabla de `public` con `household_id` no tiene RLS, o si una con `household_id` y `created_by` no limita su borrado a lo propio (`is_mine`): así, añadir una tabla obliga a decidir.
- **Empezar de cero:** los paneles se quedan (confirmado por el coordinador del rediseño el 2026-12-21). Son cómo quiere ver la app, no datos; un módulo que enseñaba algo borrado sale vacío.
