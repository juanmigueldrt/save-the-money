#!/usr/bin/env python3
"""ORC-550: dos reservas a la vez no pueden pasarse del límite.

Lanza muchas reservas a la vez por PostgREST, cada una con su conexión, como lo haría la función ia-importar con varias
importaciones en marcha. Es lo que las pruebas de base de datos, que van en una sola sesión, no pueden ver:

  1. Una persona con sitio para 5 reservas exactas lanza 25 a la vez: entran 5 y las otras 20 dicen limite_persona.
  2. Dos personas sin límite propio, con sitio para 7 en el total, lanzan 15 cada una a la vez: entran 7 entre las dos.
  3. Lo reservado en la base de datos no pasa nunca del límite.
  4. Con la clave anónima o con la sesión de una cuenta no se puede reservar ni cerrar.
  5. Mientras otra reserva tiene el cerrojo, una cuenta sin autorizar contesta sin esperar; una autorizada sí espera.

La 1 y la 2 dependen del orden en que lleguen las peticiones: sin el cerrojo lo normal es que fallen, pero no es seguro.

Uso, con el Supabase local arrancado (`supabase start`): python3 supabase/tests/api/ia_compartida.py
Usa la URL, la clave anónima, la de servicio y la de la base de datos que imprime `supabase status`, y psql para
autorizar las cuentas (como lo haría el dueño desde el editor SQL). Al acabar deja los ajustes como estaban. Datos
inventados, con usuarios nuevos en cada ejecución.

Escribe una línea por comprobación y, si alguna falla, sale con código 1 al final.
"""

import concurrent.futures
import json
import pathlib
import secrets
import shutil
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parents[3]
COSTE = 1000 * 100 + 1000 * 500  # una reserva de 1000 tokens de entrada y 1000 de salida, en nanodólares
failures = 0


def check(name, expected, received):
    global failures
    ok = expected == received
    if not ok:
        failures += 1
    print(f"{'OK   ' if ok else 'FALLO'} {name}\n      esperado: {expected}\n      recibido: {received}", flush=True)


def local_status():
    result = subprocess.run(["supabase", "status", "-o", "json"], cwd=ROOT, capture_output=True, text=True)
    if result.returncode != 0 or "{" not in result.stdout:
        sys.exit(f"`supabase status` falló (¿está arrancado el Supabase local?): {result.stderr.strip()}")
    status = json.loads(result.stdout[result.stdout.index("{"):])
    anon = status.get("ANON_KEY") or status.get("PUBLISHABLE_KEY")
    service = status.get("SERVICE_ROLE_KEY") or status.get("SECRET_KEY")
    if not status.get("API_URL") or not anon or not service or not status.get("DB_URL"):
        sys.exit(f"`supabase status` no trae lo que hace falta; claves que trae: {sorted(status)}")
    return status["API_URL"].rstrip("/"), anon, service, status["DB_URL"]


API, ANON, SERVICE, DB_URL = local_status()
if not shutil.which("psql"):
    sys.exit("Hace falta psql para autorizar las cuentas de prueba.")


def sql_sin_salir(query):
    # -q: sin las etiquetas de las órdenes (el «SET» de un set lock_timeout).
    return subprocess.run(["psql", DB_URL, "-v", "ON_ERROR_STOP=1", "-qAt", "-c", query], capture_output=True, text=True)


def sql(query):
    r = sql_sin_salir(query)
    if r.returncode != 0:
        sys.exit(f"psql falló: {r.stderr.strip()}")
    return r.stdout.strip()


