"""
Entrena los cuatro modelos de IA de Sendero Seguro y los deja listos para la app y el servidor.

    python3 ia/entrenar.py            (desde la raíz del repositorio; usa numpy y scikit-learn)

Salida (los archivos que se versionan):
    server/src/main/resources/ia/clasificador.json   IA-1, también copiado a app/src/main/assets/ia/
    server/src/main/resources/ia/riesgo.json         IA-2
    server/src/main/resources/ia/moderacion.json     IA-3
    server/src/main/resources/ia/prioridad.json      IA-4
    server/src/test/resources/ia/casos.json          casos con la salida esperada, para que las pruebas en
    app/src/test/resources/ia/casos_clasificador.json  Kotlin comprueben que dan exactamente lo mismo

Todos son regresiones logísticas: pesan poco (cientos de KB), tardan menos de un milisegundo y se pueden explicar
(los motivos de IA-2 e IA-4 son los rasgos que más sumaron). Los datos son sintéticos (sintetico_*.py) hasta que
haya retroalimentación real con consentimiento; las métricas se miden con plantillas, días o casos que el modelo no
vio, pero valen para datos parecidos a los sintéticos, no para el uso real.
"""
import datetime
import json
import os
import math
import random
import sys

import warnings

import numpy as np
from sklearn.feature_extraction.text import TfidfVectorizer
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import f1_score, roc_auc_score, brier_score_loss, accuracy_score, confusion_matrix

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import comun  # noqa: E402
import sintetico_numericos as num  # noqa: E402
import sintetico_textos as tx  # noqa: E402

RAIZ = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RECURSOS = os.path.join(RAIZ, "server", "src", "main", "resources", "ia")
ASSETS_APP = os.path.join(RAIZ, "app", "src", "main", "assets", "ia")
PRUEBAS_SERVIDOR = os.path.join(RAIZ, "server", "src", "test", "resources", "ia")
PRUEBAS_APP = os.path.join(RAIZ, "app", "src", "test", "resources", "ia")
HOY = datetime.date.today().isoformat()
DATOS = "sinteticos"


def r4(x):
    return round(float(x), 4)


def modelo_texto(textos, etiquetas, clases, max_rasgos, c):
    vec = TfidfVectorizer(analyzer=comun.rasgos, sublinear_tf=True, min_df=2, max_features=max_rasgos, norm="l2")
    X = vec.fit_transform(textos)
    y = np.array([clases.index(e) for e in etiquetas])
    lr = LogisticRegression(C=c, max_iter=3000)
    lr.fit(X, y)
    vocab = sorted(vec.vocabulary_, key=vec.vocabulary_.get)
    coef, sesgo = lr.coef_, lr.intercept_
    if len(clases) == 2:   # binaria: se guarda como softmax de dos clases (la primera en cero) = sigmoide
        coef = np.vstack([np.zeros_like(coef[0]), coef[0]])
        sesgo = np.array([0.0, sesgo[0]])
    return {
        "clases": clases,
        "vocabulario": vocab,
        "idf": [round(float(v), 5) for v in vec.idf_],
        "pesos": [[r4(w) for w in fila] for fila in coef],
        "sesgo": [r4(b) for b in sesgo],
    }


def escribir(ruta, datos):
    os.makedirs(os.path.dirname(ruta), exist_ok=True)
    with open(ruta, "w", encoding="utf-8") as f:
        json.dump(datos, f, ensure_ascii=False, separators=(",", ":"))
    print(f"  {os.path.relpath(ruta, RAIZ)}: {os.path.getsize(ruta) / 1024:.0f} KB")


# ---------------------------------------------------------------- IA-1

