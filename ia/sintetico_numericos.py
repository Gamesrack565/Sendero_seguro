"""
Datos sintéticos numéricos para IA-2 (riesgo por zona) e IA-4 (prioridad de alertas).

IA-2: una cuadrícula de celdas de ~150 m alrededor de Zacatenco con focos de incidentes que aparecen y desaparecen
durante el año, cada uno con su horario. Se simulan los reportes de 365 días (proceso de Poisson) y de ahí salen las
filas (celda, franja de 3 h, día de corte) con los rasgos que el servidor calcula de la base y la etiqueta «hubo al
menos un reporte en esa celda y franja en los 14 días siguientes».

IA-4: alertas con los datos que el servidor conoce al recibirlas. La etiqueta sale de una calificación de urgencia
de referencia (lo que haría un operador con experiencia, según los criterios del catálogo y del E2) con ruido.
"""
import math
import random

import numpy as np

# ---------------------------------------------------------------- IA-2

FRANJAS = 8
DIAS = 365
HORIZONTE = 14
LADO = 15                       # 15 × 15 celdas ≈ 2.2 km por lado
PESOS_TIPO = [1.5, 3.0, 1.0, 2.5, 1.5, 1.5, 2.0]  # peso_riesgo de los tipos que aplican a reportes

# Nombres de los rasgos en el orden en que los calcula el servidor (PronosticoRiesgo.kt).
RASGOS_IA2 = ["w7", "w30", "w90_franja", "w30_vecinas", "alertas30", "dias_sin_reporte"] + [f"franja_{f}" for f in range(FRANJAS)]

# Perfiles de horario: cuánto pesa cada franja (0 = 00–03 h … 7 = 21–24 h).
PERFILES = [
    [0.3, 0.1, 0.2, 0.6, 0.8, 1.0, 1.6, 2.2],   # tarde y noche (salida de clases)
    [0.1, 0.1, 0.8, 1.8, 1.2, 0.8, 0.6, 0.4],   # mañana (entrada)
    [1.6, 0.8, 0.2, 0.3, 0.5, 0.7, 1.2, 2.0],   # noche y madrugada
    [0.2, 0.1, 0.4, 0.9, 1.6, 1.8, 1.2, 0.6],   # mediodía y tarde
]


