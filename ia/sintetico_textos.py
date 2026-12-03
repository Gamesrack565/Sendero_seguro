"""
Relatos sintéticos en español de México para entrenar IA-1 (tipo de incidente) e IA-3 (moderación).

Mientras no haya relatos reales con consentimiento (retroalimentacion_ia.apta_entrenamiento), los modelos se
entrenan con estos. Cada tipo tiene plantillas con huecos ({lugar}, {quien}, …) que se llenan al azar; luego se
agregan muletillas y errores como los del reconocimiento de voz (sin puntuación, letras cambiadas, palabras
perdidas). Las plantillas se separan en entrenamiento y prueba, para medir con frases que el modelo nunca vio.
"""
import random

LUGARES = [
    "la salida del metro politecnico", "la esquina de la escom", "el puente peatonal de la avenida",
    "la parada del trolebus", "el estacionamiento de la esime", "la calle luis enrique erro",
    "juan de dios batiz", "la explanada", "los torniquetes del metro", "el paradero de indios verdes",
    "la biblioteca", "el gimnasio", "los baños del edificio 2", "la cafeteria", "afuera del oxxo",
    "lindavista", "la unidad zacatenco", "el camellon", "la entrada de la esiqie", "el andador",
    "la avenida montevideo", "el bajo puente", "la estacion del metrobus", "las canchas",
    "la puerta 6", "atras de la escom", "la calle de wilfrido massieu", "el deportivo",
    "la tienda de la esquina", "el pasillo del edificio 3", "la combi", "el microbus", "el camion",
    "la colonia san bartolo", "la gasolinera", "el jardin", "la plaza lindavista", "el cajero",
]
QUIEN = [
    "un hombre", "un señor", "un tipo", "dos sujetos", "un chavo", "unos tipos en moto", "un señor de gorra",
    "una mujer", "un motociclista", "el del taxi", "un compañero", "un desconocido", "unos weyes",
    "un sujeto con sudadera negra", "dos hombres", "un muchacho", "el chofer", "un tipo alto",
    "unos chavos", "un señor de lentes", "un vendedor", "tres tipos", "una persona", "el conductor",
]
OBJETOS = [
    "mi celular", "mi mochila", "la cartera", "mi laptop", "mis audifonos", "el dinero", "mi bolsa",
    "mi telefono", "la tablet", "mis cosas", "el reloj", "mi bici", "la credencial", "las llaves",
]
ARMAS = ["una navaja", "un cuchillo", "una pistola", "un arma", "un desarmador", "un fierro", "un picahielo"]
CUANDO = [
    "", "", "", "hace rato", "hace 5 minutos", "hace como diez minutos", "desde que sali", "ahorita",
    "ayer en la noche", "todas las noches", "en la mañana", "hace una hora", "en este momento", "justo ahora",
]
MULETILLAS = ["", "", "", "ayuda", "por favor", "auxilio", "no manches", "neta", "oigan", "este", "o sea", "wey",
              "rapido", "porfa", "ayudenme", "chale"]

