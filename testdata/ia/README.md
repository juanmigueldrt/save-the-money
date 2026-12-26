# Extractos inventados para la IA al importar

Ningún dato es real: los conceptos, los importes y las fechas están inventados. La cuenta es el IBAN de ejemplo del registro público (ES91…) y la tarjeta, un número de prueba (4111…).

Cada `.csv` (en `Fixtures/`, la única carpeta donde `.gitignore` deja subir un CSV) tiene aquí un `.json` con la petición y el resultado esperado. `AiCsvTest` (Android) los pasa con un servidor falso. Para probar con una clave de verdad: importa el CSV en una cuenta de prueba, escribe la petición del `.json` y compara la propuesta con `groups`. Gasta céntimos de la cuenta de Anthropic de quien pruebe.

- `extracto-corto`: tres meses con suscripciones, recibos, un impuesto, dos pólizas del mismo seguro, una referencia que cambia cada mes, una cuenta y una tarjeta que tienen que salir tapadas, y un concepto que intenta dar órdenes.
- `extracto-largo`: 400 filas para partir el archivo en tandas sin perder ni repetir ninguna.