def simular_ciudad(semilla):
    """Reportes por (día, celda, franja) y alertas por (día, celda). También el tipo de cada reporte (por su peso)."""
    rnd = np.random.default_rng(semilla)
    n = LADO * LADO
    base = rnd.uniform(0.0005, 0.003, size=n)
    focos = []
    for _ in range(16):
        centro = rnd.integers(0, n)
        inicio = int(rnd.integers(-120, DIAS - 30))
        dura = int(rnd.integers(60, 300))
        focos.append(dict(c=int(centro), fuerza=rnd.uniform(0.08, 0.30), inicio=inicio, fin=inicio + dura,
                          perfil=PERFILES[int(rnd.integers(0, len(PERFILES)))], radio=rnd.uniform(0.8, 1.8)))
    xs, ys = np.arange(n) % LADO, np.arange(n) // LADO
    reportes = np.zeros((DIAS, n, FRANJAS), dtype=np.int16)
    pesos = np.zeros((DIAS, n, FRANJAS), dtype=np.float32)
    alertas = np.zeros((DIAS, n), dtype=np.int16)
    dia_semana = np.array([1.1, 1.1, 1.1, 1.1, 1.2, 0.7, 0.5])
    for d in range(DIAS):
        tasa = np.repeat(base[:, None], FRANJAS, axis=1) * 0.6
        for f in focos:
            if f["inicio"] <= d <= f["fin"]:
                dist2 = (xs - f["c"] % LADO) ** 2 + (ys - f["c"] // LADO) ** 2
                k = f["fuerza"] * np.exp(-dist2 / (2 * f["radio"] ** 2))
                tasa = tasa + k[:, None] * np.array(f["perfil"])[None, :] / 8.0
        tasa = tasa * dia_semana[d % 7]
        r = rnd.poisson(tasa)
        reportes[d] = r
        # Cada reporte con el peso de su tipo al azar.
        pesos[d] = r * rnd.choice(PESOS_TIPO, size=r.shape)
        alertas[d] = rnd.poisson(tasa.sum(axis=1) * 0.25)
    return reportes, pesos, alertas


def vecinas(c):
    x, y = c % LADO, c // LADO
    return [(y + dy) * LADO + (x + dx) for dy in (-1, 0, 1) for dx in (-1, 0, 1)
            if (dx or dy) and 0 <= x + dx < LADO and 0 <= y + dy < LADO]


def filas_ia2(reportes, pesos, alertas, dias_corte):
    n = LADO * LADO
    vec = [vecinas(c) for c in range(n)]
    X, y = [], []
    for t in dias_corte:
        w7 = pesos[t - 7:t].sum(axis=(0, 2))
        w30 = pesos[t - 30:t].sum(axis=(0, 2))
        w90f = pesos[t - 90:t].sum(axis=0)
        a30 = alertas[t - 30:t].sum(axis=0)
        hubo = reportes[:t].sum(axis=2) > 0
        futuro = reportes[t:t + HORIZONTE].sum(axis=0) > 0
        for c in range(n):
            dias = np.nonzero(hubo[:, c])[0]
            sin = min(t - dias[-1], 90) / 90.0 if len(dias) else 1.0
            w30v = sum(w30[v] for v in vec[c])
            for f in range(FRANJAS):
                fila = [math.log1p(w7[c]), math.log1p(w30[c]), math.log1p(w90f[c, f]), math.log1p(w30v),
                        math.log1p(a30[c]), sin] + [1.0 if g == f else 0.0 for g in range(FRANJAS)]
                X.append(fila)
                y.append(int(futuro[c, f]))
    return np.array(X), np.array(y)


# ---------------------------------------------------------------- IA-4

# Orden de los rasgos que arma el servidor (PrioridadAlertas.kt) y el motivo que se muestra en la consola.
RASGOS_IA4 = [
    ("prioridad_1", "Tipo con prioridad 1 en el catálogo"),
    ("prioridad_2", "Tipo con prioridad 2 en el catálogo"),
    ("prioridad_3", "Tipo con prioridad 3 en el catálogo"),
    ("prioridad_4_5", "Tipo de prioridad baja en el catálogo"),
    ("fisico", "Incidente físico"),
    ("social", "Incidente social"),
    ("digital", "Incidente digital"),
    ("generica", "Alerta sin tipo (genérica)"),
    ("coaccion", "Posible coacción: PIN de cancelación distinto"),
    ("riesgo_zona", "Zona con riesgo pronosticado (IA-2)"),
    ("noche", "Horario nocturno"),
    ("alertas_cercanas", "Otras alertas activas a menos de 500 m"),
    ("bateria_baja", "Batería baja"),
    ("sin_internet", "Llegó sin internet (malla o SMS)"),
    ("incapacitada", "Detonada por caída o temporizador: la persona podría no responder"),
    ("discreta", "Activada de forma discreta (voz o botón físico)"),
    ("arma", "El relato menciona un arma"),
    ("precision_mala", "Ubicación imprecisa (más de 100 m)"),
    ("en_trayecto", "Durante una caminata segura"),
]

PRIORIDAD_TIPO = {  # código: (prioridad del catálogo, categoría)
    "GENERICA": (2, None), "PERSONA_SOSPECHOSA": (1, "FISICO"), "ASALTO_ROBO": (1, "FISICO"),
    "AGRESION_FISICA": (1, "FISICO"), "EMERGENCIA_MEDICA": (1, "FISICO"), "ACOSO": (2, "SOCIAL"),
    "INTENTO_PRIVACION": (1, "SOCIAL"), "EXTORSION_AMENAZA": (3, "DIGITAL"),
}


def generar_ia4(n, semilla):
    rnd = random.Random(semilla)
    X, urgencia = [], []
    tipos = list(PRIORIDAD_TIPO)
    frecuencia = [6, 3, 4, 2, 2, 3, 1, 2]
    for _ in range(n):
        tipo = rnd.choices(tipos, frecuencia)[0]
        prio, cat = PRIORIDAD_TIPO[tipo]
        coaccion = rnd.random() < 0.04
        riesgo = min(1.0, max(0.0, rnd.betavariate(1.2, 3.5)))
        noche = rnd.random() < 0.35
        cercanas = rnd.choices([0, 1, 2, 3], [80, 13, 5, 2])[0]
        bateria = rnd.random() < 0.12
        canal = rnd.choices(["INTERNET", "MALLA", "SMS"], [80, 8, 12])[0]
        det = rnd.choices(["BOTON", "ATAJO_FISICO", "WIDGET", "VOZ", "CAIDA", "TEMPORIZADOR"], [55, 10, 8, 15, 6, 6])[0]
        arma = tipo in ("ASALTO_ROBO", "AGRESION_FISICA", "INTENTO_PRIVACION") and rnd.random() < 0.3
        precision = rnd.random() < 0.15
        trayecto = rnd.random() < 0.2
        fila = [
            prio == 1, prio == 2, prio == 3, prio >= 4,
            cat == "FISICO", cat == "SOCIAL", cat == "DIGITAL", tipo == "GENERICA",
            coaccion, riesgo, noche, math.log1p(cercanas), bateria, canal != "INTERNET",
            det in ("CAIDA", "TEMPORIZADOR"), det in ("VOZ", "ATAJO_FISICO"), arma, precision, trayecto,
        ]
        # Urgencia de referencia (0–100 aprox.): el tipo manda; coacción, arma y no poder responder suben mucho;
        # la zona y la noche suben, más juntas; una ubicación imprecisa baja un poco (cuesta llegar, no es menos grave).
        u = {1: 45, 2: 30, 3: 18}.get(prio, 8)
        if tipo == "INTENTO_PRIVACION":
            u += 10
        if tipo == "GENERICA":
            u -= 4
        u += 28 * coaccion + 18 * arma + 14 * (det in ("CAIDA", "TEMPORIZADOR")) + 6 * (det in ("VOZ", "ATAJO_FISICO"))
        u += 14 * riesgo + 6 * noche + 10 * riesgo * noche + 7 * min(cercanas, 2) + 5 * bateria + 6 * (canal != "INTERNET")
        u += 3 * trayecto - 2 * precision + rnd.gauss(0, 6)
        X.append([float(v) for v in fila])
        urgencia.append(u)
    return np.array(X), np.array(urgencia)
