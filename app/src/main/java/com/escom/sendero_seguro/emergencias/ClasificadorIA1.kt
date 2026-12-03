package com.escom.sendero_seguro.emergencias

import java.text.Normalizer
import java.util.Locale

/**
 * IA-1 (A-06 y A-15) 100 % en el teléfono: sugiere el tipo de incidente a partir del relato y extrae
 * qué, dónde, quién y cuándo. No usa internet.
 *
 * El tipo lo decide el modelo entrenado ([ModeloTextoIA], assets/ia/clasificador.json, generado con `ia/entrenar.py`):
 * la confianza es su probabilidad. Si el modelo no cargó, se usan las reglas de respaldo: cada tipo tiene raíces de
 * palabras con peso (3 = casi seguro, 1 = pista) que se comparan contra el inicio de cada palabra del relato ya
 * normalizado («robaron» coincide con «rob»), no contra cualquier parte del texto (antes «arma» coincidía dentro de
 * «alarma»). La confianza de las reglas sube con el puntaje y baja si otro tipo empata. El umbral (0.70) lo puede
 * cambiar el Administrador en W-10; la app lo toma del servidor ([umbral]).
 *
 * Los ids son los de tipo_incidente en el servidor (V1__esquema_inicial.sql: Genérica = 1, Persona sospechosa = 2…)
 * y [ResultadoClasificacionIA1.codigoTipo] permite resolverlos contra el catálogo descargado.
 */
object ClasificadorIA1 {

    const val UMBRAL_CONFIANZA = 0.70f

    /** Modelo entrenado; nulo hasta que [cargar] lo lee de assets (o si no se pudo leer). */
    @Volatile var modelo: ModeloTextoIA? = null
        private set

    /** Umbral vigente (W-10). Si nunca se pudo preguntar al servidor, el oficial. */
    @Volatile var umbral: Float = UMBRAL_CONFIANZA

    /** Lee el modelo de assets/ia/clasificador.json. Se llama al abrir la app, fuera del hilo principal. */
    fun cargar(context: android.content.Context) {
        if (modelo != null) return
        modelo = runCatching {
            context.assets.open("ia/clasificador.json").use { ModeloTextoIA.desdeJson(it.readBytes().decodeToString()) }
        }.onFailure { android.util.Log.w("ClasificadorIA1", "No se pudo cargar el modelo IA-1; se usan las reglas", it) }.getOrNull()
    }

    private class Regla(
        val id: Int,
        val codigo: String,
        val nombre: String,
        val categoria: String,
        val prioridad: Int,
        val que: String,
        /** raíz → peso. Una raíz con espacio es una frase; con «=» al inicio debe ser la palabra completa. */
        val pistas: Map<String, Int>
    )

