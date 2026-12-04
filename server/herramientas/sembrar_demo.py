#!/usr/bin/env python3
"""
Siembra los datos de la demostración: cuentas de prueba fáciles, unidades con su operador y un historial de
alertas, reportes y trayectos de los últimos 60 días alrededor de ESCOM. Escribe SQL en la salida estándar:

    python3 server/herramientas/sembrar_demo.py | psql "$URL_BD" -v ON_ERROR_STOP=1

- Las fechas se calculan al correrlo: lo sembrado hoy se ve como historial de días y semanas anteriores.
- Todo va en una transacción. Si ya hay datos de demostración (existe admin@sendero.com), no hace nada.
- Los teléfonos son 55 0000 0xxx: el servidor nunca manda SMS a ese rango.
- Con REPORTES_LLAVE_AUTOR (la misma del servidor) también siembra reportes anónimos, cifrados con
  CifrarAutor.java. Sin ella, todos los reportes llevan autor.
"""
import math
import os
import random
import subprocess
import sys
import uuid
from datetime import datetime, timedelta
from pathlib import Path
from zoneinfo import ZoneInfo

ZONA = ZoneInfo("America/Mexico_City")
AHORA = datetime.now(ZONA)
rng = random.Random(20261203)
AQUI = Path(__file__).resolve().parent


def nuevo_id() -> str:
    return str(uuid.UUID(int=rng.getrandbits(128), version=4))


def lit(v) -> str:
    """Valor como literal de SQL."""
    if v is None:
        return "NULL"
    if isinstance(v, bool):
        return "true" if v else "false"
    if isinstance(v, (int, float)):
        return repr(v)
    if isinstance(v, datetime):
        return "'" + v.isoformat(timespec="milliseconds") + "'::timestamptz"
    return "'" + str(v).replace("'", "''") + "'"


def bcrypt(contrasena: str) -> str:
    salida = subprocess.run(["htpasswd", "-nbBC", "10", "x", contrasena], capture_output=True, text=True, check=True).stdout
    return salida.strip().split(":", 1)[1].replace("$2y$", "$2a$")


def dist_m(a, b) -> float:
    dlat = (a[0] - b[0]) * 111_320
    dlon = (a[1] - b[1]) * 111_320 * math.cos(math.radians(a[0]))
    return math.hypot(dlat, dlon)


def cerca(p, radio_m):
    ang = rng.uniform(0, 2 * math.pi)
    r = radio_m * math.sqrt(rng.random())
    return (round(p[0] + r * math.sin(ang) / 111_320, 6),
            round(p[1] + r * math.cos(ang) / (111_320 * math.cos(math.radians(p[0]))), 6))


_B32 = "0123456789bcdefghjkmnpqrstuvwxyz"


def geohash(lat, lon, precision=7):
    lat_r, lon_r, bits, bit, ch, es_lon, sb = [-90.0, 90.0], [-180.0, 180.0], [16, 8, 4, 2, 1], 0, 0, True, []
    while len(sb) < precision:
        r, v = (lon_r, lon) if es_lon else (lat_r, lat)
        mid = (r[0] + r[1]) / 2
        if v >= mid:
            ch |= bits[bit]
            r[0] = mid
        else:
            r[1] = mid
        es_lon = not es_lon
        if bit < 4:
            bit += 1
        else:
            sb.append(_B32[ch]); bit, ch = 0, 0
    return "".join(sb)


def centro_geohash(h):
    lat_r, lon_r, es_lon = [-90.0, 90.0], [-180.0, 180.0], True
    for c in h:
        cd = _B32.index(c)
        for m in (16, 8, 4, 2, 1):
            r = lon_r if es_lon else lat_r
            mid = (r[0] + r[1]) / 2
            if cd & m:
                r[0] = mid
            else:
                r[1] = mid
            es_lon = not es_lon
    return round((lat_r[0] + lat_r[1]) / 2, 6), round((lon_r[0] + lon_r[1]) / 2, 6)


def momento(dias_atras: int, hora: float) -> datetime:
    """Un instante de hace `dias_atras` días a la hora local indicada (hora decimal)."""
    d = (AHORA - timedelta(days=dias_atras)).replace(hour=0, minute=0, second=0, microsecond=0)
    return d + timedelta(seconds=int(hora * 3600) + rng.randint(0, 59))


def hora_alerta() -> float:
    franja = rng.choices([(7, 9.5), (12.5, 15.5), (18, 22.5), (9.5, 12.5), (15.5, 18), (22.5, 23.9)],
                         weights=[16, 14, 38, 10, 14, 8])[0]
    return rng.uniform(*franja)


out = []
sql = out.append

# ---------------------------------------------------------------------------- lugares
ESCOM = (19.504507, -99.146911)
PUNTOS = {
    "Salida del Metro Politécnico": ((19.500620, -99.149280), 9),
    "Av. Juan de Dios Bátiz frente a ESCOM": ((19.503800, -99.146100), 8),
    "Calle Miguel Othón de Mendizábal": ((19.505650, -99.148750), 7),
    "Av. IPN y Wilfrido Massieu": ((19.500400, -99.139900), 6),
    "Paradero de Av. Cien Metros": ((19.505300, -99.153600), 5),
    "Deportivo Zacatenco": ((19.507300, -99.139300), 4),
    "Calle Luis Enrique Erro": ((19.502000, -99.143700), 4),
    "Av. Montevideo y Av. IPN": ((19.492900, -99.140900), 3),
}