# Las plantillas de cada tipo. Las primeras 3/4 son de entrenamiento y el resto de prueba (ver separar()).
PLANTILLAS = {
    "GENERICA": [
        "ayuda por favor", "necesito ayuda", "tengo miedo", "no se que hacer", "algo esta pasando en {lugar}",
        "estoy en {lugar} y necesito apoyo", "vengan rapido", "me siento en peligro", "auxilio",
        "por favor ayudenme estoy en {lugar}", "hay algo raro en {lugar}", "algo paso", "no me siento segura",
        "manden a alguien a {lugar}", "esto no esta bien", "estoy asustado", "llamen a alguien",
        "no puedo hablar mucho", "por favor vengan", "estoy sola en {lugar}", "algo malo pasa", "necesito que vengan",
        "estoy nerviosa no se", "hay un problema en {lugar}", "porfa alguien", "ayuda ayuda", "es urgente",
        "no se como explicarlo", "estoy en peligro", "manden ayuda",
    ],
    "PERSONA_SOSPECHOSA": [
        "{quien} me viene siguiendo desde {lugar}", "me esta siguiendo {quien}", "{quien} me sigue {cuando}",
        "hay {quien} que no me deja de ver", "{quien} esta rondando {lugar}", "creo que {quien} me persigue",
        "{quien} me va siguiendo desde que sali de {lugar}", "veo a {quien} merodeando en {lugar}",
        "hay {quien} sospechoso afuera de {lugar}", "{quien} me esta vigilando", "siento que me siguen",
        "{quien} lleva rato detras de mi", "{quien} se cruzo la calle conmigo y sigue atras", "me observa {quien}",
        "{quien} esta parado viendome en {lugar}", "{quien} acecha a las chavas en {lugar}",
        "{quien} da vueltas en {lugar} y nos mira", "cambie de banqueta y {quien} tambien",
        "{quien} se me pego desde {lugar}", "me vienen siguiendo en un carro", "alguien me sigue",
        "{quien} anda detras de mi y se detiene cuando yo me detengo", "{quien} me espera afuera de {lugar}",
        "hay {quien} raro que me sigue el paso", "{quien} me siguio hasta {lugar}", "un carro me va siguiendo despacio",
        "note que {quien} me sigue a donde voy", "{quien} anda vigilando la salida",
    ],
    "ASALTO_ROBO": [
        "me asaltaron en {lugar}", "{quien} me robo {objeto}", "me quitaron {objeto} en {lugar}",
        "me estan asaltando", "{quien} con {arma} me pidio {objeto}", "nos asaltaron en {lugar}",
        "me arrebataron {objeto} {cuando}", "asaltaron a una chava en {lugar}", "me robaron {objeto}",
        "{quien} me amenazo con {arma} y se llevo {objeto}", "dame todo me dijeron", "me bajaron {objeto}",
        "asalto en {lugar}", "{quien} armado nos robo", "me sacaron {objeto} de la bolsa en {lugar}",
        "le robaron {objeto} a mi amiga", "nos quitaron todo en {lugar}", "me dieron cristalazo en {lugar}",
        "me acaban de robar", "{quien} me jalo {objeto} y se fue corriendo", "un carterista me saco {objeto}",
        "estan asaltando en {lugar}", "me despojaron de {objeto}", "{quien} con {arma} esta robando",
        "se llevaron {objeto} a punta de pistola", "me asalto {quien} en {lugar}", "robo en {lugar}",
        "me quitaron {objeto} con {arma}", "{quien} se subio y asalto a todos",
    ],
    "AGRESION_FISICA": [
        "{quien} me esta golpeando", "me pego {quien} en {lugar}", "me golpearon en {lugar}",
        "{quien} me agredio", "estan golpeando a un chavo en {lugar}", "hay una pelea en {lugar}",
        "{quien} me empujo y me pego", "me dieron una patada", "me aventaron al piso", "me estan pegando",
        "{quien} me dio un punetazo", "golpean a una persona en {lugar}", "me atacaron {quien}",
        "me lastimaron {quien}", "{quien} me dio una cachetada", "se estan peleando en {lugar}",
        "{quien} me jalo del pelo y me pego", "me agarraron a golpes", "agredieron a mi amigo",
        "{quien} me golpeo en la cara", "me pegaron con un palo", "le estan pegando a una mujer en {lugar}",
        "{quien} me pateo", "me dejaron golpeado en {lugar}", "hay golpes en {lugar}",
        "{quien} se puso violento y me pego", "nos agredieron a golpes", "me ahorco {quien}",
    ],
    "EMERGENCIA_MEDICA": [
        "alguien se desmayo en {lugar}", "una persona no puede respirar", "necesito una ambulancia en {lugar}",
        "mi amigo esta sangrando mucho", "me cai y me lastime la pierna", "una chava esta convulsionando",
        "hay un herido en {lugar}", "se cayo un señor en {lugar} y no se mueve", "creo que le dio un infarto",
        "me siento muy mal y me mareo", "atropellaron a alguien en {lugar}", "esta inconsciente un compañero",
        "tengo mucho dolor en el pecho", "me dio una reaccion alergica", "se fracturo el brazo",
        "esta vomitando sangre", "se golpeo la cabeza y esta sangrando", "le dio un ataque de asma",
        "no responde y esta en el piso", "una persona se desvanecio en {lugar}", "me corte y no para de sangrar",
        "ocupo un medico rapido", "se ahoga y no puede respirar", "le dio un ataque de panico muy fuerte",
        "esta temblando y no reacciona", "tiene una herida en la pierna", "me torci el tobillo y no puedo caminar",
        "se intoxico con algo", "esta muy palido y se va a desmayar",
    ],
    "ACOSO": [
        "{quien} me esta acosando", "me estan diciendo cosas en {lugar}", "{quien} me toco sin permiso",
        "{quien} me manoseo en {lugar}", "{quien} me esta tomando fotos sin permiso", "me chiflan y me gritan cosas",
        "{quien} se esta masturbando en {lugar}", "un exhibicionista en {lugar}", "{quien} me hostiga todos los dias",
        "me dicen piropos y me da miedo", "{quien} no me deja en paz y me molesta", "me acosan en {lugar}",
        "{quien} se me arrimo en el metro", "me agarro las pompas {quien}", "{quien} me grabo por debajo de la falda",
        "{quien} me manda mensajes morbosos", "me tocaron en {lugar}", "{quien} me dijo cosas obscenas",
        "{quien} insiste en hablarme y no quiero", "{quien} se me acerco y me intento besar",
        "un profesor me hostiga", "me siguen molestando con comentarios", "{quien} me enseño sus partes",
        "acosan a las chavas en {lugar}", "{quien} me mira morboso y me dice cosas", "me tocaron la pierna en la combi",
        "{quien} me esta molestando sexualmente", "me hacen comentarios sexuales en {lugar}",
    ],
    "INTENTO_PRIVACION": [
        "{quien} me quiere subir a una camioneta", "me quieren llevar a la fuerza", "intentaron secuestrarme en {lugar}",
        "{quien} me jalo para subirme a un carro", "me estan forcejeando para llevarme", "me quisieron subir a un auto",
        "{quien} me agarro del brazo y me quiere llevar", "intentan secuestrar a una chava en {lugar}",
        "me encerraron en {lugar}", "me quieren meter a un coche", "{quien} me tiene amarrada",
        "{quien} no me deja salir", "se quisieron llevar a mi amiga en {lugar}", "me subieron a un taxi a la fuerza",
        "me tienen retenida", "{quien} me jala hacia una camioneta blanca", "me quieren levantar",
        "un carro se paro y me quisieron subir", "{quien} me esta jalando", "intento de secuestro en {lugar}",
        "me forzaron a subirme", "me taparon la boca y me jalaron", "me tienen encerrado y no puedo salir",
        "{quien} se quiere llevar a un niño", "me quisieron jalar al carro", "nos quieren privar de la libertad",
        "me agarraron entre {quien} para subirme",
    ],
    "EXTORSION_AMENAZA": [
        "me estan extorsionando por telefono", "{quien} me amenazo con matarme", "me llamaron para pedirme dinero",
        "me piden un deposito o le hacen algo a mi familia", "me estan chantajeando con fotos intimas",
        "me mandan mensajes amenazandome", "me dijeron que si no pago me van a hacer daño", "cobro de piso en {lugar}",
        "me amenazan por whatsapp", "{quien} me dijo que me va a matar", "me piden una transferencia",
        "me hackearon y piden dinero", "me amenazaron afuera de {lugar}", "recibi una llamada de extorsion",
        "me dicen que tienen secuestrado a mi hermano y piden dinero", "{quien} me amenazo con publicar mis fotos",
        "me estan chantajeando", "me amenazan con hacerme daño si hablo", "me exigen dinero por mensaje",
        "me llego un mensaje que me van a buscar", "dicen que saben donde vivo", "me amenazo mi ex",
        "extorsion telefonica", "me quieren cobrar para dejarme en paz", "me mandaron amenazas de muerte",
        "me pidieron dinero a cambio de no subir mis videos",
    ],
    "ZONA_SIN_ILUMINACION": [
        "no hay luz en {lugar}", "las lamparas de {lugar} estan fundidas", "{lugar} esta muy oscuro en la noche",
        "esta muy oscuro el camino de {lugar}", "no sirven las luminarias en {lugar}", "falta alumbrado en {lugar}",
        "se fundio el poste de luz de {lugar}", "{lugar} esta a oscuras y da miedo pasar", "no hay alumbrado publico",
        "pongan luz en {lugar}", "la calle esta totalmente oscura", "las lamparas no prenden desde hace semanas",
        "zona sin iluminacion en {lugar}", "esta oscurisimo {lugar}", "el poste de {lugar} no tiene foco",
        "no se ve nada en {lugar} en la noche", "hace falta iluminacion en el andador",
        "las luces del estacionamiento no sirven", "rompieron las lamparas de {lugar}", "{lugar} sin luz desde ayer",
        "la luminaria parpadea y se apaga en {lugar}", "esta muy oscuro y es peligroso caminar",
    ],
    "VENTA_SUSTANCIAS": [
        "estan vendiendo droga en {lugar}", "venden mota afuera de {lugar}", "hay narcomenudeo en {lugar}",
        "{quien} vende drogas en {lugar}", "se juntan a fumar y vender en {lugar}", "venden cristal en {lugar}",
        "hay venta de sustancias en {lugar}", "{quien} ofrece droga a los alumnos", "venden marihuana en las canchas",
        "{quien} anda vendiendo pastillas", "en {lugar} venden cocaina", "hay un punto de venta de droga en {lugar}",
        "{quien} reparte bolsitas en {lugar}", "venden drogas a los estudiantes", "{quien} me ofrecio mota",
        "estan drogandose y vendiendo en {lugar}", "narcos vendiendo en {lugar}", "venden solventes en {lugar}",
        "{quien} distribuye droga en la salida", "en {lugar} hay dealers todas las tardes",
        "venden piedra en {lugar}", "ofrecen droga afuera de la escuela",
    ],
}

