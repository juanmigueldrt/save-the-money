# Producto

Resumen de lo que consta en el código, el README y las decisiones. No hay un documento de producto anterior.

## Problema y objetivo

Llevar el dinero personal de personas que comparten hogar: cuentas, movimientos, presupuesto 50/30/20, flujo de caja, pagos fijos y metas de ahorro y de deudas.

## Personas y permisos

- El README la describe para dos personas que comparten hogar. En las migraciones no se ha encontrado un máximo de miembros.
- **Miembro:** ve y cambia sólo lo que ha creado, no lo de los demás. Compartir algo concreto está [diseñado, no hecho](docs/decisiones/compartir-entre-miembros.md).
- **Propietario del hogar:** además gestiona miembros y puede traspasar el hogar. No ve los datos de los otros.
- Qué pasa al salir, ser quitado o borrar la cuenta: [SECURITY.md](SECURITY.md).

## Qué hace hoy

Secciones de `App/Sources/RootView.swift` y rutas de `android/.../ui/Route.kt`:

- Alta con nombre de usuario y contraseña, crear un hogar o unirse por código o QR, y borrar la cuenta.
- Panel de inicio que cada persona ordena, cuentas, movimientos, transferencias, categorías, importación y exportación de CSV.
- Tarjetas de crédito, con condiciones, aplazamientos y pagos.
- Presupuesto por periodos y presupuestos extra; flujo de caja; patrimonio e informes.
- Pagos fijos, calendario de pagos, metas, inversiones y score crediticio.
- Avisos y bloqueo de la app en el dispositivo.
- Modo demo con datos en memoria si no hay clave de Supabase (en Release la app no se compila o no arranca así).

## Requisitos

- iOS 17, macOS 14 y Android 9 (API 28) o posteriores. Interfaz en español.
- Mismo resultado en las dos plataformas para las reglas compartidas.
- Privacidad y registro de errores: [SECURITY.md](SECURITY.md).
- Euros: las apps no dejan elegir otra moneda ([varias-monedas.md](docs/decisiones/varias-monedas.md)).

## Fuera de alcance por ahora

Descrito, pero sin hacer: compartir entre miembros, varias monedas completas, uso sin conexión e informes de fallos que salgan del dispositivo.

## Decisiones pendientes del dueño

- [Compartir](docs/decisiones/compartir-entre-miembros.md): sólo ver o también apuntar, si cuenta en el patrimonio, y si se quita `owner_id`.
- [Informes de fallos](docs/decisiones/informes-de-fallos.md): ninguno, los de las tiendas o un tercero.
- [Monedas](docs/decisiones/varias-monedas.md): cambiar la moneda de un hogar con datos y origen de los tipos de cambio.
- [Copias](docs/operaciones/copias-y-vuelta-atras.md): plan de Supabase, prueba de restauración y antigüedad exigida a la copia.

## No consta en el repositorio

Fecha o plan de publicación en las tiendas, métricas de éxito, modelo de negocio y prioridad entre lo pendiente.