# ---------------------------------------------------------------------------- personas
DEMO = {
    "admin": dict(nombre="Administración Sendero Seguro", correo="admin@sendero.com", clave="admin123",
                  ident="ADMDEMO01", comunidad="PERSONAL", rol="ADMINISTRADOR", carrera="Coordinación de Seguridad ESCOM"),
    "operador": dict(nombre="Laura Méndez Ortiz", correo="operador@sendero.com", clave="operador123",
                     ident="OPDEMO01", comunidad="PERSONAL", rol="OPERADOR", carrera="Seguridad IPN · Caseta ESCOM"),
    "usuario": dict(nombre="Sofía Ramírez Torres", correo="usuario@sendero.com", clave="usuario123",
                    ident="2023630101", comunidad="ALUMNO", rol="INTEGRANTE", carrera="Ingeniería en Sistemas Computacionales"),
    "coordinador": dict(nombre="Jorge Pérez Salinas", correo="coordinador@sendero.com", clave="coordinador123",
                        ident="DOC48211", comunidad="DOCENTE", rol="COORDINADOR", carrera="Departamento de Ingeniería en Sistemas"),
    "op_rondin": dict(nombre="Ricardo Flores Juárez", correo="operador.rondin@sendero.com", clave="operador123",
                      ident="OPDEMO02", comunidad="PERSONAL", rol="OPERADOR", carrera="Seguridad IPN · Rondín Zacatenco"),
    "op_c5": dict(nombre="Óscar Hernández Ruiz", correo="operador.c5@sendero.com", clave="operador123",
                  ident="OPDEMO03", comunidad="PERSONAL", rol="OPERADOR", carrera="SSC CDMX (C5) · Patrulla Lindavista"),
    "op_ticoman": dict(nombre="Mariana Castillo León", correo="operador.ticoman@sendero.com", clave="operador123",
                       ident="OPDEMO04", comunidad="PERSONAL", rol="OPERADOR", carrera="SSC CDMX (C5) · Patrulla Ticomán"),
    "op_erum": dict(nombre="Daniel Vega Morales", correo="operador.erum@sendero.com", clave="operador123",
                    ident="OPDEMO05", comunidad="PERSONAL", rol="OPERADOR", carrera="ERUM · Ambulancia ERUM 12"),
    "op_pbi": dict(nombre="Alejandra Soto Rangel", correo="operador.pbi@sendero.com", clave="operador123",
                   ident="OPDEMO06", comunidad="PERSONAL", rol="OPERADOR", carrera="PBI · Zacatenco"),
}
COMUNIDAD = [
    ("Valeria Gómez Pineda", "ALUMNO", "Ingeniería en Inteligencia Artificial"),
    ("Diego Martínez Luna", "ALUMNO", "Ingeniería en Sistemas Computacionales"),
    ("Fernanda Cruz Aguilar", "ALUMNO", "Licenciatura en Ciencia de Datos"),
    ("Emiliano Rojas Chávez", "ALUMNO", "Ingeniería en Sistemas Computacionales"),
    ("Ximena Navarro Ibarra", "ALUMNO", "Ingeniería en Inteligencia Artificial"),
    ("Santiago Morales Peña", "ALUMNO", "Ingeniería en Sistemas Computacionales"),
    ("Regina Salazar Mejía", "ALUMNO", "Licenciatura en Ciencia de Datos"),
    ("Mateo Domínguez Ríos", "ALUMNO", "Ingeniería en Sistemas Computacionales"),
    ("Camila Ortega Fuentes", "ALUMNO", "Ingeniería en Inteligencia Artificial"),
    ("Leonardo Herrera Vázquez", "ALUMNO", "Ingeniería en Sistemas Computacionales"),
    ("Andrea Silva Montes", "ALUMNO", "Licenciatura en Ciencia de Datos"),
    ("Sebastián Reyes Lara", "ALUMNO", "Ingeniería en Sistemas Computacionales"),
    ("Natalia Campos Durán", "ALUMNO", "Ingeniería en Inteligencia Artificial"),
    ("Iván Guerrero Sosa", "ALUMNO", "Ingeniería en Sistemas Computacionales"),
    ("Paola Medina Cervantes", "ALUMNO", "Licenciatura en Ciencia de Datos"),
    ("Joaquín Ruiz Esparza", "ALUMNO", "Ingeniería en Sistemas Computacionales"),
    ("Daniela Ponce Arriaga", "ALUMNO", "Ingeniería en Inteligencia Artificial"),
    ("Gael Mendoza Barrera", "ALUMNO", "Ingeniería en Sistemas Computacionales"),
    ("Mtra. Elena Carrillo Nava", "DOCENTE", "Departamento de Ciencias e Ingeniería de la Computación"),
    ("Dr. Raúl Espinoza Treviño", "DOCENTE", "Departamento de Formación Básica"),
    ("Lic. Teresa Aguirre Lozano", "PERSONAL", "Gestión Escolar"),
    ("Arturo Valdez Quiroz", "PERSONAL", "Servicios Generales"),
]

ids = {k: nuevo_id() for k in DEMO}
comunidad_ids = []
hashes = {c: bcrypt(c) for c in {"admin123", "operador123", "usuario123", "coordinador123", "sendero2026"}}

sql("-- Datos de demostración de Sendero Seguro, generados " + AHORA.isoformat(timespec="minutes"))
sql("\\set ON_ERROR_STOP on")
sql("BEGIN;")
sql("""DO $$ BEGIN
  IF EXISTS (SELECT 1 FROM usuario WHERE lower(correo) = 'admin@sendero.com') THEN
    RAISE EXCEPTION 'La demostración ya está sembrada (existe admin@sendero.com)';
  END IF;
END $$;""")
sql("""CREATE TEMP TABLE demo_ctx ON COMMIT DROP AS SELECT
  (SELECT id FROM escuela WHERE clave = 'ESCOM') AS escuela,
  (SELECT id FROM version_catalogo WHERE estado = 'PUBLICADA' ORDER BY numero DESC LIMIT 1) AS catalogo,
  (SELECT id FROM aviso_privacidad WHERE vigente ORDER BY id DESC LIMIT 1) AS aviso,
  (SELECT id FROM modelo_ia WHERE codigo = 'IA-1' AND estado = 'ACTIVO') AS ia1,
  (SELECT id FROM modelo_ia WHERE codigo = 'IA-3' AND estado = 'ACTIVO') AS ia3,
  (SELECT id FROM modelo_ia WHERE codigo = 'IA-4' AND estado = 'ACTIVO') AS ia4;""")
CTX = lambda campo: f"(SELECT {campo} FROM demo_ctx)"
TIPO = lambda codigo: f"(SELECT id FROM tipo_incidente WHERE codigo = {lit(codigo)})"
CORP = lambda canal: f"(SELECT id FROM corporacion WHERE canal_codigo = {lit(canal)})"


def insertar_usuario(uid, nombre, tel, correo, ident, comunidad, rol, carrera, clave, creado, estado="ACTIVA", acceso=None):
    sql(f"""INSERT INTO usuario (id, nombre, telefono_movil, correo, identificador_institucional, tipo_comunidad, escuela_id,
  carrera_adscripcion, password_hash, rol, estado, acepta_entrenamiento_ia, creado_en, actualizado_en, ultimo_acceso_en)
VALUES ({lit(uid)}, {lit(nombre)}, {lit(tel)}, {lit(correo)}, {lit(ident)}, {lit(comunidad)}::tipo_comunidad, {CTX('escuela')},
  {lit(carrera)}, {lit(hashes[clave])}, {lit(rol)}::usuario_rol, {lit(estado)}::usuario_estado, {lit(rng.random() < .6)},
  {lit(creado)}, {lit(creado)}, {lit(acceso)});""")
    sql(f"INSERT INTO consentimiento (usuario_id, aviso_id, aceptado_en) VALUES ({lit(uid)}, {CTX('aviso')}, {lit(creado)});")
    sql(f"INSERT INTO configuracion_usuario (usuario_id) VALUES ({lit(uid)}) ON CONFLICT DO NOTHING;")