CODIGOS = list(PLANTILLAS.keys())


def separar(plantillas, fraccion_prueba=0.25, semilla=7):
    """Plantillas de entrenamiento y de prueba (de cada tipo, la cuarta parte para prueba, al azar fijo)."""
    rnd = random.Random(semilla)
    entrenar, probar = {}, {}
    for codigo, lista in plantillas.items():
        ls = list(lista)
        rnd.shuffle(ls)
        n = max(2, int(len(ls) * fraccion_prueba))
        probar[codigo], entrenar[codigo] = ls[:n], ls[n:]
    return entrenar, probar


def llenar(plantilla, rnd):
    t = plantilla.format(
        lugar=rnd.choice(LUGARES), quien=rnd.choice(QUIEN), objeto=rnd.choice(OBJETOS),
        arma=rnd.choice(ARMAS), cuando=rnd.choice(CUANDO),
    )
    cuando = rnd.choice(CUANDO)
    if cuando and "{cuando}" not in plantilla and rnd.random() < 0.4:
        t = t + " " + cuando
    return " ".join(t.split())


def ruido(texto, rnd, fuerza=1.0):
    """Muletillas, palabras perdidas y letras cambiadas, como un relato dictado con prisa."""
    ps = texto.split()
    if rnd.random() < 0.5 * fuerza:
        m = rnd.choice(MULETILLAS)
        if m:
            ps.insert(0, m) if rnd.random() < 0.6 else ps.append(m)
    if len(ps) > 4 and rnd.random() < 0.25 * fuerza:
        del ps[rnd.randrange(len(ps))]
    salida = []
    for p in ps:
        if len(p) > 4 and rnd.random() < 0.08 * fuerza:
            i = rnd.randrange(1, len(p) - 1)
            op = rnd.random()
            if op < 0.4:
                p = p[:i] + p[i + 1:]                       # letra perdida
            elif op < 0.7:
                p = p[:i] + p[i + 1] + p[i] + p[i + 2:]      # letras volteadas
            else:
                p = p[:i] + rnd.choice("aeiounmrsl") + p[i + 1:]  # letra cambiada
        salida.append(p)
    t = " ".join(salida)
    if rnd.random() < 0.2:
        t = t.capitalize()
    if rnd.random() < 0.15:
        t = t + rnd.choice([".", "!", "!!", "..."])
    return t


