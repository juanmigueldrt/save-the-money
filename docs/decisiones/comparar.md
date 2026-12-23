# Comparar

Estado: Android compara el mes. Trimestre, año y «Los dos» (ingresos y gastos a la vez), pendientes de su regla. iPhone y Mac, pendiente.

No hay tablas ni columnas nuevas: se calcula con los movimientos que ya leen los informes.

## El mes

- Compara el mes del hogar hasta hoy con el anterior hasta el mismo día. Son los tramos y las cifras de «Este mes» en Informes, así que las dos pantallas dicen lo mismo: sin transferencias ni movimientos excluidos, y con las devoluciones restando.
- El porcentaje es sobre el mes anterior. Si en él no había nada, o el cambio no llega al 1 %, se dice en importe.
- Las barras son cuatro «semanas» contadas desde que empieza el mes del hogar: días 1 a 7, 8 a 14, 15 a 21 y del 22 al final. No son semanas de lunes a domingo: así los dos meses tienen las mismas.
- El mes anterior enseña cada semana entera, también las que aún no han llegado en este. Por eso sus barras pueden sumar más que la cifra de la frase, que llega solo hasta el mismo día.
- «Dónde cambia» son las tres categorías con más diferencia, hacia arriba o hacia abajo, de la que más sube a la que más baja.

La regla está en `testdata/vectors/month_comparison.json`, que hoy solo lee Android (`Comparison.kt`).

## Provisional hasta que el dueño vea las capturas

- «Aún no hay qué comparar» sale mientras no haya ningún movimiento anterior a este mes. No se exige que el mes anterior esté completo.
- Al abrir, el gráfico enseña el detalle de la semana en curso. Tocar otra lo cambia.
- La tarjeta del panel siempre abre en Gastos; el 2x2 deja ver Ingresos, pero no lo recuerda.
- «Flujo de caja» se queda en «Más», con otro icono para no confundirse con Comparar.