    private val reglas = listOf(
        Regla(
            2, "PERSONA_SOSPECHOSA", "Persona sospechosa siguiéndome", "FISICO", 1, "Seguimiento por un desconocido",
            mapOf(
                "me sigue" to 3, "me viene siguiendo" to 3, "me esta siguiendo" to 3, "me van siguiendo" to 3,
                "siguiendo" to 2, "persig" to 3, "sospechos" to 2, "detras de mi" to 2, "acech" to 3,
                "merode" to 2, "vigilando" to 1, "me observa" to 2, "no me deja de ver" to 2, "rondando" to 2
            )
        ),
        Regla(
            3, "ASALTO_ROBO", "Asalto o robo", "FISICO", 1, "Asalto o despojo de pertenencias",
            mapOf(
                "asalt" to 3, "=robo" to 3, "robar" to 3, "robaron" to 3, "me robo" to 3, "me quitaron" to 3,
                "arrebat" to 3, "carterista" to 3, "cristalazo" to 3, "=arma" to 2, "armado" to 2, "navaja" to 2,
                "cuchillo" to 2, "pistola" to 2, "=cartera" to 1, "celular" to 1, "mochila" to 1, "dinero" to 1,
                "dame todo" to 3
            )
        ),
        Regla(
            4, "AGRESION_FISICA", "Agresión física", "FISICO", 1, "Agresión física directa",
            mapOf(
                "golpe" to 3, "golpea" to 3, "golpeando" to 3, "=pego" to 2, "=pega" to 2, "pegando" to 2,
                "agred" to 3, "agresion" to 3, "atac" to 2, "pelea" to 2, "empuj" to 2, "patad" to 2,
                "punetazo" to 3, "lastim" to 2, "me esta pegando" to 3, "cachetad" to 2
            )
        ),
        Regla(
            5, "EMERGENCIA_MEDICA", "Emergencia médica", "FISICO", 1, "Urgencia médica en campus o trayecto",
            mapOf(
                "desmay" to 3, "herid" to 2, "sangr" to 2, "ambulancia" to 3, "no puedo respirar" to 3,
                "no puede respirar" to 3, "respirar" to 2, "infarto" to 3, "convuls" to 3, "inconsciente" to 3,
                "me cai" to 2, "se cayo" to 2, "caida" to 2, "fractura" to 2, "dolor" to 1, "lesion" to 2,
                "atropell" to 3, "mareo" to 2, "alergi" to 2, "me siento mal" to 2
            )
        ),
        Regla(
            6, "ACOSO", "Acoso", "SOCIAL", 2, "Acoso u hostigamiento en vía pública",
            mapOf(
                "acos" to 3, "hostig" to 3, "manose" to 3, "me toco" to 3, "tocando" to 2, "tocarme" to 3,
                "morbos" to 2, "piropo" to 2, "chifl" to 1, "comentarios" to 1, "molestando" to 2, "insiste" to 1,
                "exhib" to 3, "masturb" to 3, "fotos sin permiso" to 3, "me grabo" to 2
            )
        ),
        Regla(
            7, "INTENTO_PRIVACION", "Intento de privación de libertad", "SOCIAL", 1,
            "Intento de retención o privación de la libertad",
            mapOf(
                "secuestr" to 3, "llevarme" to 3, "subirme" to 3, "me quieren subir" to 3, "camioneta" to 2,
                "a la fuerza" to 3, "forcej" to 2, "jalando" to 2, "me jalo" to 2, "encerr" to 2, "privar" to 2,
                "=carro" to 1, "=auto" to 1, "levantar" to 1, "amarr" to 2
            )
        ),
        Regla(
            8, "EXTORSION_AMENAZA", "Extorsión o amenaza", "DIGITAL", 3, "Amenaza o intento de extorsión",
            mapOf(
                "extors" to 3, "amenaz" to 3, "chantaj" to 3, "deposit" to 2, "fotos intimas" to 3,
                "me van a matar" to 3, "=matar" to 2, "mensajes" to 1, "llamada" to 1, "transferencia" to 2,
                "si no pago" to 3, "cobro de piso" to 3
            )
        ),
        Regla(
            9, "ZONA_SIN_ILUMINACION", "Zona sin iluminación", "FISICO", 5, "Zona sin alumbrado en el trayecto",
            mapOf(
                "no hay luz" to 3, "lampara" to 2, "luminaria" to 3, "alumbrado" to 3, "oscur" to 2, "fundid" to 2,
                "sin luz" to 3, "poste" to 1, "iluminacion" to 3, "foco" to 1
            )
        ),
        Regla(
            10, "VENTA_SUSTANCIAS", "Venta de sustancias", "SOCIAL", 4, "Venta de sustancias en la zona",
            mapOf(
                "droga" to 3, "=mota" to 3, "marihuana" to 3, "narcomenud" to 3, "cocaina" to 3, "=cristal" to 2,
                "dealer" to 3, "pastillas" to 2, "solvente" to 2, "vendiendo" to 1, "venden" to 1
            )
        )
    )

    fun clasificar(relato: String, umbral: Float = this.umbral): ResultadoClasificacionIA1 =
        clasificarCon(modelo, relato, umbral)