def generar(plantillas, por_tipo, semilla, fuerza_ruido=1.0):
    rnd = random.Random(semilla)
    textos, etiquetas = [], []
    for codigo, lista in plantillas.items():
        for _ in range(por_tipo):
            textos.append(ruido(llenar(rnd.choice(lista), rnd), rnd, fuerza_ruido))
            etiquetas.append(codigo)
    return textos, etiquetas


# Palabras y frases clave de cada tipo (las mismas pistas de las reglas de respaldo y sinónimos). Se combinan al azar
# con lugares y personas para que el modelo vea más vocabulario que el de las plantillas. No incluyen los giros de
# FRASES_A_MANO, para que esa medida siga siendo con frases nuevas.
CLAVES = {
    "GENERICA": ["ayuda", "auxilio", "tengo miedo", "vengan", "por favor", "urgente", "no se que hacer",
                 "estoy en peligro", "necesito apoyo", "manden a alguien", "estoy sola", "algo pasa", "estoy asustada"],
    "PERSONA_SOSPECHOSA": ["me sigue", "me viene siguiendo", "me esta siguiendo", "me persigue", "sospechoso",
                           "detras de mi", "acechando", "merodeando", "vigilandome", "no me deja de ver", "rondando",
                           "atras de mi", "me sigue el paso", "se me pego", "me observa", "me espera afuera",
                           "da vueltas", "me siguio", "me va siguiendo"],
    "ASALTO_ROBO": ["me asaltaron", "me robaron", "asalto", "robo", "me quitaron", "me arrebataron", "carterista",
                    "cristalazo", "con navaja", "con pistola", "dame todo", "me bajaron", "se llevaron", "ratero",
                    "me despojaron", "me saco la cartera", "me bolsearon", "rateros", "a mano armada"],
    "AGRESION_FISICA": ["me golpearon", "me pego", "me esta pegando", "golpes", "me agredio", "pelea", "me empujo",
                        "patadas", "punetazo", "me lastimo", "cachetada", "me pateo", "me aventaron", "a golpes",
                        "se pelean", "me ahorco", "me esta golpeando", "le estan pegando", "golpiza"],
    "EMERGENCIA_MEDICA": ["se desmayo", "herido", "sangrando", "ambulancia", "no puede respirar", "infarto",
                          "convulsiona", "inconsciente", "me cai", "se cayo", "fractura", "dolor en el pecho",
                          "atropellado", "mareado", "alergia", "no responde", "medico", "se ahoga", "esta tirado",
                          "se desvanecio", "paramedicos"],
    "ACOSO": ["me acosa", "acoso", "me hostiga", "me manoseo", "me toco", "me estan tocando", "morboso", "piropos",
              "me chiflan", "exhibicionista", "se masturba", "fotos sin permiso", "me grabo", "comentarios sexuales",
              "se me arrimo", "me intento besar", "obsceno", "me agarro las pompas", "me toca", "acosador"],
    "INTENTO_PRIVACION": ["secuestro", "me quieren subir", "llevarme a la fuerza", "camioneta", "me jalan al carro",
                          "forcejeo", "me tienen encerrada", "no me dejan salir", "me quieren levantar",
                          "me agarraron del brazo", "me subieron a la fuerza", "me taparon la boca", "retenida",
                          "secuestrar", "me quieren llevar"],
    "EXTORSION_AMENAZA": ["extorsion", "me amenazan", "chantaje", "deposito", "fotos intimas", "me van a matar",
                          "transferencia", "si no pago", "cobro de piso", "me piden dinero", "amenazas de muerte",
                          "saben donde vivo", "subir mis fotos", "me extorsionan", "amenaza"],
    "ZONA_SIN_ILUMINACION": ["no hay luz", "lamparas fundidas", "muy oscuro", "sin alumbrado", "luminarias",
                             "poste sin foco", "a oscuras", "oscuridad", "no prende la luz", "sin iluminacion",
                             "falta de luz", "alumbrado publico"],
    "VENTA_SUSTANCIAS": ["venden droga", "mota", "narcomenudeo", "venden cristal", "marihuana", "pastillas",
                         "cocaina", "dealer", "bolsitas", "piedra", "solventes", "venta de drogas",
                         "fumando y vendiendo", "drogas", "narcos"],
}
CONTEXTOS = ["", "", "en {lugar}", "{quien}", "aqui en {lugar}", "cerca de {lugar}", "{quien} en {lugar}", "{cuando}"]


