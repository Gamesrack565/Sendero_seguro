"""
Publica en el servidor el mapa base vectorial de la CDMX para usarlo sin conexión (P12, POST /archivos/mapa y
POST /mapas/paquetes). Antes de subirlo revisa lo mismo que la app: SQLite, metadata.format = pbf y las capas
OpenMapTiles transportation, transportation_name y water.

El MBTiles se genera con Planetiler (perfil OpenMapTiles) desde el extracto de México de OpenStreetMap. Con Java 21
sirve Planetiler v0.10.2; en una carpeta aparte, fuera del repositorio:

    curl -L -o planetiler.jar https://github.com/onthegomap/planetiler/releases/download/v0.10.2/planetiler.jar
    java -Xmx6g -jar planetiler.jar --download --area=mexico \\
        --bounds=-99.3649242,19.0487187,-98.9403028,19.5927573 --minzoom=8 --maxzoom=14 \\
        --exclude-layers=building,housenumber --output=CDMX.mbtiles --force

Uso:
    python3 server/herramientas/publicar_mapa_base.py --archivo CDMX.mbtiles --version 2026.12.03 \\
        --api https://<host>/api/v1 --usuario <admin>

La contraseña se pide en la terminal (o se toma de SENDERO_CONTRASENA). Solo usa la biblioteca estándar.
"""
import argparse
import getpass
import json
import os
import sqlite3
import sys
import urllib.error
import urllib.request

# La caja de la CDMX con la que se genera el MBTiles (la misma de docs/azure/README.md).
CAJA_CDMX = {"minLatitud": 19.0487187, "minLongitud": -99.3649242, "maxLatitud": 19.5927573, "maxLongitud": -98.9403028}
CAPAS_REQUERIDAS = {"transportation", "transportation_name", "water"}


def revisar(ruta):
    with open(ruta, "rb") as f:
        if f.read(16) != b"SQLite format 3\x00":
            sys.exit("El archivo no es SQLite/MBTiles")
    con = sqlite3.connect(f"file:{ruta}?mode=ro", uri=True)
    meta = dict(con.execute("SELECT name, value FROM metadata").fetchall())
    teselas = con.execute("SELECT count(*) FROM tiles").fetchone()[0]
    con.close()
    if meta.get("format") != "pbf":
        sys.exit(f"metadata.format debe ser pbf y es {meta.get('format')}")
    capas = {c["id"] for c in json.loads(meta.get("json", "{}")).get("vector_layers", [])}
    faltan = CAPAS_REQUERIDAS - capas
    if faltan:
        sys.exit(f"Faltan las capas {', '.join(sorted(faltan))}")
    print(f"MBTiles válido: {teselas} teselas, zoom {meta.get('minzoom')}–{meta.get('maxzoom')}, capas {', '.join(sorted(capas))}")


def pedir(api, metodo, ruta, token=None, cuerpo=None, archivo=None):
    h = {}
    datos = None
    if token:
        h["Authorization"] = "Bearer " + token
    if archivo:
        h["Content-Type"] = "application/vnd.sqlite3"
        h["Content-Length"] = str(os.path.getsize(archivo))
        datos = open(archivo, "rb")
    elif cuerpo is not None:
        h["Content-Type"] = "application/json"
        datos = json.dumps(cuerpo).encode()
    req = urllib.request.Request(api.rstrip("/") + ruta, data=datos, headers=h, method=metodo)
    try:
        with urllib.request.urlopen(req, timeout=900) as r:
            texto = r.read().decode()
            return r.status, (json.loads(texto) if texto else None)
    except urllib.error.HTTPError as e:
        texto = e.read().decode()
        return e.code, (json.loads(texto) if texto.startswith("{") else texto)
    finally:
        if archivo:
            datos.close()


def main():
    p = argparse.ArgumentParser(description="Publica el mapa base MBTiles de la CDMX")
    p.add_argument("--archivo", required=True)
    p.add_argument("--version", required=True, help="Distinta de la vigente, por ejemplo la fecha 2026.12.03")
    p.add_argument("--api", required=True)
    p.add_argument("--usuario", required=True, help="Teléfono o matrícula de una cuenta de Administrador")
    p.add_argument("--region", default="CDMX", help="La app usa el paquete cuya región es exactamente CDMX")
    a = p.parse_args()

    revisar(a.archivo)
    contrasena = os.environ.get("SENDERO_CONTRASENA") or getpass.getpass(f"Contraseña de {a.usuario}: ")
    c, r = pedir(a.api, "POST", "/auth/login", cuerpo={"usuario": a.usuario, "contrasena": contrasena})
    if c != 200:
        sys.exit(f"No se pudo iniciar sesión ({c}): {r}")
    token = r["token"]
    try:
        print(f"Subiendo {os.path.getsize(a.archivo) / 1048576:.1f} MB…")
        c, archivo = pedir(a.api, "POST", "/archivos/mapa", token, archivo=a.archivo)
        if c != 201:
            sys.exit(f"El servidor no aceptó el archivo ({c}): {archivo}")
        paquete = {"region": a.region, "version": a.version, **CAJA_CDMX,
                   "clave": archivo["clave"], "tamanoBytes": archivo["tamanoBytes"], "hashSha256": archivo["hashSha256"]}
        c, r = pedir(a.api, "POST", "/mapas/paquetes", token, cuerpo=paquete)
        if c not in (200, 201):
            sys.exit(f"El servidor no registró el paquete ({c}): {r}")
        print(f"Publicado: {a.region} versión {a.version}, {archivo['tamanoBytes']} bytes, SHA-256 {archivo['hashSha256'][:16]}…")
        _, v = pedir(a.api, "GET", "/mapas/version", token)
        print(f"Paquetes vigentes: {v and v.get('paquetes')}")
    finally:
        pedir(a.api, "POST", "/auth/logout", token)


if __name__ == "__main__":
    main()
