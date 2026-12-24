# Comparar

Estado: hecho en Android y en iPhone y Mac (ORC-427).

No hay tablas ni columnas nuevas: se calcula con los movimientos que ya leen los informes.

## Qué se compara

| Selector | Ahora | Antes | Grupos de barras |
| --- | --- | --- | --- |
| Mes | Este mes hasta hoy | El anterior, hasta el mismo día | Días 1 a 7, 8 a 14, 15 a 21 y 22 al final, contados desde que empieza el mes del hogar |
| Trimestre | Los últimos 3 meses, con el actual | Los 3 anteriores, hasta el mismo día | Uno por mes |
| Año | Este año hasta hoy | El pasado, hasta el mismo día | Cuatro, de tres meses |

- Los tramos y las cifras son los de Informes (`ReportPeriod` y `SpendingReport`), así que las dos pantallas dicen lo mismo: sin transferencias ni excluidos, y con las devoluciones restando.
- La línea dice los dos tramos. Si alguno no cae en el año actual, sus fechas llevan el año.
- En Gastos e Ingresos, cada grupo lleva lo de antes y lo de ahora. En «Los dos», los ingresos y los gastos de ahora, sin el tramo anterior.
- El grupo de hoy corta también la barra de antes en el mismo día. El que aún no ha llegado enseña entera la de antes y no suma en la cifra.

## «Dónde cambia»

Las categorías cuya cifra cambia: hasta seis o, si son más, las cinco que más cambian y una fila «Otras». Primero lo que sube y después lo que baja. Las filas suman siempre la diferencia del titular. En «Los dos», en su lugar va un resumen con ingresos, gastos y diferencia.

## Cuándo no se compara

Cuenta el primer día con datos: el del movimiento más antiguo que ve esa persona, sin excluidos ni traspasos, igual que en Informes. La app solo carga una parte, así que pregunta al servidor si hay algo anterior (`hasMovementsBefore`). Esa pregunta no empareja los traspasos sin categoría ni enlace, que Informes reconoce por día e importe: si lo único antiguo fuera eso, contaría como dato.

| Los datos empiezan | Qué sale |
| --- | --- |
| Con el tramo anterior, o antes | Se compara. Un tramo sin gastos es un cero de verdad |
| En sus 7 primeros días, sin pasar de su último día | Se compara y se avisa del día, igual en Mes, Trimestre y Año |
| Más tarde | Solo las barras de ahora: compararlo daría una subida falsa |
| Hace menos de un mes, o no hay | «Aún no hay qué comparar» |

## Tarjeta del panel

Siempre es «Mes». El 1x1 y el 2x1 son de Gastos; el 2x2 deja elegir el filtro y abre la pantalla con él. Ese filtro no se guarda al cerrar la app.

## Pruebas

La cuenta está en `testdata/vectors/comparison.json`, que leen Android (`Comparison.kt`) e iPhone y Mac (`Comparison.swift`). Las frases, en `TextosCompararTest` y `TextosCompararTests`; la carga y los estados, en `CompararTest` y `CompararTests`.

## Para enseñar al dueño

- Año en cuatro grupos de tres meses, y no en doce: con doce no se acierta con el dedo.
- «Los dos» compara lo que entra con lo que sale ahora, sin el tramo anterior.
- El corte de la barra de antes en el grupo de hoy, las seis filas de «Dónde cambia» y no comparar si los datos empiezan después de los 7 primeros días del tramo anterior.
- «Flujo de caja» se queda en «Más», con otro icono para no confundirse con Comparar.