for i, (k, d) in enumerate(DEMO.items()):
    creado = momento(75 - i, 10 + i * 0.3)
    insertar_usuario(ids[k], d["nombre"], f"55000001{i:02d}", d["correo"], d["ident"], d["comunidad"], d["rol"],
                     d["carrera"], d["clave"], creado, acceso=AHORA - timedelta(hours=rng.randint(2, 30)))

for i, (nombre, comunidad, carrera) in enumerate(COMUNIDAD):
    uid = nuevo_id()
    comunidad_ids.append(uid)
    base = nombre.split()[-3:] if comunidad != "ALUMNO" else nombre.split()
    correo = ".".join(p.lower() for p in base[:2]).translate(str.maketrans("áéíóúñ", "aeioun")).replace("mtra.", "").replace("dr.", "").replace("lic.", "").strip(".")
    ident = f"20236302{i:02d}" if comunidad == "ALUMNO" else f"E{48300 + i}"
    estado = "SUSPENDIDA" if i == 17 else "ACTIVA"
    insertar_usuario(uid, nombre, f"55000002{i:02d}", f"{correo}@alumno.ipn.mx" if comunidad == "ALUMNO" else f"{correo}@ipn.mx",
                     ident, comunidad, "INTEGRANTE", carrera, "sendero2026", momento(rng.randint(40, 70), rng.uniform(9, 20)),
                     estado=estado, acceso=AHORA - timedelta(days=rng.randint(0, 12), hours=rng.randint(0, 20)))

# ---------------------------------------------------------------------------- unidades y operadores
UNIDADES = {
    "Caseta ESCOM": ("SEG_ESCOLAR", (19.504690, -99.146480), "operador"),
    "Rondín Zacatenco": ("SEG_ESCOLAR", (19.501900, -99.142600), "op_rondin"),
    "Patrulla Lindavista": ("SSC_C5", (19.493200, -99.134100), "op_c5"),
    "Patrulla Ticomán": ("SSC_C5", (19.512400, -99.137800), "op_ticoman"),
    "Ambulancia ERUM 12": ("ERUM", (19.498900, -99.153200), "op_erum"),
    "PBI Zacatenco": ("PBI", (19.507100, -99.139000), "op_pbi"),
}
unidad_id = {n: nuevo_id() for n in UNIDADES}
operador_de = {n: ids[o] for n, (_, _, o) in UNIDADES.items()}
CORP_NOMBRE = {"SEG_ESCOLAR": "Seguridad IPN", "SSC_C5": "SSC CDMX (C5)", "ERUM": "ERUM", "PBI": "PBI"}
estado_unidad = {n: "DISPONIBLE" for n in UNIDADES}
for n, (canal, p, op) in UNIDADES.items():
    alta = momento(74, 9)
    sql(f"""INSERT INTO unidad_atencion (id, corporacion_id, nombre, estado, ultima_latitud, ultima_longitud, ultima_ubicacion_en, creada_en)
VALUES ({lit(unidad_id[n])}, {CORP(canal)}, {lit(n)}, 'DISPONIBLE', {p[0]}, {p[1]}, now() - interval '3 minutes', {lit(alta)});""")
    sql(f"INSERT INTO operador (usuario_id, unidad_id, activo, desde) VALUES ({lit(ids[op])}, {lit(unidad_id[n])}, true, {lit(alta)});")

# ---------------------------------------------------------------------------- red de apoyo
sofia, jorge = ids["usuario"], ids["coordinador"]
contactos_sofia = []
for prio, (nombre, tel, vinculado, canal) in enumerate([
    ("Mamá (Patricia Torres)", "5500000901", None, "SMS"),
    ("Daniel Ramírez (hermano)", "5500000902", None, "SMS"),
    ("Mtro. Jorge Pérez", "5500000103", jorge, "PUSH"),
], start=1):
    cid = nuevo_id()
    contactos_sofia.append(cid)
    sql(f"""INSERT INTO contacto_confianza (id, usuario_id, nombre, telefono, usuario_vinculado_id, nivel_acceso, estado_confirmacion,
  canal_preferido, prioridad, creado_en)
VALUES ({lit(cid)}, {lit(sofia)}, {lit(nombre)}, {lit(tel)}, {lit(vinculado)}, 'SEGUIMIENTO', 'CONFIRMADO', {lit(canal)}::notificacion_canal,
  {prio}, {lit(momento(60, 18))});""")

circulo = nuevo_id()
sql(f"""INSERT INTO circulo (id, coordinador_id, escuela_id, nombre_grupo, codigo_invitacion, codigo_vence_en, creado_en)
VALUES ({lit(circulo)}, {lit(jorge)}, {CTX('escuela')}, 'Grupo 5CM1 · ESCOM', '5CM-ESC', now() + interval '7 days', {lit(momento(62, 11))});""")
for uid in [jorge, sofia] + comunidad_ids[:7]:
    sql(f"INSERT INTO miembro_circulo (circulo_id, usuario_id, unido_en) VALUES ({lit(circulo)}, {lit(uid)}, {lit(momento(rng.randint(45, 61), 12))});")

