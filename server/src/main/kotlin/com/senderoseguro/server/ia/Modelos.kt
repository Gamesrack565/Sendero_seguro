package com.senderoseguro.server.ia

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class MetricasOperacion(
    val sugerencias: Long,
    val aceptadas: Long,
    val pctAceptadas: Double? = null,
    val latenciaMediaMs: Double? = null,
    val latenciaP95Ms: Double? = null,
    val pctRespaldo: Double? = null,
    val aptasEntrenamiento: Long,
)

/** Un modelo de `modelo_ia` para W-10: lo que guarda la tabla, las métricas de operación y si este servidor lo trae. */
@Serializable
data class ModeloIaJson(
    val id: Int,
    val codigo: String,
    val nombre: String,
    val identificador: String,
    val ejecucion: String,
    val estado: String,
    val umbralConfianza: Double? = null,
    val parametros: JsonObject,
    val metricasValidacion: JsonObject,
    val entrenadoEn: String? = null,
    val proximoReentrenamientoEn: String? = null,
    val activadoEn: String? = null,
    val disponible: Boolean,
    val operacion: MetricasOperacion,
)

@Serializable
data class CambioModeloIa(val estado: String? = null, val umbralConfianza: Double? = null, val parametros: JsonObject? = null)

@Serializable
data class RetroalimentacionJson(
    val id: Long,
    val codigo: String,
    val modelo: String,
    val sugerencia: String,
    val decisionHumana: String? = null,
    val confianza: Double? = null,
    val aceptada: Boolean? = null,
    val latenciaMs: Int? = null,
    val usoRespaldo: Boolean,
    val aptaEntrenamiento: Boolean,
    val creadaEn: String,
    val folio: String? = null,
)

@Serializable
data class EjemploEntrenamiento(val texto: String, val codigo: String)

/** Lo que la app necesita saber de IA-1 (umbral de W-10 y si está activo). */
@Serializable
data class Ia1Vigente(val identificador: String, val estado: String, val umbralConfianza: Double)