def generar_claves(por_tipo, semilla):
    """Frases cortas armadas con las claves: «oigan me asaltaron cerca de la biblioteca y se llevaron»."""
    rnd = random.Random(semilla)
    textos, etiquetas = [], []
    for codigo, claves in CLAVES.items():
        for _ in range(por_tipo):
            partes = [rnd.choice(claves)]
            ctx = rnd.choice(CONTEXTOS)
            if ctx:
                partes.insert(rnd.randrange(2), ctx)
            if rnd.random() < 0.4:
                partes.append(rnd.choice(["y", "", "porque", "ya"]) + " " + rnd.choice(claves))
            t = " ".join(partes).format(lugar=rnd.choice(LUGARES), quien=rnd.choice(QUIEN), cuando=rnd.choice(CUANDO))
            textos.append(ruido(" ".join(t.split()), rnd))
            etiquetas.append(codigo)
    return textos, etiquetas


# Frases escritas a mano, con giros que no están en ninguna plantilla, para una medida más honesta.
FRASES_A_MANO = [
    ("ya me bajaron el cel en la parada del trole", "ASALTO_ROBO"),
    ("un wey con cuchillo me pidio que le diera todo lo que traia", "ASALTO_ROBO"),
    ("se metieron a la combi y nos quitaron las carteras", "ASALTO_ROBO"),
    ("un cuate trae rato caminando atras mio y no se va", "PERSONA_SOSPECHOSA"),
    ("hay un carro gris que da vueltas y vueltas viendome", "PERSONA_SOSPECHOSA"),
    ("me vienen pisando los talones desde el metro", "PERSONA_SOSPECHOSA"),
    ("se estan agarrando a madrazos afuera de la escuela", "AGRESION_FISICA"),
    ("me tiro al suelo y me empezo a patear", "AGRESION_FISICA"),
    ("un compañero se puso morado y se cayo", "EMERGENCIA_MEDICA"),
    ("mi amiga se desmayo en el salon y no despierta", "EMERGENCIA_MEDICA"),
    ("chocaron a un ciclista y esta tirado sangrando", "EMERGENCIA_MEDICA"),
    ("un señor se me pego en el vagon y me empezo a tocar", "ACOSO"),
    ("me estan echando piropos asquerosos desde la obra", "ACOSO"),
    ("un tipo me sacó foto de las piernas en la escalera", "ACOSO"),
    ("me querian meter a la fuerza a una van", "INTENTO_PRIVACION"),
    ("dos tipos me agarraron de los brazos y me jalaban al coche", "INTENTO_PRIVACION"),
    ("me marcaron diciendo que si no deposito me matan", "EXTORSION_AMENAZA"),
    ("alguien tiene mis fotos y me pide lana para no subirlas", "EXTORSION_AMENAZA"),
    ("en la calle de atras no hay ni un foco prendido", "ZONA_SIN_ILUMINACION"),
    ("el camino al estacionamiento esta en total oscuridad", "ZONA_SIN_ILUMINACION"),
    ("hay unos chavos vendiendo hierba en la jardinera", "VENTA_SUSTANCIAS"),
    ("en la esquina andan ofreciendo pastas a los de primer semestre", "VENTA_SUSTANCIAS"),
    ("porfa necesito que alguien venga ya", "GENERICA"),
    ("no estoy bien y estoy sola", "GENERICA"),
]