# ---------------------------------------------------------------------------- alertas
TIPOS_ALERTA = {  # código: (peso, canal de la corporación, acuse máx s, prioridad catálogo)
    "GENERICA": (28, "SEG_ESCOLAR", 120, 2), "PERSONA_SOSPECHOSA": (22, "SEG_ESCOLAR", 120, 1),
    "ACOSO": (14, "SEG_ESCOLAR", 120, 2), "INTENTO_PRIVACION": (3, "SEG_ESCOLAR", 120, 1),
    "ASALTO_ROBO": (12, "SSC_C5", 90, 1), "AGRESION_FISICA": (5, "SSC_C5", 90, 1),
    "EXTORSION_AMENAZA": (6, "SSC_C5", 90, 3), "EMERGENCIA_MEDICA": (8, "ERUM", 60, 1),
}
ESCALA_A = {"SEG_ESCOLAR": "SSC_C5", "SSC_C5": "SEG_ESCOLAR", "ERUM": "SSC_C5"}
DESCRIPCIONES = {
    "GENERICA": ["", "", "Necesito ayuda, estoy cerca de la salida", "Me siento insegura, vengan por favor"],
    "PERSONA_SOSPECHOSA": ["Un hombre con sudadera gris me viene siguiendo desde el metro", "Dos sujetos en moto rondando la salida",
                           "Alguien me sigue desde la parada del pesero", "Un sujeto me está esperando afuera de la escuela"],
    "ACOSO": ["Un tipo me está diciendo cosas y no me deja pasar", "Me tomaron fotos sin permiso en el puente",
              "Un sujeto me acosa en el paradero"],
    "INTENTO_PRIVACION": ["Intentaron subirme a un carro blanco", "Un auto se detuvo y quisieron jalarme"],
    "ASALTO_ROBO": ["Me acaban de quitar el celular, se fueron corriendo hacia Av. IPN", "Asalto en el pesero con arma",
                    "Me arrebataron la mochila"],
    "AGRESION_FISICA": ["Me golpearon dos sujetos", "Hay una pelea afuera y lastimaron a un compañero"],
    "EXTORSION_AMENAZA": ["Me están amenazando por mensajes, dicen que saben dónde estoy", "Me llamaron para extorsionarme"],
    "EMERGENCIA_MEDICA": ["Una compañera se desmayó en el pasillo", "Me caí de la escalera y no puedo mover el pie",
                          "Un compañero tiene una crisis de asma"],
}
RESULTADOS = [("Persona localizada a salvo", 40), ("Atendida por unidad en sitio", 30),
              ("Canalizada a corporación externa (SSC / ERUM)", 12), ("Falsa alarma verificada", 10),
              ("Sin localización en punto tras recorrido", 8)]
OBSERVACIONES = {
    "Persona localizada a salvo": ["Se acompañó a la persona hasta la caseta.", "La persona se encontraba con compañeros; se le acompañó al metro.",
                                   "Se localizó en la entrada principal; se canalizó a la Dirección."],
    "Atendida por unidad en sitio": ["La unidad llegó en 4 minutos; el sujeto se retiró.", "Se brindó apoyo en sitio y se tomó reporte.",
                                     "Se hizo recorrido y se acompañó a la persona."],
    "Canalizada a corporación externa (SSC / ERUM)": ["Se solicitó apoyo de ERUM; trasladada a valoración.", "Se dio parte a SSC; levantó denuncia."],
    "Falsa alarma verificada": ["Activación accidental confirmada por llamada.", "La persona confirma que fue un error del botón."],
    "Sin localización en punto tras recorrido": ["Se recorrió la zona 15 minutos sin localizar a la persona; se mantuvo contacto por SMS."],
}
# TEMPORIZADOR no: exige el trayecto que lo activó.
DETONADORES = [("BOTON", 66), ("ATAJO_FISICO", 14), ("WIDGET", 11), ("VOZ", 5), ("CAIDA", 4)]
CANALES = [("INTERNET", 76), ("MALLA", 14), ("SMS", 10)]


def elige(pares):
    return rng.choices([p[0] for p in pares], weights=[p[1] for p in pares])[0]


def lugar_alerta():
    if rng.random() < .7:
        nombre = rng.choices(list(PUNTOS), weights=[w for _, w in PUNTOS.values()])[0]
        return cerca(PUNTOS[nombre][0], 120)
    return cerca(ESCOM, 900)


def unidad_para(canal_corp, punto):
    candidatas = [n for n, (c, _, _) in UNIDADES.items() if c == canal_corp]
    return min(candidatas, key=lambda n: dist_m(UNIDADES[n][1], punto))


def evento(aid, anterior, nuevo, cuando, actor=None, detalle="{}"):
    sql(f"""INSERT INTO evento_alerta (alerta_id, estado_anterior, estado_nuevo, ocurrido_en, actor_id, detalle)
VALUES ({lit(aid)}, {lit(anterior)}{'::alerta_estado' if anterior else ''}, {lit(nuevo)}::alerta_estado, {lit(cuando)}, {lit(actor)}, {lit(detalle)}::jsonb);""")


def aviso(aid, tipo, canal, cuando, usuario=None, contacto=None, estado="ENTREGADA", error=None):
    entregado = cuando + timedelta(seconds=rng.uniform(1, 6)) if estado == "ENTREGADA" else None
    enviado = cuando + timedelta(seconds=rng.uniform(.3, 1)) if estado in ("ENTREGADA", "ENVIADA") else None
    sql(f"""INSERT INTO notificacion (alerta_id, usuario_id, contacto_id, tipo, canal, estado, ultimo_error, creada_en, enviada_en, entregada_en)
VALUES ({lit(aid)}, {lit(usuario)}, {lit(contacto)}, {lit(tipo)}::notificacion_tipo, {lit(canal)}::notificacion_canal,
  {lit(estado)}::notificacion_estado, {lit(error)}, {lit(cuando)}, {lit(enviado)}, {lit(entregado)});""")


def jdumps(d):
    import json
    return json.dumps(d, ensure_ascii=False)


