# Copias de seguridad y vuelta atrás de migraciones

Estado: copia y restauración **probadas en local** con datos inventados; **sin probar en un
proyecto real de Supabase** (ver «Prueba pendiente»).
Ticket: ORC-73. Documentación de Supabase consultada el 26-11-2026:
[Database Backups](https://supabase.com/docs/guides/platform/backups),
[Backup and Restore using the CLI](https://supabase.com/docs/guides/platform/migrating-within-supabase/backup-restore),
[`supabase db push`](https://supabase.com/docs/reference/cli/supabase-db-push),
[`supabase migration list`](https://supabase.com/docs/reference/cli/supabase-migration-list).

> El repositorio es público y la base guarda datos financieros privados. Un volcado con datos
> (`--data-only`, o un volcado completo) **nunca** se sube al repositorio, a un artefacto o caché
> de GitHub Actions, a un log ni a un issue. Se guarda sólo en un disco cifrado y se borra al
> terminar. Un volcado sólo de esquema no tiene filas y sí se puede compartir.

## Qué copias hay

Según la documentación de Supabase:

| Plan | Copia automática | Cuánto tiempo |
| --- | --- | --- |
| Free | Ninguna. Supabase recomienda hacer volcados propios con `supabase db dump`. | — |
| Pro | Diaria (física) | 7 días |
| Team | Diaria | 14 días |
| Enterprise | Diaria | 30 días |
| PITR (complemento de pago, Pro o superior, necesita cómputo Small o mayor) | Continua; sustituye a la diaria | 7, 14 o 28 días |

- Las copias diarias se ven y se restauran en el panel: **Database > Backups**. Restaurar
  sobrescribe el proyecto entero y lo deja sin servicio mientras dura.
- Las copias no incluyen los ficheros de Storage (esta app no los usa) ni las contraseñas de roles
  propios (esta app no tiene).
- Borrar el proyecto borra también sus copias.

Qué plan tiene el proyecto real no está en el repositorio: lo confirma el dueño (ver «Necesita el
dueño»).

## Qué hace el despliegue (`.github/workflows/deploy-db.yml`)

1. Job `revisar`, **antes** de la aprobación: lista los ficheros de `supabase/migrations` que trae
   el push (nuevos `A`, cambiados `M`, borrados `D`) en el resumen de la ejecución. No usa secretos
   ni se conecta al proyecto. Avisa si se cambia o borra una migración existente: una migración ya
   aplicada no se vuelve a aplicar, así que ese cambio no llega a producción.
2. Aprobación manual del entorno `produccion` (sin cambios).
3. Job `push`, después de aprobar y antes de aplicar nada, dos pasos de sólo lectura:
   - `supabase backups list`: las copias físicas que tiene el proyecto.
   - `supabase migration list --remote`: migraciones locales frente a las aplicadas. Las que sólo
     están en local son las que se aplican a continuación.
   Si la lista de migraciones no se puede leer, el job falla y **no** se aplica nada. Si la que
   no se puede leer es la lista de copias, el job avisa y sigue: en el plan Free no hay copias
   automáticas y un fallo ahí dejaría el proyecto sin poder recibir migraciones. Los dos escriben
   su salida en el resumen de la ejecución: sólo fechas de copias y nombres de migraciones, nunca
   filas.
4. `supabase db push --remote --yes`, el único paso que escribe.

El workflow enseña la lista de copias, pero **no** bloquea si no puede leerla ni comprueba cuándo
se hizo la última. Eso lo mira quien aprueba (paso 3 de la lista siguiente) hasta que el dueño decida
automatizarlo.

## Antes de aprobar un despliegue

1. Abre la ejecución del workflow y lee el resumen del job `revisar`. Si hay ficheros `M` o `D`,
   no apruebes: hay que deshacer ese cambio en `main`.
2. Si alguna migración nueva cambia filas existentes (`update`, `delete`, `insert … select`,
   cambiar un `unique` o un `check`, o un `add column … not null` con un valor calculado), su
   autor tiene que haber añadido su comprobación previa y posterior en la sección
   «Comprobaciones por migración» de este documento. Ejecuta la **previa** ahora en el SQL Editor
   del proyecto real y apunta los números (sólo números, no filas).
3. Comprueba que hay una copia reciente:
   - Pro o superior: **Database > Backups** muestra una copia de las últimas 24 horas (o, con
     PITR, el último punto de recuperación es reciente).
   - Free, o si la última copia tiene más de 24 horas: haz una copia lógica en tu Mac antes de
     aprobar (sección siguiente).
4. Aprueba. Al terminar, lee en el job `push` las listas de copias y de migraciones.
5. Ejecuta la comprobación **posterior** de cada migración que cambie filas y compárala con lo que
   apuntaste. Si no cuadra, sigue «Volver atrás».

## Hacer una copia lógica en local

Necesita Docker en marcha, `psql` (`brew install postgresql@17`) y la contraseña de la base de
datos. Guarda los ficheros en una carpeta dentro de un disco cifrado (FileVault basta), **fuera del
repositorio**.

1. Crea la carpeta y guarda en ella, como `comprobar.sql`, la consulta de «Consulta de
   comprobación».
2. Haz la copia:

```sh
# En la carpeta de la copia, por ejemplo ~/CopiasSTM/AAAAMMDD-HHMM
psql -X "$URL_PRODUCCION" -v ON_ERROR_STOP=1 -f comprobar.sql > original.txt
supabase db dump --remote="$URL_PRODUCCION" -f roles.sql --role-only
supabase db dump --remote="$URL_PRODUCCION" -f schema.sql
supabase db dump --remote="$URL_PRODUCCION" -f data.sql --use-copy --data-only \
  -x storage.buckets_vectors -x storage.vector_indexes
supabase db dump --remote="$URL_PRODUCCION" -f history_schema.sql --schema supabase_migrations
supabase db dump --remote="$URL_PRODUCCION" -f history_data.sql --use-copy --data-only --schema supabase_migrations
supabase db dump --remote="$URL_PRODUCCION" -f auth_schema.sql --schema auth
grep -E '^CREATE (OR REPLACE )?TRIGGER ' auth_schema.sql > auth_triggers.sql
psql -X "$URL_PRODUCCION" -v ON_ERROR_STOP=1 -f comprobar.sql | diff original.txt - && echo "Sin cambios durante la copia"
```

3. Sólo si el proyecto ya tiene `pg_cron` (desde `20261127090000_orc56_datos_al_salir.sql`), guarda
   también sus tareas programadas:

```sh
psql -X "$URL_PRODUCCION" -v ON_ERROR_STOP=1 -At -o cron_jobs.sql \
  -c "select format('select cron.schedule(%L, %L, %L);', jobname, schedule, command) from cron.job order by jobname"
```

Si no sale «Sin cambios durante la copia», alguien usó la app mientras tanto: repite la copia desde
el principio.

Lo que los volcados normales no traen y por eso se guarda aparte:

- **`auth_triggers.sql`**: `schema.sql` no incluye el esquema `auth`, y con él se queda fuera
  `on_auth_user_created`, el trigger de `auth.users` que crea el perfil de cada usuario nuevo. Este
  fichero tiene que contenerlo; si está vacío, la copia no sirve. De `auth_schema.sql` no se
  restaura nada más: las tablas de `auth` las crea Supabase.
- **`cron_jobs.sql`**: `pg_cron` se vuelve a instalar con `schema.sql`, pero sin sus tareas. Tras
  ORC-56 tiene que aparecer `orc56-purga-de-miembros-quitados`.

`storage.buckets_vectors` y `storage.vector_indexes` se excluyen como indica la guía de Supabase
enlazada arriba (consultada el 21-12-2026). La app no usa Storage.

`$URL_PRODUCCION` es la cadena de conexión del *Session pooler* (panel: **Connect**). No la
escribas en ningún fichero del repositorio. Borra las copias antiguas cuando ya no hagan falta.

### Consulta de comprobación

Sólo lee, y sólo devuelve recuentos, la suma de importes, nombres de tareas y huellas (`md5`), nunca
filas. Se ejecuta igual en el proyecto original y en el restaurado: si los dos resultados son
iguales, también lo son los permisos y las políticas de `public` y `private`, los triggers (también
los de `auth`) y las tareas programadas. Usa órdenes de `psql`, así que no funciona pegada en el SQL
Editor.

```sql
begin read only;
set local search_path = '';
select 'households' as tabla, count(*) from public.households
union all select 'household_members', count(*) from public.household_members
union all select 'accounts', count(*) from public.accounts
union all select 'transactions', count(*) from public.transactions
union all select 'categories', count(*) from public.categories
union all select 'budgets', count(*) from public.budgets
union all select 'recurring_series', count(*) from public.recurring_series
union all select 'holdings', count(*) from public.holdings
union all select 'investment_trades', count(*) from public.investment_trades
union all select 'credit_cards', count(*) from public.credit_cards
union all select 'auth.users', count(*) from auth.users;
select sum(amount_minor) as suma_movimientos from public.transactions;
select max(version) as ultima_migracion from supabase_migrations.schema_migrations;
-- Permisos, triggers y políticas. `de_anon` cuenta los permisos del rol sin sesión.
with permisos as (
  select case c.relkind when 'S' then 'secuencias' else 'tablas y vistas' end as clase,
         c.oid::regclass::text as objeto, c.relowner as dueno,
         coalesce(c.relacl, acldefault(case c.relkind when 'S' then 's' else 'r' end::"char", c.relowner)) as acl
  from pg_class c
  where c.relnamespace in ('public'::regnamespace, 'private'::regnamespace)
    and c.relkind in ('r', 'p', 'v', 'm', 'S')
  union all
  select 'columnas', a.attrelid::regclass::text || '.' || a.attname, c.relowner, a.attacl
  from pg_attribute a join pg_class c on c.oid = a.attrelid
  where c.relnamespace in ('public'::regnamespace, 'private'::regnamespace) and a.attacl is not null
  union all
  select 'funciones', p.oid::regprocedure::text, p.proowner, coalesce(p.proacl, acldefault('f', p.proowner))
  from pg_proc p
  where p.pronamespace in ('public'::regnamespace, 'private'::regnamespace)
  union all
  select 'esquemas', n.nspname, n.nspowner, coalesce(n.nspacl, acldefault('n', n.nspowner))
  from pg_namespace n where n.nspname in ('public', 'private')
  union all
  select 'por defecto', d.defaclnamespace::regnamespace::text || ' ' || d.defaclobjtype::text, d.defaclrole, d.defaclacl
  from pg_default_acl d
  where d.defaclrole = 'postgres'::regrole
    and d.defaclnamespace in ('public'::regnamespace, 'private'::regnamespace)
), detalle as (
  select 'permisos: ' || p.clase as clase, p.objeto, a.grantee = 'anon'::regrole as es_anon,
         concat_ws(' ', p.objeto, p.dueno::regrole, a.grantee::regrole, a.privilege_type, a.is_grantable) as linea
  from permisos p left join lateral aclexplode(p.acl) a on true
  union all
  select 'triggers', t.oid::text, false, pg_get_triggerdef(t.oid) || ' ' || t.tgenabled::text
  from pg_trigger t join pg_class c on c.oid = t.tgrelid
  where not t.tgisinternal
    and c.relnamespace in ('public'::regnamespace, 'private'::regnamespace, 'auth'::regnamespace)
  union all
  select 'políticas', p.oid::text, false,
         concat_ws(' ', p.polrelid::regclass, p.polname, p.polcmd, p.polpermissive,
                   (select string_agg(r::regrole::text, ',' order by r::regrole::text) from unnest(p.polroles) r),
                   pg_get_expr(p.polqual, p.polrelid), '|', pg_get_expr(p.polwithcheck, p.polrelid))
  from pg_policy p join pg_class c on c.oid = p.polrelid
  where c.relnamespace in ('public'::regnamespace, 'private'::regnamespace)
  union all
  select 'tablas con RLS', c.oid::text, false, concat_ws(' ', c.oid::regclass, c.relforcerowsecurity)
  from pg_class c
  where c.relnamespace in ('public'::regnamespace, 'private'::regnamespace) and c.relrowsecurity
)
select clase, count(distinct objeto) as objetos, count(*) filter (where es_anon) as de_anon,
       md5(string_agg(linea, E'\n' order by linea collate "C")) as huella
from detalle group by clase order by clase collate "C";
select count(*) as trigger_de_perfiles from pg_trigger
where tgrelid = 'auth.users'::regclass and tgname = 'on_auth_user_created' and tgenabled = 'O';
-- Tareas de pg_cron, si está instalado.
select to_regclass('cron.job') is not null as hay_cron \gset
\if :hay_cron
select jobname, schedule, active, username, md5(command) as orden from cron.job order by jobname collate "C";
\endif
rollback;
```

## Restaurar en un proyecto de pruebas, paso a paso

Se restaura siempre primero en un proyecto **nuevo y desechable**, nunca encima del real.

1. Crea un proyecto nuevo en la misma organización (database.new), en la misma región y con la
   misma versión de Postgres (17, como `supabase/config.toml`). Llámalo `stm-restauracion-AAAAMMDD`.
2. Activa en él las extensiones no estándar que tenga el real (consulta en el real:
   `select extname from pg_extension order by 1;`).
3. Elige la copia:
   - **Desde una copia diaria (Pro o superior):** sigue
     [Duplicate Project](https://supabase.com/docs/guides/platform/clone-project) para restaurar la
     copia elegida en el proyecto nuevo. Salta al paso 6. Como esta copia no trae `original.txt`,
     sácalo ahora del proyecto real con `comprobar.sql`: los recuentos y la suma pueden diferir por
     lo escrito después de la copia; lo demás tiene que ser igual, salvo que entre medias se haya
     aplicado una migración.
   - **Desde una copia lógica:** usa los ficheros de la sección anterior.
4. Toma la cadena de conexión del proyecto nuevo (*Session pooler*) en `$URL_PRUEBAS`.
   Comprueba dos veces que **no** es la del proyecto real.
5. Restaura, en la carpeta de la copia (necesita `psql`, `brew install postgresql@17`):

   ```sh
   psql -X --single-transaction --variable ON_ERROR_STOP=1 \
     --file roles.sql \
     --command 'ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA public REVOKE ALL ON TABLES FROM postgres, anon, authenticated, service_role' \
     --command 'ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA public REVOKE ALL ON SEQUENCES FROM postgres, anon, authenticated, service_role' \
     --command 'ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA public REVOKE ALL ON FUNCTIONS FROM postgres, anon, authenticated, service_role' \
     --file schema.sql \
     --command 'SET session_replication_role = replica' \
     --file data.sql \
     --file auth_triggers.sql \
     --dbname "$URL_PRUEBAS"
   psql -X --single-transaction --variable ON_ERROR_STOP=1 \
     --file history_schema.sql --file history_data.sql \
     --dbname "$URL_PRUEBAS"
   # Sólo si la copia tiene cron_jobs.sql:
   psql -X --single-transaction --variable ON_ERROR_STOP=1 --file cron_jobs.sql --dbname "$URL_PRUEBAS"
   ```

   Los tres `ALTER DEFAULT PRIVILEGES` van antes de `schema.sql` a propósito. Un proyecto nuevo puede
   dar por defecto a `anon` y a los demás roles permisos sobre todo lo que se crea en `public`, y el
   volcado añade los permisos del original pero no quita esos. Sin este paso, `anon` acaba pudiendo
   llamar a funciones que el original le niega. `schema.sql` vuelve a poner al final los permisos
   por defecto del original.

   `session_replication_role = replica` desactiva los triggers durante la carga (si no, por
   ejemplo, `households_seed_categories` volvería a crear categorías). Si falla por permisos de
   `supabase_admin` o `cli_login_postgres`, sigue la sección *Troubleshooting* de la guía de
   Supabase enlazada arriba.
6. Comprueba la restauración con la misma consulta y compárala con el original:

   ```sh
   psql -X "$URL_PRUEBAS" -v ON_ERROR_STOP=1 -f comprobar.sql > restaurado.txt
   diff original.txt restaurado.txt && echo "Igual que el original"
   ```

   Tiene que salir «Igual que el original». Mira además en `restaurado.txt` que
   `trigger_de_perfiles` es 1 y que `ultima_migracion` es la que esperabas. Si hay diferencias:
   - **Recuentos o suma de importes** (en céntimos, entera): faltan datos; la restauración no vale.
   - **`permisos: …`**: algún rol tiene más o menos permisos que en el original. Si sube `de_anon`,
     casi siempre es que faltó quitar los permisos por defecto del paso 5: repite en otro proyecto
     nuevo.
   - **`triggers`** o `trigger_de_perfiles` 0: falta `auth_triggers.sql`. Sin él, quien se registre
     se queda sin perfil.
   - **Tareas de `pg_cron`**: falta `cron_jobs.sql`.
7. Apunta en el ticket (privado, nunca en un issue público) la fecha, la copia usada, cuánto
   tardó y si los números del paso 6 cuadraron.
8. Borra el proyecto de pruebas y los ficheros locales de la copia, salvo que los quieras guardar
   en el disco cifrado.

### Prueba pendiente

**Probado en local** (21-12-2026), con la imagen `supabase/postgres` 17.11, las migraciones de este
repositorio y datos inventados: la copia, la restauración como `postgres` en otra base vacía y la
comparación, antes y después de aplicar las migraciones de ORC-56, ORC-59 y ORC-74. También se
comprobó que la comparación detecta que falte cada una de estas cosas: los permisos por defecto
retirados, el trigger y la tarea programada.

**Sin probar en un proyecto real de Supabase:** la conexión por el *Session pooler*, los permisos de
`postgres` sobre `auth` y `storage`, los permisos por defecto que trae un proyecto nuevo, la
activación de `pg_cron` y restaurar desde una copia diaria. Lo prueba el dueño una vez siguiendo los
pasos de arriba, y entonces se quita esta sección y el «sin probar» del principio.

## Volver atrás

Una migración que ya se aplicó **no se edita ni se borra** de `supabase/migrations`: producción no
la vuelve a ejecutar y el repositorio deja de describir la base. Tampoco se usa
`supabase migration repair` para «desmarcarla» sin deshacer antes sus cambios. Por orden de
preferencia:

### 1. Arreglar hacia delante (lo normal)

Si la migración dejó un fallo (una política mal, una función que rechaza algo válido), se escribe
una migración nueva que lo corrige, con sus pruebas pgTAP, y se despliega como cualquier otra.
No hace falta restaurar nada y no se pierde lo que se haya escrito mientras tanto.

### 2. Migración inversa

Si hay que quitar lo que añadió, se escribe una migración nueva que hace lo contrario:

| La migración hizo | La inversa hace |
| --- | --- |
| `create function` / `create trigger` / `create policy` | `drop … if exists`, y vuelve a crear la versión anterior (cópiala de la migración que la creó). |
| `create or replace function` | `create or replace` con el cuerpo anterior. |
| `add column` | `drop column` sólo si nadie la usa y su contenido no hace falta; si no, déjala y deja de usarla. |
| `add constraint` / `create unique index` | `drop constraint` / `drop index`. |
| `drop constraint` | Comprueba antes, en sólo lectura, que ninguna fila la incumple; luego `add constraint`. |
| Cambió filas (`update`, `delete`, `insert`) | Sólo se puede deshacer si se guardó el estado anterior (ver abajo). Si no, la salida es la restauración. |

Para que una migración que **cambia filas** se pueda deshacer, guarda dentro de la misma
migración, antes de cambiarlas, la imagen anterior de lo que toca en una tabla del esquema
`private` (sin permisos para `anon` ni `authenticated`), por ejemplo:

```sql
create table private.antes_20261115_categorias as
  select id, created_by from public.categories;
revoke all on private.antes_20261115_categorias from public, anon, authenticated;
```

La inversa vuelve a poner esos valores con un `update … from` y una migración posterior borra la
tabla cuando ya no haga falta. Esos datos se quedan en la base: nunca se exportan.

### 3. Restaurar una copia (último recurso)

Restaurar el proyecto real a una copia **borra todo lo que se escribió después** de esa copia:
movimientos, presupuestos y altas de todas las personas. Sólo se hace si las opciones 1 y 2 no
sirven, después de probar la misma copia en un proyecto de pruebas (sección anterior), y lo
decide y lo hace el dueño, con la app avisada de la parada.

## Comprobaciones por migración

Para cada migración de `supabase/migrations` que cambia filas existentes. Se ejecutan en el SQL
Editor dentro de `begin read only; … rollback;` y sólo devuelven números. La **previa** se ejecuta
justo antes de aplicar la migración y la **posterior** justo después: más tarde, la propia app
cambia los datos y los números dejan de cuadrar.

Las migraciones que sólo crean tablas, funciones, políticas o índices, o añaden columnas que
admiten `null` o con un valor fijo (`false`, `true`, `80`, `'{}'`), no cambian el significado de
las filas existentes y no llevan comprobación.

Las migraciones de esta lista ya estaban aplicadas cuando se escribió este documento (se puede
confirmar con `supabase migration list --remote`): sus consultas quedan como ejemplo y como
plantilla. Una migración nueva que cambie filas añade aquí las suyas en el mismo PR.

### `20261028000000_cuentas_movimientos.sql`

Da las 17 categorías de partida a los hogares que ya existían.

```sql
-- Previa
select count(*) as hogares from public.households;
-- Posterior: esperado 0.
select count(*) as hogares_sin_sus_17_categorias
from public.households h
where (select count(*) from public.categories c where c.household_id = h.id) < 17;
```

### `20261107000000_categorias_y_ofertas.sql`

Añade «Impuestos», «Multas y sanciones» y «Tasas y trámites» a los hogares que no las tenían.

```sql
-- Previa
select (select count(*) from public.households) as hogares,
       (select count(*) from public.categories) as categorias,
       (select count(*) from public.categories
         where kind = 'expense'
           and lower(name) in ('impuestos', 'multas y sanciones', 'tasas y trámites')) as ya_existentes;
-- Posterior: categorias = categorias previas + 3 × hogares − ya_existentes,
-- y hogares_sin_alguna = 0.
select (select count(*) from public.categories) as categorias,
       (select count(*) from public.households h
         where (select count(*) from public.categories c
                 where c.household_id = h.id and c.kind = 'expense'
                   and lower(c.name) in ('impuestos', 'multas y sanciones', 'tasas y trámites')) < 3
       ) as hogares_sin_alguna;
```

### `20261115000000_privacidad_por_usuario.sql`

Asigna cada categoría existente a quien creó el hogar, da las 20 categorías de partida al resto de
miembros y cambia el presupuesto a «uno por persona y mes».

```sql
-- Previa: categorias_de_hogar_sin_creador tiene que ser 0. Si no, esas categorías quedarían
-- con created_by vacío y nadie las vería: no apliques y decide antes de quién son.
select (select count(*) from public.categories) as categorias,
       (select count(*) from public.categories c
          join public.households h on h.id = c.household_id
         where h.created_by is null) as categorias_de_hogar_sin_creador,
       (select count(*) from public.household_members m
          join public.households h on h.id = m.household_id
         where m.user_id is distinct from h.created_by) as miembros_no_creadores,
       (select count(*) from public.budgets) as presupuestos;
-- Posterior: categorias = categorias previas + 20 × miembros_no_creadores,
-- categorias_sin_dueno = 0 y presupuestos igual que antes.
select (select count(*) from public.categories) as categorias,
       (select count(*) from public.categories where created_by is null) as categorias_sin_dueno,
       (select count(*) from public.budgets) as presupuestos;
```

### `20261117000000_presupuesto_por_periodos.sql`

Crea el día de cobro de cada persona que ya estaba en un hogar y convierte los presupuestos de
«un mes» al periodo real que marcaba `month_start_day` del hogar.

```sql
-- Previa
select (select count(distinct user_id) from public.household_members) as personas_en_hogares,
       (select count(*) from public.budgets) as presupuestos;
select h.month_start_day, count(*) as presupuestos
from public.budgets b join public.households h on h.id = b.household_id
group by h.month_start_day order by 1;
-- Posterior: calendarios_de_cobro = personas_en_hogares, presupuestos igual que antes y por
-- cada month_start_day los mismos números; las tres columnas de error, 0.
select (select count(*) from public.pay_schedules) as calendarios_de_cobro,
       (select count(*) from public.budgets) as presupuestos;
select h.month_start_day,
       count(*) as presupuestos,
       count(*) filter (where b.ends_on is null or b.ends_on < b.month) as sin_fin_o_al_reves,
       count(*) filter (where extract(day from b.month) <> h.month_start_day) as inicio_mal,
       count(*) filter (where b.ends_on <> (b.month + interval '1 month' - interval '1 day')::date) as fin_mal
from public.budgets b join public.households h on h.id = b.household_id
group by h.month_start_day order by 1;
```

### `20261118000000_pagos_fijos_pendientes.sql`

Añade `pending_from` con el día de la migración a los pagos fijos que ya existían, para que no
creen cargos de meses pasados.

```sql
-- Previa
select count(*) as series from public.recurring_series;
-- Posterior, el mismo día (UTC, la fecha del servidor): series igual que antes y con_otra_fecha = 0.
select count(*) as series,
       count(*) filter (where pending_from <> current_date) as con_otra_fecha
from public.recurring_series;
```

### `20261224100000_orc494_dueno_que_se_va.sql`

Deja sin dueño (`owner_id` nulo) las cuentas y los activos a nombre de alguien que ya no es miembro
de ese hogar, si los creó otra persona. No cambia quién ve nada: eso es `created_by`.

```sql
-- Previa: apunta las dos cifras de a_nombre_de_quien_no_esta y los totales.
select (select count(*) from public.accounts) as cuentas,
       (select count(*) from public.holdings) as activos,
       (select count(*) from public.accounts a
         where a.owner_id is not null and a.created_by is distinct from a.owner_id
           and not exists (select 1 from public.household_members m
                            where m.household_id = a.household_id and m.user_id = a.owner_id)) as cuentas_a_nombre_de_quien_no_esta,
       (select count(*) from public.holdings h
         where h.owner_id is not null and h.created_by is distinct from h.owner_id
           and not exists (select 1 from public.household_members m
                            where m.household_id = h.household_id and m.user_id = h.owner_id)) as activos_a_nombre_de_quien_no_esta,
       (select count(*) from public.accounts where owner_id is null) as cuentas_sin_dueno,
       (select count(*) from public.holdings where owner_id is null) as activos_sin_dueno;
-- Posterior: la misma consulta. cuentas y activos igual que antes; las dos a_nombre_de_quien_no_esta, 0;
-- cuentas_sin_dueno y activos_sin_dueno, las de antes más las que estaban a nombre de quien no está.
```

### `20261224110000_orc465_importe_del_movimiento.sql`

Añade `expected_minor` a `recurring_charges` con el importe guardado de cada cargo y pasa los cargos
emparejados al importe de su movimiento, si tienen el mismo signo.

```sql
-- Previa: apunta los cinco valores.
select (select count(*) from public.recurring_charges) as cargos,
       (select count(*) from public.recurring_charges where status = 'confirmed') as pagados,
       (select count(*) from public.recurring_charges c join public.transactions t on t.id = c.transaction_id
         where c.status = 'confirmed' and c.amount_minor <> t.amount_minor
           and sign(c.amount_minor) = sign(t.amount_minor)) as pagados_por_otro_importe,
       (select coalesce(sum(amount_minor), 0) from public.recurring_charges where status <> 'confirmed') as suma_por_pagar,
       (select max(updated_at) from public.recurring_charges) as ultima_version;
-- Posterior: cargos y pagados igual que antes; pagados_por_otro_importe, 0; suma_por_pagar igual que antes;
-- sin_previsto, 0; corregidos = pagados_por_otro_importe de la previa; y con_version_nueva = corregidos (la
-- primera pasada no cambia la versión de ningún cargo), contando con <ultima_version> de la previa.
select (select count(*) from public.recurring_charges) as cargos,
       (select count(*) from public.recurring_charges where status = 'confirmed') as pagados,
       (select count(*) from public.recurring_charges c join public.transactions t on t.id = c.transaction_id
         where c.status = 'confirmed' and c.amount_minor <> t.amount_minor
           and sign(c.amount_minor) = sign(t.amount_minor)) as pagados_por_otro_importe,
       (select coalesce(sum(amount_minor), 0) from public.recurring_charges where status <> 'confirmed') as suma_por_pagar,
       (select count(*) from public.recurring_charges where expected_minor is null) as sin_previsto,
       (select count(*) from public.recurring_charges where status = 'confirmed' and amount_minor <> expected_minor) as corregidos,
       (select count(*) from public.recurring_charges where updated_at > '<ultima_version>') as con_version_nueva;
```

**Volver atrás** (con una migración nueva, nunca editando esta). El previsto queda guardado, así que los
cargos emparejados recuperan el importe de antes. Lo pagado a mano después de la migración por otro
importe también pasa al previsto (antes guardaba el pagado): si eso importa, cuenta antes cuántos hay con
`status = 'confirmed' and amount_minor <> expected_minor and updated_at >= <fecha de la migración>`.
Esa cuenta mezcla lo pagado a mano con lo emparejado, porque los dos guardan igual el importe del movimiento
y el previsto, así que solo da cuántos cargos como mucho perderían lo pagado.
Antes de quitar la columna, `private.move_one_off_charge()` tiene que volver a ser la de
`20261224090000_orc447_un_solo_paso.sql` (crea el cargo del día nuevo con `charge.amount_minor`): esta
lee `expected_minor` y fallaría sin ella.

```sql
drop trigger transactions_charge_amount on public.transactions;
drop trigger recurring_charges_amount on public.recurring_charges;
drop function private.charge_follows_movement();
drop function private.charge_amount();
-- Aquí, create or replace function private.move_one_off_charge() con el cuerpo de 20261224090000.
update public.recurring_charges set amount_minor = expected_minor
where status = 'confirmed' and amount_minor <> expected_minor;
alter table public.recurring_charges drop column expected_minor;
```

## Necesita el dueño

- **Confirmar el plan del proyecto real.** En Free no hay ninguna copia automática: cada despliegue
  necesita antes una copia lógica a mano. En Pro hay una diaria de los últimos 7 días.
- **Probar una vez la restauración en un proyecto real de Supabase** con «Restaurar en un proyecto
  de pruebas». Crear un proyecto de pruebas puede costar dinero según el plan.
- **Revisar el primer despliegue** con estos pasos: si `supabase backups list` falla por permisos
  del token `SUPABASE_ACCESS_TOKEN` (necesita leer copias, `backups_read` en un token con
  permisos acotados), el despliegue avisa y sigue; hay que dar ese permiso al token para que la
  lista salga en el resumen. Con el plan confirmado, ese aviso se puede convertir en un fallo.
- **Decidir si se automatiza la antigüedad de la copia** (fallar si la última tiene más de 24 h).
  Con la salida real de `supabase backups list` a la vista se puede añadir sin secretos nuevos.
  En Free no tiene sentido: no hay copias que comprobar.
- **PITR** es un complemento de pago (unos 100 USD al mes con 7 días, más cómputo Small): sólo si
  se quiere poder volver a cualquier minuto.