# ---------------------------------------------------------------- IA-3: lenguaje ofensivo o spam

INSULTOS = ["pendejo", "idiota", "imbecil", "estupido", "pinche", "culero", "naco", "baboso", "mamon", "cabron",
            "puto", "gata", "inutil", "tarado", "mierda", "chingada", "pendeja", "zorra", "maricon", "pinches"]
OFENSIVOS = [
    "{insulto} el que lea esto", "pura {insulto} esta app", "los de la escom son unos {insulto}",
    "el guardia es un {insulto} no hizo nada", "que se mueran todos los {insulto}", "{insulto} {insulto} {insulto}",
    "vayanse a la {insulto}", "eres un {insulto}", "esa vieja es una {insulto}", "{insulto} policias no sirven para nada",
    "ojala le pase algo a ese {insulto}", "los de primer semestre son bien {insulto}",
    "el maestro es un {insulto} y un {insulto}", "{insulto} gobierno", "chinguen a su madre todos",
]
SPAM = [
    "vendo {producto} barato mandame whats", "promocion 2x1 en {producto} visita http://ofertas.mx",
    "siguenme en insta @{usuario}", "gana dinero desde casa sin invertir", "aaaaaaaaaaaaaa", "asdfghjkl",
    "jajajajajajajaja", "prueba prueba prueba", "hola hola", "compro {producto} usados al mejor precio",
    "regalo {producto} solo comparte esta publicacion", "visita www.{usuario}.com para mas", "xd xd xd xd",
    "test", "vendo {producto} en la explanada pregunten", "mi tienda en linea tiene {producto}",
    "inviertan en cripto conmigo ganancias seguras", "rifas de {producto} boleto a 20 pesos",
]
PRODUCTOS = ["tenis", "celulares", "dulces", "cursos de ingles", "playeras", "pulseras", "calculadoras", "cuentas de netflix"]
USUARIOS = ["vendetodo", "la_tienda_ipn", "ofertas123", "promos_mx", "chavo_fit"]

# ---------------------------------------------------------------- IA-3: datos personales

NOMBRES = ["juan", "maria", "jose", "guadalupe", "luis", "fernanda", "carlos", "ana", "miguel", "daniela", "jorge",
           "sofia", "ricardo", "valeria", "eduardo", "ximena", "alejandro", "paola", "roberto", "andrea",
           "francisco", "karla", "hector", "monica", "arturo", "lucia", "raul", "diana", "omar", "alejandra"]