def sembrar_alerta(emisor, inicio, tipo, punto, desenlace, unidad_final_estado=None):
    """desenlace: CERRADA, CANCELADA, ESCALADA (y luego cerrada), EN_ATENCION o ACUSADA (activas)."""
    aid = nuevo_id()
    peso, canal_corp, acuse_max, prio_cat = TIPOS_ALERTA[tipo]
    canal = elige(CANALES)
    detonador = elige(DETONADORES) if tipo != "EMERGENCIA_MEDICA" else rng.choice(["BOTON", "CAIDA", "BOTON"])
    retraso = {"INTERNET": rng.uniform(1, 4), "MALLA": rng.uniform(8, 45), "SMS": rng.uniform(5, 20)}[canal]
    registrada = inicio + timedelta(seconds=retraso)
    unidad = unidad_para(canal_corp, punto)
    asignada = registrada + timedelta(milliseconds=rng.randint(40, 400))
    prioridad = max(5, min(98, int(rng.gauss({1: 78, 2: 55, 3: 45}[prio_cat], 10))))
    motivos = [f"Tipo con prioridad {prio_cat} en el catálogo"]
    if inicio.hour >= 20 or inicio.hour < 6:
        motivos.append("Horario nocturno")
    if rng.random() < .35:
        motivos.append("Zona con reportes recientes (IA-2)")
    descripcion = rng.choice(DESCRIPCIONES[tipo]) or None
    acuse = cerrada = cancelada = motivo_cancel = resultado = obs = cerrada_por = acusada_por = None
    estado = desenlace if desenlace != "ESCALADA" else "CERRADA"
    nivel = 0
    unidad_atiende, operador = unidad, operador_de[unidad]

    if desenlace == "CANCELADA":
        cancelada = asignada + timedelta(seconds=rng.uniform(4, 40))
        motivo_cancel = elige([("ACTIVACION_ACCIDENTAL", 50), ("YA_ESTOY_A_SALVO", 35), ("FALSA_ALARMA", 15)])
    else:
        if desenlace == "ESCALADA":
            nivel = 1
            unidad_atiende = unidad_para(ESCALA_A[canal_corp], punto)
            operador = operador_de[unidad_atiende]
            escalada = asignada + timedelta(seconds=acuse_max)
            acuse = escalada + timedelta(seconds=rng.uniform(15, 70))
        else:
            acuse = asignada + timedelta(seconds=min(acuse_max - 5, max(8, rng.lognormvariate(math.log(42), .5))))
        acusada_por = operador
        if desenlace not in ("ACUSADA",):
            atencion = acuse + timedelta(seconds=rng.uniform(40, 240))
        if desenlace in ("CERRADA", "ESCALADA"):
            atendida = atencion + timedelta(minutes=rng.uniform(4, 22))
            cerrada = atendida + timedelta(minutes=rng.uniform(1, 9))
            resultado = elige(RESULTADOS)
            obs = rng.choice(OBSERVACIONES[resultado])
            cerrada_por = operador

    bateria = rng.randint(9, 100)
    sql(f"""INSERT INTO alerta (id, usuario_id, tipo_incidente_id, version_catalogo_id, descripcion, prioridad_ia, prioridad_modelo_id,
  prioridad_motivos, estado, canal_recepcion, saltos_malla, detonador, nivel_bateria, coaccion_detectada, nivel_escalamiento, sin_acuse,
  acuse_limite_en, activada_en, enviada_en, registrada_en, acusada_en, acusada_por, cerrada_en, cerrada_por, resultado_cierre,
  observaciones_cierre, cancelada_en, motivo_cancelacion)
VALUES ({lit(aid)}, {lit(emisor)}, {TIPO(tipo)}, {CTX('catalogo')}, {lit(descripcion)}, {prioridad}, {CTX('ia4')}, {lit(jdumps(motivos))}::jsonb,
  {lit(estado)}::alerta_estado, {lit(canal)}::canal_recepcion, {lit(rng.randint(1, 3) if canal == 'MALLA' else None)},
  {lit(detonador)}::alerta_detonador, {bateria}, false, {nivel}, {lit(desenlace == 'ESCALADA')},
  {lit(asignada + timedelta(seconds=acuse_max))}, {lit(inicio)}, {lit(inicio + timedelta(milliseconds=300))}, {lit(registrada)},
  {lit(acuse)}, {lit(acusada_por)}, {lit(cerrada)}, {lit(cerrada_por)}, {lit(resultado)}, {lit(obs)}, {lit(cancelada)},
  {lit(motivo_cancel)}{'::cancelacion_motivo' if motivo_cancel else ''});""")
    # Ubicaciones: la inicial y, si siguió activa, un par más.
    p = punto
    for k in range(1 if desenlace == "CANCELADA" else rng.randint(2, 4)):
        sql(f"""INSERT INTO ubicacion_alerta (alerta_id, latitud, longitud, precision_m, bateria, fuente, capturada_en)
VALUES ({lit(aid)}, {p[0]}, {p[1]}, {round(rng.uniform(4, 18), 1)}, {max(1, bateria - k)}, 'GNSS', {lit(inicio + timedelta(seconds=20 * k))});""")
        p = cerca(p, 25)
    sql(f"""INSERT INTO retroalimentacion_ia (modelo_id, alerta_id, sugerencia, confianza, latencia_ms, uso_respaldo, apta_entrenamiento, creada_en)
VALUES ({CTX('ia4')}, {lit(aid)}, 'Prioridad {prioridad}', {prioridad / 100:.2f}, {rng.randint(2, 14)}, false, false, {lit(registrada)});""")

    evento(aid, None, "ENVIADA", registrada, emisor, jdumps({"canal": canal, "detonador": detonador}))
    d0 = round(dist_m(UNIDADES[unidad][1], punto), 1)
    sql(f"""INSERT INTO asignacion (alerta_id, unidad_id, rol, nivel_escalamiento, distancia_m, metodo_distancia, asignada_en, liberada_en)
VALUES ({lit(aid)}, {lit(unidad_id[unidad])}, 'PRINCIPAL', 0, {d0}, 'EUCLIDIANA', {lit(asignada)},
  {lit(cancelada or (asignada + timedelta(seconds=acuse_max)) if desenlace in ('CANCELADA', 'ESCALADA') else cerrada)});""")
    evento(aid, "ENVIADA", "ASIGNADA", asignada, None, jdumps({"unidad": unidad, "unidadId": unidad_id[unidad], "distanciaM": d0,
                                                               "corporacion": CORP_NOMBRE[canal_corp], "tiempoMaxAcuseSeg": acuse_max}))
    aviso(aid, "ALERTA_PRIORITARIA", "PUSH", asignada, usuario=operador_de[unidad])
    red = contactos_sofia if emisor == sofia else []
    for c in red:
        aviso(aid, "RED_APOYO", "SMS" if c != contactos_sofia[2] else "PUSH", asignada, contacto=c)
    if emisor != sofia and rng.random() < .5:
        aviso(aid, "RED_APOYO", "SMS", asignada, usuario=rng.choice(comunidad_ids))

    if desenlace == "CANCELADA":
        sql(f"""INSERT INTO intento_cancelacion (alerta_id, usuario_id, motivo, metodo, exitoso, es_coaccion, intentado_en)
VALUES ({lit(aid)}, {lit(emisor)}, {lit(motivo_cancel)}::cancelacion_motivo, {lit(rng.choice(['PIN', 'BIOMETRIA']))}::metodo_autenticacion,
  true, false, {lit(cancelada)});""")
        evento(aid, "ASIGNADA", "CANCELADA", cancelada, emisor, jdumps({"metodo": "PIN", "motivo": "CANCELACION", "motivoCancelacion": motivo_cancel}))
        aviso(aid, "CANCELACION", "PUSH", cancelada, usuario=operador_de[unidad])
        return aid

    anterior = "ASIGNADA"
    if desenlace == "ESCALADA":
        corp2 = ESCALA_A[canal_corp]
        d1 = round(dist_m(UNIDADES[unidad_atiende][1], punto), 1)
        sql(f"""INSERT INTO escalamiento (alerta_id, nivel, destino_tipo, corporacion_id, motivo, escalada_en)
VALUES ({lit(aid)}, 1, 'CORPORACION', {CORP(corp2)}, 'SIN_ACUSE', {lit(escalada)});""")
        sql(f"""INSERT INTO asignacion (alerta_id, unidad_id, rol, nivel_escalamiento, distancia_m, metodo_distancia, asignada_en, liberada_en)
VALUES ({lit(aid)}, {lit(unidad_id[unidad_atiende])}, 'PRINCIPAL', 1, {d1}, 'EUCLIDIANA', {lit(escalada)}, {lit(cerrada)});""")
        evento(aid, "ASIGNADA", "ESCALADA", escalada, None, jdumps({"nivel": 1, "motivo": "SIN_ACUSE", "unidad": unidad_atiende,
                                                                     "destino": "CORPORACION", "corporacion": CORP_NOMBRE[corp2]}))
        aviso(aid, "SIN_ACUSE", "PUSH", escalada, usuario=ids["admin"])
        aviso(aid, "ALERTA_PRIORITARIA", "PUSH", escalada, usuario=operador)
        anterior = "ESCALADA"
    evento(aid, anterior, "ACUSADA", acuse, operador, jdumps({"accion": "ACUSE", "unidadId": unidad_id[unidad_atiende]}))
    aviso(aid, "ACUSE", "PUSH", acuse, usuario=emisor)
    for c in red:
        aviso(aid, "ACUSE", "SMS" if c != contactos_sofia[2] else "PUSH", acuse, contacto=c)
    if desenlace == "ACUSADA":
        estado_unidad[unidad_atiende] = "ATENDIENDO"
        return aid
    evento(aid, "ACUSADA", "EN_ATENCION", atencion, operador)
    aviso(aid, "CAMBIO_ESTADO", "PUSH", atencion, usuario=emisor)
    if desenlace == "EN_ATENCION":
        estado_unidad[unidad_atiende] = "ATENDIENDO"
        return aid
    evento(aid, "EN_ATENCION", "ATENDIDA", atendida, operador)
    aviso(aid, "CAMBIO_ESTADO", "PUSH", atendida, usuario=emisor)
    evento(aid, "ATENDIDA", "CERRADA", cerrada, operador, jdumps({"observaciones": obs, "resultadoCierre": resultado}))
    aviso(aid, "CIERRE", "PUSH", cerrada, usuario=emisor)
    for c in red:
        aviso(aid, "CIERRE", "SMS" if c != contactos_sofia[2] else "PUSH", cerrada, contacto=c)
    return aid