def con_el_cerrojo_cogido(segundos):
    """Abre otra sesión que coge el cerrojo de ia_ajustes durante [segundos], como una reserva en marcha, y vuelve
    cuando ya lo tiene."""
    otra = subprocess.Popen(["psql", DB_URL, "-v", "ON_ERROR_STOP=1", "-At", "-c",
                             "begin; select 1 from private.ia_ajustes where id = 1 for update; "
                             f"select pg_sleep({segundos}); commit;"],
                            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    hasta = time.monotonic() + 10
    while time.monotonic() < hasta:
        if sql("select count(*) from pg_locks l join pg_class c on c.oid = l.relation "
               "where c.relname = 'ia_ajustes' and l.mode = 'RowShareLock' and l.granted") != "0":
            return otra
        time.sleep(0.1)
    otra.kill()
    sys.exit("La otra sesión no ha cogido el cerrojo de ia_ajustes")


def reserva_sin_esperar(user_id):
    """Reserva con lock_timeout de 1 s: si tiene que esperar al cerrojo, psql falla con 55P03."""
    r = sql_sin_salir(f"set lock_timeout = '1s'; "
                      f"select public.ia_reservar('{user_id}', 'claude-haiku-5-5', 1000, 1000) ->> 'error'")
    return r.stdout.strip() if r.returncode == 0 else ("espera" if "lock timeout" in r.stderr else r.stderr.strip())


def call(method, path, body=None, key=None, token=None):
    headers = {"apikey": key or ANON, "Content-Type": "application/json", "Authorization": f"Bearer {token or key or ANON}"}
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(API + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            text = resp.read().decode()
            return resp.status, json.loads(text) if text else None
    except urllib.error.HTTPError as e:
        text = e.read().decode()
        try:
            return e.code, json.loads(text)
        except ValueError:
            return e.code, text


def signup():
    name = "ia" + secrets.token_hex(5)
    status, body = call("POST", "/auth/v1/signup", {
        "email": f"{name}@savethemoney.invalid", "password": secrets.token_urlsafe(16), "data": {"username": name}})
    if status != 200 or "access_token" not in body:
        sys.exit(f"No se ha podido crear la cuenta de prueba: {status}")
    return body["user"]["id"], body["access_token"]


def reserva(user_id):
    return call("POST", "/rest/v1/rpc/ia_reservar",
                {"p_usuario": user_id, "p_modelo": "claude-haiku-5-5", "p_entrada": 1000, "p_salida": 1000}, key=SERVICE)


def a_la_vez(usuarios):
    """Lanza una reserva por cada elemento de [usuarios], todas a la vez, y devuelve las respuestas."""
    barrera = threading.Barrier(len(usuarios))

    def una(u):
        barrera.wait()
        return reserva(u)

    with concurrent.futures.ThreadPoolExecutor(max_workers=len(usuarios)) as pool:
        return list(pool.map(una, usuarios))


antes = sql("select row_to_json(a) from private.ia_ajustes a")
ana, ana_token = signup()
bruno, _ = signup()
carla, _ = signup()
dani, _ = signup()
try:
    sql(f"""
      update private.ia_ajustes set activa = true, peticiones_por_minuto = 600, tope_total_mes_nd = 1000000000000;
      insert into private.ia_autorizadas (user_id, tope_mes_nd) values
        ('{ana}', {5 * COSTE}), ('{bruno}', null), ('{carla}', null);
    """)

    # 1. Límite de la persona.
    respuestas = a_la_vez([ana] * 25)
    check("25 reservas a la vez de Ana: todas contestan 200", [200] * 25, [s for s, _ in respuestas])
    check("entran 5 exactas", 5, sum(1 for _, b in respuestas if isinstance(b, dict) and "id" in b))
    check("las otras 20 dicen limite_persona", 20,
          sum(1 for _, b in respuestas if isinstance(b, dict) and b.get("error") == "limite_persona"))
    check("lo reservado de Ana no pasa de su límite", str(5 * COSTE),
          sql(f"select coalesce(sum(coalesce(coste_nd, reservado_nd)), 0) from private.ia_uso where user_id = '{ana}'"))

    # 2. Límite de todos.
    total = int(sql("select private.ia_gastado(private.ia_mes(now()), null)"))
    sql(f"update private.ia_ajustes set tope_total_mes_nd = {total + 7 * COSTE}")
    respuestas = a_la_vez([bruno, carla] * 15)
    check("30 reservas a la vez de Bruno y Carla: entran 7 entre las dos", 7,
          sum(1 for _, b in respuestas if isinstance(b, dict) and "id" in b))
    check("las otras 23 dicen limite_total", 23,
          sum(1 for _, b in respuestas if isinstance(b, dict) and b.get("error") == "limite_total"))
    check("el total del mes no pasa del límite", "t",
          sql("select private.ia_gastado(private.ia_mes(now()), null) <= tope_total_mes_nd from private.ia_ajustes"))

    # 3. Desde la app no se reserva ni se cierra. Que las tablas no se lean lo prueba el pgTAP: aquí daría 404 igual,
    # porque el esquema private no está publicado.
    status, _ = call("POST", "/rest/v1/rpc/ia_reservar",
                     {"p_usuario": ana, "p_modelo": "claude-haiku-5-5", "p_entrada": 1, "p_salida": 1})
    check("con la clave anónima no se reserva", True, status in (401, 403, 404))
    status, _ = call("POST", "/rest/v1/rpc/ia_reservar",
                     {"p_usuario": ana, "p_modelo": "claude-haiku-5-5", "p_entrada": 1, "p_salida": 1}, token=ana_token)
    check("con la sesión de Ana tampoco", True, status in (401, 403, 404))
    status, _ = call("POST", "/rest/v1/rpc/ia_cerrar",
                     {"p_id": ana, "p_resultado": "sin_coste", "p_entrada": None, "p_salida": None, "p_cache": None,
                      "p_clave_rechazada": False}, token=ana_token)
    check("ni se cierra una reserva para quitarse el gasto", True, status in (401, 403, 404))
    status, body = call("POST", "/rest/v1/rpc/ia_estado", {}, token=ana_token)
    check("su estado sí lo ve", (200, True), (status, isinstance(body, dict) and body.get("autorizada")))

    # 4. Sin autorizar no espera al cerrojo (así no sabe por el tiempo si alguien la está usando). Bruno, autorizado, sí
    # espera: es la prueba de que la sesión de al lado tiene el cerrojo de verdad.
    otra = con_el_cerrojo_cogido(6)
    try:
        check("con el cerrojo cogido, Dani (sin autorizar) contesta sin esperar", "sin_autorizar", reserva_sin_esperar(dani))
        check("y Bruno (autorizado) espera", "espera", reserva_sin_esperar(bruno))
    finally:
        otra.wait(timeout=30)
finally:
    a = json.loads(antes)
    sql(f"""
      update private.ia_ajustes set activa = {str(a['activa']).lower()}, peticiones_por_minuto = {a['peticiones_por_minuto']},
        tope_total_mes_nd = {a['tope_total_mes_nd']};
      delete from auth.users where id in ('{ana}', '{bruno}', '{carla}', '{dani}');
    """)

if failures:
    sys.exit(f"{failures} comprobaciones han fallado")
print("Todo bien")
