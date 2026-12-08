package com.juliaemanuelep.tella

/**
 * Representa uma série ou filme salvo na biblioteca pessoal do TELLA.
 *
 * Os valores padrão preservam a compatibilidade com os registros JSON existentes.
 */
internal data class TellaTitle(
    val id: Int,
    val name: String,
    val year: Int,
    val genre: String,
    val type: String,
    val status: String,
    val season: Int = 1,
    val episode: Int = 1,
    val pending: Int = 0,
    val watched: Int = 0,
    val rating: Int = 0,
    val posterUrl: String = "",
    val summary: String = "",
    val catalogId: Int = 0,
    val catalogSource: String = "",
    val releaseAlertsEnabled: Boolean = true,
    val reminderEnabled: Boolean = false,
    val reminderAtMillis: Long = 0L,
    val reminderLeadMinutes: Int = 0
)
