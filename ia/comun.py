"""
Partes que comparten el entrenamiento y la ejecución de los modelos de texto (IA-1 e IA-3).

La app y el servidor hacen exactamente estos mismos pasos en Kotlin (ModeloTexto.kt), por eso todo es simple y
determinista: normalizar, sacar rasgos, TF-IDF sublineal con norma L2 y una regresión logística (softmax).
`inferir` es la referencia con la que se generan los casos de prueba que verifican que Kotlin da lo mismo.
"""
import math
import re
import unicodedata

TOKEN = re.compile(r"[a-z0-9]+")


def normalizar(texto):
    """Minúsculas y sin acentos ni diéresis («Ñ» queda como «n»)."""
    t = unicodedata.normalize("NFD", texto.lower())
    return "".join(c for c in t if unicodedata.category(c) != "Mn").strip()


def palabras(texto):
    return TOKEN.findall(normalizar(texto))


def rasgos(texto):
    """Palabras (w:), pares de palabras seguidas (b:) y trozos de 3 y 4 letras de cada palabra (c:).

    Los trozos de letras hacen al modelo tolerante a errores del reconocimiento de voz y de escritura
    («asaltarom», «golpiando»)."""
    ps = palabras(texto)
    salida = []
    for p in ps:
        salida.append("w:" + p)
        if len(p) >= 3:
            marcada = "_" + p + "_"
            for n in (3, 4):
                for i in range(len(marcada) - n + 1):
                    salida.append("c:" + marcada[i:i + n])
    for a, b in zip(ps, ps[1:]):
        salida.append("b:" + a + "_" + b)
    return salida


def vector(modelo, texto):
    """TF-IDF disperso {índice: valor} con tf sublineal (1 + ln tf) y norma L2, como TfidfVectorizer."""
    indice = modelo["_indice"]
    cuentas = {}
    for r in rasgos(texto):
        i = indice.get(r)
        if i is not None:
            cuentas[i] = cuentas.get(i, 0) + 1
    v = {i: (1.0 + math.log(c)) * modelo["idf"][i] for i, c in cuentas.items()}
    norma = math.sqrt(sum(x * x for x in v.values()))
    if norma > 0:
        v = {i: x / norma for i, x in v.items()}
    return v


def preparar(modelo):
    modelo["_indice"] = {r: i for i, r in enumerate(modelo["vocabulario"])}
    return modelo


def inferir(modelo, texto):
    """Probabilidad de cada clase (softmax de la regresión logística)."""
    v = vector(modelo, texto)
    puntajes = []
    for pesos, sesgo in zip(modelo["pesos"], modelo["sesgo"]):
        puntajes.append(sesgo + sum(x * pesos[i] for i, x in v.items()))
    m = max(puntajes)
    e = [math.exp(p - m) for p in puntajes]
    s = sum(e)
    return [x / s for x in e]


def coseno(a, b):
    if len(a) > len(b):
        a, b = b, a
    return sum(x * b.get(i, 0.0) for i, x in a.items())


def similitud(a, b):
    """Coseno entre dos textos con todos sus rasgos (tf sublineal, norma L2, sin vocabulario ni idf).

    Para duplicados (IA-3): el vocabulario de IA-1 deja fuera lugares y objetos, justo lo que dice si es el mismo hecho."""
    def vec(t):
        c = {}
        for r in rasgos(t):
            c[r] = c.get(r, 0) + 1
        v = {k: 1.0 + math.log(n) for k, n in c.items()}
        norma = math.sqrt(sum(x * x for x in v.values())) or 1.0
        return {k: x / norma for k, x in v.items()}
    va, vb = vec(a), vec(b)
    if len(va) > len(vb):
        va, vb = vb, va
    return sum(x * vb.get(k, 0.0) for k, x in va.items())


def sigmoide(z):
    return 1.0 / (1.0 + math.exp(-z))


# ---------------------------------------------------------------- IA-3: patrones que acompañan a los modelos

def patrones_ia3(modelo):
    """Compila los patrones guardados en moderacion.json (Kotlin usa los mismos, con java.util.regex)."""
    if "_patrones" not in modelo:
        modelo["_patrones"] = {
            grupo: [(p["nombre"], re.compile(p["regex"]), p["probabilidad"]) for p in modelo["patrones"][grupo]]
            for grupo in ("datosPersonales", "ofensivo")
        }
    return modelo["_patrones"]


def analizar_texto_ia3(modelo, texto):
    """Probabilidad de datos personales y de lenguaje ofensivo o spam: la mayor entre el modelo y los patrones.

    Regresa también qué se encontró y el primer fragmento, para resaltarlo en la consola."""
    norm = normalizar(texto)
    pats = patrones_ia3(modelo)
    salida = {}
    for grupo, sub in (("datosPersonales", "datosPersonales"), ("ofensivo", "ofensivo")):
        if "_indice" not in modelo[sub]:
            preparar(modelo[sub])
        prob = inferir(modelo[sub], texto)[1]
        encontrados, fragmento = [], None
        for nombre, rx, p in pats[grupo]:
            m = rx.search(norm)
            if m:
                prob = max(prob, p)
                if nombre not in encontrados:
                    encontrados.append(nombre)
                if fragmento is None:
                    fragmento = m.group(0).strip()
        salida[grupo] = (prob, encontrados, fragmento)
    return salida
