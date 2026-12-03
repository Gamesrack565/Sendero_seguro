"""
Carga en el servidor el grafo peatonal real de Zacatenco desde OpenStreetMap (P12, CU-36, POST /grafo).

Baja de Overpass las vías por las que se puede caminar dentro de la caja que descarga la app
(ModuloMapas.CAJA_*, con un margen), arma los nodos y los tramos y los sube con una cuenta de Administrador.
Volver a correrlo actualiza los mismos nodos y tramos (ids de OSM) y sube la versión del grafo.

Uso:
    python3 server/herramientas/cargar_grafo_osm.py --api http://localhost:8080/api/v1 --usuario 5510000003
    python3 server/herramientas/cargar_grafo_osm.py --api https://<host de Azure>/api/v1 --usuario <admin>
    python3 server/herramientas/cargar_grafo_osm.py --solo-descargar grafo.json    (sin subir nada)
    python3 server/herramientas/cargar_grafo_osm.py --desde-archivo grafo.json --api … --usuario …   (sin Overpass)

La contraseña se pide en la terminal (o se toma de SENDERO_CONTRASENA). Solo usa la biblioteca estándar de Python.
"""
import argparse
import getpass
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

# Servidores públicos de Overpass; si uno está saturado se prueba el siguiente.
OVERPASS = (
    "https://overpass-api.de/api/interpreter",
    "https://overpass.kumi.systems/api/interpreter",
    "https://overpass.private.coffee/api/interpreter",
)

# La caja de la app (ModuloMapas.CAJA_MIN_LAT…) más un margen para que los tramos de la orilla queden completos.
CAJA_APP = (19.4945, -99.1569, 19.5145, -99.1369)
MARGEN = 0.003

# Vías por las que camina una persona. Las autopistas quedan fuera; también lo marcado foot=no.
VIAS_PEATONALES = (
    "footway|path|pedestrian|steps|living_street|residential|service|unclassified|tertiary|tertiary_link|"
    "secondary|secondary_link|primary|primary_link|trunk|trunk_link|track|corridor|cycleway"
)


def consulta_overpass(caja):
    s, o, n, e = caja
    return f"""
[out:json][timeout:120];
way["highway"~"^({VIAS_PEATONALES})$"]["foot"!~"^(no|private)$"]["access"!~"^(no)$"]({s},{o},{n},{e});
(._;>;);
out body;
"""


def descargar(caja):
    datos = urllib.parse.urlencode({"data": consulta_overpass(caja)}).encode()
    ultimo = None
    for intento in range(2):
        for url in OVERPASS:
            req = urllib.request.Request(url, data=datos, headers={"User-Agent": "sendero-seguro-grafo/1.0"})
            try:
                with urllib.request.urlopen(req, timeout=180) as r:
                    return json.load(r)
            except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as e:
                ultimo = e
                print(f"  {url} no respondió ({e}); probando otro…")
        time.sleep(10)
    sys.exit(f"Ningún servidor de Overpass respondió: {ultimo}")


def armar_grafo(osm):
    nodos_osm = {el["id"]: el for el in osm["elements"] if el["type"] == "node"}
    usados, aristas, vistos = set(), [], set()
    for via in (el for el in osm["elements"] if el["type"] == "way"):
        t = via.get("tags", {})
        tipo = t.get("highway")
        nombre = t.get("name")
        # A pie casi todo es de doble sentido; solo se respeta oneway:foot o una vía peatonal marcada de un sentido.
        un_sentido = t.get("oneway:foot") == "yes" or (tipo in ("footway", "path", "steps", "pedestrian") and t.get("oneway") == "yes")
        ids = [i for i in via.get("nodes", []) if i in nodos_osm]
        for a, b in zip(ids, ids[1:]):
            if a == b:
                continue
            clave = (a, b) if un_sentido else tuple(sorted((a, b)))
            if clave in vistos:
                continue
            vistos.add(clave)
            usados.update((a, b))
            aristas.append({
                "origen": clave[0], "destino": clave[1], "nombreVia": nombre, "tipoVia": tipo,
                "bidireccional": not un_sentido, "osmWayId": via["id"],
            })
    nodos = [{"id": i, "latitud": nodos_osm[i]["lat"], "longitud": nodos_osm[i]["lon"]} for i in sorted(usados)]
    return {"nodos": nodos, "aristas": aristas, "finalizarVersion": True}


def pedir(api, metodo, ruta, cuerpo=None, token=None):
    h = {"Content-Type": "application/json"}
    if token:
        h["Authorization"] = "Bearer " + token
    req = urllib.request.Request(api.rstrip("/") + ruta, data=json.dumps(cuerpo).encode() if cuerpo is not None else None,
                                 headers=h, method=metodo)
    try:
        with urllib.request.urlopen(req, timeout=300) as r:
            texto = r.read().decode()
            return r.status, (json.loads(texto) if texto else None)
    except urllib.error.HTTPError as e:
        texto = e.read().decode()
        return e.code, (json.loads(texto) if texto.startswith("{") else texto)


def main():
    p = argparse.ArgumentParser(description="Carga el grafo peatonal de Zacatenco desde OpenStreetMap")
    p.add_argument("--api", help="Base de la API, por ejemplo http://localhost:8080/api/v1")
    p.add_argument("--usuario", help="Teléfono o matrícula de una cuenta de Administrador")
    p.add_argument("--solo-descargar", metavar="ARCHIVO", help="Guarda el grafo en un archivo y no sube nada")
    p.add_argument("--desde-archivo", metavar="ARCHIVO", help="Sube un grafo ya descargado (si Overpass está saturado)")
    a = p.parse_args()
    if not a.solo_descargar and not (a.api and a.usuario):
        p.error("Indica --api y --usuario, o --solo-descargar")

    if a.desde_archivo:
        with open(a.desde_archivo, encoding="utf-8") as f:
            grafo = json.load(f)
    else:
        s, o, n, e = CAJA_APP
        caja = (s - MARGEN, o - MARGEN, n + MARGEN, e + MARGEN)
        print(f"Descargando de OpenStreetMap la caja {caja}…")
        grafo = armar_grafo(descargar(caja))
    print(f"Grafo: {len(grafo['nodos'])} nodos y {len(grafo['aristas'])} tramos")
    if not grafo["aristas"]:
        sys.exit("OpenStreetMap no devolvió vías; no se sube nada.")

    if a.solo_descargar:
        with open(a.solo_descargar, "w", encoding="utf-8") as f:
            json.dump(grafo, f, ensure_ascii=False)
        print(f"Guardado en {a.solo_descargar}")
        return

    contrasena = os.environ.get("SENDERO_CONTRASENA") or getpass.getpass(f"Contraseña de {a.usuario}: ")
    c, r = pedir(a.api, "POST", "/auth/login", {"usuario": a.usuario, "contrasena": contrasena})
    if c != 200:
        sys.exit(f"No se pudo iniciar sesión ({c}): {r}")
    token = r["token"]
    try:
        _, antes = pedir(a.api, "GET", "/mapas/version", token=token)
        c, r = pedir(a.api, "POST", "/grafo", grafo, token)
        if c != 200:
            sys.exit(f"El servidor no aceptó el grafo ({c}): {r}")
        print(f"Cargado: {r}")
        _, despues = pedir(a.api, "GET", "/mapas/version", token=token)
        print(f"Versión del grafo: {antes and antes.get('grafo')} → {despues and despues.get('grafo')}")
    finally:
        pedir(a.api, "POST", "/auth/logout", token=token)


if __name__ == "__main__":
    main()
