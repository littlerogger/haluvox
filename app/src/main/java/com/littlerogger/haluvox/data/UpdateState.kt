package com.littlerogger.haluvox.data

import com.littlerogger.haluvox.Words

/** O que as telas mostram sobre atualizações. [version] só existe quando há uma mais nova que a instalada. */
data class UpdateState(
    val version: String? = null,
    /** Novidades como foram publicadas, em todos os idiomas; para mostrar, use [news]. */
    val notes: String = "",
    val checking: Boolean = false,
    /** Baixando (0 a 1); null quando não está baixando nem instalando. */
    val progress: Float? = null,
    /** Última procura que deu certo, em milissegundos. */
    val checkedAt: Long = 0,
    /** Atualizar sozinho de madrugada. */
    val automatic: Boolean = true,
) {
    val news: String get() = newsIn(notes, Words.locale.language)
}

/** As novidades vêm em português e depois, sob um título em negrito, nos outros idiomas (ver novidades.md). */
internal fun newsIn(notes: String, language: String): String {
    val parts = notes.split(Regex("(?m)^\\*\\*(?=(?:English|Español)\\*\\*\\s*$)"))
    val title = when (language) { "en" -> "English"; "es" -> "Español"; else -> null }
    return (parts.drop(1).find { title != null && it.startsWith(title) }?.substringAfter("**") ?: parts[0]).trim()
}