def entrenar_ia1():
    print("IA-1 Clasificación asistida")
    plant_e, plant_p = tx.separar(tx.PLANTILLAS)
    textos, etiquetas = tx.generar(plant_e, 900, semilla=1)
    tk, ek = tx.generar_claves(500, semilla=3)
    textos, etiquetas = textos + tk, etiquetas + ek
    modelo = modelo_texto(textos, etiquetas, tx.CODIGOS, max_rasgos=6000, c=8.0)
    comun.preparar(modelo)

    def medir(ts, es):
        pred, conf = [], []
        for t in ts:
            p = comun.inferir(modelo, t)
            k = int(np.argmax(p))
            pred.append(modelo["clases"][k]); conf.append(p[k])
        return pred, np.array(conf)

    tp, ep = tx.generar(plant_p, 80, semilla=2)
    pred, conf = medir(tp, ep)
    f1 = f1_score(ep, pred, average="macro")
    acierto = accuracy_score(ep, pred)
    umbral = 0.70
    cubre = float((conf >= umbral).mean())
    acierto_sobre_umbral = float(np.mean([p == e for p, e, c in zip(pred, ep, conf) if c >= umbral]))
    mano_t, mano_e = zip(*tx.FRASES_A_MANO)
    pm, cm = medir(mano_t, mano_e)
    f1_mano = f1_score(mano_e, pm, average="macro")
    acierto_mano = accuracy_score(mano_e, pm)
    print(f"  F1 macro {f1:.3f} (plantillas no vistas), acierto {acierto:.3f}; con confianza ≥ {umbral}: "
          f"{cubre:.0%} de los relatos y {acierto_sobre_umbral:.3f} de acierto")
    print(f"  Frases a mano: acierto {acierto_mano:.3f}, F1 macro {f1_mano:.3f}")
    for t, e, p, c in zip(mano_t, mano_e, pm, cm):
        if p != e:
            print(f"    fallo: «{t}» → {p} ({c:.2f}), era {e}")
    modelo.pop("_indice")
    modelo.update({
        "codigo": "IA-1", "identificador": "clasificador-v3.0", "entrenadoEn": HOY, "datos": DATOS,
        "ejemplosEntrenamiento": len(textos),
        "metricas": {"f1Macro": r4(f1), "acierto": r4(acierto), "coberturaUmbral": r4(cubre),
                     "aciertoSobreUmbral": r4(acierto_sobre_umbral), "aciertoFrasesAMano": r4(acierto_mano),
                     "umbral": umbral},
    })
    return modelo, list(mano_t) + tp[::40]


# ---------------------------------------------------------------- IA-2