emisores = comunidad_ids[:17] + comunidad_ids[18:]  # la cuenta suspendida no emite
historial = []
for dia in range(60, 0, -1):
    por_dia = rng.choices([0, 1, 2, 3, 4, 5], weights=[6, 18, 30, 24, 14, 8])[0]
    if (AHORA - timedelta(days=dia)).weekday() >= 5:
        por_dia = max(0, por_dia - 2)
    for _ in range(por_dia):
        historial.append((dia, hora_alerta()))
historial.sort(key=lambda x: (-x[0], x[1]))
sofia_dias = set(rng.sample([d for d, _ in historial if d > 3], 4))
for dia, hora in historial:
    tipo = rng.choices(list(TIPOS_ALERTA), weights=[v[0] for v in TIPOS_ALERTA.values()])[0]
    desenlace = elige([("CERRADA", 81), ("CANCELADA", 12), ("ESCALADA", 7)])
    emisor = sofia if dia in sofia_dias else rng.choice(emisores)
    if emisor == sofia:
        sofia_dias.discard(dia)
    sembrar_alerta(emisor, momento(dia, hora), tipo, lugar_alerta(), desenlace)

# Dos alertas activas ahora: ocupan unidades que no son la Caseta ESCOM, para que la alerta en vivo de la demostración
# desde ESCOM le llegue a operador@sendero.com.
sembrar_alerta(comunidad_ids[3], AHORA - timedelta(minutes=14), "ASALTO_ROBO", cerca(PUNTOS["Av. Montevideo y Av. IPN"][0], 60), "EN_ATENCION")
sembrar_alerta(comunidad_ids[8], AHORA - timedelta(minutes=4), "EMERGENCIA_MEDICA", cerca((19.499500, -99.151000), 40), "ACUSADA")
for n, est in estado_unidad.items():
    if est != "DISPONIBLE":
        sql(f"UPDATE unidad_atencion SET estado = {lit(est)}::unidad_estado WHERE id = {lit(unidad_id[n])};")