    /** Con [modelo] nulo usa las reglas de respaldo. Si el modelo falla, también. */
    fun clasificarCon(modelo: ModeloTextoIA?, relato: String, umbral: Float = UMBRAL_CONFIANZA): ResultadoClasificacionIA1 {
        if (modelo != null) {
            runCatching { return conModelo(modelo, relato, umbral) }
                .onFailure { android.util.Log.w("ClasificadorIA1", "El modelo IA-1 falló; se usan las reglas", it) }
        }
        return conReglas(relato, umbral)
    }

    private fun conModelo(modelo: ModeloTextoIA, relato: String, umbral: Float): ResultadoClasificacionIA1 {
        val inicioNs = System.nanoTime()
        val p = modelo.probabilidades(relato)
        val k = p.indices.maxBy { p[it] }
        val regla = reglas.firstOrNull { it.codigo == modelo.clases[k] }
        val confianza = p[k].toFloat()
        val supera = regla != null && confianza >= umbral
        return ResultadoClasificacionIA1(
            tipoSugeridoId = if (supera) regla!!.id else 1,
            nombreTipoSugerido = if (supera) regla!!.nombre else "Genérica",
            categoria = regla?.categoria ?: "FISICO",
            prioridadCatalogo = regla?.prioridad ?: 2,
            confianza = confianza,
            superaUmbral = supera,
            que = if (supera) regla!!.que else "Incidente reportado por voz",
            donde = extraerDonde(relato) ?: "Ubicación GNSS actual",
            quien = extraerQuien(relato) ?: "No se mencionó",
            cuando = extraerCuando(relato) ?: "En este momento",
            latenciaMs = (System.nanoTime() - inicioNs) / 1_000_000L,
            codigoTipo = if (supera) regla!!.codigo else "GENERICA",
            origen = modelo.identificador,
        )
    }

    private fun conReglas(relato: String, umbral: Float): ResultadoClasificacionIA1 {
        val inicioNs = System.nanoTime()
        val norm = normalizar(relato)
        val palabras = norm.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        val textoPalabras = " " + palabras.joinToString(" ") + " "

        val puntajes = reglas.map { regla ->
            regla to regla.pistas.entries.sumOf { (pista, peso) -> if (coincide(pista, palabras, textoPalabras)) peso else 0 }
        }.sortedByDescending { it.second }
        val (mejor, puntaje) = puntajes.first()
        val segundo = puntajes.getOrNull(1)?.second ?: 0

        var confianza = if (puntaje == 0) 0.40f else (0.55f + 0.08f * puntaje).coerceAtMost(0.97f)
        if (puntaje > 0 && segundo > 0 && puntaje - segundo <= 1) confianza -= 0.12f
        val supera = puntaje > 0 && confianza >= umbral

        return ResultadoClasificacionIA1(
            tipoSugeridoId = if (supera) mejor.id else 1,
            nombreTipoSugerido = if (supera) mejor.nombre else "Genérica",
            categoria = mejor.categoria,
            prioridadCatalogo = mejor.prioridad,
            confianza = confianza,
            superaUmbral = supera,
            que = if (supera) mejor.que else "Incidente reportado por voz",
            donde = extraerDonde(relato) ?: "Ubicación GNSS actual",
            quien = extraerQuien(relato) ?: "No se mencionó",
            cuando = extraerCuando(relato) ?: "En este momento",
            latenciaMs = (System.nanoTime() - inicioNs) / 1_000_000L,
            codigoTipo = if (supera) mejor.codigo else "GENERICA"
        )
    }

    private fun coincide(pista: String, palabras: List<String>, textoPalabras: String): Boolean = when {
        pista.startsWith("=") -> pista.substring(1) in palabras
        ' ' in pista -> " $pista" in textoPalabras
        else -> palabras.any { it.startsWith(pista) }
    }

    // ---------------------------------------------------------------- Extracción de dónde, quién y cuándo

    private const val CORTE = """(?=\s+(?:y|que|me|nos|hace|desde|con|porque|pero|cuando|mientras)\b|[,.;:!?]|$)"""