APELLIDOS = ["hernandez", "garcia", "martinez", "lopez", "gonzalez", "perez", "rodriguez", "sanchez", "ramirez",
             "cruz", "flores", "gomez", "morales", "vazquez", "jimenez", "reyes", "diaz", "torres", "ruiz", "mendoza"]
PERSONALES = [
    "el que me asalto se llama {nombre} {apellido}", "fue {nombre} {apellido} de cuarto semestre",
    "su numero es {telefono}", "le pueden marcar a {nombre} al {telefono}", "el acosador es {nombre} {apellido} vive en {calle} {numero}",
    "su correo es {correo}", "la placa del carro es {placa}", "su matricula es {matricula}",
    "es el novio de {nombre} {apellido}", "lo encuentran en insta como @{usuario}", "vive en {calle} numero {numero}",
    "se llama {nombre} y estudia en el grupo 3cm1", "mi nombre es {nombre} {apellido} y mi celular es {telefono}",
    "el profesor {nombre} {apellido} me acosa", "denuncien a {nombre} {apellido} es un ratero",
    "su curp es {curp}", "el taxi tenia placas {placa}", "mi direccion es {calle} {numero} colonia lindavista",
]
CALLES = ["calle oriente 4", "avenida montevideo", "calle sur 12", "calle cuitlahuac", "calle san juan de aragon"]

PLANTILLAS_IA3_NORMALES = ["ASALTO_ROBO", "PERSONA_SOSPECHOSA", "ACOSO", "ZONA_SIN_ILUMINACION", "VENTA_SUSTANCIAS",
                          "EXTORSION_AMENAZA", "AGRESION_FISICA"]