# ---------------------------------------------------------------------------- trayectos de Sofía
for dia in sorted(rng.sample(range(2, 40), 6), reverse=True):
    tid = nuevo_id()
    inicio = momento(dia, rng.choice([19.5, 20.2, 21.1, 18.7]))
    dur = rng.randint(12, 22)
    origen, destino = ESCOM, PUNTOS["Salida del Metro Politécnico"][0] if rng.random() < .6 else PUNTOS["Paradero de Av. Cien Metros"][0]
    sql(f"""INSERT INTO trayecto (id, usuario_id, tipo_ruta, origen_latitud, origen_longitud, destino_latitud, destino_longitud, distancia_m,
  duracion_est_min, tolerancia_desviacion_m, intervalo_checkin_min, estado, ultima_latitud, ultima_longitud, ultima_ubicacion_en, iniciado_en, finalizado_en)
VALUES ({lit(tid)}, {lit(sofia)}, 'SEGURA', {origen[0]}, {origen[1]}, {destino[0]}, {destino[1]}, {int(dist_m(origen, destino) * 1.3)}, {dur}, 50, 5,
  'FINALIZADO', {destino[0]}, {destino[1]}, {lit(inicio + timedelta(minutes=dur))}, {lit(inicio)}, {lit(inicio + timedelta(minutes=dur + 1))});""")
    for k in range(1, dur // 5 + 1):
        esperado = inicio + timedelta(minutes=5 * k)
        sql(f"INSERT INTO checkin_trayecto (trayecto_id, esperado_en, confirmado_en) VALUES ({lit(tid)}, {lit(esperado)}, {lit(esperado + timedelta(seconds=rng.randint(5, 90)))});")

# ---------------------------------------------------------------------------- reportes
# Solo tipos activos del catálogo inicial (Venta de sustancias está inactivo).
TIPOS_REPORTE = {
    "PERSONA_SOSPECHOSA": (24, ["Hay un sujeto que se queda parado viendo a quien sale de la escuela, ya lleva varios días.",
                                "Dos personas en moto pasan despacio viendo a los alumnos que van al metro.",
                                "Un señor sigue a las alumnas desde la salida hasta el paradero.",
                                "Un auto gris estacionado varias horas con gente adentro observando la entrada."]),
    "ASALTO_ROBO": (20, ["Asaltaron a un compañero para quitarle el celular, eran dos con navaja.",
                         "Robo de celular en el puente peatonal, se fueron corriendo hacia la avenida.",
                         "Asalto en el pesero de la ruta que va a Indios Verdes, subieron dos sujetos.",
                         "Le arrebataron la mochila a una alumna en la esquina."]),
    "ACOSO": (16, ["Un hombre le dice cosas a las alumnas cuando pasan por la calle.",
                   "Acoso en el paradero: un sujeto se pega a las mujeres en la fila.",
                   "Toman fotos a las alumnas desde un coche estacionado."]),
    "ZONA_SIN_ILUMINACION": (18, ["Las lámparas de la calle están fundidas, está totalmente oscuro después de las 7.",
                                  "No hay luz en el tramo entre la escuela y el metro, da miedo pasar.",
                                  "El poste de la esquina lleva semanas sin funcionar."]),
    "EXTORSION_AMENAZA": (6, ["Llaman a alumnos haciéndose pasar por la escuela para pedir dinero.",
                              "Están mandando mensajes de amenaza a estudiantes para que depositen."]),
}
RECHAZOS = ["No describe un incidente de seguridad.", "Contiene datos personales de un tercero.",
            "Lenguaje ofensivo; vuelve a enviarlo sin groserías.", "Duplicado de otro reporte ya publicado."]
reportes = []  # (id, autor, anonimo)
anonimos = []
llave = os.environ.get("REPORTES_LLAVE_AUTOR")


def sembrar_reporte(autor, creado, tipo, punto, estado, descripcion=None, anonimo=False, prob=None):
    rid = nuevo_id()
    descripcion = descripcion or rng.choice(TIPOS_REPORTE[tipo][1])
    sugerido = tipo if rng.random() < .86 else rng.choice(list(TIPOS_REPORTE))
    confianza = round(rng.uniform(.62, .97) if sugerido == tipo else rng.uniform(.4, .65), 2)
    recibido = creado + timedelta(seconds=rng.randint(2, 600))
    moderado = recibido + timedelta(minutes=rng.randint(8, 360)) if estado != "PENDIENTE" else None
    autor_sql = "NULL" if anonimo else lit(autor)
    cifrado = f"decode({{CIFRADO_{len(anonimos)}}}, 'hex')" if anonimo else "NULL"
    if anonimo:
        anonimos.append(autor)
    sql(f"""INSERT INTO reporte (id, tipo_incidente_id, version_catalogo_id, tipo_sugerido_id, confianza_sugerencia, descripcion, latitud, longitud,
  precision_m, es_anonimo, autor_id, autor_cifrado, clave_version, estado, creado_en, recibido_en, moderado_en)
VALUES ({lit(rid)}, {TIPO(tipo)}, {CTX('catalogo')}, {TIPO(sugerido)}, {confianza}, {lit(descripcion)}, {punto[0]}, {punto[1]},
  {round(rng.uniform(4, 20), 1)}, {lit(anonimo)}, {autor_sql}, {cifrado}, {1 if anonimo else 'NULL'}, {lit(estado)}::reporte_estado,
  {lit(creado)}, {lit(recibido)}, {lit(moderado)});""")
    nombre_sug = sugerido.replace("_", " ").capitalize()
    acepto = None if estado == "PENDIENTE" else sugerido == tipo
    sql(f"""INSERT INTO retroalimentacion_ia (modelo_id, reporte_id, sugerencia, sugerencia_tipo_id, decision_humana, decision_tipo_id, confianza,
  aceptada, latencia_ms, uso_respaldo, apta_entrenamiento, creada_en)
VALUES ({CTX('ia1')}, {lit(rid)}, (SELECT nombre FROM tipo_incidente_version WHERE version_catalogo_id = {CTX('catalogo')} AND tipo_incidente_id = {TIPO(sugerido)}),
  {TIPO(sugerido)}, {'NULL' if acepto is None else f"(SELECT nombre FROM tipo_incidente_version WHERE version_catalogo_id = {CTX('catalogo')} AND tipo_incidente_id = {TIPO(tipo)})"},
  {'NULL' if acepto is None else TIPO(tipo)}, {confianza}, {lit(acepto)}, {rng.randint(3, 25)}, false, {lit(rng.random() < .5)}, {lit(recibido)});""")
    dup, datos, ofensivo = prob or (round(rng.uniform(.01, .3), 2), round(rng.uniform(.01, .12), 2), round(rng.uniform(.01, .1), 2))
    sugerencia = None
    if dup >= .8:
        sugerencia = "Posible duplicado de un reporte publicado: considera unirlo."
    elif datos >= .7:
        sugerencia = "Puede contener datos personales (teléfono): publícalo ocultándolos."
    elif ofensivo >= .7:
        sugerencia = "Lenguaje ofensivo o spam: revisa si debe rechazarse."
    sql(f"""INSERT INTO analisis_reporte_ia (reporte_id, modelo_id, prob_duplicado, prob_datos_personales, prob_ofensivo, sugerencia, latencia_ms,
  analizado_en, detalle)
VALUES ({lit(rid)}, {CTX('ia3')}, {dup}, {datos}, {ofensivo}, {lit(sugerencia)}, {rng.randint(4, 30)}, {lit(recibido)},
  {lit(jdumps({'aplicado': True, 'ofensivo': [], 'datosPersonales': ['teléfono'] if datos >= .7 else []}))}::jsonb);""")
    if estado == "PENDIENTE":
        return rid
    decision = {"PUBLICADO": "PUBLICAR", "RECHAZADO": "RECHAZAR", "RETIRADO": "PUBLICAR"}[estado]
    motivo = rng.choice(RECHAZOS) if decision == "RECHAZAR" else None
    sql(f"""INSERT INTO decision_moderacion (reporte_id, moderador_id, decision, motivo, oculta_datos_personales, decidido_en)
VALUES ({lit(rid)}, {lit(ids['admin'])}, {lit(decision)}::moderacion_decision, {lit(motivo)}, false, {lit(moderado)});""")
    if decision == "RECHAZAR":
        if not anonimo:
            sql(f"""INSERT INTO notificacion (reporte_id, usuario_id, tipo, canal, estado, creada_en, enviada_en, entregada_en)
VALUES ({lit(rid)}, {lit(autor)}, 'REPORTE_RECHAZADO', 'PUSH', 'ENTREGADA', {lit(moderado)}, {lit(moderado)}, {lit(moderado + timedelta(seconds=2))});""")
        return rid
    celda = geohash(*punto)
    c = centro_geohash(celda)
    retirado = moderado + timedelta(days=rng.randint(1, 4)) if estado == "RETIRADO" else None
    nombre_autor = None if anonimo else next((d["nombre"] for k, d in DEMO.items() if ids[k] == autor), None) or \
        COMUNIDAD[comunidad_ids.index(autor)][0]
    sql(f"""INSERT INTO reporte_publico (reporte_id, tipo_incidente_id, descripcion, celda, latitud_aprox, longitud_aprox, referencia, autor_visible,
  publicado_en, retirado_en)
VALUES ({lit(rid)}, {TIPO(tipo)}, {lit(descripcion)}, {lit(celda)}, {c[0]}, {c[1]}, {lit(rng.choice([None, None, nombre_lugar(punto)]))},
  {lit(nombre_autor)}, {lit(moderado)}, {lit(retirado)});""")
    if retirado:
        sql(f"""INSERT INTO decision_moderacion (reporte_id, moderador_id, decision, motivo, oculta_datos_personales, decidido_en)
VALUES ({lit(rid)}, {lit(ids['admin'])}, 'RETIRAR', 'La situación ya fue atendida por la escuela.', false, {lit(retirado)});""")
    return rid


def nombre_lugar(p):
    return min(PUNTOS, key=lambda n: dist_m(PUNTOS[n][0], p))


autores = [sofia, jorge] + emisores
for dia in range(90, 0, -1):
    n = rng.choices([1, 2, 3, 4, 5], weights=[15, 30, 28, 17, 10])[0] if dia <= 30 else rng.choices([0, 1, 2], weights=[35, 45, 20])[0]
    for _ in range(n):
        tipo = rng.choices(list(TIPOS_REPORTE), weights=[v[0] for v in TIPOS_REPORTE.values()])[0]
        if tipo == "ZONA_SIN_ILUMINACION":
            lugar = rng.choice(["Calle Miguel Othón de Mendizábal", "Calle Luis Enrique Erro", "Deportivo Zacatenco"])
        else:
            lugar = rng.choices(list(PUNTOS), weights=[w for _, w in PUNTOS.values()])[0]
        punto = cerca(PUNTOS[lugar][0], 55 if rng.random() < .75 else 160)
        estado = elige([("PUBLICADO", 84), ("RECHAZADO", 12), ("RETIRADO", 4)])
        autor = rng.choice(autores)
        sembrar_reporte(autor, momento(dia, rng.uniform(8, 22.5)), tipo, punto, estado, anonimo=bool(llave) and rng.random() < .25)

# Focos recientes: varios reportes en la misma cuadra en las últimas dos semanas (lo que IA-2 marca en ALTO).
for lugar, cuantos, tipos in [("Salida del Metro Politécnico", 9, ["PERSONA_SOSPECHOSA", "ASALTO_ROBO", "ACOSO"]),
                              ("Av. Juan de Dios Bátiz frente a ESCOM", 7, ["PERSONA_SOSPECHOSA", "ASALTO_ROBO"]),
                              ("Calle Miguel Othón de Mendizábal", 6, ["ZONA_SIN_ILUMINACION", "PERSONA_SOSPECHOSA"])]:
    for _ in range(cuantos):
        hora = rng.choice([rng.uniform(7, 9), rng.uniform(13, 15)]) if rng.random() < .35 else rng.uniform(18.5, 22)
        sembrar_reporte(rng.choice(autores), momento(rng.randint(1, 13), hora), rng.choice(tipos), cerca(PUNTOS[lugar][0], 30),
                        "PUBLICADO", anonimo=bool(llave) and rng.random() < .25)

# Reportes de Sofía con los tres desenlaces, para "Mis reportes" en la app.
sembrar_reporte(sofia, momento(9, 20.3), "ZONA_SIN_ILUMINACION", cerca(PUNTOS["Calle Miguel Othón de Mendizábal"][0], 40), "PUBLICADO",
                "La calle de atrás de ESCOM está sin luz desde hace una semana, al salir de clase a las 9 no se ve nada.")
sembrar_reporte(sofia, momento(5, 13.1), "ACOSO", cerca(PUNTOS["Paradero de Av. Cien Metros"][0], 40), "RECHAZADO",
                "Ese wey del paradero es un pinche acosador, ya todos lo conocen.", prob=(.05, .04, .91))
# Cola de moderación: pendientes de las últimas horas, cada uno con algo distinto que revisar.
PENDIENTES = [
    (sofia, 0.12, "PERSONA_SOSPECHOSA", "Salida del Metro Politécnico",
     "Un hombre con chamarra negra estuvo siguiendo a varias alumnas desde el metro hasta la entrada.", None),
    (emisores[2], 0.4, "ASALTO_ROBO", "Av. IPN y Wilfrido Massieu",
     "Me asaltaron en la esquina, se llevaron mi cartera; si alguien vio algo llámenme al 55 4321 8765.", (.08, .93, .03)),
    (emisores[5], 0.9, "ASALTO_ROBO", "Av. IPN y Wilfrido Massieu",
     "Otra vez asaltaron a alguien en la esquina de Av. IPN, eran dos con navaja.", (.91, .02, .02)),
    (emisores[9], 1.6, "ZONA_SIN_ILUMINACION", "Calle Luis Enrique Erro",
     "Las lámparas frente a la biblioteca siguen apagadas, está muy oscuro.", None),
    (emisores[11], 2.5, "PERSONA_SOSPECHOSA", "Deportivo Zacatenco",
     "Un grupo se junta afuera del deportivo en la tarde y molesta a quien pasa.", None),
    (emisores[14], 5, "ACOSO", "Paradero de Av. Cien Metros",
     "Pinches acosadores del paradero, ojalá alguien les parta la cara.", (.03, .02, .88)),
    (emisores[16], 20, "EXTORSION_AMENAZA", "Av. Juan de Dios Bátiz frente a ESCOM",
     "Le llamaron a mi mamá diciendo que me tenían secuestrado; es extorsión, tengan cuidado.", None),
]
for autor, horas, tipo, lugar, texto, prob in PENDIENTES:
    sembrar_reporte(autor, AHORA - timedelta(hours=horas), tipo, cerca(PUNTOS[lugar][0], 50), "PENDIENTE", texto, prob=prob,
                    anonimo=bool(llave) and horas in (2.5, 20))

sql("COMMIT;")
texto = "\n".join(out)

# Los autores anónimos se cifran con la llave del servidor (mismo formato que AutorProtegido).
if anonimos:
    res = subprocess.run(["java", str(AQUI / "CifrarAutor.java")], input="\n".join(anonimos), capture_output=True, text=True, check=True)
    for i, h in enumerate(res.stdout.split()):
        texto = texto.replace("{CIFRADO_%d}" % i, "'" + h + "'")

sys.stdout.write(texto + "\n")
print(f"-- {len(historial) + 2} alertas, {texto.count('INSERT INTO reporte (')} reportes, {len(anonimos)} anónimos", file=sys.stderr)