    private val regexDonde = Regex(
        """\b(?:en|sobre|cerca de|afuera de|fuera de|frente a|junto a|enfrente de|dentro de|a la salida de|en la esquina de|por)\s+((?:el|la|los|las|un|una)\s+)?(.{3,60}?)$CORTE""",
        RegexOption.IGNORE_CASE
    )
    private val regexQuien = Regex(
        """\b((?:un|una|unos|unas|dos|tres|varios|varias|el|la|ese|esa)\s+(?:hombres?|mujer(?:es)?|señor(?:es|a)?|sujetos?|tipos?|chavos?|chavas?|jóvenes|joven|muchach[oa]s?|personas?|motociclistas?|conductor(?:es)?|taxistas?|chofer|compañer[oa]s?|profesor(?:a)?|maestr[oa]|policías?|desconocid[oa]s?)(?:\s+(?:con|de|en|alt[oa]|baj[oa]|gord[oa]|delgad[oa]|moren[oa]|güer[oa])\b[^,.;:!?]{0,45}?)?)$CORTE""",
        RegexOption.IGNORE_CASE
    )
    private val regexCuandoHace = Regex("""\bhace\s+(?:unos?\s+|como\s+)?\w+\s+(?:segundos?|minutos?|horas?)\b""", RegexOption.IGNORE_CASE)
    private val regexCuandoDesde = Regex("""\bdesde\s+(?:hace\s+)?[^,.;:!?]{3,40}?$CORTE""", RegexOption.IGNORE_CASE)
    private val regexAhora = Regex("""\b(ahorita|ahora mismo|ahora|en este momento|justo ahora)\b""", RegexOption.IGNORE_CASE)

    private val lugaresNoValidos = setOf("mi", "mí", "eso", "favor", "fin", "todo", "nada", "ayuda", "este", "esta", "ese", "esa", "cuanto", "serio", "peligro", "mis", "lo")

    internal fun extraerDonde(texto: String): String? = regexDonde.findAll(texto).firstNotNullOfOrNull { m ->
        val lugar = (m.groupValues[1] + m.groupValues[2]).trim()
        lugar.takeIf { it.split(' ').first().lowercase() !in lugaresNoValidos && it.length >= 3 }
    }?.replaceFirstChar { it.uppercase() }

    internal fun extraerQuien(texto: String): String? =
        regexQuien.find(texto)?.groupValues?.get(1)?.trim()?.replaceFirstChar { it.uppercase() }

    internal fun extraerCuando(texto: String): String? {
        regexCuandoHace.find(texto)?.let { return it.value.trim().replaceFirstChar { c -> c.uppercase() } }
        regexCuandoDesde.find(texto)?.let { return it.value.trim().replaceFirstChar { c -> c.uppercase() } }
        if (regexAhora.containsMatchIn(texto)) return "En este momento"
        return null
    }

    internal fun normalizar(texto: String): String =
        Normalizer.normalize(texto.lowercase(Locale.forLanguageTag("es-MX")), Normalizer.Form.NFD)
            .replace("\\p{Mn}+".toRegex(), "")
            .trim()
}

/**
 * Ajusta la sugerencia de IA-1 al catálogo descargado del servidor (por código o nombre), para usar el id real
 * de tipo_incidente. Si el tipo no está en el catálogo activo, la sugerencia no se ofrece.
 */
fun ResultadoClasificacionIA1.resolverConCatalogo(catalogo: List<com.escom.sendero_seguro.reportes.TipoReporteDto>): ResultadoClasificacionIA1 {
    if (!superaUmbral || catalogo.isEmpty()) return this
    val tipo = catalogo.firstOrNull { it.codigo == codigoTipo }
        ?: catalogo.firstOrNull { ClasificadorIA1.normalizar(it.nombre) == ClasificadorIA1.normalizar(nombreTipoSugerido) }
        ?: return copy(superaUmbral = false, tipoSugeridoId = 1, nombreTipoSugerido = "Genérica")
    return copy(tipoSugeridoId = tipo.id, nombreTipoSugerido = tipo.nombre)
}