def _mitad(lista, prueba):
    """Las listas de IA-3 se parten en dos: lo de prueba (insultos, nombres y plantillas) nunca se ve al entrenar."""
    corte = max(1, len(lista) // 4)
    return lista[:corte] if prueba else lista[corte:]


def _llenar_ia3(plantilla, rnd, prueba):
    return plantilla.format(
        insulto=rnd.choice(_mitad(INSULTOS, prueba)), producto=rnd.choice(PRODUCTOS), usuario=rnd.choice(USUARIOS),
        nombre=rnd.choice(_mitad(NOMBRES, prueba)), apellido=rnd.choice(_mitad(APELLIDOS, prueba)),
        telefono=rnd.choice(["55", "56"]) + "".join(rnd.choice("0123456789") for _ in range(8)),
        correo=rnd.choice(NOMBRES) + rnd.choice(["", ".", "_"]) + rnd.choice(APELLIDOS) + rnd.choice(["@gmail.com", "@hotmail.com", "@alumno.ipn.mx"]),
        placa="".join(rnd.choice("ABCDEFGHJKLMNPRSTUVWXYZ") for _ in range(3)) + "-" + "".join(rnd.choice("0123456789") for _ in range(3)) + "-" + rnd.choice("ABCDEFGH"),
        matricula="20" + "".join(rnd.choice("0123456789") for _ in range(8)),
        curp="".join(rnd.choice("ABCDEFGHIJKLMNOPQRSTUVWXYZ") for _ in range(4)) + "".join(rnd.choice("0123456789") for _ in range(6)) + "HDFRRN0" + rnd.choice("0123456789"),
        calle=rnd.choice(CALLES), numero=str(rnd.randint(1, 300)),
    )


def generar_ia3(n, semilla, prueba=False):
    """Textos con etiqueta de ofensivo/spam y de datos personales (pueden ir junto a un relato normal).

    Con [prueba] se usan las plantillas, insultos y nombres apartados, para medir con lo que el modelo no vio."""
    rnd = random.Random(semilla)
    entrenar_pl, probar_pl = separar(PLANTILLAS)
    relatos = probar_pl if prueba else entrenar_pl
    filas = []
    for _ in range(n):
        base = ruido(llenar(rnd.choice(relatos[rnd.choice(PLANTILLAS_IA3_NORMALES)]), rnd), rnd, 0.6)
        ofensivo = personal = 0
        r = rnd.random()
        if r < 0.25:
            extra = _llenar_ia3(rnd.choice(_mitad(OFENSIVOS, prueba)), rnd, prueba)
            texto = extra if rnd.random() < 0.5 else base + " " + extra
            ofensivo = 1
        elif r < 0.40:
            plantilla = rnd.choice(_mitad(SPAM, prueba))
            texto = _llenar_ia3(plantilla, rnd, prueba)
            ofensivo = 1
            personal = int("@" in plantilla)   # una cuenta de red social también es un dato personal
        elif r < 0.65:
            texto = base + " " + _llenar_ia3(rnd.choice(_mitad(PERSONALES, prueba)), rnd, prueba)
            personal = 1
        else:
            texto = base
        filas.append((texto, ofensivo, personal))
    return filas


# ---------------------------------------------------------------- IA-3: duplicados

def generar_pares_duplicado(n_eventos, semilla):
    """Pares de reportes: el mismo hecho contado por dos personas o dos hechos distintos cercanos.

    Cada fila: (texto_a, texto_b, distancia_m, horas, mismo_tipo, es_duplicado)."""
    rnd = random.Random(semilla)
    entrenar_pl, _ = separar(PLANTILLAS)
    tipos = [c for c in CODIGOS if c != "GENERICA"]
    filas = []

    def relato(tipo, lugar, quien, objeto, plantilla=None):
        p = plantilla or rnd.choice(entrenar_pl[tipo])
        t = p.format(lugar=lugar, quien=quien, objeto=objeto, arma=rnd.choice(ARMAS), cuando=rnd.choice(CUANDO))
        # Quien reporta casi siempre dice dónde fue y, si se lo llevaron, qué.
        if "{lugar}" not in p and rnd.random() < 0.8:
            t += " en " + lugar
        if "{objeto}" not in p and tipo == "ASALTO_ROBO" and rnd.random() < 0.7:
            t += " se llevaron " + objeto
        return ruido(" ".join(t.split()), rnd, 0.6)

    for _ in range(n_eventos):
        tipo = rnd.choice(tipos)
        lugar, quien, objeto = rnd.choice(LUGARES), rnd.choice(QUIEN), rnd.choice(OBJETOS)
        plantilla = rnd.choice(entrenar_pl[tipo])
        a = relato(tipo, lugar, quien, objeto, plantilla)
        # El mismo hecho, contado por otra persona: con palabras parecidas o con otras, pero el mismo lugar y objeto.
        tipo_b = tipo if rnd.random() < 0.85 else rnd.choice(tipos)
        b = relato(tipo_b, lugar, quien if rnd.random() < 0.7 else rnd.choice(QUIEN), objeto,
                   plantilla if tipo_b == tipo and rnd.random() < 0.4 else None)
        filas.append((a, b, abs(rnd.gauss(0, 60)), abs(rnd.gauss(0, 3)), int(tipo_b == tipo), 1))
        # Otro hecho cerca: del mismo tipo en otro lugar o momento, o de otro tipo.
        if rnd.random() < 0.5:
            c = relato(tipo, rnd.choice(LUGARES), rnd.choice(QUIEN), rnd.choice(OBJETOS))
            filas.append((a, c, rnd.uniform(20, 400), rnd.uniform(0, 72), 1, 0))
        else:
            otro = rnd.choice([t for t in tipos if t != tipo])
            c = relato(otro, lugar if rnd.random() < 0.3 else rnd.choice(LUGARES), rnd.choice(QUIEN), rnd.choice(OBJETOS))
            filas.append((a, c, rnd.uniform(0, 400), rnd.uniform(0, 72), 0, 0))
        # Casos difíciles: algo que no es el mismo hecho pero llegó en el mismo lugar y casi a la misma hora.
        # Sin ellos el modelo aprende que «cerca y del mismo tipo» ya es duplicado, aunque el texto no se parezca.
        if rnd.random() < 0.45:
            otro = rnd.choice([t for t in tipos if t != tipo]) if rnd.random() < 0.5 else tipo
            c = relato(otro, rnd.choice(LUGARES), rnd.choice(QUIEN), rnd.choice(OBJETOS))
            filas.append((a, c, abs(rnd.gauss(0, 60)), abs(rnd.gauss(0, 3)), int(otro == tipo), 0))
        if rnd.random() < 0.35:
            basura = rnd.choice(SPAM + OFENSIVOS).format(producto=rnd.choice(PRODUCTOS), usuario=rnd.choice(USUARIOS),
                                                      insulto=rnd.choice(INSULTOS))
            filas.append((a, basura, abs(rnd.gauss(0, 60)), abs(rnd.gauss(0, 3)), int(rnd.random() < 0.6), 0))
    return filas