def entrenar_ia2():
    print("IA-2 Riesgo por zona")
    reportes, pesos, alertas = num.simular_ciudad(semilla=11)
    cortes_e = list(range(90, 300, 7))
    cortes_p = list(range(310, num.DIAS - num.HORIZONTE, 7))
    Xe, ye = num.filas_ia2(reportes, pesos, alertas, cortes_e)
    Xp, yp = num.filas_ia2(reportes, pesos, alertas, cortes_p)
    lr = LogisticRegression(C=1.0, max_iter=2000)
    lr.fit(Xe, ye)
    p = lr.predict_proba(Xp)[:, 1]
    auc = roc_auc_score(yp, p)
    auc_hist = roc_auc_score(yp, Xp[:, 1])        # solo los reportes de 30 días, como el mapa de calor
    brier = brier_score_loss(yp, p)
    medio, alto = 0.12, 0.25
    niveles = np.where(p >= alto, 2, np.where(p >= medio, 1, 0))
    tasa = [float(yp[niveles == k].mean()) if (niveles == k).any() else 0.0 for k in range(3)]
    print(f"  AUC {auc:.3f} (el histórico de 30 días solo: {auc_hist:.3f}), Brier {brier:.3f}, positivos {yp.mean():.1%}")
    print(f"  Hubo reporte en los 14 días siguientes: BAJO {tasa[0]:.0%}, MEDIO {tasa[1]:.0%}, ALTO {tasa[2]:.0%}")
    modelo = {
        "codigo": "IA-2", "identificador": "riesgo-v2.0", "entrenadoEn": HOY, "datos": DATOS,
        "ejemplosEntrenamiento": int(len(ye)),
        "rasgos": num.RASGOS_IA2, "pesos": [r4(w) for w in lr.coef_[0]], "sesgo": r4(lr.intercept_[0]),
        "umbralMedio": medio, "umbralAlto": alto, "horizonteDias": num.HORIZONTE,
        "metricas": {"auc": r4(auc), "aucSoloHistorico": r4(auc_hist), "brier": r4(brier),
                     "tasaBajo": r4(tasa[0]), "tasaMedio": r4(tasa[1]), "tasaAlto": r4(tasa[2])},
    }
    casos = [{"rasgos": [r4(v) for v in Xp[i]], "riesgo": None} for i in range(0, len(Xp), len(Xp) // 12)]
    for c in casos:
        c["riesgo"] = comun.sigmoide(modelo["sesgo"] + sum(w * v for w, v in zip(modelo["pesos"], c["rasgos"])))
    return modelo, casos


# ---------------------------------------------------------------- IA-3

# Patrones sobre el texto normalizado (minúsculas, sin acentos). Atrapan lo que el modelo no puede aprender de
# ejemplos sintéticos: números, correos, placas y la lista completa de groserías.
PATRONES_IA3 = {
    "datosPersonales": [
        {"nombre": "correo", "regex": r"[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}", "probabilidad": 0.97},
        {"nombre": "CURP", "regex": r"\b[a-z]{4}\d{6}[hm][a-z]{5}[0-9a-z]\d\b", "probabilidad": 0.97},
        {"nombre": "matrícula", "regex": r"\b20\d{8}\b", "probabilidad": 0.95},
        {"nombre": "teléfono", "regex": r"(?<!\d)(?:\+?52[\s.-]?)?\d{2}[\s.-]?\d{4}[\s.-]?\d{4}(?!\d)", "probabilidad": 0.95},
        {"nombre": "placa", "regex": r"\b[a-z]{3}-?\d{3}-?[a-z]\b", "probabilidad": 0.9},
        {"nombre": "usuario de red social", "regex": r"(?:^|\s)@[a-z0-9_.]{3,}", "probabilidad": 0.9},
        {"nombre": "dirección", "regex": r"\b(?:calle|avenida|av|cerrada|privada|andador)\s+[a-z0-9 ]{2,30}?\s(?:numero\s|num\s|no\s|#)?\d{1,4}\b", "probabilidad": 0.9},
        {"nombre": "nombre", "regex": r"\b(?:juan|maria|jose|guadalupe|luis|fernanda|carlos|ana|miguel|daniela|jorge|sofia|ricardo|valeria|eduardo|ximena|alejandro|paola|roberto|andrea|francisco|karla|hector|monica|arturo|lucia|raul|diana|omar|alejandra|antonio|javier|manuel|pedro|fernando|sergio|angel|david|daniel|oscar|victor|alberto|ivan|emilio|diego|rafael|jesus|mario|gabriel|adrian|laura|patricia|veronica|rosa|elena|claudia|adriana|leticia|gabriela|mariana|alondra|camila|regina|renata|natalia|brenda|araceli|yesenia|erika|itzel|abril|dulce|karen|jessica|vanessa|maribel)\s+(?:hernandez|garcia|martinez|lopez|gonzalez|perez|rodriguez|sanchez|ramirez|cruz|flores|gomez|morales|vazquez|jimenez|reyes|diaz|torres|ruiz|mendoza|aguilar|ortiz|moreno|castillo|romero|alvarez|mendez|chavez|rivera|juarez|dominguez|gutierrez|ramos|herrera|medina|castro|vargas|guzman|velazquez|salazar|rojas|contreras|luna|ortega|estrada|cortes|soto|nava|rios|delgado|santiago|cervantes|navarro)\b", "probabilidad": 0.85},
        {"nombre": "nombre", "regex": r"\b(?:se llama|me llamo|mi nombre es|su nombre es|el profesor|la profesora|el maestro|la maestra|denuncien a)\s+[a-z]{3,}\s+[a-z]{4,}", "probabilidad": 0.75},
    ],
    "ofensivo": [
        {"nombre": "groserías", "regex": r"\b(?:pendej[oa]s?|idiotas?|imbecil(?:es)?|estupid[oa]s?|culer[oa]s?|cabron(?:es|a)?|put[oa]s?|mierda|chingad[oa]|chinguen|ching[ao]|zorras?|maricon(?:es)?|pinches?|mamon(?:es)?|babos[oa]s?|tarad[oa]s?|naco|nacos|verga|ojete|joto|jotos|perr[ao]s? mal|malparid[oa])\b", "probabilidad": 0.9},
        {"nombre": "enlace", "regex": r"https?://|www\.", "probabilidad": 0.9},
        {"nombre": "publicidad", "regex": r"\b(?:vendo|compro|promocion|promo|rifas?|gana dinero|siguenme|inviertan|mi tienda|descuento|oferta)\b", "probabilidad": 0.85},
        {"nombre": "texto sin sentido", "regex": r"(\w)\1{5,}|\b(?:asdf|qwer|jaja(?:ja)+|xd(?:\s+xd)+|prueba prueba|test)\b", "probabilidad": 0.85},
    ],
}


def entrenar_ia3(clasificador):
    print("IA-3 Moderación asistida")
    filas = tx.generar_ia3(10000, semilla=21)
    prueba = tx.generar_ia3(1200, semilla=22, prueba=True)
    textos = [f[0] for f in filas]
    ofensivo = modelo_texto(textos, ["SI" if f[1] else "NO" for f in filas], ["NO", "SI"], 4000, 1.0)
    personales = modelo_texto(textos, ["SI" if f[2] else "NO" for f in filas], ["NO", "SI"], 4000, 1.0)
    comun.preparar(ofensivo); comun.preparar(personales)
    con_patrones = {"ofensivo": ofensivo, "datosPersonales": personales, "patrones": PATRONES_IA3}
    analisis = [comun.analizar_texto_ia3(con_patrones, f[0]) for f in prueba]
    po = np.array([a["ofensivo"][0] for a in analisis])
    pp = np.array([a["datosPersonales"][0] for a in analisis])
    solo_modelo_pe = f1_score([f[2] for f in prueba], [comun.inferir(personales, f[0])[1] >= 0.5 for f in prueba])
    solo_modelo_of = f1_score([f[1] for f in prueba], [comun.inferir(ofensivo, f[0])[1] >= 0.5 for f in prueba])
    yo, yp = np.array([f[1] for f in prueba]), np.array([f[2] for f in prueba])
    f1_of = f1_score(yo, po >= 0.5)
    f1_pe = f1_score(yp, pp >= 0.5)
    recall_pe = float(((pp >= 0.5) & (yp == 1)).sum() / max(1, yp.sum()))

    # Duplicados: similitud del texto (todos sus rasgos), distancia, horas y si es el mismo tipo.
    def rasgos_par(a, b, dist, horas, mismo):
        cos = comun.similitud(a, b)
        return [cos, dist / 400.0, horas / 72.0, float(mismo), cos * float(mismo)]

    pares = tx.generar_pares_duplicado(2500, semilla=23)
    pares_p = tx.generar_pares_duplicado(600, semilla=24)
    Xd = np.array([rasgos_par(*f[:5]) for f in pares]); yd = np.array([f[5] for f in pares])
    Xdp = np.array([rasgos_par(*f[:5]) for f in pares_p]); ydp = np.array([f[5] for f in pares_p])
    lr = LogisticRegression(C=2.0, max_iter=2000).fit(Xd, yd)
    pd_ = lr.predict_proba(Xdp)[:, 1]
    prec_dup = float(((pd_ >= 0.5) & (ydp == 1)).sum() / max(1, (pd_ >= 0.5).sum()))
    auc_dup = roc_auc_score(ydp, pd_)
    # Comprobación: un texto que no tiene nada que ver, en el mismo punto, a la misma hora y del mismo tipo.
    p_ajeno = lr.predict_proba(np.array([rasgos_par("me asaltaron en la parada y me quitaron el celular",
                                                    "compren seguidores baratos en www.promo-ya.com", 0, 0, 1)]))[0, 1]
    p_mismo = lr.predict_proba(np.array([rasgos_par("me asaltaron en la parada y me quitaron el celular",
                                                    "en la parada me asaltaron, se llevaron mi celular", 30, 1, 1)]))[0, 1]
    print(f"  Duplicados: texto ajeno en el mismo punto {p_ajeno:.2f}; mismo hecho contado distinto {p_mismo:.2f}")
    assert p_ajeno < 0.5 < p_mismo, "El modelo de duplicados no distingue el texto"
    print(f"  Duplicados: precisión {prec_dup:.3f}, AUC {auc_dup:.3f}; datos personales: recall {recall_pe:.3f}, "
          f"F1 {f1_pe:.3f} (solo el modelo {solo_modelo_pe:.3f}); ofensivo o spam: F1 {f1_of:.3f} (solo el modelo {solo_modelo_of:.3f})")
    modelo = {
        "codigo": "IA-3", "identificador": "moderacion-v2.0", "entrenadoEn": HOY, "datos": DATOS,
        "ejemplosEntrenamiento": len(filas) + len(pares),
        "ofensivo": ofensivo, "datosPersonales": personales, "patrones": PATRONES_IA3,
        "duplicado": {"rasgos": ["similitud", "distancia_400m", "horas_72", "mismo_tipo", "coseno_mismo_tipo"],
                      "pesos": [r4(w) for w in lr.coef_[0]], "sesgo": r4(lr.intercept_[0]),
                      "radioM": 400, "ventanaHoras": 72},
        "metricas": {"precisionDuplicados": r4(prec_dup), "aucDuplicados": r4(auc_dup),
                     "recallDatosPersonales": r4(recall_pe), "f1DatosPersonales": r4(f1_pe), "f1Ofensivo": r4(f1_of)},
    }
    casos = []
    for f, a in list(zip(prueba, analisis))[:24]:
        casos.append({"texto": f[0], "ofensivo": a["ofensivo"][0], "datosPersonales": a["datosPersonales"][0],
                      "encontrados": a["datosPersonales"][1] + a["ofensivo"][1]})
    casos_similitud = []
    for a, b in [("me asaltaron en la parada y me quitaron el celular", "compren seguidores baratos en www.promo-ya.com"),
                 ("me asaltaron en la parada y me quitaron el celular", "en la parada me asaltaron, se llevaron mi celular"),
                 ("Un hombre me viene siguiendo desde el metro", "un señor con sudadera me sigue al salir del metro")]:
        casos_similitud.append({"a": a, "b": b, "similitud": comun.similitud(a, b)})
    for m in (ofensivo, personales):
        m.pop("_indice", None)
    return modelo, casos, casos_similitud


# ---------------------------------------------------------------- IA-4

def percentil(cuantiles, z):
    """Posición de z entre los cuantiles (0–100), interpolada; igual que ArchivoPrioridad.puntaje en el servidor."""
    if z <= cuantiles[0]:
        return 0
    if z >= cuantiles[-1]:
        return 100
    k = max(i for i in range(100) if cuantiles[i] <= z)
    ancho = cuantiles[k + 1] - cuantiles[k]
    return int(math.floor(k + ((z - cuantiles[k]) / ancho if ancho > 0 else 0) + 0.5))


def entrenar_ia4():
    print("IA-4 Priorización de alertas")
    X, u = num.generar_ia4(20000, semilla=31)
    Xp, up = num.generar_ia4(4000, semilla=32)
    corte = float(np.percentile(u, 65))
    lr = LogisticRegression(C=1.0, max_iter=3000).fit(X, (u >= corte).astype(int))
    p = lr.predict_proba(Xp)[:, 1]
    auc = roc_auc_score((up >= corte).astype(int), p)
    # Concordancia de orden con la urgencia de referencia (Spearman) y frente a ordenar solo por el catálogo.
    def spearman(a, b):
        ra, rb = np.argsort(np.argsort(a)), np.argsort(np.argsort(b))
        return float(np.corrcoef(ra, rb)[0, 1])
    catalogo = Xp[:, 0] * 4 + Xp[:, 1] * 3 + Xp[:, 2] * 2 + Xp[:, 3]
    rho, rho_cat = spearman(p, up), spearman(catalogo + np.random.default_rng(0).uniform(0, 0.01, len(catalogo)), up)
    print(f"  AUC {auc:.3f}; concordancia con la urgencia de referencia {rho:.3f} (solo catálogo: {rho_cat:.3f})")
    # La prioridad que se muestra es el percentil de la alerta entre todas (0 = de las menos urgentes, 100 = la más):
    # la probabilidad de «muy urgente» se pega a 0 en casi todas las demás y no sirve para ordenar ni para leerla.
    z_ent = lr.decision_function(X)
    cuantiles = [r4(v) for v in np.percentile(z_ent, range(101))]
    modelo = {
        "codigo": "IA-4", "identificador": "prioridad-v1.0", "entrenadoEn": HOY, "datos": DATOS,
        "ejemplosEntrenamiento": len(X),
        "rasgos": [r for r, _ in num.RASGOS_IA4], "motivos": [m for _, m in num.RASGOS_IA4],
        "pesos": [r4(w) for w in lr.coef_[0]], "sesgo": r4(lr.intercept_[0]), "cuantiles": cuantiles,
        "metricas": {"auc": r4(auc), "concordancia": r4(rho), "concordanciaSoloCatalogo": r4(rho_cat)},
    }
    casos = [{"rasgos": [r4(v) for v in Xp[i]], "prioridad": None} for i in range(12)]
    for c in casos:
        z = modelo["sesgo"] + sum(w * v for w, v in zip(modelo["pesos"], c["rasgos"]))
        c["prioridad"] = percentil(cuantiles, z)
    return modelo, casos


def main():
    random.seed(0)
    warnings.filterwarnings("ignore", category=RuntimeWarning)  # avisos falsos de numpy 2 en macOS
    ia1, frases = entrenar_ia1()
    comun.preparar(ia1)
    casos_ia1 = []
    for t in frases:
        p = comun.inferir(ia1, t)
        casos_ia1.append({"texto": t, "probabilidades": p})
    ia1.pop("_indice")
    ia2, casos_ia2 = entrenar_ia2()
    ia3, casos_ia3, casos_similitud = entrenar_ia3(ia1)
    ia4, casos_ia4 = entrenar_ia4()

    print("Archivos")
    escribir(os.path.join(RECURSOS, "clasificador.json"), ia1)
    escribir(os.path.join(ASSETS_APP, "clasificador.json"), ia1)
    escribir(os.path.join(RECURSOS, "riesgo.json"), ia2)
    escribir(os.path.join(RECURSOS, "moderacion.json"), ia3)
    escribir(os.path.join(RECURSOS, "prioridad.json"), ia4)
    casos = {"clasificador": casos_ia1, "riesgo": casos_ia2, "moderacion": casos_ia3, "similitud": casos_similitud, "prioridad": casos_ia4}
    escribir(os.path.join(PRUEBAS_SERVIDOR, "casos.json"), casos)
    escribir(os.path.join(PRUEBAS_APP, "casos_clasificador.json"), casos_ia1)


if __name__ == "__main__":
    main()
